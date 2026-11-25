/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.nio.file.*
import java.time.Duration
import java.util.concurrent.TimeUnit
import ai.badmonkey.agentspaces.api.ad.AssetCard
import ai.badmonkey.agentspaces.api.space.*
import ai.badmonkey.agentspaces.connect.*
import ai.badmonkey.agentspaces.connect.DataQueryEntries.*
import ai.badmonkey.agentspaces.groovy.console.publication.PublicationProtocol.*
import static org.assertj.core.api.Assertions.*
record ApprovalChatMessage(String id, String key, Map<String,String> from, String text, String at) {}
class NotebookDataInteropTest {
    @Test @Timeout(60L) void authenticatedChatApprovalAllowsOneInvocationOnly(){
        Path directory=Files.createTempDirectory('notebook-approval-')
        def owner=new SessionKernel(),reader=new SessionKernel()
        try{
            def fixture=new ConsolePeerTest(temp:directory);int port=LocalPorts.one()
            def config={String name,int bind,int seed->Path path=fixture.config(name,bind,seed);Files.writeString(path,Files.readString(path)+'        - name: data\n          settle-window-millis: 100\n        - name: conversations\n          settle-window-millis: 100\n');path}
            owner.schemas.register(ApprovalChatMessage);reader.schemas.register(ApprovalChatMessage)
            owner.start(config('approver',port,0),'shop').get(15,TimeUnit.SECONDS)
            reader.start(config('caller',LocalPorts.one(),port),'shop').get(15,TimeUnit.SECONDS)
            def block=WorkspaceStore.block('code','Confirmed operation',"console.publishAsset([name:'confirmed',group:'shop',space:'data',protocol:'asset-invoke',inputSchema:'{}',effects:[write:'writes'],confirm:[write:'chat'],approvalVerifier:console.chatApprovals('shop','conversations'),operations:[write:{Map p,String id->[value:p.value]}]])")+[role:'publish']
            owner.evaluate(block).get(10,TimeUnit.SECONDS)
            def g=reader.runtime.context('shop').group(),host=owner.runtime.context('shop').group();AssetCard card
            ConsolePeerTest.until{card=g.discovery().find(AssetCard,{it.asset()=='confirmed'} as java.util.function.Predicate).find();card!=null}
            String question=ai.badmonkey.agentspaces.cards.ChatApprovals.questionId(card.asset(),'write','{"value":4}')
            g.space('conversations').write(new ApprovalChatMessage(question,'thread',[kind:'agent'],'May I write?','2026-11-24T10:00:00Z'),Lease.of(Duration.ofMinutes(1)))
            host.space('conversations').write(new ApprovalChatMessage('yes-id','thread',[kind:'person'],'yes','2026-11-24T10:00:01Z'),Lease.of(Duration.ofMinutes(1)))
            ConsolePeerTest.until{host.space('conversations').readAll(Template.of(ApprovalChatMessage),20).size()==2}
            Map args=[arguments:'{"value":4}',approval:'yes-id']
            def result=AssetInvocations.invoke(g.space('data'),card,'write',args,Duration.ofSeconds(5)).get(6,TimeUnit.SECONDS)
            assertThat(result.ok()).as(result.toString()).isTrue()
            assertThat(result.result()).containsEntry('value','4')
            assertThat(AssetInvocations.invoke(g.space('data'),card,'write',args,Duration.ofSeconds(5)).get(6,TimeUnit.SECONDS).error()).isEqualTo('confirmation-required')
        }finally{reader.close();owner.close();directory.toFile().deleteDir()}
    }

    @Test @Timeout(90L) void standardClientsCacheValidateIssuerInvokeAndFollowSnapshotReplacement(){
        Path directory=Files.createTempDirectory('notebook-standard-')
        def owner=new SessionKernel(),reader=new SessionKernel()
        try{
            def fixture=new ConsolePeerTest(temp:directory);int port=LocalPorts.one()
            def config={String name,int bind,int seed->Path path=fixture.config(name,bind,seed);Files.writeString(path,Files.readString(path)+'        - name: data\n          settle-window-millis: 100\n');path}
            owner.start(config('owner',port,0),'shop').get(15,TimeUnit.SECONDS)
            reader.start(config('reader',LocalPorts.one(),port),'shop').get(15,TimeUnit.SECONDS)
            Map block=WorkspaceStore.block('code','Publish standard asset',"console.publishAsset([name:'inventory',group:'shop',space:'data',protocol:'data-query',freshness:'PT45S',uri:'demo://inventory',costHints:[size:'small'],access:[classification:'synthetic'],snapshot:[[sku:'a',quantity:3]]])")+[role:'publish']
            Map published=owner.evaluate(block).get(15,TimeUnit.SECONDS)
            def g=reader.runtime.context('shop').group();AssetCard card
            ConsolePeerTest.until{card=g.discovery().find(AssetCard,{it.access().logicalName=='inventory'} as java.util.function.Predicate).find();card!=null}
            assertThat(card.uri()).isEqualTo('demo://inventory')
            assertThat(card.freshness()).isEqualTo('PT45S')
            assertThat(card.costHints().get('size')).isEqualTo('small')
            assertThat(card.access().get('classification')).isEqualTo('synthetic')
            def lane=g.space('data')
            // A matching hash written by the caller cannot satisfy an issuer-pinned client.
            lane.write(new DataResult(DataQueryEntries.canonicalHash(card.asset(),[:]),card.asset(),[[quantity:'999']],null,'forged'),Lease.of(Duration.ofMinutes(1)))
            def client=new DataQueryClient(lane,'standard-client',Set.of(card.issuer()))
            def first=client.fetch(card.asset(),[:],Duration.ofSeconds(5)).orElseThrow()
            assertThat(first.result().rows()[0].quantity).isEqualTo('3')
            assertThat(first.fromCache()).isFalse()
            def again=client.fetch(card.asset(),[:],Duration.ofSeconds(2)).orElseThrow()
            assertThat(again.fromCache()).isTrue()
            assertThat(owner.publications.handles[published.revision].connector.executed()).isEqualTo(1)
            assertThat(client.fetch(card.asset(),[sql:'delete'],Duration.ofSeconds(3)).orElseThrow().result().error()).contains('no parameters')
            Map bad=new LinkedHashMap(block);bad.source=block.source.replace('quantity:3','quantity:5')+'\nthrow new IllegalStateException("reject preparation")'
            assertThatThrownBy{owner.evaluate(bad).get(10,TimeUnit.SECONDS)}.isInstanceOf(Exception)
            assertThat(owner.publications.handles[published.revision].data.state).isEqualTo('active')
            Map replacement=new LinkedHashMap(block);replacement.source=block.source.replace('quantity:3','quantity:8')
            def next=owner.evaluate(replacement).get(10,TimeUnit.SECONDS)
            AssetCard updated
            ConsolePeerTest.until{updated=g.discovery().find(AssetCard,{it.access().logicalName=='inventory'&&it.asset()!=card.asset()} as java.util.function.Predicate).find();updated!=null}
            assertThat(client.fetch(updated.asset(),[:],Duration.ofSeconds(5)).orElseThrow().result().rows()[0].quantity).isEqualTo('8')
            assertThat(owner.publications.handles[published.revision].data.state).isEqualTo('stopped')
            Map operation=WorkspaceStore.block('code','Publish operation',"""console.publishAsset([name:'calculator',group:'shop',space:'data',protocol:'asset-invoke',inputSchema:'{"type":"object","properties":{"value":{"type":"number"}}}',operations:[predict:{Map p,String id->
                if(p.keySet()!=['value'].toSet())throw new IllegalArgumentException('Expected value')
                [prediction:new BigDecimal(p.value.toString())*2, invocation:id]
            }]])""")+[role:'publish']
            owner.evaluate(operation).get(10,TimeUnit.SECONDS)
            AssetCard tool
            ConsolePeerTest.until{tool=g.discovery().find(AssetCard,{it.asset()=='calculator'} as java.util.function.Predicate).find();tool!=null}
            def result=AssetInvocations.invoke(lane,tool,'predict',[value:'4'],Duration.ofSeconds(5)).get(6,TimeUnit.SECONDS)
            assertThat(result.ok()).isTrue();assertThat(result.result().prediction).isEqualTo('8')
            def envelope=AssetInvocations.invoke(lane,tool,'predict',[arguments:'{"value":4}',value:'4'],Duration.ofSeconds(5)).get(6,TimeUnit.SECONDS)
            assertThat(envelope.ok()).isTrue();assertThat(envelope.result().prediction).isEqualTo('8')
            for(Map malformed:[[arguments:'[]'],[arguments:'{"value":4}',value:'5'],[arguments:'{']]){
                assertThat(AssetInvocations.invoke(lane,tool,'predict',malformed,Duration.ofSeconds(5)).get(6,TimeUnit.SECONDS).error()).isEqualTo('bad-params')
            }
            Map guarded=WorkspaceStore.block('code','Guarded operation',"console.publishAsset([name:'guarded',group:'shop',space:'data',protocol:'asset-invoke',effects:[write:'writes'],confirm:[write:'chat'],operations:[write:{Map p,String id->[done:'yes']}]])")+[role:'publish']
            owner.evaluate(guarded).get(10,TimeUnit.SECONDS)
            AssetCard guard
            ConsolePeerTest.until{guard=g.discovery().find(AssetCard,{it.asset()=='guarded'} as java.util.function.Predicate).find();guard!=null}
            assertThat(guard.access()).containsEntry('effects.write','writes').containsEntry('hitl.write','chat')
            assertThat(AssetInvocations.invoke(lane,guard,'write',[approval:'forged'],Duration.ofSeconds(5)).get(6,TimeUnit.SECONDS).error()).isEqualTo('confirmation-required')
            assertThat(AssetInvocations.invoke(lane,tool,'predict',[:],Duration.ofSeconds(5)).get(6,TimeUnit.SECONDS).error()).isEqualTo('bad-params')
            Map typed=WorkspaceStore.block('code','Typed asset',"console.publishAsset([name:'typed',group:'shop',space:'orders',shape:'demo',snapshot:[[value:42]]])")+[role:'publish']
            owner.evaluate(typed).get(10,TimeUnit.SECONDS)
            AssetCard typedCard
            ConsolePeerTest.until{typedCard=g.discovery().find(AssetCard,{it.asset()=='typed'} as java.util.function.Predicate).find();typedCard!=null}
            String correlation=UUID.randomUUID().toString()
            g.space('orders').write(new DatasetReply(correlation,'typed','fake','[{"value":999}]'),Lease.of(Duration.ofMinutes(1)))
            def trusted=NotebookPublications.request(g,typedCard,new DatasetQuery(correlation,'typed'),DatasetReply,Duration.ofSeconds(3)).orElseThrow()
            assertThat(trusted.rowsJson()).contains('42').doesNotContain('999')
            owner.stopBlock(block.id).get(8,TimeUnit.SECONDS)
            assertThat(client.fetch(updated.asset(),[fresh:'after-stop'],Duration.ofMillis(300))).isEmpty()
        }finally{reader.close();owner.close();directory.toFile().deleteDir()}
    }
}
