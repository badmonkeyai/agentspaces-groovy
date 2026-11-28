/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console
/** Source-only starters for the same reusable JVM catalog in either notebook language. */
class CatalogRecipes {
    static final List<Map> ENTRIES=['csv','transform','align','profile','sql','classifier','chart-app','json','rest','validate','join','rolling','match','regressor','anomaly','html-report','ginq','paged-csv'].collectMany{type->
        ['groovy','clojure'].collect{language->[id:'catalog-'+language+'-'+type,title:(language=='clojure'?'Clojure · ':'')+[csv:'CSV asset',transform:'Table transforms',align:'Schema alignment',profile:'Data profile',sql:'Named DuckDB query',classifier:'Tribuo classifier',('chart-app'):'ChartRenderApp',json:'JSON / JSONL asset',rest:'REST JSON asset',validate:'Data validation',join:'Lookup join',rolling:'Rolling time-series features',match:'Record matching candidates',regressor:'Tribuo regression',anomaly:'Tribuo anomaly detection',('html-report'):'HTML report asset',ginq:'Compiled GINQ queries',('paged-csv'):'Paged CSV asset'][type],category:'Card Catalog',summary:'Publish a reusable '+type+' provider. Standard protocols; source insertion executes nothing.']}
    }.asImmutable()
    static List<Map> build(String id,String group,java.nio.file.Path directory=null){
        Map entry=ENTRIES.find{it.id==id};if(entry==null)throw new IllegalArgumentException('Unknown catalog recipe')
        if(!group)throw new IllegalArgumentException('Choose a peer group before inserting a catalog publisher')
        boolean clj=id.startsWith('catalog-clojure-');String type=id.substring((clj?'catalog-clojure-':'catalog-groovy-').length())
        Map spec=specification(type,group,directory)
        String source=clj?";; Configure the provider, then explicitly run this Publish cell.\n;; Replace rows with sourceAsset to compose services.\n(.publishCatalog console "+literal(spec,true)+")\n":"// Configure the provider, then explicitly run this Publish cell.\n// Replace rows with sourceAsset to compose services.\nconsole.publishCatalog("+literal(spec,false)+")\n"
        Map block=WorkspaceStore.block('code',entry.title,source);block.role='publish';block.publication=[kind:type=='chart-app'?'app':type in ['classifier','regressor','anomaly']?'model':'asset'];block.language=clj?'clojure':'groovy'
        String notes='## '+entry.title+'\nThis is a managed service from the independent JVM card catalog. Configure a **data** space in this group before starting the peer. Run explicitly; Stop Publish closes its resources. Find the signed card in Fleet → Cards and use Add to cell for a client. CSV paths are relative to the configured root; create orders.csv first. To ingest, configure outputSpace and call the advertised ingest operation. Queryable tables support DataQuery; models also offer standard inference AssetCards (predict, or score for anomaly). ChartRenderApp returns a browser URL and an AppCard (web, peer), not A2UI.'
        [WorkspaceStore.block('markdown',entry.title,notes),block]
    }
    static Map specification(String type,String group,java.nio.file.Path directory=null){
        if(!ENTRIES.any{it.id=='catalog-groovy-'+type})throw new IllegalArgumentException('Unknown catalog provider type')
        Map spec=[name:'example-'+type,group:group,type:type]
        switch(type){
            case 'paged-csv':spec.putAll([root:(directory?:java.nio.file.Path.of(System.getProperty('user.dir'))).toString(),path:'large.csv']);break
            case 'csv':spec.putAll([root:(directory?:java.nio.file.Path.of(System.getProperty('user.dir'))).toString(),path:'orders.csv']);break
            case 'json':spec.putAll([root:(directory?:java.nio.file.Path.of(System.getProperty('user.dir'))).toString(),path:'records.jsonl',format:'jsonl']);break
            case 'rest':spec.putAll([url:'https://jsonplaceholder.typicode.com/posts',fields:[id:'/id',title:'/title']]);break
            case 'validate':spec.putAll([rows:[[id:'a',amount:'42'],[id:'b',amount:'-1']],rules:[id:[required:true],amount:[required:true,type:'number',min:0]]]);break
            case 'join':spec.putAll([rows:[[customer:'C1',amount:42],[customer:'C2',amount:10]],rightRows:[[customer:'C1',name:'Example customer']],leftKey:'customer',rightKey:'customer',join:'left']);break
            case 'rolling':spec.putAll([rows:(1..8).collect{[symbol:'DEMO',day:it,price:100+it]},groupBy:'symbol',time:'day',value:'price',window:3]);break
            case 'match':spec.putAll([rows:[[id:'L1',name:'Acme Ltd',country:'US']],rightRows:[[id:'R1',name:'Acme Limited',country:'US'],[id:'R2',name:'Different',country:'US']],blockBy:'country',threshold:0.6]);break
            case 'regressor':spec.putAll([features:['x'],target:'target',rows:(0..<32).collect{[x:it,target:2*it+5]}]);break
            case 'anomaly':spec.putAll([features:['x','y'],nu:0.1,rows:(0..<40).collect{[x:Math.cos(it)*0.5,y:Math.sin(it)*0.5]}]);break
            case 'align':spec.putAll([rows:[[shipmnt_id:'S1',amount:42]],targetColumns:['shipment_id','amount']]);break
            case 'classifier':spec.putAll([features:['utilization','slack'],label:'status',rows:(0..<24).collect{i->[utilization:0.2+(i%5)*0.15,slack:i%6,status:i%6<3?'RISK':'READY']}]);break
            case 'chart-app':spec.putAll([title:'Catalog chart',x:'region',y:'amount',rows:[[region:'East',amount:42],[region:'West',amount:27]]]);break
            case 'html-report':spec.putAll([title:'Logistics report',rows:[[region:'East',amount:42],[region:'West',amount:27]]]);break
            case 'ginq':spec.putAll([rows:[[region:'East',amount:42],[region:'West',amount:27]]]);break
            case 'sql':spec.putAll([rows:[[region:'East',amount:42],[region:'East',amount:27]],queries:[summary:'select region, sum(cast(amount as double)) as total from input group by region']]);break
            default:spec.rows=[[region:'East',amount:42],[region:'West',amount:27]]
        }
        spec
    }
    static String literal(Object value,boolean clj,int depth=0){
        if(value==null)return clj?'nil':'null'
        if(value instanceof String)return clj?WorkspaceStore.JSON.writeValueAsString(value):SnippetFactory.literal(value)
        if(value instanceof Number||value instanceof Boolean)return value.toString()
        String pad=' '*depth,child=' '*(depth+2)
        if(value instanceof Map){
            def items=value.collect{k,v->child+(clj?(k==~ /[A-Za-z_][A-Za-z0-9_-]*/?':'+k:WorkspaceStore.JSON.writeValueAsString(k))+' ':SnippetFactory.literal(k.toString())+': ')+literal(v,clj,depth+2)}
            return (clj?'{':'[')+(items?'\n'+items.join(clj?'\n':',\n')+'\n'+pad:'')+(clj?'}':']')
        }
        if(value instanceof List)return '['+value.collect{literal(it,clj,depth+2)}.join(clj?' ':', ')+']'
        throw new IllegalArgumentException('Catalog configuration must contain plain data')
    }

}
