/*
 * Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0.
 */
package ai.badmonkey.agentspaces.gradle;

import static org.assertj.core.api.Assertions.assertThat;

import ai.badmonkey.agentspaces.api.ad.GroupAdvertisement;
import ai.badmonkey.agentspaces.api.space.ConflictStrategyType;
import ai.badmonkey.agentspaces.bootstrap.BeaconDocument;
import ai.badmonkey.agentspaces.identity.PeerIdentity;
import ai.badmonkey.agentspaces.peering.node.GroupFounding;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The beacon's guards, as a consumer build meets them: an unsigned or badly signed document is refused
 * (GP-Q-SEC-01), a document that names another group than {@code join} is refused with both ids (GP-J-03,
 * GP-Q-SEC-02), a private target needs {@code allowPrivate} (GP-Q-SEC-03), and {@code dev-local} off loopback warns
 * (GP-J-11). Each failure names the connection, the setting and a guide anchor (GP-G-07).
 */
class BeaconSecurityTest {

    private static GroupFixture group;

    @TempDir
    Path dir;

    @BeforeAll
    static void startGroup() throws Exception {
        group = GroupFixture.start();
    }

    @AfterAll
    static void stopGroup() {
        group.close();
    }

    private BuildResult statusFails(String beacon, String extra) {
        return new TestBuild(dir)
                .settings("rootProject.name = 'consumer'\n")
                .build("""
                        plugins { id 'ai.badmonkey.agentspaces' }
                        agentspaces { connections { team {
                            beacon = '%s'
                            join = '%s'
                            profile = 'dev-local'
                            joinTimeout '2s'
                        %s
                        } } }
                        """.formatted(beacon, group.groupId(), extra))
                .runner("agentspacesStatus").buildAndFail();
    }

    @Test
    void anUnsignedBeaconDocumentIsRefused() throws IOException {
        String base = group.serve(group.document(GroupFixture.GROUP, group.groupId()).withSignature(null));

        BuildResult result = statusFails(base + BeaconDocument.WELL_KNOWN, "");

        assertThat(result.getOutput())
                .contains("Connection 'team' could not start its build peer in group " + group.groupId()
                        + " within 2 s (agentspaces.connections.team.joinTimeout)")
                .contains("the document carries no signature")
                .contains("See agentspaces-groovy/docs/gradle.md#beacon-signature.");
    }

    @Test
    void aBadlySignedBeaconDocumentIsRefused() throws IOException {
        BeaconDocument other = group.document("elsewhere", group.groupId());
        String base = group.serve(group.document(GroupFixture.GROUP, group.groupId())
                .withSignature(other.signature()));

        BuildResult result = statusFails(base + BeaconDocument.WELL_KNOWN, "");

        assertThat(result.getOutput()).contains("the document's signature does not verify")
                .contains("#beacon-signature");
    }

    @Test
    void aBeaconThatNamesAnotherGroupIsRefusedWithBothIds() throws IOException {
        String otherId = GroupFounding.found(PeerIdentity.generate(), GroupFixture.GROUP,
                GroupAdvertisement.MembershipPolicy.OPEN, ConflictStrategyType.LEASE_RACE,
                GroupAdvertisement.GossipParameters.defaults(), Instant.now(), Duration.ofDays(1))
                .advertisement().id();
        String base = group.serve(group.document(GroupFixture.GROUP, otherId));

        BuildResult result = statusFails(base + BeaconDocument.WELL_KNOWN, "    group = 'builds'");

        assertThat(result.getOutput())
                .contains("lists no group with the id " + group.groupId()
                        + " that agentspaces.connections.team.join pins, so the build peer refuses it.")
                .contains("Its group 'builds' has the id " + otherId + ".")
                .contains("See agentspaces-groovy/docs/gradle.md#join-pin.");
    }

    @Test
    void aPrivateTargetNeedsAllowPrivateAndDevLocalOffLoopbackWarns() {
        BuildResult result = statusFails("https://10.255.255.1" + BeaconDocument.WELL_KNOWN, "");

        assertThat(result.getOutput())
                .contains("Connection 'team' uses the dev-local profile and dials [10.255.255.1] off loopback")
                .contains("#profiles")
                .contains("a private address (set url-allow-private)")
                .contains("See agentspaces-groovy/docs/gradle.md#beacon.");
    }
}
