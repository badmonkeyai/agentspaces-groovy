/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.io.TempDir
import ai.badmonkey.agentspaces.groovy.console.files.SharedFile
import ai.badmonkey.agentspaces.api.space.Template
import ai.badmonkey.agentspaces.pdt.blob.PBlob
import java.nio.file.*
import java.time.Duration
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*

class ProjectFilesTest {
    @TempDir Path directory
    Path config(String name,int port,int seed=0){
        Path yaml=directory.resolve(name+'.yaml')
        Files.writeString(yaml,"""agentspaces:
  bind: 127.0.0.1:$port
  tick-millis: 100
  security:
    profile: dev-local
  content:
    enabled: true
    store:
      backends: [memory]
  pdt:
    enabled: true
    store:
      kind: memory
  groups:
    - name: shop
      founding: console-files-test
      seeds: ${seed?"['127.0.0.1:$seed']":'[]'}
      spaces:
        - name: files
""");yaml
    }
    @Test @Timeout(60L) void publishesAKeyedFileAndAnotherPeerFetchesItsBytes(){
        def writer=new SessionKernel(),reader=new SessionKernel()
        try{
            int port=ConsolePeerTest.port()
            writer.start(config('writer',port),'shop').get(15,TimeUnit.SECONDS)
            reader.start(config('reader',ConsolePeerTest.port(),port),'shop').get(15,TimeUnit.SECONDS)
            Files.createDirectories(directory.resolve('data'));Path file=directory.resolve('data/report.csv');Files.writeString(file,'name,value\na,42\n')
            Map receipt=FileShareService.publish(writer,directory,file,'shop','files')
            assertThat(receipt.key).isEqualTo('files/data/report.csv')
            ConsolePeerTest.until{!reader.runtime.context('shop').group().space('files').readAll(Template.of(SharedFile),10).empty}
            def remote=reader.runtime.context('shop').requiredPdt().treeRef('file-share')
            ConsolePeerTest.until{remote.deref().get(receipt.key).present}
            def entry=remote.deref().get(receipt.key).get()
            def fetch=reader.runtime.context('shop').content().get().fetchTree(entry.root())
            assertThat(fetch.await(Duration.ofSeconds(15))).isTrue()
            assertThat(new String(PBlob.load(reader.runtime.context('shop').requiredPdt().treeStore().store(),entry.root()).bytes(),'UTF-8')).isEqualTo(Files.readString(file))
            assertThat(FileShareService.list(writer)*.key).contains(receipt.key)
            Files.writeString(file,'updated');Map changed=FileShareService.publish(writer,directory,file,'shop','files')
            assertThat(changed.root).isNotEqualTo(receipt.root)
            assertThat(writer.runtime.context('shop').requiredPdt().treeRef('file-share').deref().count()).isEqualTo(1L)
        }finally{reader.close();writer.close()}
    }
    @Test void opensCreatesAndSavesNotebooksAndGroovyWithoutExecution(){
        Path json=directory.resolve('new.agconsole.json'),script=directory.resolve('new.groovy')
        Map doc=NotebookFiles.open(json);assertThat(Files.exists(json)).isFalse()
        new WorkspaceStore().save(json,doc);assertThat(NotebookFiles.open(json).id).isEqualTo(doc.id)
        doc=NotebookFiles.open(script);assertThat(doc.layout.mode).isEqualTo('simple')
        new WorkspaceStore().saveText(script,"println 'source only'")
        assertThat(NotebookFiles.open(script).blocks[0].source).contains('source only')
        Path outside=Files.createTempFile('outside-project-','.txt')
        try{assertThatThrownBy{FileShareService.inspect(directory,outside)}.hasMessageContaining('inside the project')}finally{Files.deleteIfExists(outside)}
    }
    @Test void kismetHandoffUsesTheCurrentDocumentFormatAndCompilesWithoutRunning(){
        Path file=Path.of('../../enterprise-platform/examples-enterprise/kismet-watch/groovy-console/kismet-watch.agconsole.json').toAbsolutePath().normalize()
        org.junit.jupiter.api.Assumptions.assumeTrue(Files.exists(file),'Enterprise Kismet handoff is an optional sibling checkout')
        Map doc=NotebookFiles.open(file)
        assertThat(doc.session.configRef).isEqualTo('kismet-watch.yaml')
        PeerConfiguration.validate(PeerConfiguration.load(file.parent.resolve(doc.session.configRef as String)))
        def configuration=ai.badmonkey.agentspaces.groovy.FleetShell.compilerConfiguration()
        def loader=new GroovyClassLoader(getClass().classLoader,configuration)
        try{doc.blocks.findAll{it.kind=='code'}.each{loader.parseClass(it.source as String)}}finally{loader.close()}
    }
}
