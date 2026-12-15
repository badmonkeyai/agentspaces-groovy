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
import static ai.badmonkey.agentspaces.gradle.FileTasksTest.write;
import static org.assertj.core.api.Assertions.assertThat;

import ai.badmonkey.agentspaces.pdt.refs.Heads;
import com.fasterxml.jackson.databind.JsonNode;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.gradle.testkit.runner.BuildResult;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * GP-Q-REL-04, scenario 6: two builds share the same key at the same moment, and each shares a key of its own. Both
 * land; every reader merges the heads, so the keys only one build changed survive, and the key both changed takes the
 * value of the later head by issued HLC, then issuer PeerId (srad/fileshare.md §3.2).
 */
class ConcurrentShareTest {

    private static GroupFixture group;

    @TempDir
    Path a;

    @TempDir
    Path b;

    @BeforeAll
    static void startGroup() throws Exception {
        group = GroupFixture.start();
    }

    @AfterAll
    static void stopGroup() {
        group.close();
    }

    private static TestBuild build(Path dir, String who) {
        write(dir, "out/latest/index.html", "<html>" + who + "</html>");
        write(dir, "out/" + who + "/own.txt", "only " + who);
        return FileTasksTest.consumer(dir, group, "", """
                tasks.register('shareOut', ShareFiles) {
                    connection = 'team'
                    space = 'builds'
                    from('out')
                    prefix = 'reports'
                    keep { holders(1) }
                }
                """);
    }

    @Test
    void twoBuildsSharingOneKeyAtOnceBothLandAndTheLaterHeadWins() throws Exception {
        TestBuild first = build(a, "a");
        TestBuild second = build(b, "b");
        CountDownLatch start = new CountDownLatch(1);
        CompletableFuture<BuildResult> runA = CompletableFuture.supplyAsync(() -> run(start, first));
        CompletableFuture<BuildResult> runB = CompletableFuture.supplyAsync(() -> run(start, second));
        start.countDown();
        assertThat(runA.get(5, TimeUnit.MINUTES).getOutput()).contains("shared 2 files (2 new) to builds/reports");
        assertThat(runB.get(5, TimeUnit.MINUTES).getOutput()).contains("shared 2 files (2 new) to builds/reports");

        JsonNode ra = receipt(a, "shareOut");
        JsonNode rb = receipt(b, "shareOut");
        String key = "builds/reports/latest/index.html";
        String rootA = root(ra, key);
        String rootB = root(rb, key);
        assertThat(rootA).isNotEqualTo(rootB);
        // keys only one build changed survive the merge
        Await.until(FileTasksTest.CONVERGE, "the seed sees both builds' own keys",
                () -> root(ra, "builds/reports/a/own.txt").equals(group.rootOf("builds/reports/a/own.txt"))
                        && root(rb, "builds/reports/b/own.txt").equals(group.rootOf("builds/reports/b/own.txt")));
        // the shared key takes the value of the build whose last head is later in the merge order
        Heads.Head lastA = lastHeadOf(ra.get("peer").asText());
        Heads.Head lastB = lastHeadOf(rb.get("peer").asText());
        String later = Heads.MERGE_ORDER.compare(lastA, lastB) > 0 ? rootA : rootB;
        Await.until(FileTasksTest.CONVERGE, "the seed's merged map names the later head's value for " + key,
                () -> later.equals(group.rootOf(key)));
    }

    private static BuildResult run(CountDownLatch start, TestBuild build) {
        try {
            start.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
        return build.runner("shareOut").build();
    }

    private static String root(JsonNode receipt, String key) {
        for (JsonNode item : receipt.get("items")) {
            if (item.get("key").asText().equals(key)) {
                return item.get("root").asText();
            }
        }
        throw new AssertionError("no item " + key + " in " + receipt);
    }

    /** The newest version a build peer wrote, from the seed's live heads and its history of the map. */
    private static Heads.Head lastHeadOf(String peer) {
        List<Heads.Head> versions = new ArrayList<>(group.map().heads().heads());
        versions.addAll(group.map().history(256));
        Heads.Head last = null;
        for (Heads.Head head : versions) {
            if (head.issuer().peer().value().equals(peer) && (last == null || Heads.MERGE_ORDER.compare(head, last) > 0)) {
                last = head;
            }
        }
        assertThat(last).as("a version written by %s in %s", peer, Map.of("versions", versions.size())).isNotNull();
        return last;
    }
}
