/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.io.TempDir
import ai.badmonkey.agentspaces.groovy.console.files.SharedFile
import ai.badmonkey.agentspaces.api.space.Template
import java.nio.file.*
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*

/**
 * GP-L-06: the shared-files panel's Download and Remove from space, in the notebook peer and through the isolated
 * worker's downloadFiles and removeFiles operations, over the Groovy library's file API (GP-L-05).
 */
class SharedFilesActionsTest {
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
      founding: console-shared-files-test
      seeds: ${seed?"['127.0.0.1:$seed']":'[]'}
      spaces:
        - name: files
""");yaml
    }
    Path file(String path,String text){Path f=directory.resolve(path);Files.createDirectories(f.parent);Files.writeString(f,text)}
    static List<String> keys(List<Map> rows){rows.findAll{it.space=='files'}*.key}

    @Test @Timeout(90L) void theNotebookPeerDownloadsAndRemovesSharedFiles(){
        def writer=new SessionKernel(),reader=new SessionKernel()
        try{
            int port=ConsolePeerTest.port()
            writer.start(config('writer',port),'shop').get(15,TimeUnit.SECONDS)
            reader.start(config('reader',ConsolePeerTest.port(),port),'shop').get(15,TimeUnit.SECONDS)
            Path csv=file('data/report.csv','name,value\na,42\n'),notes=file('data/notes.md','# notes\n')
            Map first=FileShareService.publish(writer,directory,csv,'shop','files'),second=FileShareService.publish(writer,directory,notes,'shop','files')
            assertThat(first.entryId).isNotNull()
            ConsolePeerTest.until{keys(FileShareService.list(reader)).containsAll([first.key,second.key])}

            Path folder=directory.resolve('downloads')
            Map downloaded=FileShareService.download(reader,'shop','files',[first.key,second.key],folder)
            assertThat(downloaded.written).containsExactlyInAnyOrder(first.key,second.key)
            assertThat(downloaded.refused).isEmpty()
            assertThat(Files.readString(folder.resolve('data/report.csv'))).isEqualTo(Files.readString(csv))
            assertThat(Files.readString(folder.resolve('data/notes.md'))).isEqualTo(Files.readString(notes))
            Map again=FileShareService.download(reader,'shop','files',[first.key],folder)
            assertThat(again.written).isEmpty();assertThat(again.unchanged).containsExactly(first.key)
            // a local file that differs is kept, and the refusal says why
            Files.writeString(folder.resolve('data/report.csv'),'mine')
            Map kept=FileShareService.download(reader,'shop','files',[first.key],folder)
            assertThat(kept.refused*.key).containsExactly(first.key)
            assertThat(Files.readString(folder.resolve('data/report.csv'))).isEqualTo('mine')
            assertThat(SharedFilesPanel.downloaded(kept)).contains('Downloaded 0 file(s)').contains('1 not written').contains('overwrite is off')

            // only keys under the selected space
            assertThatThrownBy{FileShareService.remove(writer,'shop','files',['other/data/report.csv'])}.hasMessageContaining('is not a file of space files')
            Map removed=FileShareService.remove(writer,'shop','files',[first.key])
            assertThat(removed.removed).containsExactly(first.key)
            assertThat(removed.noticesCancelled).isEqualTo(1)
            assertThat(keys(FileShareService.list(writer))).containsExactly(second.key)
            ConsolePeerTest.until{keys(FileShareService.list(reader))==[second.key]}
            ConsolePeerTest.until{reader.runtime.context('shop').group().space('files').readAll(Template.of(SharedFile),10)*.key()==[second.key]}
        }finally{reader.close();writer.close()}
    }

    @Test @Timeout(120L) void theIsolatedWorkerSharesListsDownloadsAndRemoves(){
        def worker=new IsolatedSession(),reader=new SessionKernel()
        try{
            int port=ConsolePeerTest.port()
            worker.start(config('worker',port),'shop').get(30,TimeUnit.SECONDS)
            reader.start(config('reader',ConsolePeerTest.port(),port),'shop').get(15,TimeUnit.SECONDS)
            Path csv=file('work/report.csv','sku,stock\ntent,3\n')
            Map receipt=worker.request('shareFile',[project:directory.toString(),file:csv.toString(),group:'shop',space:'files',generation:worker.workerGeneration]).get(30,TimeUnit.SECONDS) as Map
            assertThat(receipt.key).isEqualTo('files/work/report.csv')
            assertThat(receipt.type).isEqualTo(SharedFile.name)
            assertThat(keys(worker.request('sharedFiles').get(30,TimeUnit.SECONDS) as List<Map>)).contains(receipt.key)

            // the reader fetches what the worker shared, and the worker fetches what the reader shared
            ConsolePeerTest.until{keys(FileShareService.list(reader)).contains(receipt.key)}
            assertThat(FileShareService.download(reader,'shop','files',[receipt.key],directory.resolve('reader-downloads')).written).containsExactly(receipt.key)
            assertThat(Files.readString(directory.resolve('reader-downloads/work/report.csv'))).isEqualTo(Files.readString(csv))
            Path notes=file('back/notes.txt','from the reader')
            Map back=FileShareService.publish(reader,directory,notes,'shop','files')
            ConsolePeerTest.until{keys(worker.request('sharedFiles').get(30,TimeUnit.SECONDS) as List<Map>).contains(back.key)}
            Path folder=directory.resolve('worker-downloads')
            Map fetched=worker.request('downloadFiles',[group:'shop',space:'files',keys:[back.key],folder:folder.toString(),generation:worker.workerGeneration]).get(60,TimeUnit.SECONDS) as Map
            assertThat(fetched.written).containsExactly(back.key)
            assertThat(Files.readString(folder.resolve('back/notes.txt'))).isEqualTo('from the reader')

            Map removed=worker.request('removeFiles',[group:'shop',space:'files',keys:[receipt.key],generation:worker.workerGeneration]).get(30,TimeUnit.SECONDS) as Map
            assertThat(removed.removed).containsExactly(receipt.key)
            assertThat(removed.noticesCancelled).isEqualTo(1)
            assertThat(keys(worker.request('sharedFiles').get(30,TimeUnit.SECONDS) as List<Map>)).doesNotContain(receipt.key).contains(back.key)
            ConsolePeerTest.until{!keys(FileShareService.list(reader)).contains(receipt.key)}
            // a stale generation is refused
            assertThatThrownBy{worker.request('removeFiles',[group:'shop',space:'files',keys:[back.key],generation:-1]).get(30,TimeUnit.SECONDS)}.hasMessageContaining('Peer changed')
        }finally{reader.close();worker.close()}
    }
}
