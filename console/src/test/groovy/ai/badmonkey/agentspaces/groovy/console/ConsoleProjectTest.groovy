/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import java.nio.file.*
import java.util.zip.*
import static org.assertj.core.api.Assertions.*
class ConsoleProjectTest {
    @Test void portableArchiveRestoresSourcesAssetsAndChapterOrder(){
        Path root=Files.createTempDirectory('project-test-')
        try{
            Files.writeString(root.resolve('feed.csv'),'sku,quantity\nx,3\n')
            Map project=[projectVersion:1,workspaceLocation:'.',notebooks:['operations','data','ml'].collect{[document:ReadinessNotebooks.document(it)]},files:['feed.csv'],collaboration:[nickname:'Alice',beaconUrl:'http://localhost:9999/beacon']]
            project.notebooks[0].configuration=PeerConfiguration.load(Path.of('..','examples','readiness','operations.yaml'))
            ConsoleProject.write(root.resolve('project.json'),project)
            ConsoleProject.zip(root.resolve('bundle.zip'),project,root)
            Path manifest=ConsoleProject.unzip(root.resolve('bundle.zip'),root.resolve('imported'))
            Map loaded=ConsoleProject.read(manifest)
            assertThat(loaded.manifest.notebooks*.document*.title).containsExactly('Readiness · operations','Readiness · data','Readiness · ml')
            assertThat(Files.readString(loaded.root.resolve('feed.csv'))).contains('x,3')
            assertThat(loaded.manifest.notebooks[0].configuration.agentspaces.groups[0].name).isEqualTo('readiness')
            assertThat(loaded.manifest.collaboration.nickname).isEqualTo('Alice')
            List snapshots=project.notebooks.collect{[document:it.document,display:[:],spaces:[],events:[],bindings:[:]]}
            String html=new NotebookHtmlExporter().exportAll(snapshots,'Readiness fleet')
            assertThat(html.indexOf('id="chapter-0"')).isLessThan(html.indexOf('id="chapter-1"'))
            assertThat(html.indexOf('id="chapter-1"')).isLessThan(html.indexOf('id="chapter-2"'))
            assertThat(html).contains('id="chapter-0-cell-0"','id="chapter-1-cell-0"','id="chapter-2-cell-0"','tok-keyword')
            Files.writeString(Path.of('/tmp/readiness-project-presentation.html'),html)
        }finally{Files.walk(root).withCloseable{it.sorted(Comparator.reverseOrder()).forEach{Files.deleteIfExists(it)}}}
    }
    @Test void maliciousArchiveCannotEscapeOrReplaceAnExistingProject(){
        Path root=Files.createTempDirectory('project-zip-test-')
        try{
            Path zip=root.resolve('bad.zip')
            new ZipOutputStream(Files.newOutputStream(zip)).withCloseable{out->out.putNextEntry(new ZipEntry('../escape'));out.write('bad'.bytes);out.closeEntry()}
            assertThatThrownBy{ConsoleProject.unzip(zip,root.resolve('new'))}.hasMessageContaining('escapes workspace')
            assertThat(Files.exists(root.resolve('escape'))).isFalse()
            assertThat(Files.exists(root.resolve('new'))).isFalse()
            assertThatThrownBy{ConsoleProject.unzip(zip,root)}.hasMessageContaining('new folder')
            Files.createSymbolicLink(root.resolve('linked'),root.parent)
            assertThatThrownBy{ConsoleProject.resolve(root,'linked/out')}.hasMessageContaining('symlinks')
        }finally{Files.walk(root).withCloseable{it.sorted(Comparator.reverseOrder()).forEach{Files.deleteIfExists(it)}}}
    }
}
