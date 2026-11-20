/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.*
import static org.assertj.core.api.Assertions.*
class ProjectDirectoriesTest {
    @TempDir Path directory
    @Test void finderRootUsesNotebookThenRememberedProjectThenEnvironmentThenHome(){
        Path notebook=Files.createDirectory(directory.resolve('notebook')),remembered=Files.createDirectory(directory.resolve('remembered')),environment=Files.createDirectory(directory.resolve('environment'))
        Path root=directory.root
        assertThat(ProjectDirectories.choose(root,notebook,remembered,environment,directory,true)).isEqualTo(notebook)
        assertThat(ProjectDirectories.choose(root,null,remembered,environment,directory,true)).isEqualTo(remembered)
        assertThat(ProjectDirectories.choose(root,null,directory.resolve('missing'),environment,directory,true)).isEqualTo(environment)
        assertThat(ProjectDirectories.choose(root,null,null,root,directory,true)).isEqualTo(directory)
    }
    @Test void remembersTheSelectedFolderWithoutLeavingPartialState(){
        Path selected=Files.createDirectory(directory.resolve('selected')),state=directory.resolve('state/project-directory.txt')
        ProjectDirectories.remember(selected,state)
        assertThat(Files.readString(state)).isEqualTo(selected.toRealPath().toString())
        ProjectDirectories.remember(directory,state)
        assertThat(Files.readString(state)).isEqualTo(directory.toRealPath().toString())
        Files.list(state.parent).withCloseable{assertThat(it.toList()).containsExactly(state)}
    }
    @Test void realWorkingDirectoriesRemainAuthoritativeAndAppInternalsAreIgnored(){
        Path notebook=Files.createDirectory(directory.resolve('notebook'))
        assertThat(ProjectDirectories.choose(directory,notebook,null,null,directory,false)).isEqualTo(directory)
        assertThat(ProjectDirectories.choose(directory.root,null,null,null,directory,false)).isEqualTo(directory.root)
        Path internal=Files.createDirectories(directory.resolve('Console.app/Contents/app'))
        assertThat(ProjectDirectories.choose(internal,null,internal,internal,directory,true)).isEqualTo(directory)
    }
}
