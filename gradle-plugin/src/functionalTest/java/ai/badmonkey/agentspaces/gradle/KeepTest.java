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

import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Path;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The keep policies (GP-K-01 to GP-K-04): {@code holders(1)} met once the fixture's keeper fetched every root and
 * answered a possession challenge for each, {@code holders(1)} timing out with no holder and naming the roots, the
 * holders seen and the other policies, and {@code none()} with the line at the end of the build.
 */
class KeepTest {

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

    @AfterEach
    void keeperBackOn() {
        group.keeping(true);
    }

    private TestBuild share(String prefix, String keep) {
        write(dir, "out/" + prefix + "/one.txt", "one " + prefix);
        write(dir, "out/" + prefix + "/two.txt", "two " + prefix);
        return FileTasksTest.consumer(dir, group, "", """
                tasks.register('shareOut', ShareFiles) {
                    connection = 'team'
                    space = 'builds'
                    from('out/%s')
                    prefix = '%s'
                    %s
                }
                """.formatted(prefix, prefix, keep));
    }

    @Test
    void holdersIsMetWhenAnotherMemberProvesItHoldsEveryRoot() {
        BuildResult result = share("k1", "keep { holders(1) }").runner("shareOut").build();

        assertThat(result.getOutput()).contains("shared 2 files (2 new) to builds/k1, kept by 1 holder");
        JsonNode r = receipt(dir, "shareOut");
        assertThat(r.at("/keep/policy").asText()).isEqualTo("holders");
        assertThat(r.at("/keep/wanted").asInt()).isEqualTo(1);
        assertThat(r.at("/keep/held").asInt()).isEqualTo(1);
        assertThat(texts(r.at("/keep/by"), "peer")).containsExactly(group.seedPeerId());
        for (String root : texts(r.get("items"), "root")) {
            assertThat(group.holds(root)).as("the seed holds %s", root).isTrue();
        }
        // a holder that was not challenged is never counted: the build peer challenged the seed for each root
        assertThat(r.at("/keep/seen/" + group.seedPeerId()).asText()).startsWith("proved 2 of 2 root(s)");
    }

    @Test
    void holdersTimesOutNamingTheRootsTheHoldersSeenAndTheOtherPolicies() {
        group.keeping(false);

        BuildResult result = share("k2", "keep { holders(1); timeout = '3s' }").runner("shareOut").buildAndFail();

        JsonNode r = receipt(dir, "shareOut");
        assertThat(result.getOutput())
                .contains("Task :shareOut (connection 'team', space 'builds'): keep { holders(1) } was not met within 3 s:"
                        + " 0 of 1 member(s) other than the build peer proved they hold all 2 root(s)")
                .contains(r.at("/items/0/root").asText()).contains(r.at("/items/1/root").asText())
                .contains("Holders seen: none.")
                .contains("keep { none() }").contains("keep { store(n) }")
                .contains("See agentspaces-groovy/docs/gradle.md#keep.");
        assertThat(r.at("/keep/held").asInt()).isZero();
        assertThat(r.at("/keep/by")).isEmpty();
        // the files stay shared: the swap landed before the wait
        for (JsonNode item : r.get("items")) {
            Await.until(FileTasksTest.CONVERGE, "the seed sees " + item.get("key").asText(),
                    () -> item.get("root").asText().equals(group.rootOf(item.get("key").asText())));
        }
    }

    @Test
    void keepNoneCompletesAtOnceAndTheBuildsEndNamesTheRootsNobodyHeld() {
        group.keeping(false);

        BuildResult result = share("k3", "keep { none() }").runner("shareOut").build();

        JsonNode r = receipt(dir, "shareOut");
        assertThat(r.at("/keep/policy").asText()).isEqualTo("none");
        assertThat(result.getOutput()).contains("shared 2 files (2 new) to builds/k3, keep none")
                .contains("AgentSpaces connection 'team': 2 root(s) shared with keep { none() } had no other holder when"
                        + " the build peer left, so no member can fetch them until someone shares them again: "
                        + r.at("/items/0/root").asText() + ", " + r.at("/items/1/root").asText()
                        + ". Use keep { holders(1) } to wait for a copy. See agentspaces-groovy/docs/gradle.md#keep.");
    }

    @Test
    void keepNoneIsTheDefaultAndSaysNothingAtTheEndWhenAMemberHeldTheRoots() {
        BuildResult first = share("k4", "keep { holders(1) }").runner("shareOut").build();
        assertThat(first.getOutput()).contains("kept by 1 holder");

        BuildResult result = share("k4", "").runner("shareOut").build();

        assertThat(result.getOutput()).contains("shared 2 files (0 new) to builds/k4, keep none")
                .doesNotContain("had no other holder");
        assertThat(receipt(dir, "shareOut").at("/keep/policy").asText()).isEqualTo("none");
    }
}
