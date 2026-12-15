/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.files

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import java.nio.file.Files
import java.nio.file.Path

import static org.assertj.core.api.Assertions.assertThat
import static org.assertj.core.api.Assertions.assertThatThrownBy

/** The key grammar and confinement (GP-F-06, GP-Q-SEC-05) and the path patterns of fetch and remove. */
class SafePathsTest {

    @TempDir
    Path directory

    @Test
    void hostilePathsAreRefusedWithTheirReason() {
        Map<String, String> hostile = [
                '': 'an empty path', '../x': "a '..' segment", 'a/../../x': "a '..' segment", '/etc/x': "a leading '/'",
                'a\\b': 'a backslash', 'a//b': 'an empty segment', 'a/': 'an empty segment', './a': "a '.' segment",
                'C:x': 'a drive letter', 'dir/d:evil': 'a drive letter', "a\u0000b": 'a NUL', "a\u001b[2Jb": 'a control character',
                ('a' * 4097): 'longer than 4096']
        hostile.each { path, reason ->
            assertThat(SafePaths.refusal(path)).as(path.take(20)).hasValueSatisfying { assertThat(it).contains(reason) }
            assertThatThrownBy { SafePaths.resolve(directory, path) }.isInstanceOf(IllegalArgumentException)
        }
        assertThat(SafePaths.refusal(null)).isPresent()
        ['data/report.csv', 'console.txt', 'a/b/c.d', '..hidden', 'ab:c'].each {
            assertThat(SafePaths.refusal(it)).as(it).isEmpty()
        }
    }

    @Test
    void aResolvedPathStaysInsideTheDestinationAndPassesNoLink() {
        assertThat(SafePaths.resolve(directory, 'a/b.txt')).isEqualTo(directory.toAbsolutePath().normalize().resolve('a/b.txt'))
        Path outside = Files.createDirectories(directory.resolve('outside'))
        Path destination = Files.createDirectories(directory.resolve('dest'))
        Files.createSymbolicLink(destination.resolve('link'), outside)
        assertThatThrownBy { SafePaths.resolve(destination, 'link/x.txt') }.hasMessageContaining('not a plain directory')
        Files.writeString(destination.resolve('file'), 'x')
        assertThatThrownBy { SafePaths.resolve(destination, 'file/x.txt') }.hasMessageContaining('not a plain directory')
    }

    @Test
    void spaceNamesCannotCarryASeparator() {
        ['', ' ', 'a/b', 'a\\b', "a\nb"].each { s -> assertThatThrownBy { SafePaths.checkSpace(s) }.isInstanceOf(IllegalArgumentException) }
        assertThat(SafePaths.checkSpace('files')).isEqualTo('files')
    }

    @Test
    void patternsSelectByPathGlobAndDirectory() {
        KeyPatterns p = KeyPatterns.of(['fixtures/**', 'top.txt', '*.csv', 'docs/', 'img/?.png'])
        ['fixtures/a.json', 'fixtures/x/y/z.bin', 'top.txt', 'r.csv', 'docs/a/b.md', 'img/1.png'].each { assertThat(p.matches(it)).as(it).isTrue() }
        ['fixturesX/a', 'deep/r.csv', 'top.txt.bak', 'img/10.png', 'docs'].each { assertThat(p.matches(it)).as(it).isFalse() }
        assertThat(p.exact()).containsExactly('top.txt')
        assertThat(KeyPatterns.of(['**/b.txt']).matches('b.txt')).isTrue()
        assertThat(KeyPatterns.of(['**/b.txt']).matches('a/c/b.txt')).isTrue()
        // a literal matches only itself, so a remove of a file named with a wildcard removes only that file
        String literal = FileShare.literal('a*b.txt')
        assertThat(KeyPatterns.of([literal]).matches('a*b.txt')).isTrue()
        assertThat(KeyPatterns.of([literal]).matches('axxb.txt')).isFalse()
        assertThat(KeyPatterns.of([literal]).exact()).containsExactly('a*b.txt')
        // a hostile key with a newline is still selected by ** so the fetch refuses it visibly
        assertThat(KeyPatterns.of(['**']).matches("a\nb")).isTrue()
        assertThatThrownBy { KeyPatterns.of(['']) }.isInstanceOf(IllegalArgumentException)
    }

    @Test
    void inspectRefusesLinksOutsidersAndDerivesThePath() {
        Path project = Files.createDirectories(directory.resolve('project'))
        Path file = Files.createDirectories(project.resolve('data')).resolve('report.csv')
        Files.writeString(file, 'a,b\n')
        Inspected inspected = FileShare.inspect(project, file)
        assertThat(inspected.path()).isEqualTo('data/report.csv')
        assertThat(inspected.key('files')).isEqualTo('files/data/report.csv')
        assertThat(inspected.mediaType()).isEqualTo('text/csv')
        assertThat(inspected.size()).isEqualTo(4L)
        Path link = project.resolve('link.csv')
        Files.createSymbolicLink(link, file)
        assertThatThrownBy { FileShare.inspect(project, link) }.hasMessageContaining('symbolic links are not uploaded')
        Path outside = Files.writeString(directory.resolve('outside.txt'), 'x')
        assertThatThrownBy { FileShare.inspect(project, outside) }.hasMessageContaining('inside the project')
        assertThatThrownBy { FileShare.inspect(project, project.resolve('data')) }.hasMessageContaining('regular file')
        Source prefixed = Source.of(project, file, project.resolve('data'), '/reports/1.4.0/')
        assertThat(FileShare.inspect(prefixed).path()).isEqualTo('reports/1.4.0/report.csv')
        assertThat(Source.walk(project, project, null)*.file*.fileName*.toString()).containsExactly('report.csv')
    }
}
