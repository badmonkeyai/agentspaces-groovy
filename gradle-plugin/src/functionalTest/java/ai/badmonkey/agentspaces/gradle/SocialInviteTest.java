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

import ai.badmonkey.agentspaces.social.InviteKey;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Invites resolved through the key's social beacon (GP-J-05): a connection named by an invite alone, a key without
 * its delegation (case c) whose delegation is pinned beside the keystore and reused by the next build, and a key
 * whose social beacon serves nothing. The social beacon is agentspaces-beacon-social in the test JVM, on loopback.
 */
class SocialInviteTest {

    private static final String VARIABLE = "AGENTSPACES_TEST_INVITE";
    private static final String PLAIN_CACHE = "-Dorg.gradle.internal.configuration-cache.encryption=false";
    private static final Pattern PEER = Pattern.compile("build peer (\\S+),");

    private static GroupFixture group;

    @TempDir
    Path dir;

    @TempDir
    Path keys;

    @BeforeAll
    static void startGroup() throws Exception {
        group = GroupFixture.startSocial();
    }

    @AfterAll
    static void stopGroup() {
        group.close();
    }

    /** A connection named by its invite alone: no join, founding, beacon or seeds. */
    private TestBuild inviteAlone(String extra) {
        return new TestBuild(dir).settings("rootProject.name = 'consumer'\n").build("""
                plugins { id 'ai.badmonkey.agentspaces' }
                agentspaces {
                    connections {
                        team {
                            profile = 'dev-local'
                            spaces = ['%s']
                            joinTimeout '30s'
                            inviteEnv = '%s'
                %s
                        }
                    }
                }
                """.formatted(GroupFixture.GROUP, VARIABLE, extra));
    }

    @Test
    void anInviteAloneJoinsThroughItsSocialBeacon() throws Exception {
        String invite = group.withDelegation(group.registerSocialInvite());

        BuildResult result = inviteAlone("").runner(Map.of(VARIABLE, invite), "agentspacesStatus",
                "--configuration-cache", PLAIN_CACHE, "--debug").build();

        assertThat(result.getOutput()).contains("joined group 'team' (" + group.groupId() + ")")
                .contains("the invite's social beacon " + group.socialHost())
                .contains(group.socialPeerId());
        InviteTest.assertNoCanary(dir, result, invite, VARIABLE);
    }

    @Test
    void aKeyWithoutItsDelegationResolvesItAtTheSocialBeaconAndPinsIt() throws Exception {
        String invite = group.registerSocialInvite();
        assertThat(InviteKey.parse(invite).delegation()).isEmpty();
        String keystore = "            keystore = file('" + keys + "')";

        BuildResult first = inviteAlone(keystore).runner(Map.of(VARIABLE, invite), "agentspacesStatus",
                "--configuration-cache", PLAIN_CACHE, "--info").build();

        assertThat(first.getOutput()).contains("joined group 'team' (" + group.groupId() + ")")
                .contains("pinned the delegation of its invite");
        Path pin = keys.resolve("invites").resolve(InviteKey.parse(invite).code() + ".delegation");
        String pinned = Files.readString(pin, StandardCharsets.UTF_8).strip();
        assertThat(InviteKey.parse(group.withDelegation(invite)).delegation()).contains(pinned);
        InviteTest.assertNoCanary(dir, first, invite, VARIABLE);

        // The social beacon forgets the invite; the next build reads the pinned delegation, presents the same
        // credential under the same PeerId, and dials the group's own beacon.
        group.forgetSocialInvite(invite);
        BuildResult second = new TestBuild(dir).build("""
                plugins { id 'ai.badmonkey.agentspaces' }
                agentspaces {
                    connections {
                        team {
                            beacon = '%s'
                            profile = 'dev-local'
                            spaces = ['%s']
                            joinTimeout '30s'
                            inviteEnv = '%s'
                %s
                        }
                    }
                }
                """.formatted(group.beaconUrl(), GroupFixture.GROUP, VARIABLE, keystore))
                .runner(Map.of(VARIABLE, invite), "agentspacesStatus", "--configuration-cache", PLAIN_CACHE,
                        "--info").build();

        assertThat(second.getOutput()).contains("joined group 'team' (" + group.groupId() + ")")
                .contains(group.seedPeerId())
                .doesNotContain("the invite's social beacon")
                .doesNotContain("pinned the delegation of its invite");
        assertThat(peer(second)).isEqualTo(peer(first));
        InviteTest.assertNoCanary(dir, second, invite, VARIABLE);
    }

    @Test
    void withoutAKeystoreNothingIsPinned() throws Exception {
        String invite = group.registerSocialInvite();

        BuildResult result = inviteAlone("").runner(Map.of(VARIABLE, invite), "agentspacesStatus", "--info")
                .build();

        assertThat(result.getOutput()).contains("joined group 'team' (" + group.groupId() + ")")
                .contains("Connection 'team' has no keystore, so the delegation of its invite "
                        + InviteKey.parse(invite).code() + " is not pinned.");
    }

    @Test
    void aSocialBeaconThatServesNothingIsNamed() throws Exception {
        String invite = group.registerSocialInvite();
        group.forgetSocialInvite(invite);

        BuildResult result = inviteAlone("").runner(Map.of(VARIABLE, invite), "agentspacesStatus").buildAndFail();

        assertThat(result.getOutput()).contains("Connection 'team' could not resolve the invite in"
                        + " agentspaces.connections.team.inviteEnv at its social beacon " + group.socialHost())
                .contains("See agentspaces-groovy/docs/gradle.md#invites.")
                .doesNotContain(invite.substring(0, invite.length() - 1));
    }

    @Test
    void anInviteWithSeedsIsRefused() throws Exception {
        String invite = group.registerSocialInvite();

        BuildResult result = inviteAlone("            seeds '127.0.0.1:7500'")
                .runner(Map.of(VARIABLE, invite), "agentspacesStatus").buildAndFail();

        assertThat(result.getOutput()).contains("agentspaces.connections.team sets 'seeds' together with an"
                        + " aspace-inv1- invite in inviteEnv.")
                .contains("See agentspaces-groovy/docs/gradle.md#invites.");
    }

    private static String peer(BuildResult result) {
        Matcher m = PEER.matcher(result.getOutput());
        assertThat(m.find()).as("the status names the build peer").isTrue();
        return m.group(1);
    }
}
