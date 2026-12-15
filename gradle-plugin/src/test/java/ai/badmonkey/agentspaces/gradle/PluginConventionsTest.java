/*
 * Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0.
 */
package ai.badmonkey.agentspaces.gradle;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.File;
import org.gradle.api.Project;
import org.gradle.api.services.BuildServiceRegistration;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * What the plugin sets at configuration time: the profile defaults (GP-J-11, GP-Q-SEC-10), the spaces the tasks name
 * (GP-J-12), the receipt location (GP-G-02), and build service parameters that hold names and never values
 * (GP-J-05).
 */
class PluginConventionsTest {

    @TempDir
    File dir;

    private Project project() {
        Project project = ProjectBuilder.builder().withProjectDir(dir).build();
        project.getPluginManager().apply(AgentSpacesPluginSupport.class);
        return project;
    }

    private static AgentSpacesExtension extension(Project project) {
        return project.getExtensions().getByType(AgentSpacesExtension.class);
    }

    private static AgentSpacesBuildService.Params params(Project project, String connection) {
        BuildServiceRegistration<?, ?> registration = project.getGradle().getSharedServices().getRegistrations()
                .getByName(AgentSpacesBuildService.serviceName(connection));
        return (AgentSpacesBuildService.Params) registration.getParameters();
    }

    @Test
    void aNetworkConnectionUsesMtlsAndThePwsUsesDevLocal() {
        Project project = project();
        extension(project).getConnections().create("team");
        extension(project).getConnections().create("home", Connection::pws);
        extension(project).getConnections().create("lab", c -> {
            c.pws();
            c.getProfile().set("mtls");
        });

        assertThat(params(project, "team").getProfile().get()).isEqualTo("mtls");
        assertThat(params(project, "team").getAllowPrivate().get()).isFalse();
        assertThat(params(project, "home").getProfile().get()).isEqualTo("dev-local");
        assertThat(params(project, "home").getAllowPrivate().get()).isTrue();
        assertThat(params(project, "home").getPws().get()).isTrue();
        assertThat(params(project, "lab").getProfile().get()).isEqualTo("mtls");
    }

    @Test
    void theSpacesAreTheConnectionsOwnThenTheOnesItsTasksName() {
        Project project = project();
        Connection team = extension(project).getConnections().create("team", c -> c.spaces("builds", "notes"));
        team.taskSpace(project.provider(() -> "artifacts"));
        team.taskSpace(project.provider(() -> "builds"));

        assertThat(params(project, "team").getSpaces().get()).containsExactly("builds", "notes", "artifacts");
    }

    @Test
    void theServiceHoldsTheInvitesNameAndTheKeystoresPath() throws java.io.IOException {
        Project project = project();
        extension(project).getConnections().create("team", c -> {
            c.getInviteEnv().set("TEAM_INVITE");
            c.getInviteProperty().set("teamInvite");
            c.getKeystore().set(new File(dir.getParentFile(), "keys"));
        });

        AgentSpacesBuildService.Params p = params(project, "team");
        assertThat(p.getInviteEnv().get()).isEqualTo("TEAM_INVITE");
        assertThat(p.getInviteProperty().get()).isEqualTo("teamInvite");
        assertThat(p.getKeystore().get().getAsFile()).isEqualTo(new File(dir.getParentFile(), "keys"));
        assertThat(p.getAllowKeystoreInProject().get()).isFalse();
        assertThat(new File(p.getProjectDirectory().get()).getCanonicalFile()).isEqualTo(dir.getCanonicalFile());
        assertThat(p.getListen().isPresent()).isFalse();
    }

    @Test
    void theStatusTaskWritesItsReceiptUnderTheBuildDirectory() {
        Project project = project();
        extension(project).getConnections().create("team");

        StatusTask status = (StatusTask) project.getTasks().getByName("agentspacesStatusTeam");

        assertThat(status.getReceipt().get().getAsFile()).isEqualTo(
                new File(project.getLayout().getBuildDirectory().get().getAsFile(),
                        "agentspaces/receipts/agentspacesStatusTeam.json"));
    }
}
