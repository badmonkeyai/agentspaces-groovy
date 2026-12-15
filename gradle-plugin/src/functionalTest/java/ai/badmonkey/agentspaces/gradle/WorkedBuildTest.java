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

import static ai.badmonkey.agentspaces.gradle.FileTasksTest.receipt;
import static ai.badmonkey.agentspaces.gradle.FileTasksTest.texts;
import static ai.badmonkey.agentspaces.gradle.FileTasksTest.write;
import static org.assertj.core.api.Assertions.assertThat;

import ai.badmonkey.agentspaces.groovy.files.Listed;
import ai.badmonkey.agentspaces.groovy.files.Source;
import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.List;
import java.util.Random;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The worked composition of srad/agentspaces-gradle.md §7.3, the acceptance test of phase 3, without {@code store}
 * (phase 4) and without {@code PostNote} (phase 5): a {@code java} build shares its test reports under
 * {@code builds/reports/<project>/<version>} with {@code keep { holders(1) }} and fetches the group's fixtures before
 * {@code processTestResources}. A task that writes report files stands in for {@code test}, so the TestKit build
 * resolves no dependency. The Groovy DSL build runs twice; the second run does no swap and rewrites no fixture. A
 * Kotlin DSL build registers the same two tasks (GP-Q-IO-02). The Groovy runs use {@code --warning-mode fail}, so a
 * deprecation the plugin causes fails them.
 */
class WorkedBuildTest {

    private static GroupFixture group;
    private static byte[] blob;

    @TempDir
    Path app;

    @TempDir
    Path kts;

    @TempDir
    static Path seedProject;

    @BeforeAll
    static void startGroup() throws Exception {
        group = GroupFixture.start();
        // the fixtures another member made, shared from the seed
        blob = new byte[300 * 1024];
        new Random(7).nextBytes(blob);
        write(seedProject, "fixtures/users.json", "[{\"name\":\"ada\"}]");
        write(seedProject, "fixtures/schema/schema.sql", "create table users (name text);\n");
        Files.write(seedProject.resolve("fixtures/data.bin"), blob);
        group.files().share(GroupFixture.GROUP, Source.walk(seedProject, seedProject.resolve("fixtures"), null), null);
    }

    @AfterAll
    static void stopGroup() {
        group.close();
    }

    private static final String TASKS = """
            def shareReports = tasks.register('shareReports', ShareFiles) {
                connection = 'team'
                space = 'builds'
                from(layout.buildDirectory.dir('reports/tests/test'))
                prefix = "reports/${project.name}/${version}"
                keep { holders(1) }
                dependsOn 'writeReports'
            }

            tasks.register('fetchFixtures', FetchFiles) {
                connection = 'team'
                space = 'builds'
                include 'fixtures/**'
                destination = layout.buildDirectory.dir('fixtures')
            }
            tasks.named('processTestResources') { dependsOn 'fetchFixtures' }
            """;

    /** Stands in for {@code test}: writes a report directory as the test task would. */
    private static final String WRITE_REPORTS = """
            def reports = layout.buildDirectory.dir('reports/tests/test')
            tasks.register('writeReports') {
                outputs.dir(reports)
                doLast {
                    def dir = reports.get().asFile
                    new File(dir, 'css').mkdirs()
                    new File(dir, 'index.html').text = '<html>4 tests, 0 failures</html>'
                    new File(dir, 'css/style.css').text = 'body { margin: 0 }'
                }
            }
            """;

    @Test
    void theWorkedBuildSharesItsReportsAndFetchesItsFixtures() throws IOException {
        TestBuild build = new TestBuild(app)
                .settings("rootProject.name = 'app'\n")
                .build("import ai.badmonkey.agentspaces.gradle.*\n"
                        + "plugins { id 'java'; id 'ai.badmonkey.agentspaces' }\n"
                        + "version = '1.4.0'\n"
                        + TestBuild.connection(group, "") + WRITE_REPORTS + TASKS);

        BuildResult first = build.runner("shareReports", "processTestResources", "--configuration-cache", "--warning-mode", "fail").build();

        assertThat(first.getOutput()).contains("shared 2 files (2 new) to builds/reports/app/1.4.0, kept by 1 holder")
                .contains("fetched 3 files (3 written) from builds/fixtures/**");
        assertThat(first.task(":fetchFixtures").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        // the fixtures arrive byte for byte
        Path fixtures = app.resolve("build/fixtures/fixtures");
        assertThat(Files.readAllBytes(fixtures.resolve("data.bin"))).isEqualTo(blob);
        assertThat(fixtures.resolve("users.json")).hasContent("[{\"name\":\"ada\"}]");
        assertThat(fixtures.resolve("schema/schema.sql")).hasContent("create table users (name text);\n");
        // the reports appear under builds/reports/app/1.4.0/ in a second peer's merged map, with their notices
        JsonNode shared = receipt(app, "shareReports");
        Await.until(FileTasksTest.CONVERGE, "the seed lists the reports with their notices", () -> {
            List<Listed> listed = group.files().list(GroupFixture.GROUP, "reports/app/1.4.0/", 10);
            return listed.size() == 2 && listed.stream().allMatch(l -> l.notice() != null);
        });
        List<Listed> listed = group.files().list(GroupFixture.GROUP, "reports/app/1.4.0/", 10);
        assertThat(listed).extracting(Listed::key).containsExactly("builds/reports/app/1.4.0/css/style.css",
                "builds/reports/app/1.4.0/index.html");
        assertThat(listed).extracting(Listed::root).containsExactlyElementsOf(texts(shared.get("items"), "root"));
        assertThat(listed).extracting(l -> l.notice().sharer()).containsOnly(shared.get("peer").asText());
        assertThat(shared.at("/keep/by/0/peer").asText()).isEqualTo(group.seedPeerId());
        long seq = group.map().heads().maxSeq();
        FileTime fetchedAt = Files.getLastModifiedTime(fixtures.resolve("data.bin"));

        BuildResult second = build.runner("shareReports", "processTestResources", "--configuration-cache", "--warning-mode", "fail").build();

        // a second run does no swap and rewrites no fixture
        assertThat(second.getOutput()).contains("Reusing configuration cache.")
                .contains("shared 2 files (0 new) to builds/reports/app/1.4.0, kept by 1 holder")
                .contains("fetched 3 files (0 written) from builds/fixtures/**");
        assertThat(texts(receipt(app, "shareReports").get("items"), "changed")).containsOnly("false");
        assertThat(texts(receipt(app, "fetchFixtures").get("items"), "changed")).containsOnly("false");
        assertThat(group.map().heads().maxSeq()).isEqualTo(seq);
        assertThat(Files.getLastModifiedTime(fixtures.resolve("data.bin"))).isEqualTo(fetchedAt);
    }

    @Test
    void theKotlinDslRegistersTheSameTasks() throws IOException {
        TestBuild build = new TestBuild(kts)
                .write("settings.gradle.kts", "rootProject.name = \"appkts\"\n")
                .write("build.gradle.kts", """
                        import ai.badmonkey.agentspaces.gradle.*

                        plugins {
                            java
                            id("ai.badmonkey.agentspaces")
                        }
                        version = "2.0.0"

                        agentspaces {
                            connections {
                                register("team") {
                                    beacon = "%s"
                                    join = "%s"
                                    profile = "dev-local"
                                    spaces.add("builds")
                                    joinTimeout("30s")
                                }
                            }
                        }

                        val reports = layout.buildDirectory.dir("reports/tests/test")
                        val writeReports by tasks.registering {
                            outputs.dir(reports)
                            doLast {
                                val dir = reports.get().asFile
                                dir.mkdirs()
                                dir.resolve("index.html").writeText("<html>kotlin</html>")
                            }
                        }

                        tasks.register<ShareFiles>("shareReports") {
                            connection = "team"
                            space = "builds"
                            from(reports)
                            prefix = "reports/${project.name}/${project.version}"
                            keep {
                                holders(1)
                                timeout("2m")
                            }
                            dependsOn(writeReports)
                        }

                        tasks.register<FetchFiles>("fetchFixtures") {
                            connection = "team"
                            space = "builds"
                            include("fixtures/**")
                            exclude("**/*.sql")
                            destination = layout.buildDirectory.dir("fixtures")
                        }
                        """.formatted(group.beaconUrl(), group.groupId()));

        BuildResult result = build.runner("shareReports", "fetchFixtures").build();

        assertThat(result.getOutput()).contains("shared 1 file (1 new) to builds/reports/appkts/2.0.0, kept by 1 holder")
                .contains("fetched 2 files (2 written) from builds/fixtures/**");
        assertThat(Files.readAllBytes(kts.resolve("build/fixtures/fixtures/data.bin"))).isEqualTo(blob);
        assertThat(kts.resolve("build/fixtures/fixtures/schema/schema.sql")).doesNotExist();
        Await.until(FileTasksTest.CONVERGE, "the seed sees the Kotlin build's report",
                () -> group.rootOf("builds/reports/appkts/2.0.0/index.html") != null);
    }
}
