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

import java.io.File;
import java.nio.file.FileSystems;
import java.time.Duration;
import java.util.List;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.Project;
import org.gradle.api.services.BuildServiceRegistration;
import org.gradle.testfixtures.ProjectBuilder;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * What the file tasks set at configuration time (phase 3): each declares its space and its use of files on the
 * connection it names and on no other (GP-J-12, §3.2), whichever is declared first; the build service then runs
 * content and trees with their stores under {@code build/tmp/agentspaces/<connection>}; the receipts, the project
 * directory, the fetch defaults (GP-F-07, GP-F-09) and the keep policy (GP-K-01).
 */
class FileTaskConventionsTest {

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
    void aFileTaskDeclaresItsSpaceAndFilesOnItsOwnConnectionOnly() {
        Project project = project();
        extension(project).getConnections().create("team", c -> c.spaces("builds"));
        project.getTasks().register("fetchFixtures", FetchFiles.class, t -> {
            t.getConnection().set("team");
            t.getSpace().set("fixtures");
        }).get();
        project.getTasks().register("shareReports", ShareFiles.class, t -> {
            t.getConnection().set("team");
            t.getSpace().set("reports");
        }).get();
        // a connection declared after the tasks
        extension(project).getConnections().create("other", c -> c.spaces("notes"));

        assertThat(params(project, "team").getSpaces().get()).containsExactly("builds", "fixtures", "reports");
        assertThat(params(project, "team").getFiles().get()).isTrue();
        assertThat(new File(params(project, "team").getWorkDirectory().get())).isEqualTo(
                new File(project.getLayout().getBuildDirectory().get().getAsFile(), "tmp/agentspaces/team"));
        assertThat(params(project, "other").getSpaces().get()).containsExactly("notes");
        assertThat(params(project, "other").getFiles().get()).isFalse();
    }

    @Test
    void aConnectionWithNoFileTaskRunsNoContentAndNoTrees() {
        Project project = project();
        extension(project).getConnections().create("team");

        assertThat(params(project, "team").getFiles().get()).isFalse();
    }

    @Test
    void theFileTasksWriteTheirReceiptsUnderTheBuildAndKnowTheProject() {
        Project project = project();
        extension(project).getConnections().create("team");
        ShareFiles share = project.getTasks().register("shareReports", ShareFiles.class).get();
        RemoveFiles remove = project.getTasks().register("removeOld", RemoveFiles.class).get();

        File receipts = new File(project.getLayout().getBuildDirectory().get().getAsFile(), "agentspaces/receipts");
        assertThat(share.getReceipt().get().getAsFile()).isEqualTo(new File(receipts, "shareReports.json"));
        assertThat(remove.getReceipt().get().getAsFile()).isEqualTo(new File(receipts, "removeOld.json"));
        assertThat(share.getProjectDirectory().get().getAsFile()).isEqualTo(project.getProjectDir());
    }

    @Test
    void aFetchCapsARunAt1GiBKeepsModesOnPosixAndDoesNotSyncByDefault() {
        Project project = project();
        FetchFiles fetch = project.getTasks().register("fetchFixtures", FetchFiles.class).get();
        fetch.include("fixtures/**", "schemas/*.json");
        fetch.exclude("**/*.tmp");

        assertThat(fetch.getMaxBytes().get()).isEqualTo(1L << 30);
        assertThat(fetch.getSync().get()).isFalse();
        assertThat(fetch.getPreserveMode().get())
                .isEqualTo(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
        assertThat(fetch.getInclude().get()).containsExactly("fixtures/**", "schemas/*.json");
        assertThat(fetch.getExclude().get()).containsExactly("**/*.tmp");
    }

    @Test
    void theKeepPolicyIsNoneByDefaultAndHoldersWaitsTwoMinutes() {
        Project project = project();
        ShareFiles share = project.getTasks().register("shareReports", ShareFiles.class).get();
        KeepPolicy keep = share.getKeep();

        assertThat(keep.getPolicy().get()).isEqualTo(KeepPolicy.NONE);
        assertThat(keep.getCopies().get()).isZero();
        assertThat(keep.getTimeout().get()).isEqualTo(Duration.ofSeconds(120));

        share.keep(k -> {
            k.holders(2);
            k.setTimeout("90s");
        });
        assertThat(keep.getPolicy().get()).isEqualTo(KeepPolicy.HOLDERS);
        assertThat(keep.getCopies().get()).isEqualTo(2);
        assertThat(keep.getTimeout().get()).isEqualTo(Duration.ofSeconds(90));

        share.keep(k -> {
            k.none();
            k.timeout("PT3M");
        });
        assertThat(keep.getPolicy().get()).isEqualTo(KeepPolicy.NONE);
        assertThat(keep.getCopies().get()).isZero();
        assertThat(keep.getTimeout().get()).isEqualTo(Duration.ofMinutes(3));
    }

    @Test
    void holdersNeedsAtLeastOneAndATimeoutMustParse() {
        Project project = project();
        KeepPolicy keep = project.getTasks().register("shareReports", ShareFiles.class).get().getKeep();

        assertThatThrownBy(() -> keep.holders(0)).isInstanceOf(InvalidUserDataException.class)
                .hasMessageContaining("keep { holders(0) } needs at least one holder").hasMessageContaining("#keep");
        assertThatThrownBy(() -> keep.timeout("soon")).isInstanceOf(InvalidUserDataException.class)
                .hasMessageContaining("keep.timeout 'soon' is not a duration");
    }

    @Test
    void aKeyInALogLineCannotBreakTheLine() {
        assertThat(Messages.quote("builds/nul\u0000.txt")).isEqualTo("'builds/nul\\u0000.txt'");
        assertThat(Messages.quote("x".repeat(300))).hasSize(205).endsWith("...'");
    }

    @Test
    void theLineAtTheEndOfTheBuildNamesTheRootsNobodyHeld() {
        assertThat(AgentSpacesBuildService.unheldLine("team", List.of("bafy1", "bafy2"))).isEqualTo(
                "AgentSpaces connection 'team': 2 root(s) shared with keep { none() } had no other holder when the build"
                        + " peer left, so no member can fetch them until someone shares them again: bafy1, bafy2. Use"
                        + " keep { holders(1) } to wait for a copy. See agentspaces-groovy/docs/gradle.md#keep.");
    }
}
