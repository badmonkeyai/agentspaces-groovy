/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.nio.file.*
import java.time.Duration
import java.util.concurrent.TimeUnit
import ai.badmonkey.agentspaces.api.ad.*
import ai.badmonkey.agentspaces.api.space.*
import ai.badmonkey.agentspaces.connect.*
import ai.badmonkey.examples.cards.models.TribuoClassifierModel.*
import static org.assertj.core.api.Assertions.*
class CatalogInteropTest {
    @Test @Timeout(120L) void sevenServicesComposeAcrossPeersAndClojureUsesTheSameCatalog(){
        Path root=Files.createTempDirectory('catalog-interop-')
        def owner=new SessionKernel(),reader=new SessionKernel()
        try{
            Files.writeString(root.resolve('orders.csv'),'shipmnt_id,region,amount\nS1,East,42\nS2,East,27\nS3,West,10\n')
            def fixture=new ConsolePeerTest(temp:root);int port=LocalPorts.one()
            def config={String name,int bind,int seed->Path path=fixture.config(name,bind,seed);Files.writeString(path,Files.readString(path)+'        - name: data\n          settle-window-millis: 100\n        - name: results\n          settle-window-millis: 100\n');path}
            owner.start(config('owner',port,0),'shop').get(15,TimeUnit.SECONDS)
            reader.start(config('reader',LocalPorts.one(),port),'shop').get(15,TimeUnit.SECONDS)
            def g=reader.runtime.context('shop').group()
            def publish={Map spec->Map block=WorkspaceStore.block('code','Catalog publisher','console.publishCatalog(new groovy.json.JsonSlurper().parseText('+SnippetFactory.literal(WorkspaceStore.JSON.writeValueAsString(spec+[group:'shop']))+'))')+[role:'publish'];[block:block,result:owner.evaluate(block).get(20,TimeUnit.SECONDS)]}
            def card={String name->AssetCard found;ConsolePeerTest.until{found=g.discovery().find(AssetCard,{it.access().logicalName==name} as java.util.function.Predicate).find();found!=null};found}
            def query={String name,Map params=[:]->AssetCard current=card(name);def answer=new DataQueryClient(g.space('data'),'catalog-test',Set.of(current.issuer())).fetch(current.asset(),params,Duration.ofSeconds(5)).orElseThrow();assertThat(answer.result().error()).isNull();answer.result().rows()}
            publish([type:'csv',name:'source',root:root.toString(),path:'orders.csv',outputSpace:'results'])
            assertThat(query('source')).hasSize(3)
            def source=card('source')
            def ingest=AssetInvocations.invoke(g.space('data'),source,'ingest',[path:'orders.csv'],Duration.ofSeconds(5)).get(6,TimeUnit.SECONDS)
            assertThat(ingest.ok()).isTrue();assertThat(ingest.result().rows).isEqualTo('3')
            def invocation=new AssetInvocations.AssetInvocation(AssetInvocations.VERSION,source.asset(),'ingest',[path:'orders.csv'],ingest.invocationId())
            assertThat(AssetInvocations.retry(g.space('data'),source,invocation,Duration.ofSeconds(3)).get(4,TimeUnit.SECONDS).result()).isEqualTo(ingest.result())
            ConsolePeerTest.until{g.space('results').readAll(Template.of(AssetInvocations.AssetInvocationResult).where('invocationId',Matchers.eq(ingest.invocationId())),200).size()==1}
            publish([type:'align',name:'aligned',sourceAsset:'source',targetColumns:['shipment_id','region','amount']])
            assertThat(query('aligned')[0].shipment_id).isEqualTo('S1')
            publish([type:'transform',name:'transformed',sourceAsset:'aligned'])
            assertThat(query('transformed',[operation:'sum',field:'amount',groupBy:'region'])).contains([group:'East',sum:'69.0'])
            publish([type:'profile',name:'profile',sourceAsset:'aligned'])
            assertThat(query('profile')*.column).contains('shipment_id','amount')
            publish([type:'sql',name:'summary',sourceAsset:'aligned',queries:[summary:'select region, sum(cast(amount as double)) as total from input group by region']])
            assertThat(query('summary',[query:'summary'])).contains([region:'East',total:'69.0'])
            def chart=publish([type:'chart-app',name:'chart',sourceAsset:'summary',sourceParameters:[query:'summary'],x:'region',y:'total',title:'Coordinated revenue'])
            AppCard app
            ConsolePeerTest.until{app=g.discovery().find(AppCard,{it.name()=='chart'} as java.util.function.Predicate).find();app!=null}
            assertThat(app.kind()).isEqualTo('peer');assertThat(app.shape()).isEqualTo('web');assertThat(app.ui()).isNull();assertThat(app.reads()).contains('shop/data')
            assertThat(new URL(chart.result.url).text).contains('chart.png','Coordinated revenue')
            def image=javax.imageio.ImageIO.read(new URL(chart.result.url+'chart.png'));assertThat(image.width).isEqualTo(760)
            assertThat(new URL(chart.result.url+'chart.json').text).contains('69.0')
            def rows=(0..<24).collect{[x:it%6,label:it%6<3?'LOW':'HIGH']}
            publish([type:'classifier',name:'classifier',version:'demo-1',features:['x'],rows:rows])
            ModelCard model
            ConsolePeerTest.until{model=g.discovery().find(ModelCard,{it.name()=='classifier'} as java.util.function.Predicate).find();model!=null}
            assertThat(model.tasks()).containsExactly('classify');assertThat(model.evals().holdoutRows).isEqualTo('6')
            def prediction=NotebookPublications.request(g,model,new PredictionRequest(UUID.randomUUID().toString(),'classifier',[x:'5']),PredictionResult,Duration.ofSeconds(3)).orElseThrow()
            assertThat(prediction.label()).isEqualTo('HIGH');assertThat(prediction.version()).isEqualTo('demo-1')
            assertThat(prediction.error()).isNull()
            def invalid=NotebookPublications.request(g,model,new PredictionRequest(UUID.randomUUID().toString(),'classifier',[x:'NaN']),PredictionResult,Duration.ofSeconds(3)).orElseThrow()
            assertThat(invalid.error()).contains('finite')
            assertThat(invalid.label()).isEmpty()
            def tool=card('classifier-predict')
            assertThat(AssetInvocations.invoke(g.space('data'),tool,'predict',[x:'5'],Duration.ofSeconds(3)).get(4,TimeUnit.SECONDS).result().label).isEqualTo('HIGH')
            assertThat(AssetInvocations.invoke(g.space('data'),tool,'predict',[x:'NaN'],Duration.ofSeconds(3)).get(4,TimeUnit.SECONDS).ok()).isFalse()
            Map clojure=CatalogRecipes.build('catalog-clojure-profile','shop').last()
            def cljResult=owner.evaluate(clojure).get(15,TimeUnit.SECONDS)
            assertThat(cljResult.state).isEqualTo('active')
            assertThat(query('example-profile')*.column).contains('amount')
            owner.stopBlock(chart.block.id).get(8,TimeUnit.SECONDS)
            assertThatThrownBy{new URL(chart.result.url).text}.isInstanceOf(Exception)
        }finally{reader.close();owner.close();root.toFile().deleteDir()}
    }
    @Test void allCatalogStartersHavePublishRoleAndValidGroovyOrClojureSource(){
        CatalogRecipes.ENTRIES.each{entry->
            def block=CatalogRecipes.build(entry.id,'shop').last()
            assertThat(block.role).isEqualTo('publish')
            if(block.language=='groovy')new GroovyClassLoader().parseClass(block.source)
            else{def reader=new java.io.PushbackReader(new StringReader(block.source));while(clojure.lang.LispReader.read(reader,false,reader,false)!=reader){}}
        }
    }
}
