/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.nio.file.*
import java.time.Duration
import java.util.concurrent.TimeUnit
import ai.badmonkey.agentspaces.api.ad.*
import ai.badmonkey.agentspaces.connect.*
import ai.badmonkey.examples.cards.models.CatalogModel
import com.sun.net.httpserver.HttpServer
import static org.assertj.core.api.Assertions.*
class NextCatalogInteropTest {
    @Test @Timeout(150L) void newCatalogServicesInteroperateOverTcpAndBothNotebookLanguages(){
        Path root=Files.createTempDirectory('next-catalog-')
        def owner=new SessionKernel(),reader=new SessionKernel()
        def server=HttpServer.create(new InetSocketAddress('127.0.0.1',0),0)
        server.createContext('/customers'){exchange->byte[] bytes='[{"customer":"C1","name":"Acme Limited","country":"US"}]'.getBytes('UTF-8');exchange.sendResponseHeaders(200,bytes.length);exchange.responseBody.withCloseable{it.write(bytes)}};server.start()
        try{
            List rows=[[id:'1',customer:'C1',name:'Acme Ltd',country:'US',series:'A',time:1,value:10,amount:42],[id:'2',customer:'C1',name:'Other',country:'US',series:'A',time:2,value:20,amount:-1],[id:'3',customer:'C2',name:'Different',country:'US',series:'A',time:3,value:100,amount:7]]
            String jsonLines = rows.collect { row -> WorkspaceStore.JSON.writeValueAsString(row) }.join('\n');
            Files.writeString(root.resolve("events.jsonl"), jsonLines);
            def fixture=new ConsolePeerTest(temp:root);int port=LocalPorts.one()
            def config={String name,int bind,int seed->Path path=fixture.config(name,bind,seed);Files.writeString(path,Files.readString(path)+'        - name: data\n          settle-window-millis: 100\n');path}
            owner.start(config('owner',port,0),'shop').get(15,TimeUnit.SECONDS)
            reader.start(config('reader',LocalPorts.one(),port),'shop').get(15,TimeUnit.SECONDS)
            def g=reader.runtime.context('shop').group()
            def publish={Map spec->owner.evaluate(WorkspaceStore.block('code','Next catalog','console.publishCatalog('+CatalogRecipes.literal(spec+[group:'shop'],false)+')')+[role:'publish']).get(20,TimeUnit.SECONDS)}
            def asset={String logical->AssetCard found;ConsolePeerTest.until{found=g.discovery().find(AssetCard,{it.access().logicalName==logical} as java.util.function.Predicate).find();found!=null};found}
            def query={String logical,Map params=[:]->def card=asset(logical);def fetched=new DataQueryClient(g.space('data'),'next-client',Set.of(card.issuer())).fetch(card.asset(),params,Duration.ofSeconds(5)).orElseThrow();assertThat(fetched.result().error()).isNull();fetched.result().rows()}
            publish([type:'json',name:'events',root:root.toString(),path:"events.jsonl"])
            assertThat(query('events')).hasSize(3)
            publish([type:'rest',name:'customers',url:'http://127.0.0.1:'+server.address.port+'/customers',allowLocalHttp:true])
            assertThat(query('customers')[0].customer).isEqualTo('C1')
            publish([type:'validate',name:'valid-events',sourceAsset:'events',rules:[amount:[type:'number',required:true,min:0]]])
            assertThat(query('valid-events',[view:'valid'])).hasSize(2)
            publish([type:'join',name:'joined',sourceAsset:'valid-events',sourceParameters:[view:'valid'],rightAsset:'customers',leftKey:'customer'])
            assertThat(query('joined')*.get('_matched')).containsExactly('true','false')
            publish([type:'rolling',name:'trend',sourceAsset:'events',groupBy:'series',time:'time',value:'value',window:2])
            assertThat(query('trend')[1]._rollingMean).isEqualTo('15.0')
            publish([type:'match',name:'candidates',sourceAsset:'events',rightAsset:'customers',leftId:'id',rightId:'customer',blockBy:'country',threshold:0.6])
            assertThat(query('candidates')).hasSize(1)
            def regressionRows=(0..<48).collect{[x:it,target:it*2+5]}
            publish([type:'regressor',name:'regression',features:['x'],rows:regressionRows])
            def normalRows=(0..<48).collect{[x:Math.cos(it)*0.5,y:Math.sin(it)*0.5]}
            publish([type:'anomaly',name:'anomaly',features:['x','y'],rows:normalRows])
            ['regression','anomaly'].each{name->
                ModelCard model
                ConsolePeerTest.until{model=g.discovery().find(ModelCard,{it.name()==name} as java.util.function.Predicate).find();model!=null}
                def features=name == 'regression' ? [x:'20'] : [x:'100',y:'100']
                def typed=NotebookPublications.request(g,model,new CatalogModel.Input(UUID.randomUUID().toString(),name,features),CatalogModel.Output,Duration.ofSeconds(3)).orElseThrow()
                assertThat(typed.error()).isNull()
                String operation=name=='regression'?'predict':'score'
                def tool=asset(name+'-'+operation)
                def called=AssetInvocations.invoke(g.space('data'),tool,operation,features,Duration.ofSeconds(3)).get(4,TimeUnit.SECONDS)
                assertThat(called.ok()).isTrue()
                assertThat(called.result()).containsAllEntriesOf(typed.result())
                assertThat(model.limits().toolOperation).isEqualTo(operation)
                if (name == 'regression') {
                    assertThat(Double.parseDouble(typed.result().prediction)).isBetween(35d,50d)
                } else {
                    assertThat(typed.result().anomalous).isEqualTo('true')
                }
                def invalid=NotebookPublications.request(g,model,new CatalogModel.Input(UUID.randomUUID().toString(),name,[wrong:'1']),CatalogModel.Output,Duration.ofSeconds(3)).orElseThrow()
                assertThat(invalid.error()).isNotBlank()
            }
            ['groovy','clojure'].each{language->
                ['regressor','anomaly'].each{type->
                    def block=CatalogRecipes.build('catalog-'+language+'-'+type,'shop').last()
                    assertThat(owner.evaluate(block).get(20,TimeUnit.SECONDS).state).isEqualTo('active')
                }
            }
        }finally{reader.close();owner.close();server.stop(0);root.toFile().deleteDir()}
    }
}
