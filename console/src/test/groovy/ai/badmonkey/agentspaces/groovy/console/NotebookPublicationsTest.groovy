/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.time.Duration
import java.util.concurrent.TimeUnit
import java.nio.file.*
import ai.badmonkey.agentspaces.api.ad.*
import ai.badmonkey.agentspaces.groovy.console.publication.PublicationProtocol.*
import static org.assertj.core.api.Assertions.*
class NotebookPublicationsTest {
    Map publish(String source){WorkspaceStore.block('code','Publish',source)+[role:'publish']}
    @Test @Timeout(80L) void assetReplacementIsStagedAndRemoteRequestsUseTheAdvertisedRevision(){
        Path directory=Files.createTempDirectory('publication-test-')
        def owner=new SessionKernel(),reader=new SessionKernel()
        try{
            def fixture=new ConsolePeerTest(temp:directory);int port=LocalPorts.one()
            owner.start(fixture.config('owner',port),'shop').get(10,TimeUnit.SECONDS)
            reader.start(fixture.config('reader',LocalPorts.one(),port),'shop').get(10,TimeUnit.SECONDS)
            Map block=publish("console.publishAsset([name:'inventory',group:'shop',space:'orders',shape:'inventory.v1',snapshot:[[sku:'a',quantity:3]]])")
            Map first=owner.evaluate(block).get(15,TimeUnit.SECONDS)
            assertThat(first.state).isEqualTo('active')
            def g=reader.runtime.context('shop').group()
            AssetCard card
            ConsolePeerTest.until{card=g.discovery().find(AssetCard,{it.asset()=='inventory'} as java.util.function.Predicate).find();card!=null}
            def query={AssetCard current->NotebookPublications.request(g,current,new DatasetQuery(UUID.randomUUID().toString(),'inventory'),DatasetReply,Duration.ofSeconds(3)).orElseThrow()}
            assertThat(query(card).rowsJson()).contains('"quantity":3')
            Map failed=new LinkedHashMap(block);failed.source=block.source.replace('quantity:3','quantity:4')+"\nthrow new IllegalStateException('Do not activate')"
            assertThatThrownBy{owner.evaluate(failed).get(15,TimeUnit.SECONDS)}.isInstanceOf(Exception)
            assertThat(owner.publications.handles[first.revision].data.state).isEqualTo('active')
            assertThat(query(card).rowsJson()).contains('"quantity":3')
            Map replacement=new LinkedHashMap(block);replacement.source=block.source.replace('quantity:3','quantity:8')
            Map next=owner.evaluate(replacement).get(15,TimeUnit.SECONDS)
            assertThat(next.revision).isNotEqualTo(first.revision)
            assertThat(owner.publications.handles[first.revision].data.state).isEqualTo('stopped')
            ConsolePeerTest.until{card=g.discovery().find(AssetCard,{it.asset()=='inventory'} as java.util.function.Predicate).find();card.access().requestTagValue==next.revision}
            assertThat(query(card).rowsJson()).contains('"quantity":8')
            owner.stopBlock(block.id).get(5,TimeUnit.SECONDS)
            assertThat(owner.publications.handles[next.revision].data.state).isEqualTo('stopped')
        }finally{reader.close();owner.close();Files.walk(directory).withCloseable{it.sorted(Comparator.reverseOrder()).forEach{Files.deleteIfExists(it)}}}
    }
    @Test @Timeout(50L) void modelAgentAndStaticAppPublishRealProviders(){
        def owner=new SessionKernel()
        try{
            owner.start(NotebookTemplates.localConfiguration(),'shop').get(10,TimeUnit.SECONDS)
            Map model=owner.evaluate(publish('''import ai.badmonkey.agentspaces.groovy.console.market.MarketProtocol.*
console.publishModel([name:'test-model',group:'shop',space:'orders',requestType:PredictionRequest,responseType:PredictionResult,
 engine:'test',licence:'Apache-2.0',predict:{request->new PredictionResult(request.requestId(),'test-model',1,'UP')}])''')).get(15,TimeUnit.SECONDS)
            assertThat(model.state).isEqualTo('active')
            Map agent=owner.evaluate(publish('''import ai.badmonkey.agentspaces.groovy.console.market.MarketProtocol.*
def service=group('shop').bind(agent('published-agent'){take(PredictionRequest,space:'orders',where:['model=agent'],returns:PredictionResult){r->new PredictionResult(r.requestId(),'agent',0,'DOWN')}})
console.publishAgent([name:'agent',group:'shop',binding:service])''')).get(15,TimeUnit.SECONDS)
            assertThat(agent.card.actions).isNotEmpty()
            Map app=owner.evaluate(publish("console.publishApp([name:'report',group:'shop',html:'<h1>Published report</h1>'])")).get(15,TimeUnit.SECONDS)
            assertThat(new URI(app.url as String).toURL().text).contains('Published report')
            assertThat(app.card.kind).isEqualTo('assembled')
            assertThat(app.card.shape).isEqualTo('static')
        }finally{owner.close()}
    }
    @Test @Timeout(50L) void sameNamedAssetsOnDifferentPeersHaveIndependentIdentitiesAndRoutes(){
        Path directory=Files.createTempDirectory('publication-replicas-')
        def first=new SessionKernel(),second=new SessionKernel()
        try{
            def fixture=new ConsolePeerTest(temp:directory);int port=LocalPorts.one()
            first.start(fixture.config('first',port),'shop').get(10,TimeUnit.SECONDS)
            second.start(fixture.config('second',LocalPorts.one(),port),'shop').get(10,TimeUnit.SECONDS)
            Map one=first.evaluate(publish("console.publishAsset([name:'replica',group:'shop',space:'orders',shape:'row.v1',snapshot:[[value:1]]])")).get(10,TimeUnit.SECONDS)
            Map two=second.evaluate(publish("console.publishAsset([name:'replica',group:'shop',space:'orders',shape:'row.v1',snapshot:[[value:2]]])")).get(10,TimeUnit.SECONDS)
            assertThat(one.card.id).isNotEqualTo(two.card.id)
            def group=second.runtime.context('shop').group();List<AssetCard> cards=[]
            ConsolePeerTest.until{cards=group.discovery().find(AssetCard,{it.asset()=='replica'} as java.util.function.Predicate);cards.size()==2}
            def values=cards.collect{card->NotebookPublications.request(group,card,new DatasetQuery(UUID.randomUUID().toString(),'replica'),DatasetReply,Duration.ofSeconds(3)).orElseThrow().rowsJson()}
            assertThat(values).containsExactlyInAnyOrder('[{"value":1}]','[{"value":2}]')
        }finally{second.close();first.close();Files.walk(directory).withCloseable{it.sorted(Comparator.reverseOrder()).forEach{Files.deleteIfExists(it)}}}
    }
    @Test @Timeout(40L) void publisherStartersActivateOnlyWhenTheirInputsExist(){
        def kernel=new SessionKernel()
        try{
            kernel.start(NotebookTemplates.localConfiguration(),'shop').get(10,TimeUnit.SECONDS)
            ['asset','agent','app'].each{kind->
                Map code=PublicationRecipes.build('publish-'+kind,'shop','orders').last()
                assertThat(kernel.evaluate(code).get(15,TimeUnit.SECONDS).state).isEqualTo('active')
            }
            Map result=kernel.evaluate(PublicationRecipes.build('publish-model','shop','orders').last()).get(15,TimeUnit.SECONDS)
            assertThat(result.status).isEqualTo('not ready')
        }finally{kernel.close()}
    }

    @Test void dataCopiesAreUntruncatedAndNormalizeClojureKeysWithoutCollisions(){
        def keyword=clojure.lang.Keyword.intern(null,'id')
        Map input=[(keyword):'A',values:[1,2,3]]
        assertThat(WorkspaceStore.JSON.writeValueAsString(PublicationData.copy([input]))).contains('"id":"A"').doesNotContain(':id')
        Map cycle=[:];cycle.loop=cycle
        assertThatThrownBy{PublicationData.copy(cycle)}.hasMessageContaining('cycle')
        assertThatThrownBy{PublicationData.copy([(keyword):1,id:2])}.hasMessageContaining('Duplicate normalized')
        assertThatThrownBy{PublicationData.copy(new Object())}.hasMessageContaining('plain maps')
    }

    @Test @Timeout(35L) void failedRetirementBlocksFurtherActivationUntilWorkerRelaunch(){
        def kernel=new SessionKernel()
        try{
            kernel.start(NotebookTemplates.localConfiguration(),'shop').get(10,TimeUnit.SECONDS)
            Map first=publish("console.onClose { throw new IllegalStateException('cleanup failed') }; console.publishAsset([name:'cleanup',group:'shop',space:'orders',shape:'row.v1',snapshot:[[value:1]]])")
            kernel.evaluate(first).get(10,TimeUnit.SECONDS)
            Map replacement=new LinkedHashMap(first);replacement.source="console.publishAsset([name:'cleanup',group:'shop',space:'orders',shape:'row.v1',snapshot:[[value:2]]])"
            assertThatThrownBy{kernel.evaluate(replacement).get(10,TimeUnit.SECONDS)}.isInstanceOf(Exception)
            assertThat(kernel.cleanupFailed).isTrue()
            assertThatThrownBy{kernel.evaluate(publish('42')).get(5,TimeUnit.SECONDS)}.hasCauseInstanceOf(IllegalStateException)
        }finally{kernel.close()}
    }

}
