/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import java.nio.file.Path
import java.util.concurrent.*
import static org.assertj.core.api.Assertions.*

@EnabledIfSystemProperty(named='console.desktop',matches='true')
class MultiInstanceDesktopTest {
    static class Instance implements AutoCloseable {
        final Process process
        final BufferedWriter input
        final BlockingQueue<Map> replies=new LinkedBlockingQueue<>()
        Instance(){
            process=new ProcessBuilder(Path.of(System.getProperty('java.home'),'bin','java').toString(),'-cp',System.getProperty('java.class.path'),MultiInstanceConsoleProbe.name).redirectError(ProcessBuilder.Redirect.DISCARD).start()
            input=process.outputWriter()
            Thread.ofVirtual().start{process.inputReader().eachLine{line->if(line.startsWith('CONSOLE_PROBE '))replies.offer(WorkspaceStore.JSON.readValue(line.substring(14),Map))}}
        }
        Map call(String action,Map args=[:]){
            input.write(WorkspaceStore.JSON.writeValueAsString(args+[action:action]));input.newLine();input.flush()
            Map reply=replies.poll(25,TimeUnit.SECONDS)
            assertThat(reply).as('child JVM reply for '+action).isNotNull()
            assertThat(reply).doesNotContainKey('error');reply
        }
        @Override void close(){try{if(process.alive)call('close')}finally{process.destroy();if(!process.waitFor(3,TimeUnit.SECONDS))process.destroyForcibly()}}
    }
    @Test @Timeout(100L) void zeroTabGuestEditsTheSameDocumentAcrossSeparateApplicationProcesses(){
        Instance owner,guest
        try{
            owner=new Instance();guest=new Instance()
            Map hosted=owner.call('host',[nickname:'Owner']);owner.call('publish')
            guest.call('blank');ConsolePeerTest.until{guest.call('info').notebookCount==0}
            guest.call('join',[nickname:'Guest',url:hosted.beacon])
            ConsolePeerTest.until{guest.call('info').uiSources>0}
            assertThat(guest.call('info').chatVisible).isEqualTo(true)
            guest.call('editShared');guest.call('modify',[add:true,source:'guestUnsaved = 42'])
            ConsolePeerTest.until{owner.call('info').documents.any{it.blocks.any{it.source=='guestUnsaved = 42'}}}
            owner.call('modify',[source:'ownerUnsaved = 43'])
            ConsolePeerTest.until{guest.call('info').documents.any{it.blocks[0].source=='ownerUnsaved = 43'}}
            assertThat(owner.call('info').applicationProcesses).isEqualTo(1)
            assertThat(guest.call('info').applicationProcesses).isEqualTo(1)
        }finally{guest?.close();owner?.close()}
    }
    @Test @Timeout(100L) void independentProcessesOwnTheirDialogsPortsAndSharesAndJoinOnlyExplicitly(){
        Instance alice,bob
        try{
            alice=new Instance();bob=new Instance()
            def first=alice,second=bob
            def hostingA=CompletableFuture.supplyAsync{first.call('host',[nickname:'Alice'])}
            def hostingB=CompletableFuture.supplyAsync{second.call('host',[nickname:'Bob'])}
            Map a=hostingA.get(30,TimeUnit.SECONDS),b=hostingB.get(30,TimeUnit.SECONDS)
            def ports=[(a.bind as String).tokenize(':').last() as int,(b.bind as String).tokenize(':').last() as int,URI.create(a.beacon as String).port,URI.create(b.beacon as String).port]
            assertThat(ports.toSet()).hasSize(4);assertThat(ports.every{it>0}).isTrue()
            ['pid','window','dialog','bind','beacon','peer','group'].each{field->assertThat(a[field]).as(field).isNotEqualTo(b[field])}
            assertThat(a.owner).isEqualTo(true);assertThat(b.owner).isEqualTo(true)
            assertThat(alice.call('reopen').showing).isEqualTo(true)
            assertThat(bob.call('reopen').showing).isEqualTo(true)
            alice.call('send',[text:'Only Alice’s share'])
            assertThat(bob.call('info').chat).isEmpty()
            bob.call('leave');b=bob.call('join',[nickname:'Bob',url:a.beacon])
            assertThat(b.group).isEqualTo(a.group);assertThat(b.peer).isNotEqualTo(a.peer)
            ConsolePeerTest.until{bob.call('info').chat.any{it.text=='Only Alice’s share'}}
            bob.call('send',[text:'Joined from another process'])
            ConsolePeerTest.until{alice.call('info').chat.any{it.text=='Joined from another process'}}
            assertThat(alice.call('reopen').owner).isEqualTo(true)
            assertThat(bob.call('reopen').owner).isEqualTo(true)
        }finally{bob?.close();alice?.close()}
    }
}
