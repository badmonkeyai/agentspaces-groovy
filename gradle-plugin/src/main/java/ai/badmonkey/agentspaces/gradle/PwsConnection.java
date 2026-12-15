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
import ai.badmonkey.agentspaces.bootstrap.BeaconDocument;
import ai.badmonkey.agentspaces.bootstrap.UrlLocator;
import ai.badmonkey.agentspaces.common.id.PeerId;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpTimeoutException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.gradle.api.GradleException;

/**
 * The personal workspace connection, {@code pws()} (GP-J-04, docs/pws-usage.md §2). The build service calls it when
 * the peer starts, so nothing is read while Gradle configures the build (GP-B-08).
 *
 * <p>The address: {@code AGENTSPACES_PWS} as the Groovy console, the harness resident and the dev dashboard read it
 * (a URL, or {@code off}), or a path to {@code pws.json} or to the directory that holds it; else
 * {@code ~/.agentspaces/pws.json}, used only while the process it names is alive. The four checks every client
 * makes: the address file is the user's and nobody else can write it; the beacon document verifies and its signer
 * is the file's {@code peer} (the shipped {@code UrlLocator} enforces the pin, here and in the peer's bootstrap
 * chain); the beacon's {@code home} group has the file's {@code home} id; plain HTTP goes only to loopback. The
 * connection joins {@code home}, or the group {@code AGENTSPACES_PWS_GROUP} names.
 */
final class PwsConnection {

    static final String HOME = "home";
    static final String ENV_PWS = "AGENTSPACES_PWS";
    static final String ENV_PEER = "AGENTSPACES_PWS_PEER";
    static final String ENV_GROUP = "AGENTSPACES_PWS_GROUP";
    private static final long MAX_ADDRESS_FILE = 64 * 1024;
    private static final Duration FETCH_TIMEOUT = Duration.ofSeconds(5);

    /**
     * The PWS to join.
     *
     * @param url    its base URL, such as {@code http://127.0.0.1:7670}
     * @param peer   the PeerId that must sign its beacon document
     * @param home   the home group's id without {@code aspace://}, or null when only a URL named the PWS
     * @param source where the address came from, for messages
     */
    record Target(String url, String peer, String home, String source) {
    }

    private PwsConnection() {
    }

    /**
     * Finds the PWS and applies the address file checks and the loopback rule.
     *
     * @param connection the connection's name
     * @param env        the environment
     * @param userHome   the user's home directory
     * @return the PWS
     * @throws ConnectionUnavailableException when there is no PWS: off, no address file, or its process stopped
     * @throws GradleException                when a check fails
     */
    static Target target(String connection, Map<String, String> env, Path userHome) {
        String configured = trimmed(env.get(ENV_PWS));
        Path defaultFile = userHome.resolve(".agentspaces").resolve("pws.json");
        if (configured != null && configured.equalsIgnoreCase("off")) {
            throw new ConnectionUnavailableException(prefix(connection) + "uses pws(), and " + ENV_PWS
                    + " is off." + Messages.see(Messages.PWS), null);
        }
        Target target;
        if (configured != null && isUrl(configured)) {
            String url = stripSlashes(configured);
            Target file = Files.exists(defaultFile, LinkOption.NOFOLLOW_LINKS) && owner(defaultFile) == null
                    ? readQuietly(connection, defaultFile) : null;
            if (file != null && file.url().equals(url)) {
                target = file;
            } else {
                String peer = trimmed(env.get(ENV_PEER));
                if (peer == null) {
                    throw new GradleException(prefix(connection) + "uses pws() with " + ENV_PWS + "=" + url
                            + ", and nothing pins the PWS's PeerId. Set " + ENV_PEER + " to the PeerId that signs"
                            + " its beacon, or let " + defaultFile + " name it." + Messages.see(Messages.PWS));
                }
                target = new Target(url, peer, null, ENV_PWS);
            }
        } else {
            Path file = defaultFile;
            if (configured != null) {
                Path given = Path.of(configured);
                file = Files.isDirectory(given) ? given.resolve("pws.json") : given;
            }
            target = read(connection, file);
        }
        URI uri;
        try {
            uri = URI.create(target.url());
        } catch (IllegalArgumentException e) {
            throw new GradleException(prefix(connection) + "uses pws(), and the PWS address '" + target.url()
                    + "' from " + target.source() + " is not a URL." + Messages.see(Messages.PWS), e);
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("https") && !(scheme.equals("http") && ConnectionProperties.loopback(uri.getHost()))) {
            throw new GradleException(prefix(connection) + "uses pws(), and the PWS address " + target.url()
                    + " from " + target.source() + " is plain HTTP off this machine. Plain HTTP reaches only"
                    + " loopback; use https." + Messages.see(Messages.PWS));
        }
        return target;
    }

    /**
     * Fetches the PWS's beacon document through the shipped {@code UrlLocator} with the signer pinned, finds the
     * group to join, and checks the home id.
     *
     * @param raw    the connection as configured
     * @param target the PWS
     * @param env    the environment, for {@code AGENTSPACES_PWS_GROUP}
     * @return the connection with its beacon, group id and pinned signer
     */
    static ConnectionSpec resolve(ConnectionSpec raw, Target target, Map<String, String> env) {
        String name = trimmed(env.get(ENV_GROUP)) == null ? HOME : trimmed(env.get(ENV_GROUP));
        String beacon = target.url() + BeaconDocument.WELL_KNOWN;
        boolean plain = beacon.toLowerCase(Locale.ROOT).startsWith("http:");
        UrlLocator.Options options = UrlLocator.Options.defaults().withAllowPlain(plain).withAllowPrivate(true)
                .withTimeout(FETCH_TIMEOUT).withBeaconPeer(PeerId.of(target.peer()));
        BeaconHint hint;
        try {
            hint = new UrlLocator(List.of(URI.create(beacon)), options, null)
                    .fetch(beacon, new BeaconRequest(name, Optional.empty(), "tcp", Set.of("tcp")));
        } catch (ConnectException | HttpTimeoutException e) {
            throw new ConnectionUnavailableException(prefix(raw.name()) + "uses pws(), and the PWS at "
                    + target.url() + " (from " + target.source() + ") does not answer: " + e
                    + ". Start the PWS, or set " + ENV_PWS + "." + Messages.see(Messages.PWS), null);
        } catch (IOException e) {
            throw new GradleException(prefix(raw.name()) + "uses pws(), and the PWS beacon at " + beacon
                    + " was refused: " + e.getMessage() + "." + Messages.see(Messages.PWS));
        }
        if (hint.isEmpty() || hint.groupId().isEmpty()) {
            throw new GradleException(prefix(raw.name()) + "uses pws(), and the PWS beacon at " + beacon
                    + " lists no group named '" + name + "'" + (name.equals(HOME) ? "" : " (" + ENV_GROUP + ")")
                    + "." + Messages.see(Messages.PWS));
        }
        String id = hint.groupId().get().value();
        if (name.equals(HOME) && target.home() != null && !id.equals(target.home())) {
            throw new GradleException(prefix(raw.name()) + "uses pws(), and the PWS beacon's home group is aspace://"
                    + id + ", while " + target.source() + " names aspace://" + target.home() + " as home. The"
                    + " build peer joins neither." + Messages.see(Messages.PWS));
        }
        return raw.resolvedPws(beacon, "aspace://" + id, target.peer());
    }

    /**
     * Whether a file is a regular file of this user's that nobody else can write.
     *
     * @param file the file
     * @return null when it is, else why not
     */
    static String owner(Path file) {
        try {
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                return "it is not a regular file";
            }
            String owner = Files.getOwner(file, LinkOption.NOFOLLOW_LINKS).getName();
            if (!owner.equals(System.getProperty("user.name"))) {
                return "it belongs to " + owner + ", not to " + System.getProperty("user.name");
            }
            Set<PosixFilePermission> p = Files.getPosixFilePermissions(file, LinkOption.NOFOLLOW_LINKS);
            if (p.contains(PosixFilePermission.GROUP_WRITE) || p.contains(PosixFilePermission.OTHERS_WRITE)) {
                return "its group or other users can write it (chmod go-w " + file + ")";
            }
            return null;
        } catch (UnsupportedOperationException e) {
            return null;
        } catch (IOException e) {
            return "it cannot be read: " + e.getMessage();
        }
    }

    private static Target read(String connection, Path file) {
        if (!Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            throw new ConnectionUnavailableException(prefix(connection) + "uses pws(), and there is no PWS address"
                    + " file at " + file + ". Start the PWS, or point " + ENV_PWS + " at its address."
                    + Messages.see(Messages.PWS), null);
        }
        String why = owner(file);
        if (why != null) {
            throw new GradleException(prefix(connection) + "uses pws(), and refuses the PWS address file " + file
                    + ": " + why + "." + Messages.see(Messages.PWS));
        }
        Map<?, ?> address;
        try {
            if (Files.size(file) > MAX_ADDRESS_FILE) {
                throw new IOException("it is larger than 64 KiB");
            }
            address = new ObjectMapper().readValue(file.toFile(), Map.class);
        } catch (IOException e) {
            throw new GradleException(prefix(connection) + "uses pws(), and cannot read the PWS address file "
                    + file + ": " + e.getMessage() + "." + Messages.see(Messages.PWS), e);
        }
        if (!Integer.valueOf(1).equals(address.get("version")) || !(address.get("url") instanceof String url)
                || url.isBlank()) {
            throw new GradleException(prefix(connection) + "uses pws(), and the PWS address file " + file
                    + " is not version 1 with a url." + Messages.see(Messages.PWS));
        }
        if (!(address.get("pid") instanceof Number pid)
                || !ProcessHandle.of(pid.longValue()).map(ProcessHandle::isAlive).orElse(false)) {
            throw new ConnectionUnavailableException(prefix(connection) + "uses pws(), and the PWS that " + file
                    + " names is not running. Start the PWS." + Messages.see(Messages.PWS), null);
        }
        if (!(address.get("peer") instanceof String peer) || peer.isBlank()) {
            throw new GradleException(prefix(connection) + "uses pws(), and the PWS address file " + file
                    + " names no beacon signer ('peer')." + Messages.see(Messages.PWS));
        }
        String home = address.get("home") instanceof String h && !h.isBlank() ? h.replaceFirst("^aspace://", "")
                : null;
        return new Target(stripSlashes(url), peer.trim(), home, file.toString());
    }

    private static Target readQuietly(String connection, Path file) {
        try {
            return read(connection, file);
        } catch (GradleException e) {
            return null;
        }
    }

    private static boolean isUrl(String value) {
        String v = value.toLowerCase(Locale.ROOT);
        return v.startsWith("http://") || v.startsWith("https://");
    }

    private static String stripSlashes(String url) {
        return url.trim().replaceAll("/+$", "");
    }

    private static String trimmed(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String prefix(String connection) {
        return "Connection '" + connection + "' (" + Messages.where(connection) + ") ";
    }
}
