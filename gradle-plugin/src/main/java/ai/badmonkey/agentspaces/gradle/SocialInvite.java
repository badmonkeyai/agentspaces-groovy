/*
 * Copyright 2026 Bad Monkey, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package ai.badmonkey.agentspaces.gradle;

import ai.badmonkey.agentspaces.api.spi.BeaconHint;
import ai.badmonkey.agentspaces.api.spi.BeaconRequest;
import ai.badmonkey.agentspaces.common.id.GroupId;
import ai.badmonkey.agentspaces.common.id.PeerId;
import ai.badmonkey.agentspaces.peering.node.JoinCredentials;
import ai.badmonkey.agentspaces.social.InviteKey;
import ai.badmonkey.agentspaces.social.SocialGroups;
import ai.badmonkey.agentspaces.social.SocialLocator;
import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Optional;
import java.util.Set;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.logging.Logger;
import org.gradle.api.logging.Logging;

/**
 * Redeems an {@code aspace-inv1} invite key for the build peer (GP-J-05) on {@code agentspaces-bootstrap-social}
 * (AS-030), the way its {@code SocialAutoConfiguration.joinByInvite} does for a Spring application:
 *
 * <ol>
 *   <li>parse the key ({@link InviteKey#parse});</li>
 *   <li>take the delegation the key carries, else the one pinned beside the keystore, else the one the key's social
 *       beacon serves ({@link SocialLocator#delegation});</li>
 *   <li>pin it at {@code <keystore>/invites/<code>.delegation}, so a later build presents the same credential and
 *       stays re-admitted after the key's window;</li>
 *   <li>name the group by the delegation ({@link SocialGroups#groupOf}), issue the credential for this peer
 *       ({@link SocialGroups#hintsFor}) and take the content key ({@code secret().contentKeyBase64()}).</li>
 * </ol>
 *
 * <p>The library has that wiring only inside its Spring auto-configuration, which works on the starter's bound
 * properties and needs a Spring context; the plugin builds the starter's property tree itself, so it repeats the
 * steps here on the library's public classes. The plugin adds what its rules require: {@code join} pins the group
 * (GP-J-03), {@code founding} and {@code seeds} are refused with a key, and plain HTTP reaches a social beacon only on
 * loopback.
 */
final class SocialInvite {

    private static final Logger LOG = Logging.getLogger(SocialInvite.class);

    private SocialInvite() {
    }

    /**
     * What an invite gives the build peer. It holds secrets: the caller keeps it in memory and redacts them.
     *
     * @param join       the group's {@code aspace://} id, or null for a join credential passed through (the
     *                   connection names its group itself)
     * @param credential the join credential for this peer
     * @param contentKey the group's content key in base64, or null for a join credential passed through
     * @param locator    the social locator the build dials through, or null when it dials the connection's beacon
     * @param host       the social beacon's host, or null
     */
    record Redeemed(String join, String credential, String contentKey, SocialLocator locator, String host) {

        @Override
        public String toString() {
            return "Redeemed[" + join + ", locator " + (locator == null ? "none" : host) + "]";
        }
    }

    /**
     * Redeems an invite. A value that is not an invite key is a join credential and passes through (case a).
     *
     * @param c        the connection
     * @param setting  the setting that named the invite
     * @param value    the invite's value
     * @param self     the build peer's PeerId
     * @param keystore the keystore directory, or null
     * @param http     the HTTP client for the social beacon, or null for the library's default
     * @return what the invite gives
     * @throws InvalidUserDataException       when the key does not parse, is combined with a setting it replaces, or
     *                                        names another group than {@code join}
     * @throws ConnectionUnavailableException when its social beacon cannot be asked
     */
    static Redeemed redeem(ConnectionSpec c, String setting, String value, PeerId self, Path keystore,
                           HttpClient http) {
        if (!Invites.isKey(value)) {
            return new Redeemed(null, value.strip(), null, null, null);
        }
        refuseCombined(c, setting);
        InviteKey key = Invites.parse(c.name(), setting, value);
        Path pin = keystore == null ? null : keystore.resolve("invites").resolve(key.code() + ".delegation");
        String source = "the key";
        if (key.delegation().isEmpty()) {
            Optional<String> pinned = readPin(pin);
            if (pinned.isPresent()) {
                key = key.withDelegation(pinned.get());
                source = "the pin " + pin;
            }
        }
        boolean plain = ConnectionProperties.loopback(hostOnly(key.host()));
        SocialLocator locator = null;
        String delegation;
        if (key.delegation().isPresent()) {
            delegation = key.delegation().get();
        } else {
            locator = new SocialLocator(key, http, plain);
            source = "the social beacon " + key.host();
            delegation = fromBeacon(c, setting, key, locator);
        }
        GroupId group = groupOf(c, setting, key, delegation, source);
        String join = GroupId.URI_PREFIX + group.value();
        if (c.join() != null && !c.join().equals(join)) {
            throw Invites.pinMismatch(c.name(), setting, c.join(), join);
        }
        writePin(c.name(), pin, key, delegation);
        String credential;
        try {
            credential = SocialGroups.hintsFor(key, delegation, self).get(JoinCredentials.HINT_KEY);
        } catch (RuntimeException e) {
            throw Invites.badDelegation(c.name(), setting, source);
        }
        if (locator == null && c.beacon() == null && c.seeds().isEmpty()) {
            // An invite alone: the build dials the key's social beacon.
            locator = new SocialLocator(key, http, plain);
        }
        return new Redeemed(join, credential, key.secret().contentKeyBase64(), locator,
                locator == null ? null : key.host());
    }

    /** {@code founding} and {@code seeds} name what the invite names; {@code join} pins and {@code beacon} dials. */
    private static void refuseCombined(ConnectionSpec c, String setting) {
        if (c.founding() != null) {
            throw Invites.combined(c.name(), setting, "founding");
        }
        if (!c.seeds().isEmpty()) {
            throw Invites.combined(c.name(), setting, "seeds");
        }
    }

    private static String fromBeacon(ConnectionSpec c, String setting, InviteKey key, SocialLocator locator) {
        BeaconHint hint;
        try {
            hint = locator.locate(new BeaconRequest(c.group(), Optional.empty(), "tcp", Set.of("tcp", "tls")));
        } catch (IOException | RuntimeException e) {
            throw Invites.socialUnavailable(c.name(), setting, key.host(), String.valueOf(e.getMessage()));
        }
        if (hint.isEmpty()) {
            throw Invites.socialUnavailable(c.name(), setting, key.host(), "it knows no group under the code "
                    + key.code());
        }
        try {
            return locator.delegation(hint);
        } catch (IOException e) {
            throw Invites.socialUnavailable(c.name(), setting, key.host(), String.valueOf(e.getMessage()));
        }
    }

    /** The group the delegation names, checked to delegate to this key's invite signing key. */
    private static GroupId groupOf(ConnectionSpec c, String setting, InviteKey key, String delegation,
                                   String source) {
        Optional<JoinCredentials.DelegationInfo> info;
        try {
            info = JoinCredentials.describe(delegation);
        } catch (RuntimeException e) {
            info = Optional.empty();
        }
        if (info.isEmpty() || !Arrays.equals(info.get().inviteKey(), key.secret().invitePublicKey())) {
            throw Invites.badDelegation(c.name(), setting, source);
        }
        return SocialGroups.groupOf(delegation);
    }

    /** The host of {@code host[:port]} or {@code [v6][:port]}. */
    static String hostOnly(String host) {
        if (host.startsWith("[")) {
            int end = host.indexOf(']');
            return end < 0 ? host : host.substring(0, end + 1);
        }
        int colon = host.lastIndexOf(':');
        return colon < 0 || host.indexOf(':') != colon ? host : host.substring(0, colon);
    }

    private static Optional<String> readPin(Path pin) {
        if (pin == null || !Files.isReadable(pin)) {
            return Optional.empty();
        }
        try {
            String text = Files.readString(pin, StandardCharsets.UTF_8).trim();
            return text.isEmpty() || JoinCredentials.describe(text).isEmpty() ? Optional.empty() : Optional.of(text);
        } catch (IOException | RuntimeException e) {
            LOG.warn("AgentSpaces cannot read the pinned invite delegation {}: {}", pin, e.toString());
            return Optional.empty();
        }
    }

    /** Pins the delegation beside the keystore; the delegation is public, the file names only the lookup code. */
    private static void writePin(String connection, Path pin, InviteKey key, String delegation) {
        if (pin == null) {
            LOG.info("Connection '{}' has no keystore, so the delegation of its invite {} is not pinned. After the"
                    + " key's window a later build re-derives the credential from what the beacon serves then; set"
                    + " {}.keystore to keep it.", connection, key.code(), Messages.where(connection));
            return;
        }
        try {
            Files.createDirectories(pin.getParent());
            if (Files.isReadable(pin) && Files.readString(pin, StandardCharsets.UTF_8).trim().equals(delegation)) {
                return;
            }
            Path temp = Files.createTempFile(pin.getParent(), "pin", ".tmp");
            Files.writeString(temp, delegation + "\n", StandardCharsets.UTF_8);
            Files.move(temp, pin, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            LOG.info("Connection '{}' pinned the delegation of its invite {} at {}", connection, key.code(), pin);
        } catch (IOException e) {
            LOG.warn("Connection '{}' cannot pin the delegation of its invite {} at {}: {}", connection, key.code(),
                    pin, e.toString());
        }
    }
}
