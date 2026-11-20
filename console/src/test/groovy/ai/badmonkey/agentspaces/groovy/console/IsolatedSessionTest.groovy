/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.util.concurrent.*
import static org.assertj.core.api.Assertions.*

class IsolatedSessionTest {
    @Test @Timeout(40L) void scriptsRunOutsideTheEditorAndHardStopSurvivesInfiniteCode(){
        def session=new IsolatedSession()
        try{
            Map first=WorkspaceStore.block('code','pid','[pid: ProcessHandle.current().pid(), answer: 42]')
            Map result=session.evaluate(first).get(15,TimeUnit.SECONDS)
            assertThat(result.pid as long).isNotEqualTo(ProcessHandle.current().pid())
            assertThat(result.answer).isEqualTo(42)
            long pid=session.process.pid()
            def loop=session.evaluate(WorkspaceStore.block('code','loop','while(true) { Thread.onSpinWait() }'))
            long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(5)
            while(session.evaluatingBlock==null&&System.nanoTime()<until)Thread.sleep(10)
            session.interrupt();Thread.sleep(2300)
            assertThat(session.process.alive).isTrue()
            session.stopPeer().get(6,TimeUnit.SECONDS)
            assertThat(ProcessHandle.of(pid).map{it.isAlive()}.orElse(false)).isFalse()
            assertThat(loop.completedExceptionally).isTrue()
            assertThat(session.evaluate(WorkspaceStore.block('code','after','21*2')).get(15,TimeUnit.SECONDS)).isEqualTo(42)
            assertThat(session.process.pid()).isNotEqualTo(pid)
        }finally{session.close()}
    }
    @Test @Timeout(40L) void peerBrowsingFormsAndSnapshotsUseWorkerOwnedTypes(){
        def session=new IsolatedSession()
        try{
            session.start(NotebookTemplates.localConfiguration(),'shop').get(15,TimeUnit.SECONDS)
            def doc=NotebookTemplates.tutorial()
            session.runNotebook(doc.blocks).get(20,TimeUnit.SECONDS)
            assertThat(session.schemas.names()).contains('shop.Product','shop.Shipment')
            def view=new RemoteObservation(session)
            def read=view.read('shop','catalogue',session.schemas.resolve('shop.Product'))
            assertThat(read.entries).hasSize(3)
            Map draft=session.draft('shop','catalogue','shop.Product','{"sku":"tent","name":"Tent","stock":3,"price":99.0}')
            assertThat(session.send(draft).get(10,TimeUnit.SECONDS).kind).isEqualTo('LOCAL_ACCEPTED')
            assertThat(view.read('shop','catalogue',session.schemas.resolve('shop.Product')).entries).hasSize(4)
            Map snapshot=session.capture(doc,[outputs:[:],runs:[:],statuses:[:]])
            assertThat(snapshot.spaces.find{it.space=='catalogue'&&it.type=='shop.Product'}.entries).hasSize(4)
        }finally{session.close()}
    }
    @Test @Timeout(35L) void anUnexpectedWorkerExitFailsPendingWorkAndAllowsFreshEvaluation(){
        def session=new IsolatedSession()
        try{
            assertThatThrownBy{session.evaluate(WorkspaceStore.block('code','exit','System.exit(7)')).get(15,TimeUnit.SECONDS)}.isInstanceOf(Exception)
            assertThat(session.evaluate(WorkspaceStore.block('code','after exit','6*7')).get(15,TimeUnit.SECONDS)).isEqualTo(42)
        }finally{session.close()}
    }

}
