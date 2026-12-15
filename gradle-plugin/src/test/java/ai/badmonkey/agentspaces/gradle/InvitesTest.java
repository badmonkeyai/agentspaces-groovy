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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import ai.badmonkey.agentspaces.api.ad.GroupAdvertisement;
import ai.badmonkey.agentspaces.api.space.ConflictStrategyType;
import ai.badmonkey.agentspaces.common.id.GroupId;
import ai.badmonkey.agentspaces.identity.PeerIdentity;
import ai.badmonkey.agentspaces.peering.node.GroupFounding;
import ai.badmonkey.agentspaces.peering.node.JoinCredentials;
import ai.badmonkey.agentspaces.peering.node.SignedGroupAdvertisement;
import ai.badmonkey.agentspaces.social.GroupSecret;
import ai.badmonkey.agentspaces.social.InviteKey;
import ai.badmonkey.agentspaces.social.SocialGroups;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.gradle.api.InvalidUserDataException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Redeeming an {@code aspace-inv1} invite for the build peer on agentspaces-bootstrap-social (GP-J-05). */
class InvitesTest {

    /** Nothing listens here: a test that reached the key's social beacon would fail. */
    private static final String UNREACHABLE = "127.0.0.1:1";
    private static final String BEACON = "http://127.0.0.1:7670/.well-known/agentspaces/beacon.json";

    private final PeerIdentity founder = PeerIdentity.generate();
    private final SignedGroupAdvertisement founding = found("builds");
    private final GroupAdvertisement group = founding.advertisement();
    private final GroupSecret secret = GroupSecret.random();
    private final String delegation = SocialGroups.delegate(founder, founding, secret, "test", Duration.ofDays(1));
    private final PeerIdentity buildPeer = PeerIdentity.generate();

    @TempDir
    Path keys;

    private SignedGroupAdvertisement found(String name) {
        return GroupFounding.found(founder, name, GroupAdvertisement.MembershipPolicy.INVITE,
                ConflictStrategyType.LEASE_RACE, GroupAdvertisement.GossipParameters.defaults(), Instant.now(),
                Duration.ofDays(1));
    }

    private static ConnectionSpec spec(String beacon, String join, String founding, List<String> seeds) {
        return new ConnectionSpec("team", "team", beacon, join, founding, seeds, List.of("builds"), "dev-local",
                false);
    }

    private String key(String withDelegation) {
        return InviteKey.of(UNREACHABLE, secret, withDelegation).compact();
    }

    @Test
    void aKeyWithItsDelegationGivesTheGroupACredentialAndTheContentKey() {
        SocialInvite.Redeemed redeemed = SocialInvite.redeem(spec(BEACON, null, null, List.of()), "inviteEnv",
                key(delegation), buildPeer.peerId(), null, null);

        assertThat(redeemed.join()).isEqualTo(group.id());
        assertThat(redeemed.credential()).startsWith(JoinCredentials.DELEGATED_PREFIX);
        assertThat(JoinCredentials.admits(redeemed.credential(), buildPeer.peerId(), group, Instant.now())).isTrue();
        assertThat(JoinCredentials.admits(redeemed.credential(), PeerIdentity.generate().peerId(), group,
                Instant.now())).isFalse();
        assertThat(redeemed.contentKey()).isEqualTo(secret.contentKeyBase64());
        assertThat(redeemed.locator()).as("the connection dials its own beacon").isNull();
        assertThat(redeemed.toString()).doesNotContain(redeemed.credential()).doesNotContain(redeemed.contentKey());
    }

    @Test
    void theUrlFormRedeemsAlike() {
        String url = InviteKey.of(UNREACHABLE, secret, delegation).url();

        assertThat(Invites.isKey(url)).isTrue();
        assertThat(SocialInvite.redeem(spec(BEACON, group.id(), null, List.of()), "inviteEnv", url,
                buildPeer.peerId(), null, null).join()).isEqualTo(group.id());
    }

    @Test
    void anInviteAloneDialsTheKeysSocialBeacon() {
        SocialInvite.Redeemed redeemed = SocialInvite.redeem(spec(null, null, null, List.of()), "inviteEnv",
                key(delegation), buildPeer.peerId(), null, null);

        assertThat(redeemed.locator()).isNotNull();
        assertThat(redeemed.host()).isEqualTo(UNREACHABLE);
        assertThat(redeemed.join()).isEqualTo(group.id());
        // The rules accept the connection, and the starter's tree names the group the invite gave.
        Map<String, Object> tree = ConnectionProperties.tree(spec(null, null, null, List.of()).withJoin(redeemed.join()),
                null, redeemed.credential(), redeemed.contentKey(), "inviteEnv");
        var bound = ai.badmonkey.agentspaces.runtime.PropertiesLoader.map(tree).getGroups().getFirst();
        assertThat(bound.getJoin()).isEqualTo(group.id());
        assertThat(bound.getJoinCredential()).isEqualTo(redeemed.credential());
        assertThat(bound.getContentKey()).isEqualTo(secret.contentKeyBase64());
    }

    @Test
    void aJoinCredentialPassesThrough() {
        String issued = JoinCredentials.issue(founder, GroupId.ofUri(group.id()), founder.peerId());

        SocialInvite.Redeemed redeemed = SocialInvite.redeem(spec(BEACON, group.id(), null, List.of()), "inviteEnv",
                " " + issued + "\n", founder.peerId(), null, null);

        assertThat(redeemed.credential()).isEqualTo(issued);
        assertThat(redeemed.join()).isNull();
        assertThat(redeemed.contentKey()).isNull();
        assertThat(redeemed.locator()).isNull();
        assertThat(Invites.isKey(issued)).isFalse();
    }

    @Test
    void aJoinThatPinsAnotherGroupIsRefusedNamingBoth() {
        String other = found("other").advertisement().id();

        assertThatThrownBy(() -> SocialInvite.redeem(spec(BEACON, other, null, List.of()), "inviteProperty",
                key(delegation), buildPeer.peerId(), null, null))
                .isInstanceOf(InvalidUserDataException.class)
                .hasMessageContaining("agentspaces.connections.team.join pins the group " + other)
                .hasMessageContaining("admits to the group " + group.id())
                .hasMessageEndingWith("See agentspaces-groovy/docs/gradle.md#join-pin.");
    }

    @Test
    void foundingAndSeedsAreRefusedWithAKey() {
        assertThatThrownBy(() -> SocialInvite.redeem(spec(null, null, "builds-v1", List.of()), "inviteEnv",
                key(delegation), buildPeer.peerId(), null, null))
                .hasMessageContaining("sets 'founding' together with an aspace-inv1- invite in inviteEnv");
        assertThatThrownBy(() -> SocialInvite.redeem(spec(null, null, null, List.of("127.0.0.1:7500")), "inviteEnv",
                key(delegation), buildPeer.peerId(), null, null))
                .hasMessageContaining("sets 'seeds' together with an aspace-inv1- invite in inviteEnv");
        assertThatThrownBy(() -> ConnectionProperties.check(spec(null, null, null, List.of("127.0.0.1:7500")),
                "inviteProperty")).hasMessageContaining("sets 'seeds'")
                .hasMessageEndingWith("See agentspaces-groovy/docs/gradle.md#invites.");
        // A join credential that is not a key keeps today's rules: seeds and join are fine.
        ConnectionProperties.check(spec(null, group.id(), null, List.of("127.0.0.1:7500")), null);
    }

    @Test
    void anInviteKeyStandsInForJoinAndBeacon() {
        ConnectionProperties.check(spec(null, null, null, List.of()), "inviteEnv");
        // It pins the group itself, so a network beacon needs no join beside it.
        ConnectionProperties.check(spec("https://beacon.example.com/b.json", null, null, List.of()), "inviteEnv");
        assertThatThrownBy(() -> ConnectionProperties.check(spec("http://beacon.example.com/b.json", null, null,
                List.of()), "inviteEnv")).hasMessageContaining("plain http://");
    }

    @Test
    void aMangledKeyIsRefusedWithoutQuotingIt() {
        String key = key(delegation);
        String body = key.substring(InviteKey.PREFIX.length());
        String secretText = body.split("[-@]")[1];
        String wrongCode = InviteKey.PREFIX + "0000000000000000" + body.substring(body.indexOf('-'));
        String badCharacter = key.replace(secretText, "U" + secretText.substring(1));

        assertThatThrownBy(() -> SocialInvite.redeem(spec(BEACON, null, null, List.of()), "inviteProperty",
                wrongCode, founder.peerId(), null, null))
                .isInstanceOf(InvalidUserDataException.class)
                .hasMessageContaining("agentspaces.connections.team.inviteProperty holds an invite that is not a"
                        + " valid aspace-inv1- key (not an invite key: the code does not belong to the secret)")
                .hasMessageNotContaining(secretText)
                .hasMessageEndingWith("See agentspaces-groovy/docs/gradle.md#invites.");
        assertThatThrownBy(() -> SocialInvite.redeem(spec(BEACON, null, null, List.of()), "inviteEnv", badCharacter,
                founder.peerId(), null, null))
                .hasMessageContaining("holds an invite that is not a valid aspace-inv1- key.")
                .hasMessageNotContaining("'U'");
    }

    @Test
    void aDelegationToAnotherKeyIsRefused() {
        String other = SocialGroups.delegate(founder, founding, GroupSecret.random(), "test", Duration.ofDays(1));

        assertThatThrownBy(() -> SocialInvite.redeem(spec(BEACON, null, null, List.of()), "inviteEnv", key(other),
                buildPeer.peerId(), null, null))
                .hasMessageContaining("holds an invite whose delegation (from the key) does not parse, or does not"
                        + " delegate to the invite's key");
    }

    @Test
    void theDelegationIsPinnedBesideTheKeystoreAndALaterKeyWithoutItReadsThePin() throws Exception {
        SocialInvite.Redeemed first = SocialInvite.redeem(spec(BEACON, null, null, List.of()), "inviteEnv",
                key(delegation), buildPeer.peerId(), keys, null);

        Path pin = keys.resolve("invites").resolve(secret.code() + ".delegation");
        assertThat(Files.readString(pin, StandardCharsets.UTF_8).strip()).isEqualTo(delegation);

        // No delegation in the key, and its social beacon unreachable: only the pin can answer.
        SocialInvite.Redeemed second = SocialInvite.redeem(spec(BEACON, null, null, List.of()), "inviteEnv",
                key(null), buildPeer.peerId(), keys, null);

        assertThat(second.join()).isEqualTo(group.id());
        assertThat(second.credential()).isEqualTo(first.credential());
        assertThat(second.locator()).isNull();
    }

    @Test
    void anUnreachableSocialBeaconIsNamed() {
        assertThatThrownBy(() -> SocialInvite.redeem(spec(null, null, null, List.of()), "inviteEnv", key(null),
                buildPeer.peerId(), keys, null))
                .isInstanceOf(ConnectionUnavailableException.class)
                .hasMessageContaining("could not resolve the invite in agentspaces.connections.team.inviteEnv at its"
                        + " social beacon " + UNREACHABLE)
                .hasMessageEndingWith("See agentspaces-groovy/docs/gradle.md#invites.");
    }

    @Test
    void theInviteIsReadByNameAndRedacted() {
        Invites.Invite invite = Invites.read("team", "INVITE", null, name -> " value\n", name -> null);

        assertThat(invite.setting()).isEqualTo("inviteEnv");
        assertThat(invite.value()).isEqualTo("value");
        assertThat(invite.toString()).doesNotContain("value");
        assertThat(Invites.read("team", null, null, name -> "x", name -> "y")).isNull();
        assertThatThrownBy(() -> Invites.read("team", "A", "b", name -> "x", name -> "y"))
                .hasMessageContaining("sets both inviteEnv and inviteProperty");
        assertThatThrownBy(() -> Invites.read("team", null, "agentspacesInvite", name -> "x", name -> null))
                .isInstanceOf(ConnectionUnavailableException.class)
                .hasMessageContaining("Gradle property agentspacesInvite");
        assertThat(Invites.redact("a secret and a key", List.of("secret", "key")))
                .isEqualTo("a <redacted> and a <redacted>");
    }
}
