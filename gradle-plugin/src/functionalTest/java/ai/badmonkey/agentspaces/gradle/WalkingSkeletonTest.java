/*
 * Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0.
 */
package ai.badmonkey.agentspaces.gradle;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Phase 0's walking skeleton: a consumer build joins the fixture's group through its signed beacon, with the
 * configuration cache (GP-B-04), touches no network while it configures (GP-B-08), and refuses or skips under
 * {@code --offline} (GP-J-09).
 */
class WalkingSkeletonTest {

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

    private TestBuild consumer(String extra) {
        return new TestBuild(dir)
                .settings("rootProject.name = 'consumer'\n")
                .build("plugins { id 'ai.badmonkey.agentspaces' }\n" + TestBuild.connection(group, extra));
    }

    @Test
    void joinsThroughTheBeaconAndReusesTheConfigurationCache() {
        TestBuild build = consumer("");

        BuildResult first = build.runner("agentspacesStatus", "--configuration-cache").build();
        assertThat(first.task(":agentspacesStatusTeam").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(first.getOutput())
                .contains("Connection 'team': joined group 'team' (" + group.groupId() + ")")
                .contains(group.seedPeerId())
                .contains("spaces: builds")
                .contains("Configuration cache entry stored");

        BuildResult second = build.runner("agentspacesStatus", "--configuration-cache").build();
        assertThat(second.getOutput())
                .contains("Reusing configuration cache.")
                .contains("joined group 'team'")
                .contains(group.seedPeerId());
    }

    @Test
    void configuringTheBuildTouchesNoNetwork() {
        int before = group.beaconRequests();

        BuildResult result = consumer("").runner("tasks", "--all").build();

        assertThat(result.getOutput()).contains("agentspacesStatusTeam");
        assertThat(group.beaconRequests()).isEqualTo(before);
    }

    @Test
    void offlineFailsWithoutDialing() {
        int before = group.beaconRequests();

        BuildResult result = consumer("").runner("agentspacesStatus", "--offline").buildAndFail();

        assertThat(result.getOutput()).contains("Connection 'team' cannot reach its group while Gradle runs with"
                + " --offline");
        assertThat(group.beaconRequests()).isEqualTo(before);
    }

    @Test
    void anOptionalConnectionSkipsWithAWarning() {
        BuildResult result = consumer("            optional = true").runner("agentspacesStatus", "--offline").build();

        assertThat(result.getOutput()).contains("Skipped: Connection 'team' cannot reach its group")
                .contains("(the connection is optional)");
    }

    @Test
    void aPlainBeaconOffLoopbackIsRefused() {
        new TestBuild(dir)
                .settings("rootProject.name = 'consumer'\n")
                .build("""
                        plugins { id 'ai.badmonkey.agentspaces' }
                        agentspaces { connections { team {
                            beacon = 'http://beacon.example.com/.well-known/agentspaces/beacon.json'
                            join = '%s'
                        } } }
                        """.formatted(group.groupId()));

        BuildResult result = new TestBuild(dir).runner("agentspacesStatus").buildAndFail();

        assertThat(result.getOutput()).contains("agentspaces.connections.team.beacon uses plain http://");
    }

    @Test
    void aTaskSpaceTheConnectionDoesNotDeclareIsNamed() {
        new TestBuild(dir)
                .settings("rootProject.name = 'consumer'\n")
                .build("plugins { id 'ai.badmonkey.agentspaces' }\n" + TestBuild.connection(group, "") + """
                        def team = gradle.sharedServices.registrations.getByName('agentspaces-team').service
                        tasks.register('useElsewhere') {
                            usesService(team)
                            doLast { team.get().context('elsewhere') }
                        }
                        """);

        BuildResult result = new TestBuild(dir).runner("useElsewhere").buildAndFail();

        assertThat(result.getOutput()).contains("Connection 'team' does not declare the space 'elsewhere'; its spaces"
                + " are [builds]. Add it to agentspaces.connections.team.spaces.")
                .contains("#spaces");
    }
}
