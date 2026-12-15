/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.files

import ai.badmonkey.agentspaces.api.space.Lease
import ai.badmonkey.agentspaces.api.space.Template
import ai.badmonkey.agentspaces.groovy.console.files.SharedFile
import ai.badmonkey.agentspaces.groovy.support.Fleets
import ai.badmonkey.agentspaces.pdt.blob.FileEntry
import ai.badmonkey.agentspaces.pdt.blob.PBlob
import ai.badmonkey.agentspaces.pdt.values.PMap
import ai.badmonkey.agentspaces.runtime.FleetContext
import ai.badmonkey.agentspaces.runtime.FleetRuntime
import ai.badmonkey.agentspaces.runtime.PropertiesLoader
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.io.TempDir

import java.nio.file.FileSystems
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.time.Duration
import java.util.function.UnaryOperator

import static org.assertj.core.api.Assertions.assertThat

/**
 * GP-Q-IO-01: two peers in one group. The writer shares through the file API and a second peer lists and
 * fetches the shares byte for byte. Re-sharing replaces a key, an unchanged share does no swap, a hostile key
 * is refused on fetch, a remove dissocs and cancels this peer's notices, the file API reads a share written the
 * way the console wrote it before it moved onto the API, and Groovy code reaches the API through
 * {@code FilesExtensions}. Each test works under its own path prefix, since the peers and the map are shared.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FileShareInteropTest {

    private static final Duration CONVERGE = Duration.ofSeconds(60)

    private FleetRuntime writer
    private FleetRuntime reader

    @TempDir
    Path directory

    private static Map<String, Object> withFiles(Map<String, Object> props) {
        props['agentspaces.content.enabled'] = 'true'
        props['agentspaces.content.store.backends[0]'] = 'memory'
        props['agentspaces.pdt.enabled'] = 'true'
        props['agentspaces.pdt.store.kind'] = 'memory'
        props
    }

    @BeforeAll
    void start() {
        writer = FleetRuntime.start(PropertiesLoader.flat(withFiles(Fleets.fleet(Fleets.freePort(), 0, 'files'))))
        reader = FleetRuntime.start(PropertiesLoader.flat(withFiles(Fleets.fleet(Fleets.freePort(), Fleets.port(writer), 'files'))))
    }

    @AfterAll
    void stop() {
        reader?.close()
        writer?.close()
    }

    private FileShare writes() { FileShare.over(writer.context()) }

    private FileShare reads() { FileShare.over(reader.context()) }

    private Path file(Path project, String path, String text) {
        Path file = project.resolve(path)
        Files.createDirectories(file.parent)
        Files.writeString(file, text)
    }

    private void readerSees(String key, String root) {
        assertThat(Fleets.await(CONVERGE) {
            reader.context().requiredPdt().treeRef('file-share').deref().get(key).map { it.root() == root }.orElse(false)
        }).as("reader sees $key at $root").isTrue()
    }

    @Test
    @Timeout(120)
    void aSecondPeerListsAndFetchesTheSharesByteForByte() {
        Path project = Files.createDirectories(directory.resolve('project'))
        Path csv = file(project, 't1/data/report.csv', 'name,value\na,42\n')
        Path notes = file(project, 't1/notes.md', '# Notes\n' + ('x' * 200_000))
        Path script = file(project, 't1/bin/run.sh', '#!/bin/sh\necho hi\n')
        boolean posix = FileSystems.default.supportedFileAttributeViews().contains('posix')
        if (posix) {
            Files.setPosixFilePermissions(script, PosixFilePermissions.fromString('rwxr-xr-x'))
        }

        Shared shared = writes().share('files', [Source.of(project, csv), Source.of(project, notes), Source.of(project, script)], null)
        assertThat(shared.swapped()).isTrue()
        assertThat(shared.items()*.change).containsOnly(Shared.Change.ADDED)
        assertThat(shared.items()*.key).containsExactly('files/t1/data/report.csv', 'files/t1/notes.md', 'files/t1/bin/run.sh')
        assertThat(shared.items()*.noticeId).doesNotContainNull()
        assertThat(shared.items()[2].mode()).isEqualTo(posix ? FileEntry.EXECUTABLE : FileEntry.REGULAR)
        assertThat(shared.items()[0].mediaType()).isEqualTo('text/csv')

        shared.items().each { readerSees(it.key(), it.root()) }
        assertThat(Fleets.await(CONVERGE) { reads().list('files', 't1/', 10).every { it.notice() != null } }).isTrue()
        List<Listed> listed = reads().list('files', 't1/', 10)
        assertThat(listed*.path).containsExactly('t1/bin/run.sh', 't1/data/report.csv', 't1/notes.md')
        assertThat(listed*.notice*.sharer).containsOnly(writer.context().peerId().value())
        assertThat(listed*.notice*.mine).containsOnly(false)
        assertThat(writes().list('files', 't1/', 10)*.notice*.mine).containsOnly(true)
        assertThat(reads().list('files', 't1/', 2)).hasSize(2)

        Path destination = directory.resolve('fetched')
        Fetched fetched = reads().fetch('files', ['t1/**'], destination, FetchOptions.defaults().withTimeout(Duration.ofSeconds(60)))
        assertThat(fetched.refused()).isEmpty()
        assertThat(fetched.written()*.path).containsExactly('t1/bin/run.sh', 't1/data/report.csv', 't1/notes.md')
        [csv, notes, script].each { Path source ->
            Path copy = destination.resolve(project.relativize(source).toString())
            assertThat(Files.readAllBytes(copy)).isEqualTo(Files.readAllBytes(source))
        }
        assertThat(fetched.bytes()).isEqualTo(Files.size(csv) + Files.size(notes) + Files.size(script))
        if (posix) {
            assertThat(Files.isExecutable(destination.resolve('t1/bin/run.sh'))).isTrue()
            assertThat(Files.isExecutable(destination.resolve('t1/notes.md'))).isFalse()
        }
        // no temporary file is left behind
        assertThat(Files.walk(destination).withCloseable { s -> s.filter { it.fileName.toString().endsWith('.part') }.count() }).isZero()

        // a second fetch finds the files in place and leaves them as they are
        Fetched again = reads().fetch('files', ['t1/data/report.csv', 't1/notes.md'], destination, null)
        assertThat(again.written()).isEmpty()
        assertThat(again.unchanged()*.path).containsExactly('t1/data/report.csv', 't1/notes.md')
        // a path the map does not hold is refused by name
        assertThat(reads().fetch('files', ['t1/missing.txt'], destination, null).refused()*.key).containsExactly('files/t1/missing.txt')
    }

    @Test
    @Timeout(120)
    void resharingReplacesAKeyAndAnUnchangedShareDoesNoSwap() {
        Path project = Files.createDirectories(directory.resolve('project'))
        Path csv = file(project, 't2/report.csv', 'first\n')
        Shared first = writes().share('files', [Source.of(project, csv)], null)
        assertThat(first.items()[0].change()).isEqualTo(Shared.Change.ADDED)
        readerSees('files/t2/report.csv', first.items()[0].root())

        def ref = writer.context().requiredPdt().treeRef('file-share')
        long seq = ref.heads().maxSeq()
        Shared unchanged = writes().share('files', [Source.of(project, csv)], null)
        assertThat(unchanged.swapped()).isFalse()
        assertThat(unchanged.changed()).isZero()
        assertThat(unchanged.items()[0].change()).isEqualTo(Shared.Change.UNCHANGED)
        assertThat(unchanged.items()[0].noticeId()).isEqualTo(first.items()[0].noticeId())
        assertThat(ref.heads().maxSeq()).isEqualTo(seq)

        Path destination = directory.resolve('fetched')
        assertThat(reads().fetch('files', ['t2/report.csv'], destination, null).written()).hasSize(1)

        Files.writeString(csv, 'second, longer\n')
        Shared changed = writes().share('files', [Source.of(project, csv)], null)
        assertThat(changed.swapped()).isTrue()
        assertThat(changed.items()[0].change()).isEqualTo(Shared.Change.CHANGED)
        assertThat(changed.items()[0].root()).isNotEqualTo(first.items()[0].root())
        assertThat(changed.items()[0].noticeId()).isNotEqualTo(first.items()[0].noticeId())
        assertThat(writes().list('files', 't2/', 10)*.key).containsExactly('files/t2/report.csv')
        // the re-share cancelled the earlier notice, so the space holds one live notice for the key
        assertThat(Fleets.await(CONVERGE) {
            writer.context().group().space('files').readAll(Template.of(SharedFile), 100).findAll { it.key() == 'files/t2/report.csv' }.size() == 1
        }).isTrue()

        readerSees('files/t2/report.csv', changed.items()[0].root())
        Fetched refreshed = reads().fetch('files', ['t2/report.csv'], destination, null)
        assertThat(refreshed.written()).hasSize(1)
        assertThat(Files.readString(destination.resolve('t2/report.csv'))).isEqualTo('second, longer\n')
        assertThat(reads().fetch('files', ['t2/report.csv'], destination, FetchOptions.defaults().withOverwrite(false)).unchanged()).hasSize(1)
        Files.writeString(destination.resolve('t2/report.csv'), 'edited here')
        List<Refusal> kept = reads().fetch('files', ['t2/report.csv'], destination, FetchOptions.defaults().withOverwrite(false)).refused()
        assertThat(kept).hasSize(1)
        assertThat(kept[0].reason()).contains('overwrite is off')
        assertThat(Files.readString(destination.resolve('t2/report.csv'))).isEqualTo('edited here')
    }

    @Test
    @Timeout(120)
    void aHostileKeyIsRefusedOnFetch() {
        Path project = Files.createDirectories(directory.resolve('project'))
        Path ok = file(project, 't3/ok.txt', 'fine')
        Shared shared = writes().share('files', [Source.of(project, ok)], null)
        Shared.Item item = shared.items()[0]
        FileEntry entry = new FileEntry(item.root(), item.size(), FileEntry.REGULAR, 'text/plain')
        List<String> hostile = ['files/t3/../../escape.txt', 'files/t3//double.txt', 'files//etc/t3', 'files/t3/a\\b.txt',
                                'files/t3/C:evil.txt', "files/t3/nul\u0000.txt".toString()]
        writer.context().requiredPdt().treeRef('file-share').swap({ PMap<String, FileEntry> m ->
            PMap<String, FileEntry> next = m
            hostile.each { next = next.assoc(it, entry) }
            next.assoc('files/t3/link', new FileEntry(item.root(), item.size(), FileEntry.SYMLINK, 'text/plain'))
        } as UnaryOperator)
        readerSees('files/t3/link', item.root())
        hostile.each { readerSees(it, item.root()) }

        Path destination = Files.createDirectories(directory.resolve('box/fetched'))
        Fetched fetched = reads().fetch('files', ['**'], destination, null)
        assertThat(fetched.refused()*.key).containsAll(hostile)
        assertThat(fetched.refused().find { it.key() == 'files/t3/../../escape.txt' }.reason()).contains("'..' segment")
        assertThat(fetched.refused().find { it.key() == 'files/t3/../../escape.txt' }.writer()).isNull()
        assertThat(fetched.skipped()*.key).contains('files/t3/link')
        assertThat(fetched.written()*.key).contains('files/t3/ok.txt')
        assertThat(Files.readString(destination.resolve('t3/ok.txt'))).isEqualTo('fine')
        assertThat(Files.exists(directory.resolve('box/escape.txt'))).isFalse()
        assertThat(Files.exists(directory.resolve('escape.txt'))).isFalse()
        assertThat(Files.exists(destination.resolve('t3/link'))).isFalse()
        // named exactly, the hostile key is refused the same way
        Fetched exact = reads().fetch('files', ['t3/../../escape.txt'], destination, null)
        assertThat(exact.refused()*.key).containsExactly('files/t3/../../escape.txt')
        assertThat(exact.written()).isEmpty()
        // a remove may clear the hostile keys from the map
        assertThat(writes().remove('files', hostile.collect { FileShare.literal(it.substring('files/'.length())) }).keys()).containsExactlyInAnyOrderElementsOf(hostile)
    }

    @Test
    @Timeout(120)
    void removeDissocsTheKeysAndCancelsThisPeersNotices() {
        Path project = Files.createDirectories(directory.resolve('project'))
        List<Source> sources = [file(project, 't4/old/a.txt', 'a'), file(project, 't4/old/b.txt', 'b'), file(project, 't4/keep.txt', 'k')]
                .collect { Source.of(project, it) }
        Shared shared = writes().share('files', sources, null)
        shared.items().each { readerSees(it.key(), it.root()) }
        assertThat(Fleets.await(CONVERGE) {
            reader.context().group().space('files').readAll(Template.of(SharedFile), 100).count { it.key().startsWith('files/t4/old/') } == 2
        }).isTrue()

        Removed removed = writes().remove('files', ['t4/old/**'])
        assertThat(removed.keys()).containsExactly('files/t4/old/a.txt', 'files/t4/old/b.txt')
        assertThat(removed.swapped()).isTrue()
        assertThat(removed.noticesCancelled()).isEqualTo(2)
        assertThat(removed.noticesLeft()).isZero()
        assertThat(writes().list('files', 't4/', 10)*.key).containsExactly('files/t4/keep.txt')
        assertThat(writes().remove('files', ['t4/old/**']).swapped()).isFalse()

        assertThat(Fleets.await(CONVERGE) { reads().list('files', 't4/', 10)*.key == ['files/t4/keep.txt'] }).isTrue()
        assertThat(Fleets.await(CONVERGE) {
            reader.context().group().space('files').readAll(Template.of(SharedFile), 100).count { it.key().startsWith('files/t4/old/') } == 0
        }).isTrue()
    }

    @Test
    @Timeout(120)
    void theFileApiReadsAShareTheConsoleWroteBeforeTheMove() {
        Path project = Files.createDirectories(directory.resolve('project'))
        Path csv = file(project, 't5/legacy.csv', 'sku,stock\ntent,3\n')
        String key = legacyPublish(writer.context(), project, csv, 'files')
        assertThat(key).isEqualTo('files/t5/legacy.csv')
        String root = writer.context().requiredPdt().treeRef('file-share').deref().get(key).get().root()
        readerSees(key, root)
        assertThat(Fleets.await(CONVERGE) { reads().list('files', 't5/', 10).every { it.notice() != null } }).isTrue()
        Listed listed = reads().list('files', 't5/', 10).first()
        assertThat(listed.notice().name()).isEqualTo('legacy.csv')
        assertThat(listed.mode()).isEqualTo(FileEntry.REGULAR)
        Path destination = directory.resolve('fetched')
        Fetched fetched = reads().fetch('files', ['t5/legacy.csv'], destination, null)
        assertThat(fetched.written()).hasSize(1)
        assertThat(Files.readAllBytes(destination.resolve('t5/legacy.csv'))).isEqualTo(Files.readAllBytes(csv))
        // the file API sees the legacy entry as its own when the bytes, mode and media type agree
        Shared again = writes().share('files', [Source.of(project, csv)], null)
        assertThat(again.items()[0].root()).isEqualTo(root)
    }

    @Test
    @Timeout(120)
    void groovyCodeReachesTheApiThroughNamedArguments() {
        Path project = Files.createDirectories(directory.resolve('project'))
        Path reports = project.resolve('build/reports')
        file(reports, 'index.html', '<html>report</html>')
        file(reports, 'css/style.css', 'body{}')
        file(reports, '.hidden', 'secret')

        def files = writer.context().files
        Shared shared = files.share('files', project, prefix: 't6/reports/1.4.0', reports.toFile())
        assertThat(shared.items()*.key).containsExactly('files/t6/reports/1.4.0/css/style.css', 'files/t6/reports/1.4.0/index.html')
        Shared plain = files.share('files', reports.resolve('index.html'), project: project.toString())
        assertThat(plain.items()*.key).containsExactly('files/build/reports/index.html')
        (shared.items() + plain.items()).each { readerSees(it.key(), it.root()) }

        assertThat(files.list('files', 't6/reports/')*.path).containsExactly('t6/reports/1.4.0/css/style.css', 't6/reports/1.4.0/index.html')
        assertThat(files.list('files', prefix: 't6/', limit: 1)).hasSize(1)

        Path into = directory.resolve('fetched')
        Fetched fetched = reader.context().files.fetch('files', 't6/reports/1.4.0/**', into: into, exclude: '**/*.css', timeout: '60s')
        assertThat(fetched.written()*.path).containsExactly('t6/reports/1.4.0/index.html')
        assertThat(Files.readString(into.resolve('t6/reports/1.4.0/index.html'))).isEqualTo('<html>report</html>')

        Removed removed = files.remove('files', ['t6/reports/1.4.0/**', 'build/reports/index.html'])
        assertThat(removed.keys()).hasSize(3)
    }

    /** The console's FileShareService.publish as it stood before GP-L-05, kept here as the interop reference. */
    private static String legacyPublish(FleetContext context, Path project, Path file, String space) {
        Path root = project.toRealPath(), real = file.toRealPath()
        String key = space + '/' + root.relativize(real).toString().replace('\\', '/')
        def pdt = context.requiredPdt()
        String mediaType = Files.probeContentType(real) ?: 'application/octet-stream'
        PBlob blob = Files.newInputStream(real).withCloseable { PBlob.of(it, pdt.treeStore().store()) }
        context.content().get().holdTree(blob.root())
        def entry = new FileEntry(blob.root(), blob.size(), FileEntry.REGULAR, mediaType)
        pdt.treeRef('file-share').swap({ PMap map -> map.assoc(key, entry) } as UnaryOperator)
        context.group().space(space).write(new SharedFile('file-share', key, real.fileName.toString(), blob.root(), blob.size(), mediaType,
                System.currentTimeMillis()), Lease.of(Duration.ofMinutes(30)), [location: 'file-share', key: key])
        key
    }
}
