/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console
import ai.badmonkey.agentspaces.api.ad.AgentCard
import ai.badmonkey.agentspaces.api.space.Lease
import java.time.Duration
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import static org.assertj.core.api.Assertions.*
record AlignmentInput(String requestId,int amount) {}
record AlignmentOutput(String requestId,int doubled) {}
class CardActionsInteropTest {
    static volatile java.util.concurrent.CountDownLatch claimed
    @Test @Timeout(50L) void declaredActionUsesLocalTypesAndAcceptsOnlyTheAdvertisedIssuer(){
        def directory=Files.createTempDirectory('card-action-')
        def owner=new SessionKernel(),reader=new SessionKernel()
        try{
            def fixture=new ConsolePeerTest(temp:directory);int port=LocalPorts.one()
            owner.start(fixture.config('owner',port),'shop').get(15,TimeUnit.SECONDS)
            reader.start(fixture.config('reader',LocalPorts.one(),port),'shop').get(15,TimeUnit.SECONDS)
            claimed=new java.util.concurrent.CountDownLatch(1)
            def source='''import ai.badmonkey.agentspaces.groovy.console.AlignmentInput
import ai.badmonkey.agentspaces.groovy.console.AlignmentOutput
def service=group('shop').bind(agent('alignment-service'){
    take(AlignmentInput,space:'orders',returns:AlignmentOutput){r->ai.badmonkey.agentspaces.groovy.console.CardActionsInteropTest.claimed.countDown();Thread.sleep(250);new AlignmentOutput(r.requestId(),r.amount()*2)}
})
console.publishAgent([name:'alignment',group:'shop',binding:service])'''
            owner.evaluate(WorkspaceStore.block('code','Publish action',source)+[role:'publish']).get(15,TimeUnit.SECONDS)
            def group=reader.runtime.context('shop').group();AgentCard card
            ConsolePeerTest.until{card=group.discovery().find(AgentCard,{it.agent().localName()=='alignment-service'} as java.util.function.Predicate).find();card!=null}
            String action=card.actions().find{it.kind()=='take'}.name()
            def input=new AlignmentInput(UUID.randomUUID().toString(),7)
            def forged=new java.util.concurrent.atomic.AtomicBoolean()
            def forgery=Thread.ofVirtual().start{
                assert claimed.await(5,TimeUnit.SECONDS)
                group.space('orders').write(new AlignmentOutput(input.requestId(),999),Lease.of(Duration.ofMinutes(1)));forged.set(true)
            }
            def result=NotebookPublications.invokeAgentAction(group,card,action,input,AlignmentOutput,Duration.ofSeconds(5)).orElseThrow()
            forgery.join();assertThat(forged.get()).isTrue()
            assertThat(result.doubled()).isEqualTo(14)
            def threaded=card.withThreads([new ai.badmonkey.agentspaces.api.ad.ChatThread('conversations','main','tree')])
            assertThat(ObservationAdapter.cardRow('shop',threaded,SnapshotValues.budget()).spaces).contains('conversations')
            assertThatThrownBy{NotebookPublications.invokeAgentAction(group,card,'missing',input,AlignmentOutput,Duration.ofSeconds(1))}.hasMessageContaining('invocable')
            def observations=new ObservationAdapter(reader.runtime)
            try{
                Map row=observations.resolveCard([group:'shop',id:card.id(),issuer:card.issuer().value()])
                assertThat(row.observation).contains('admission not asserted')
                assertThat(row.expiresAt).isNotBlank()
                assertThatThrownBy{observations.resolveCard([group:'shop',id:card.id(),issuer:'forged'])}.hasMessageContaining('no longer advertised')
            }finally{observations.close()}
        }finally{reader.close();owner.close();directory.toFile().deleteDir()}
    }
}
