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

import ai.badmonkey.agentspaces.groovy.files.Source;
import ai.badmonkey.agentspaces.pdt.blob.FileEntry;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.gradle.testkit.runner.BuildResult;
import org.gradle.testkit.runner.TaskOutcome;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The file tasks against the fixture's group (phase 3): a share fetched byte for byte by a second build (GP-F-01,
 * GP-F-02, GP-F-05), re-runs that swap and rewrite nothing (GP-F-04, GP-G-03), hostile keys (GP-F-06,
 * GP-Q-SEC-05), size caps and the size match (GP-F-03, GP-F-07, GP-Q-SEC-06), {@code sync} (GP-F-09), remove
 * (GP-F-08), the configuration cache (GP-B-04), and {@code --offline} and {@code optional} (GP-J-09). Each test
 * works under its own path, since the tests share one group and one map.
 */
class FileTasksTest {

    static final Duration CONVERGE = Duration.ofSeconds(60);
    static final ObjectMapper JSON = new ObjectMapper();

    private static GroupFixture group;

    @TempDir
    Path sharer;

    @TempDir
    Path fetcher;

    @TempDir
    Path seedProject;

    @BeforeAll
    static void startGroup() throws Exception {
        group = GroupFixture.start();
    }

    @AfterAll
    static void stopGroup() {
        group.close();
    }

    static TestBuild consumer(Path dir, GroupFixture group, String connectionExtra, String tasks) {
        return new TestBuild(dir)
                .settings("rootProject.name = 'consumer'\n")
                .build("import ai.badmonkey.agentspaces.gradle.*\nplugins { id 'ai.badmonkey.agentspaces' }\n"
                        + TestBuild.connection(group, connectionExtra) + tasks);
    }

    private static TestBuild consumer(Path dir, String tasks) {
        return consumer(dir, group, "", tasks);
    }

    static Path write(Path dir, String path, String text) {
        try {
            Path file = dir.resolve(path);
            Files.createDirectories(file.getParent());
            Files.writeString(file, text);
            return file;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static JsonNode receipt(Path dir, String task) {
        try {
            return JSON.readTree(dir.resolve("build/agentspaces/receipts/" + task + ".json").toFile());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static List<String> texts(JsonNode array, String field) {
        List<String> out = new ArrayList<>();
        array.forEach(n -> out.add(n.path(field).isNull() ? null : n.path(field).asText()));
        return out;
    }

    private static FileTime mtime(Path file) throws IOException {
        return Files.getLastModifiedTime(file);
    }

    static String fetchTask(String name, String include, String dir, String extra) {
        return """
                tasks.register('%s', FetchFiles) {
                    connection = 'team'
                    space = 'builds'
                    include '%s'
                    destination = layout.buildDirectory.dir('%s')
                %s
                }
                """.formatted(name, include, dir, extra);
    }

    @Test
    void aSecondBuildFetchesWhatTheFirstSharedByteForByte() throws IOException {
        write(sharer, "reports/index.html", "<html>t1</html>");
        write(sharer, "reports/css/site.css", "body{}\n".repeat(30_000));
        Path script = write(sharer, "reports/bin/run.sh", "#!/bin/sh\necho hi\n");
        Files.setPosixFilePermissions(script, PosixFilePermissions.fromString("rwxr-xr-x"));
        write(sharer, "notes/plain.txt", "relative to the project");
        TestBuild share = consumer(sharer, """
                tasks.register('shareReports', ShareFiles) {
                    connection = 'team'
                    space = 'builds'
                    from(layout.projectDirectory.dir('reports'))
                    prefix = 't1/reports'
                    keep { holders(1) }
                }
                tasks.register('sharePlain', ShareFiles) {
                    connection = 'team'
                    space = 'builds'
                    from('notes/plain.txt')
                }
                """);

        BuildResult shared = share.runner("shareReports", "sharePlain").build();

        assertThat(shared.getOutput()).contains("shared 3 files (3 new) to builds/t1/reports, kept by 1 holder")
                .contains("shared 1 file (1 new) to builds, keep none");
        JsonNode r = receipt(sharer, "shareReports");
        assertThat(r.get("type").asText()).isEqualTo("ShareFiles");
        assertThat(r.get("space").asText()).isEqualTo("builds");
        assertThat(r.get("group").asText()).isEqualTo(group.groupId());
        assertThat(texts(r.get("items"), "key")).containsExactly("builds/t1/reports/bin/run.sh",
                "builds/t1/reports/css/site.css", "builds/t1/reports/index.html");
        assertThat(texts(r.get("items"), "changed")).containsOnly("true");
        assertThat(texts(r.get("items"), "entry")).doesNotContainNull();
        assertThat(texts(r.get("items"), "mediaType")).contains("text/html", "text/css");
        assertThat(r.at("/items/2/size").asLong()).isEqualTo(15);
        // GP-F-02: with no prefix, the key is the path relative to the project
        assertThat(texts(receipt(sharer, "sharePlain").get("items"), "key")).containsExactly("builds/notes/plain.txt");
        // the seed sees the keys with the roots the receipt names
        for (JsonNode item : r.get("items")) {
            Await.until(CONVERGE, "the seed sees " + item.get("key").asText(),
                    () -> item.get("root").asText().equals(group.rootOf(item.get("key").asText())));
        }

        TestBuild fetch = consumer(fetcher, fetchTask("fetchReports", "t1/**", "fetched", ""));
        BuildResult fetched = fetch.runner("fetchReports").build();

        assertThat(fetched.task(":fetchReports").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(fetched.getOutput()).contains("fetched 3 files (3 written) from builds/t1/**");
        Path into = fetcher.resolve("build/fetched/t1/reports");
        assertThat(Files.readAllBytes(into.resolve("css/site.css")))
                .isEqualTo(Files.readAllBytes(sharer.resolve("reports/css/site.css")));
        assertThat(Files.readString(into.resolve("index.html"))).isEqualTo("<html>t1</html>");
        assertThat(Files.isExecutable(into.resolve("bin/run.sh"))).isTrue();
        assertThat(Files.isExecutable(into.resolve("index.html"))).isFalse();
        JsonNode f = receipt(fetcher, "fetchReports");
        assertThat(f.get("type").asText()).isEqualTo("FetchFiles");
        assertThat(texts(f.get("items"), "key")).containsExactlyInAnyOrder("builds/t1/reports/bin/run.sh",
                "builds/t1/reports/css/site.css", "builds/t1/reports/index.html");
        assertThat(texts(f.get("items"), "root")).containsExactlyInAnyOrderElementsOf(texts(r.get("items"), "root"));
        assertThat(f.get("refused")).isEmpty();
        try (Stream<Path> files = Files.walk(fetcher.resolve("build/fetched"))) {
            assertThat(files.filter(p -> p.getFileName().toString().endsWith(".part")).count()).isZero();
        }
    }

    @Test
    void reRunsWithNothingChangedDoNoSwapAndRewriteNothing() throws IOException {
        write(sharer, "data/a.csv", "a,1\n");
        write(sharer, "data/b.csv", "b,2\n");
        TestBuild share = consumer(sharer, """
                tasks.register('shareData', ShareFiles) {
                    connection = 'team'
                    space = 'builds'
                    from('data')
                    prefix = 't2/data'
                    keep { holders(1) }
                }
                """);
        share.runner("shareData").build();
        JsonNode first = receipt(sharer, "shareData");
        for (JsonNode item : first.get("items")) {
            Await.until(CONVERGE, "the seed sees " + item.get("key").asText(),
                    () -> item.get("root").asText().equals(group.rootOf(item.get("key").asText())));
        }
        long seq = group.map().heads().maxSeq();
        int versions = group.map().history(64).size();

        BuildResult again = share.runner("shareData").build();

        assertThat(again.getOutput()).contains("shared 2 files (0 new) to builds/t2/data, kept by 1 holder");
        JsonNode second = receipt(sharer, "shareData");
        assertThat(texts(second.get("items"), "changed")).containsOnly("false");
        assertThat(texts(second.get("items"), "root")).isEqualTo(texts(first.get("items"), "root"));
        // the live notices of the first run still name the roots, so the second run writes none
        assertThat(texts(second.get("items"), "entry")).isEqualTo(texts(first.get("items"), "entry"));
        assertThat(group.map().heads().maxSeq()).isEqualTo(seq);
        assertThat(group.map().history(64)).hasSize(versions);

        // a fetch, a second fetch that rewrites nothing, and a task downstream that stays up to date (GP-G-03)
        TestBuild fetch = consumer(fetcher, fetchTask("fetchData", "t2/**", "data", "") + """
                def consumed = layout.buildDirectory.file('consumed.txt')
                tasks.register('consume') {
                    inputs.dir(tasks.named('fetchData').flatMap { it.destination })
                    outputs.file(consumed)
                    doLast { consumed.get().asFile.text = 'consumed' }
                }
                """);
        fetch.runner("consume").build();
        Path a = fetcher.resolve("build/data/t2/data/a.csv");
        FileTime before = mtime(a);
        assertThat(texts(receipt(fetcher, "fetchData").get("items"), "changed")).containsOnly("true");

        BuildResult refetched = fetch.runner("consume").build();

        assertThat(refetched.task(":fetchData").getOutcome()).isEqualTo(TaskOutcome.SUCCESS);
        assertThat(refetched.task(":consume").getOutcome()).isEqualTo(TaskOutcome.UP_TO_DATE);
        assertThat(refetched.getOutput()).contains("fetched 2 files (0 written) from builds/t2/**");
        assertThat(texts(receipt(fetcher, "fetchData").get("items"), "changed")).containsOnly("false");
        assertThat(mtime(a)).isEqualTo(before);
    }

    @Test
    void hostileKeysAreRefusedAndNothingLandsOutsideTheDestination() throws IOException {
        FileEntry ok = group.blob("fine".getBytes(StandardCharsets.UTF_8), FileEntry.REGULAR);
        Map<String, FileEntry> entries = new LinkedHashMap<>();
        List<String> hostile = List.of("quarantine/../escape.txt", "quarantine//abs.txt", "quarantine/a\\b.txt",
                "quarantine/nul\u0000.txt", "quarantine/C:evil.txt", "quarantine/x//double.txt");
        hostile.forEach(key -> entries.put(key, ok));
        entries.put("quarantine/link", new FileEntry(ok.root(), ok.size(), FileEntry.SYMLINK, "text/plain"));
        entries.put("quarantine/ok.txt", ok);
        group.writeEntries(GroupFixture.QUARANTINE, entries);
        TestBuild fetch = consumer(fetcher, """
                tasks.register('fetchQuarantine', FetchFiles) {
                    connection = 'team'
                    space = 'quarantine'
                    destination = layout.buildDirectory.dir('box/q')
                }
                """);

        BuildResult result = fetch.runner("fetchQuarantine").build();

        assertThat(result.getOutput()).contains("Refused the key 'quarantine/../escape.txt'")
                .contains("'quarantine/nul\\u0000.txt'")
                .contains("Skipped the key 'quarantine/link'")
                .contains("(written by " + group.seedPeerId() + ")")
                .contains("fetched 1 file (1 written) from quarantine/** into ")
                .contains("7 refused");
        assertThat(Files.readString(fetcher.resolve("build/box/q/ok.txt"))).isEqualTo("fine");
        JsonNode r = receipt(fetcher, "fetchQuarantine");
        assertThat(texts(r.get("items"), "key")).containsExactly("quarantine/ok.txt");
        assertThat(texts(r.get("refused"), "key")).containsExactlyInAnyOrderElementsOf(
                Stream.concat(hostile.stream(), Stream.of("quarantine/link")).toList());
        assertThat(texts(r.get("refused"), "writer")).containsOnly(group.seedPeerId());
        assertThat(r.get("refused").findValuesAsText("reason")).anyMatch(reason -> reason.contains("'..' segment"))
                .anyMatch(reason -> reason.contains("leading '/'")).anyMatch(reason -> reason.contains("backslash"))
                .anyMatch(reason -> reason.contains("NUL")).anyMatch(reason -> reason.contains("drive letter"))
                .anyMatch(reason -> reason.contains("empty segment")).anyMatch(reason -> reason.contains("symbolic link"));
        // the only files the fetch wrote anywhere in the project are ok.txt and the receipt
        try (Stream<Path> files = Files.walk(fetcher)) {
            assertThat(files.filter(Files::isRegularFile).map(p -> fetcher.relativize(p).toString().replace('\\', '/'))
                    .filter(p -> !p.startsWith(".gradle/") && !p.startsWith("build/tmp/") && !p.equals("build.gradle") && !p.equals("settings.gradle"))
                    .toList()).containsExactlyInAnyOrder("build/box/q/ok.txt",
                    "build/agentspaces/receipts/fetchQuarantine.json");
        }
    }

    @Test
    void sizeCapsAndTheSizeMatchFailTheFetch() throws IOException {
        FileEntry small = group.blob(new byte[100 * 1024], FileEntry.REGULAR);
        group.writeEntries(GroupFixture.GROUP, Map.of(
                "builds/caps/huge.bin", new FileEntry(small.root(), 70L * 1024 * 1024, FileEntry.REGULAR, "application/octet-stream"),
                "builds/caps/understated.bin", new FileEntry(small.root(), 10, FileEntry.REGULAR, "application/octet-stream")));
        write(seedProject, "caps/many/a.txt", "a".repeat(600));
        write(seedProject, "caps/many/b.txt", "b".repeat(600));
        group.files().share(GroupFixture.GROUP, Source.walk(seedProject, seedProject.resolve("caps/many"), null), null);
        TestBuild fetch = consumer(fetcher, fetchTask("fetchBins", "caps/*.bin", "bins", "")
                + fetchTask("fetchMany", "caps/many/**", "many", "    maxBytes = 1000L"));

        BuildResult bins = fetch.runner("fetchBins").buildAndFail();

        assertThat(bins.getOutput()).contains("2 file(s) could not be fetched")
                .contains("'builds/caps/huge.bin': the entry claims 73400320 bytes, past the 64 MiB limit")
                .contains("'builds/caps/understated.bin': the blob holds 102400 bytes where the entry says 10")
                .contains("#fetch-files");
        assertThat(texts(receipt(fetcher, "fetchBins").get("refused"), "key"))
                .containsExactlyInAnyOrder("builds/caps/huge.bin", "builds/caps/understated.bin");
        assertThat(fetcher.resolve("build/bins/caps/huge.bin")).doesNotExist();
        assertThat(fetcher.resolve("build/bins/caps/understated.bin")).doesNotExist();

        BuildResult many = fetch.runner("fetchMany").buildAndFail();

        assertThat(many.getOutput()).contains("'builds/caps/many/b.txt': the fetch stopped before writing past its cap of 1000 bytes");
        assertThat(fetcher.resolve("build/many/caps/many/a.txt")).hasContent("a".repeat(600));
        assertThat(fetcher.resolve("build/many/caps/many/b.txt")).doesNotExist();

        // a share refuses a file above 64 MiB, named, before it reads a byte (a sparse file)
        Path big = sharer.resolve("big/huge.bin");
        Files.createDirectories(big.getParent());
        try (RandomAccessFile raf = new RandomAccessFile(big.toFile(), "rw")) {
            raf.setLength(65L * 1024 * 1024);
        }
        BuildResult refused = consumer(sharer, """
                tasks.register('shareBig', ShareFiles) {
                    connection = 'team'
                    space = 'builds'
                    from('big')
                    prefix = 'caps/big'
                }
                """).runner("shareBig").buildAndFail();
        assertThat(refused.getOutput()).contains("File sharing supports files up to 64 MiB").contains("huge.bin")
                .contains("#share-files");
    }

    @Test
    void syncDeletesOnlyTheFilesItWroteWhoseKeysAreGone() throws IOException {
        write(seedProject, "sync/a.txt", "a");
        write(seedProject, "sync/b.txt", "b");
        group.files().share(GroupFixture.GROUP, Source.walk(seedProject, seedProject.resolve("sync"), null), null);
        TestBuild fetch = consumer(fetcher, fetchTask("fetchSync", "sync/**", "synced", "    sync = true"));
        fetch.runner("fetchSync").build();
        Path a = fetcher.resolve("build/synced/sync/a.txt");
        Path b = fetcher.resolve("build/synced/sync/b.txt");
        assertThat(b).hasContent("b");
        Path mine = write(fetcher, "build/synced/sync/mine.txt", "a file the task did not write");
        FileTime before = mtime(a);

        group.files().remove(GroupFixture.GROUP, List.of("sync/b.txt"));
        BuildResult synced = fetch.runner("fetchSync").build();

        assertThat(synced.getOutput()).contains("fetched 1 file (0 written)").contains("1 deleted by sync");
        assertThat(b).doesNotExist();
        assertThat(a).hasContent("a");
        assertThat(mtime(a)).isEqualTo(before);
        assertThat(mine).hasContent("a file the task did not write");
        assertThat(texts(receipt(fetcher, "fetchSync").get("items"), "key")).containsExactly("builds/sync/a.txt");
    }

    @Test
    void removeDissocsTheKeysAndCancelsThisProcesssNotices() {
        write(sharer, "rm/old/a.txt", "a");
        write(sharer, "rm/old/b.txt", "b");
        write(sharer, "rm/keep.txt", "k");
        TestBuild build = consumer(sharer, """
                def share = tasks.register('shareRm', ShareFiles) {
                    connection = 'team'
                    space = 'builds'
                    from('rm')
                    prefix = 'rm'
                }
                tasks.register('removeOld', RemoveFiles) {
                    connection = 'team'
                    space = 'builds'
                    prefix = 'rm/old'
                    include '**'
                    mustRunAfter share
                }
                """);

        BuildResult result = build.runner("shareRm", "removeOld").build();

        assertThat(result.getOutput()).contains("shared 3 files (3 new) to builds/rm")
                .contains("removed 2 files from builds/rm/old (2 notice(s) cancelled, 0 left to lapse with their lease)");
        JsonNode r = receipt(sharer, "removeOld");
        assertThat(r.get("type").asText()).isEqualTo("RemoveFiles");
        assertThat(texts(r.get("items"), "key")).containsExactly("builds/rm/old/a.txt", "builds/rm/old/b.txt");
        // on a timeout the failure shows the seed's heads and PRef entries of the map, and the frames it received and dropped
        Await.until(CONVERGE, "the seed sees rm/keep.txt and no rm/old key", () -> group.rootOf("builds/rm/keep.txt") != null
                && group.rootOf("builds/rm/old/a.txt") == null && group.rootOf("builds/rm/old/b.txt") == null,
                group::mapState);
    }

    @Test
    void theFileTasksReuseTheConfigurationCache() {
        write(sharer, "cc/report.txt", "configuration cache");
        TestBuild build = consumer(sharer, """
                tasks.register('shareCc', ShareFiles) {
                    connection = 'team'
                    space = 'builds'
                    from('cc')
                    prefix = 'cc'
                    keep { holders(1); timeout = '1m' }
                }
                """ + fetchTask("fetchCc", "cc/**", "cc", "    mustRunAfter 'shareCc'"));

        BuildResult first = build.runner("shareCc", "fetchCc", "--configuration-cache").build();
        assertThat(first.getOutput()).contains("Configuration cache entry stored")
                .contains("shared 1 file (1 new) to builds/cc, kept by 1 holder")
                .contains("fetched 1 file (1 written) from builds/cc/**");
        String root = receipt(sharer, "shareCc").at("/items/0/root").asText();

        BuildResult second = build.runner("shareCc", "fetchCc", "--configuration-cache").build();

        assertThat(second.getOutput()).contains("Reusing configuration cache.")
                .contains("shared 1 file (0 new) to builds/cc, kept by 1 holder")
                .contains("fetched 1 file (0 written) from builds/cc/**");
        assertThat(receipt(sharer, "shareCc").at("/items/0/root").asText()).isEqualTo(root);
        assertThat(receipt(sharer, "fetchCc").at("/items/0/root").asText()).isEqualTo(root);
        assertThat(sharer.resolve("build/cc/cc/report.txt")).hasContent("configuration cache");
    }

    @Test
    void offlineFailsAndAnOptionalConnectionSkipsTheFileTasks() {
        write(sharer, "off/a.txt", "a");
        String tasks = """
                tasks.register('shareOff', ShareFiles) {
                    connection = 'team'
                    space = 'builds'
                    from('off')
                }
                """ + fetchTask("fetchOff", "off/**", "off", "");
        int before = group.beaconRequests();

        BuildResult offline = consumer(sharer, tasks).runner("shareOff", "--offline").buildAndFail();
        assertThat(offline.getOutput()).contains("Connection 'team' cannot reach its group while Gradle runs with --offline");

        BuildResult skipped = consumer(sharer, group, "            optional = true", tasks)
                .runner("shareOff", "fetchOff", "--offline").build();
        assertThat(skipped.getOutput()).contains("Skipped: Connection 'team' cannot reach its group")
                .contains("(the connection is optional)");
        assertThat(receipt(sharer, "shareOff").get("group").isNull()).isTrue();
        assertThat(receipt(sharer, "fetchOff").get("items")).isEmpty();
        assertThat(group.beaconRequests()).isEqualTo(before);
    }

    @Test
    void aTaskThatNamesAnUnknownConnectionIsToldWhichOnesExist() {
        BuildResult result = consumer(sharer, """
                tasks.register('shareElsewhere', ShareFiles) {
                    connection = 'elsewhere'
                    space = 'builds'
                    from('x')
                }
                """).runner("shareElsewhere").buildAndFail();

        assertThat(result.getOutput()).contains("Task :shareElsewhere names the connection 'elsewhere', which"
                + " agentspaces.connections does not declare; its connections are [team].");
    }
}
