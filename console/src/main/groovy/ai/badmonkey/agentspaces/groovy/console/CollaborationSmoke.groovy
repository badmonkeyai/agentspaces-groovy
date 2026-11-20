/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import java.nio.file.Path
import java.util.concurrent.TimeUnit

/** Native-launcher qualification: host and guest use the shipped runtime in separate processes. */
class CollaborationSmoke {
    static void waitUntil(Closure condition){
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(15)
        while(!condition()){if(System.nanoTime()>=deadline)throw new IllegalStateException('Packaged collaboration replication timed out');Thread.sleep(50)}
    }
    static void host(){
        def session=CollaborationSession.host('Packaged host')
        Process guest
        def data=new IsolatedSession()
        try{
            Map doc=WorkspaceStore.empty();doc.blocks[0].source='42';session.publish(doc,doc.blocks[0].id,'');session.send('packaged-host-message')
            data.start(NotebookNetworks.workspace(session),'workspace').get(20,TimeUnit.SECONDS)
            session.network(doc.id as String,data.request('notebookNetwork',[defaultGroup:'workspace']).get(10,TimeUnit.SECONDS) as Map)
            data.evaluate(WorkspaceStore.block('code','Owner data',"space('data').write('packaged-owner-value', Lease.of(Duration.ofMinutes(2)))")).get(10,TimeUnit.SECONDS)
            String java=Path.of(System.getProperty('java.home'),'bin',System.getProperty('os.name').startsWith('Windows')?'java.exe':'java').toString()
            guest=new ProcessBuilder(java,'-cp',System.getProperty('java.class.path'),FleetConsoleLauncher.name,'--check-share-guest',session.beaconUrl).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.INHERIT).start()
            Set handled=[] as Set
            waitUntil{
                Map view=session.poll()
                view.edits.each{edit->
                    if(!handled.add(edit.request))return
                    if(edit.baseHash!=CollaborationSession.documentHash(doc))throw new IllegalStateException('Packaged edit has a stale base')
                    doc=edit.document;session.publish(doc,doc.blocks.last().id,'');session.decide(edit,'accepted',edit.hash as String)
                }
                view.chat.any{it.text=='packaged-guest-message'}&&doc.blocks.any{it.source=='packaged shared edit'}&&data.evaluate(WorkspaceStore.block('code','Check guest data',"space('data').readAll(Template.of(String),20)")).get(10,TimeUnit.SECONDS).contains('packaged-guest-value')
            }
            if(!guest.waitFor(20,TimeUnit.SECONDS)||guest.exitValue()!=0)throw new IllegalStateException('Packaged collaboration guest failed')
            println 'Bundled collaboration verified in separate JVMs: beacon URL join, TCP membership, bidirectional chat, complete notebook source, selected-cell presence, an accepted guest edit round trip, and isolated execution exchanging shared workspace data.'
        }finally{guest?.destroyForcibly();data.close();session.close()}
    }
    static void guest(String url){
        def session=CollaborationSession.join('Packaged guest',url)
        def data=new IsolatedSession()
        try{
            waitUntil{Map view=session.poll();view.chat.any{it.text=='packaged-host-message'}&&view.notebooks.any{it.document.blocks[0].source=='42'}&&view.presence.any{it.selected}}
            Map source=session.poll().notebooks[0]
            Map edit=CollaborationSession.sourceOnly(source.document);edit.blocks.add(WorkspaceStore.block('code','Guest edit','packaged shared edit'))
            String request=session.requestEdit(source.issuer as String,edit,source.hash as String)
            waitUntil{Map view=session.poll();view.notebooks.any{it.document.blocks.any{it.source=='packaged shared edit'}}&&view.decisions.any{it.request==request&&it.status=='accepted'}}
            session.finishEdit(request)
            waitUntil{!session.poll().networks.empty}
            Map network=session.poll().networks[0].descriptor
            data.start(NotebookNetworks.write(NotebookNetworks.configuration(network,'127.0.0.1')),network.defaultGroup as String).get(20,TimeUnit.SECONDS)
            data.request('awaitNotebookNetwork',[network:network]).get(15,TimeUnit.SECONDS)
            waitUntil{data.evaluate(WorkspaceStore.block('code','Read owner data',"space('data').readAll(Template.of(String),20)")).get(10,TimeUnit.SECONDS).contains('packaged-owner-value')}
            data.evaluate(WorkspaceStore.block('code','Write guest data',"space('data').write('packaged-guest-value', Lease.of(Duration.ofMinutes(2)))")).get(10,TimeUnit.SECONDS)
            session.send('packaged-guest-message')
            // Let the host observe the write before this peer shuts down.
            Thread.sleep(300)
        }finally{data.close();session.close()}
    }
}
