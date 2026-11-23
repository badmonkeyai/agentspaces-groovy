/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console
import java.nio.file.*
/** Guided source-only composition of all seven reusable providers. */
class CatalogNotebooks {
    static Map document(String language,Path directory){
        boolean clj=language=='clojure';Map doc=WorkspaceStore.empty();doc.title='Card catalog · '+language
        doc.session=[defaultGroup:'catalog',configRef:'catalog.yaml'];doc.layout=[mode:'stack',language:language,browser:[group:'catalog',space:'data',type:'ai.badmonkey.agentspaces.connect.DataQueryEntries$DataResult'],spaceTypes:[data:'ai.badmonkey.agentspaces.connect.DataQueryEntries$DataResult',results:'ai.badmonkey.agentspaces.connect.AssetInvocations$AssetInvocationResult']]
        doc.blocks=[WorkspaceStore.block('markdown','Seven services, one catalog',"# Reusable card catalog\nRun this notebook to publish seven configured services under this peer. CSV → aligned table → profile/SQL → classifier and ChartRenderApp. Each service lives in the independent JVM catalog library; Groovy and Clojure use the same implementations. Opening this notebook executes nothing. The prepared sample CSV is in **${directory}**.\n\nAfter running, open Fleet → Cards. Select a card to inspect its contract, right-click Add to cell for a client, or select the chart AppCard and click Open application. The final client cell uses DataQuery and AssetInvocation. ChartRenderApp is a real web AppCard, with a refreshable page and PNG/JSON endpoints; it does not claim A2UI support.\n\nStop a Publish cell to stop its provider. Stop the notebook peer to close the whole catalog. This is a small synthetic example, not operational model validation. CSV ingestion copies a bounded result into results only when explicitly invoked.")]
        String setup=clj?'''(import '(ai.badmonkey.agentspaces.connect DataQueryClient DataQueryEntries$DataQuery DataQueryEntries$DataResult AssetInvocations AssetInvocations$AssetInvocation AssetInvocations$AssetInvocationResult))
(import '(ai.badmonkey.agentspaces.api.ad AssetCard))
(import '(java.time Duration) '(java.util.function Predicate))
(doseq [wire [DataQueryEntries$DataQuery DataQueryEntries$DataResult AssetInvocations$AssetInvocation AssetInvocations$AssetInvocationResult]] (.register console wire))
(def g (aspace-group "catalog"))
{:status "catalog clients ready"}
''':'''import ai.badmonkey.agentspaces.connect.DataQueryClient
import ai.badmonkey.agentspaces.connect.DataQueryEntries.*
import ai.badmonkey.agentspaces.connect.AssetInvocations
import ai.badmonkey.agentspaces.connect.AssetInvocations.*
import ai.badmonkey.agentspaces.api.ad.AssetCard
import java.time.Duration
[DataQuery, DataResult, AssetInvocation, AssetInvocationResult].each { console.register(it) }
[status:'catalog clients ready']
'''
        Map setupBlock=WorkspaceStore.block('code','Standard client contracts',setup);setupBlock.role='setup';setupBlock.language=language;doc.blocks<<setupBlock
        List<Map> specs=[
            [type:'csv',name:'demo-csv',root:directory.toString(),path:'orders.csv',outputSpace:'results'],
            [type:'align',name:'demo-aligned',sourceAsset:'demo-csv',targetColumns:['shipment_id','region','utilization','slack','status']],
            [type:'transform',name:'demo-table',sourceAsset:'demo-aligned'],
            [type:'profile',name:'demo-profile',sourceAsset:'demo-table'],
            [type:'sql',name:'demo-summary',sourceAsset:'demo-table',queries:[summary:'select region, avg(cast(utilization as double)) as average_utilization from input group by region']],
            [type:'classifier',name:'demo-classifier',sourceAsset:'demo-aligned',features:['utilization','slack'],label:'status',version:'synthetic-v1'],
            [type:'chart-app',name:'demo-chart',sourceAsset:'demo-summary',sourceParameters:[query:'summary'],x:'region',y:'average_utilization',title:'Catalog composition: utilization by region']
        ]
        specs.each{spec->
            String source=clj?"(.publishCatalog console "+CatalogRecipes.literal(spec+[group:'catalog'],true)+")\n":"console.publishCatalog("+CatalogRecipes.literal(spec+[group:'catalog'],false)+")\n"
            Map block=WorkspaceStore.block('code','Publish '+spec.name,source);block.role='publish';block.language=language;doc.blocks<<block
        }
        String consumer=clj?'''(let [find-card (fn [logical] (first (.find (.discovery g) AssetCard (reify Predicate (test [_ card] (= logical (.get (.access card) "logicalName")))))))
      source (find-card "demo-csv") profile (find-card "demo-profile") tool (find-card "demo-classifier-predict")]
  (if (and source profile tool)
    (let [client (DataQueryClient. (.space g "data") "catalog-demo" (java.util.HashSet. [(.issuer profile)]))
          report (.orElse (.fetch client (.asset profile) {} (Duration/ofSeconds 3)) nil)
          ingestion (.get (AssetInvocations/invoke (.space g "data") source "ingest" {"path" "orders.csv"} (Duration/ofSeconds 3)))
          prediction (.get (AssetInvocations/invoke (.space g "data") tool "predict" {"utilization" "0.85" "slack" "1"} (Duration/ofSeconds 3)))]
      {:profile report :ingestion ingestion :prediction prediction})
    {:status "not ready" :next "Run all Publish cells, wait for discovery, then retry."}))
''':'''def g = group('catalog')
def findCard = { logical -> g.discovery().find(AssetCard) { it.access().logicalName == logical }.find() }
def source = findCard('demo-csv'), profile = findCard('demo-profile'), tool = findCard('demo-classifier-predict')
if (!source || !profile || !tool) return [status:'not ready', next:'Run all Publish cells, wait for discovery, then retry.']
def client = new DataQueryClient(g.space('data'), 'catalog-demo', Set.of(profile.issuer()))
[profile:client.fetch(profile.asset(), [:], Duration.ofSeconds(3)),
 ingestion:AssetInvocations.invoke(g.space('data'), source, 'ingest', [path:'orders.csv'], Duration.ofSeconds(3)).get(),
 prediction:AssetInvocations.invoke(g.space('data'), tool, 'predict', [utilization:'0.85',slack:'1'], Duration.ofSeconds(3)).get()]
'''
        Map client=WorkspaceStore.block('code','Use the services through standard clients',consumer);client.language=language;doc.blocks<<client
        WorkspaceStore.validate(doc)
    }
    static Map prepare(Path directory,String language){
        Files.createDirectories(directory)
        String csv='shipmnt_id,region,utilization,slack,status\n'+(0..<24).collect{i->'S'+i+','+(i%2?'East':'West')+','+(0.2+(i%5)*0.15)+','+(i%6)+','+(i%6<3?'RISK':'READY')}.join('\n')+'\n'
        Files.writeString(directory.resolve('orders.csv'),csv)
        PeerConfiguration.save(directory.resolve('catalog.yaml'),[agentspaces:[bind:'127.0.0.1:'+LocalPorts.one(),'tick-millis':100,security:[profile:'dev-local'],groups:[[name:'catalog',founding:'card-catalog-demo-v1',spaces:[[name:'data','settle-window-millis':100],[name:'results','settle-window-millis':100]]]]]])
        Map doc=document(language,directory);new WorkspaceStore().save(directory.resolve(language+'.agconsole.json'),doc);doc
    }
    static void open(NotebookWindow window,String language){
        Path directory=Files.createTempDirectory('card-catalog-'+language+'-')
        Map doc=prepare(directory,language)
        window.addNotebook(doc,directory.resolve(language+'.agconsole.json'),directory.resolve('catalog.yaml'))
    }
}
