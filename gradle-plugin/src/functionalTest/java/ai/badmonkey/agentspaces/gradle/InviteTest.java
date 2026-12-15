/*
 * Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0.
 */
package ai.badmonkey.agentspaces.gradle;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import ai.badmonkey.agentspaces.api.ad.GroupAdvertisement;
import ai.badmonkey.agentspaces.api.space.ConflictStrategyType;
import ai.badmonkey.agentspaces.identity.PeerIdentity;
import ai.badmonkey.agentspaces.peering.node.GroupFounding;
import ai.badmonkey.agentspaces.social.InviteKey;
import java.time.Duration;
import java.time.Instant;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Invites (GP-J-05) against an invite group whose seed is its founder: the build names an environment variable or a
 * Gradle property, and the build service reads the {@code aspace-inv1} key when the peer starts. The keys carry their
 * delegation and the connection dials its own beacon (case b). The key and the content key its secret gives, used as
 * canaries, never reach the configuration cache, the build output at {@code --debug}, or the receipts
 * (GP-Q-SEC-04).
 */
class InviteTest {

    private static final String VARIABLE = "AGENTSPACES_TEST_INVITE";
    private static final String PROPERTY = "agentspacesTestInvite";
    /** Gradle encrypts configuration cache entries by default; the canary search needs to read them plainly. */
    private static final String PLAIN_CACHE = "-Dorg.gradle.internal.configuration-cache.encryption=false";

    private static GroupFixture group;

    @TempDir
    Path dir;

    @BeforeAll
    static void startGroup() throws Exception {
        group = GroupFixture.startInvite();
    }

    @AfterAll
    static void stopGroup() {
        group.close();
    }

    private TestBuild consumer(String extra) {
        return new TestBuild(dir)
                .settings("rootProject.name = 'consumer'\n")
                .build("plugins { id 'ai.badmonkey.agentspaces' }\n" + TestBuild.connection(group, extra));
    }

    @Test
    void anInviteFromTheEnvironmentJoinsAndNeverLeaks() {
        String invite = group.mintInvite();
        TestBuild build = consumer("            inviteEnv = '" + VARIABLE + "'");

        BuildResult result = build.runner(Map.of(VARIABLE, invite), "agentspacesStatus", "--configuration-cache",
                PLAIN_CACHE, "--debug").build();

        assertThat(result.getOutput()).contains("joined group 'team' (" + group.groupId() + ")")
                .contains(group.seedPeerId());
        assertNoCanary(dir, result, invite, VARIABLE);
    }

    @Test
    void anInviteFromAGradlePropertyJoinsUnderTheConfigurationCacheAndNeverLeaks() {
        String invite = group.mintInvite();
        TestBuild build = consumer("            inviteProperty = '" + PROPERTY + "'");
        Map<String, String> env = Map.of("ORG_GRADLE_PROJECT_" + PROPERTY, invite);

        BuildResult first = build.runner(env, "agentspacesStatus", "--configuration-cache", PLAIN_CACHE, "--debug")
                .build();
        assertThat(first.getOutput()).contains("Configuration cache entry stored")
                .contains("joined group 'team' (" + group.groupId() + ")");
        assertNoCanary(dir, first, invite, PROPERTY);

        BuildResult second = build.runner(env, "agentspacesStatus", "--configuration-cache", PLAIN_CACHE, "--debug")
                .build();
        assertThat(second.getOutput()).contains("Reusing configuration cache.")
                .contains("joined group 'team' (" + group.groupId() + ")");
        assertNoCanary(dir, second, invite, PROPERTY);
    }

    @Test
    void aJoinThatPinsAnotherGroupThanTheInviteIsRefusedNamingBoth() {
        String other = GroupFounding.found(PeerIdentity.generate(), "other",
                GroupAdvertisement.MembershipPolicy.INVITE, ConflictStrategyType.LEASE_RACE,
                GroupAdvertisement.GossipParameters.defaults(), Instant.now(), Duration.ofDays(1)).advertisement().id();
        TestBuild build = new TestBuild(dir).settings("rootProject.name = 'consumer'\n").build("""
                plugins { id 'ai.badmonkey.agentspaces' }
                agentspaces {
                    connections {
                        team {
                            beacon = '%s'
                            join = '%s'
                            profile = 'dev-local'
                            spaces = ['%s']
                            inviteEnv = '%s'
                        }
                    }
                }
                """.formatted(group.beaconUrl(), other, GroupFixture.GROUP, VARIABLE));

        BuildResult result = build.runner(Map.of(VARIABLE, group.mintInvite()), "agentspacesStatus").buildAndFail();

        assertThat(result.getOutput()).contains("agentspaces.connections.team.join pins the group " + other
                        + ", but the invite in inviteEnv admits to the group " + group.groupId() + ".")
                .contains("See agentspaces-groovy/docs/gradle.md#join-pin.");
    }

    @Test
    void anInviteWithFoundingIsRefused() {
        String invite = group.mintInvite();
        TestBuild build = new TestBuild(dir).settings("rootProject.name = 'consumer'\n").build("""
                plugins { id 'ai.badmonkey.agentspaces' }
                agentspaces {
                    connections {
                        team {
                            founding = 'builds-v1'
                            profile = 'dev-local'
                            inviteEnv = '%s'
                        }
                    }
                }
                """.formatted(VARIABLE));

        BuildResult result = build.runner(Map.of(VARIABLE, invite), "agentspacesStatus").buildAndFail();

        assertThat(result.getOutput()).contains("agentspaces.connections.team sets 'founding' together with an"
                        + " aspace-inv1- invite in inviteEnv.")
                .contains("See agentspaces-groovy/docs/gradle.md#invites.")
                .doesNotContain(invite.substring(0, invite.length() - 1));
    }

    @Test
    void anInvalidKeyIsRefusedWithoutQuotingIt() {
        String invite = group.mintInvite();
        String body = invite.substring(InviteKey.PREFIX.length());
        String wrongCode = InviteKey.PREFIX + "0000000000000000" + body.substring(body.indexOf('-'));

        BuildResult result = consumer("            inviteEnv = '" + VARIABLE + "'")
                .runner(Map.of(VARIABLE, wrongCode), "agentspacesStatus").buildAndFail();

        assertThat(result.getOutput()).contains("agentspaces.connections.team.inviteEnv holds an invite that is not"
                        + " a valid aspace-inv1- key (not an invite key: the code does not belong to the secret).")
                .contains("See agentspaces-groovy/docs/gradle.md#invites.")
                .doesNotContain(body.substring(body.indexOf('-') + 1, body.indexOf('-') + 20));
    }

    @Test
    void withoutAnInviteTheGroupAdmitsNobody() {
        BuildResult result = consumer("            joinTimeout '3s'").runner(Map.of(), "agentspacesStatus")
                .buildAndFail();

        // The seed founded the group, so the build peer verifies the founding and starts; the seed then admits
        // nobody without an invite, and no member comes into view.
        assertThat(result.getOutput()).contains("Connection 'team' found no member of group " + group.groupId()
                        + " within 3 s (agentspaces.connections.team.joinTimeout)")
                .contains("an invite group needs inviteEnv or inviteProperty")
                .contains("#join-timeout");
    }

    @Test
    void anUnsetVariableIsNamed() {
        BuildResult result = consumer("            inviteEnv = '" + VARIABLE + "'").runner(Map.of(),
                "agentspacesStatus").buildAndFail();

        assertThat(result.getOutput()).contains("Connection 'team' reads its invite from the environment variable "
                + VARIABLE + " (agentspaces.connections.team.inviteEnv), which is not set.")
                .contains("#invites");
    }

    /**
     * The key, its secret part and the content key the secret gives appear in no output, configuration cache file or
     * receipt. The name of the variable or property does appear in the configuration cache, which shows the search
     * reads it as plain text.
     */
    static void assertNoCanary(Path dir, BuildResult result, String invite, String name) {
        InviteKey key = InviteKey.parse(invite);
        String secret = invite.substring(InviteKey.PREFIX.length()).split("[-@]")[1];
        String contentKey = key.secret().contentKeyBase64();
        // Each canary less its last character: the configuration cache writes an ASCII string with the high bit set
        // on its last byte, so the whole string never appears there even when it is stored.
        List<String> canaries = List.of(invite.substring(0, invite.length() - 1),
                secret.substring(0, secret.length() - 1), contentKey.substring(0, contentKey.length() - 1));
        for (String canary : canaries) {
            assertThat(result.getOutput()).doesNotContain(canary);
        }
        boolean nameSeen = false;
        for (Path root : List.of(dir.resolve(".gradle/configuration-cache"), dir.resolve("build/agentspaces"))) {
            assertThat(root).isDirectory();
            try (Stream<Path> files = Files.walk(root)) {
                for (Path file : files.filter(Files::isRegularFile).toList()) {
                    byte[] bytes = Files.readAllBytes(file);
                    String text = new String(bytes, StandardCharsets.ISO_8859_1);
                    for (String canary : canaries) {
                        assertThat(text).as("%s holds a canary", file).doesNotContain(canary);
                    }
                    nameSeen |= text.contains(name.substring(0, name.length() - 1));
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
        assertThat(nameSeen).as("the configuration cache names %s in plain text", name).isTrue();
    }
}
