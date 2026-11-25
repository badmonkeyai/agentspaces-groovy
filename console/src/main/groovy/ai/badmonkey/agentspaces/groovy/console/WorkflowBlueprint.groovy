/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console

/** Restricted data model and deterministic source generator. No source is evaluated here. */
class WorkflowBlueprint {
    static final Set KINDS=['input','output','map','filter','reduce','query','invoke','select'] as Set
    static Map empty(String group='shop',String space='orders'){
        [formatVersion:1,id:'visual-workflow',title:'Visual workflow',language:'groovy',group:group,space:space,
         namespace:'designer.d'+UUID.randomUUID().toString().replace('-',''),
         nodes:[[id:'input',kind:'input',x:30,y:80,config:[:]],
                [id:'scale',kind:'map',x:230,y:80,config:[factor:2]],
                [id:'output',kind:'output',x:430,y:80,config:[:]]],
         edges:[[from:'input',to:'scale'],[from:'scale',to:'output']]]
    }
    static void keys(Map value,Collection allowed,String path){if(value.keySet()-allowed)throw new IllegalArgumentException(path+': unknown fields '+(value.keySet()-allowed))}
    static void text(Object value,String path){if(!(value instanceof String)||value.isBlank()||value.length()>300)throw new IllegalArgumentException(path+': nonempty text required (maximum 300 characters)')}
    static double number(Object value,String path){if(!(value instanceof Number)||!Double.isFinite(value.doubleValue()))throw new IllegalArgumentException(path+': finite number required');value.doubleValue()}
    static Map validate(Map graph,boolean complete=true){
        keys(graph,['formatVersion','id','title','language','group','space','namespace','nodes','edges'],'workflow')
        if(graph.formatVersion!=1)throw new IllegalArgumentException('Unsupported workflow formatVersion')
        ['id','title','group','space','namespace'].each{text(graph[it],it)}
        if(!(graph.id==~ /[A-Za-z0-9._-]{1,80}/))throw new IllegalArgumentException('Workflow id must be an identifier (maximum 80 characters)')
        if(!(graph.namespace==~ /designer\.d[0-9a-f]{32}/))throw new IllegalArgumentException('Keep the generated protocol namespace')
        if(!(graph.language in ['groovy','clojure']))throw new IllegalArgumentException('Choose Groovy or Clojure')
        if(!(graph.nodes instanceof List)||graph.nodes.size()>40||!(graph.edges instanceof List)||graph.edges.size()>40)throw new IllegalArgumentException('Maximum 40 nodes and 40 connections')
        Set ids=[] as Set
        graph.nodes.each{node->
            if(!(node instanceof Map))throw new IllegalArgumentException('Node must be an object')
            keys(node,['id','kind','x','y','config'],'node')
            if(!(node.id instanceof String)||!(node.id==~ /[A-Za-z][A-Za-z0-9_]{0,39}/)||!ids.add(node.id))throw new IllegalArgumentException('Unique node identifiers required')
            if(!(node.kind in KINDS))throw new IllegalArgumentException('Unknown node kind '+node.kind)
            ['x','y'].each{if(number(node[it],node.id+'.'+it)<0||node[it]>10000)throw new IllegalArgumentException('Node coordinates must be 0–10000')}
            if(!(node.config instanceof Map))throw new IllegalArgumentException('Node config must be an object')
            Map c=node.config
            switch(node.kind){
                case 'input':case 'output':keys(c,[],node.id);break
                case 'map':keys(c,['factor'],node.id);number(c.factor,'factor');break
                case 'filter':keys(c,['minimum'],node.id);number(c.minimum,'minimum');break
                case 'reduce':keys(c,[],node.id);break
                case 'select':
                    keys(c,['sortBy','descending','keyColumn','valueColumn'],node.id)
                    ['sortBy','keyColumn','valueColumn'].each{text(c[it],node.id+'.'+it)}
                    if(!(c.descending instanceof Boolean))throw new IllegalArgumentException('descending must be Boolean')
                    break
                case 'query':case 'invoke':
                    keys(c,['logicalName','issuer','space','parameters','operation','resultField','starter','provider'],node.id)
                    text(c.logicalName,'logicalName')
                    if(c.issuer!=null)text(c.issuer,'issuer')
                    if(c.space!=null)text(c.space,'space')
                    if(!(c.parameters instanceof Map)||c.parameters.size()>32)throw new IllegalArgumentException('Parameters must be an object with at most 32 fields')
                    c.parameters.each{k,v->text(k,'parameter name');if(!(v instanceof String)||v.length()>2000)throw new IllegalArgumentException('Parameter values must be strings or $value/$runId/$key bindings')}
                    if(node.kind=='invoke'){text(c.operation,'operation');if(c.resultField!=null&&!(c.resultField instanceof String))throw new IllegalArgumentException('resultField must be text')}
                    if(c.starter){if(!CatalogRecipes.ENTRIES.any{it.id=='catalog-groovy-'+c.starter}||c.starter=='chart-app')throw new IllegalArgumentException('Unsupported catalog starter')
                        if(!(c.provider instanceof Map))throw new IllegalArgumentException('Catalog provider configuration must be an object')
                        if(c.provider.keySet().intersect(['name','group','type']))throw new IllegalArgumentException('Provider name/group/type are managed by the designer')
                    }else if(c.provider)throw new IllegalArgumentException('Provider settings require a catalog starter')
                    break
            }
        }
        graph.edges.each{edge->if(!(edge instanceof Map))throw new IllegalArgumentException('Connection must be an object');keys(edge,['from','to'],'connection');if(!ids.containsAll([edge.from,edge.to])||edge.from==edge.to)throw new IllegalArgumentException('Connection must join distinct existing nodes')}
        if(graph.edges.collect{it.from+'>'+it.to}.toSet().size()!=graph.edges.size())throw new IllegalArgumentException('Duplicate connection')
        if(!complete)return graph
        if(graph.nodes.count{it.kind=='input'}!=1||graph.nodes.count{it.kind=='output'}!=1)throw new IllegalArgumentException('Use one input and one output')
        if(graph.edges.groupBy{it.from}.any{k,v->v.size()>1}||graph.edges.groupBy{it.to}.any{k,v->v.size()>1})throw new IllegalArgumentException('Branches and merges need explicit fork/join semantics; this version supports linear pipelines')
        List ordered=[];def node=graph.nodes.find{it.kind=='input'}
        while(node!=null){if(ordered.any{it.id==node.id})throw new IllegalArgumentException('Cycles are not supported');ordered.add(node);def edge=graph.edges.find{it.from==node.id};node=edge?graph.nodes.find{it.id==edge.to}:null}
        if(ordered.size()!=graph.nodes.size()||ordered.last().kind!='output'||graph.edges.any{it.to==ordered.first().id||it.from==ordered.last().id})throw new IllegalArgumentException('Connect every node in one input-to-output pipeline')
        if(ordered.size()<3)throw new IllegalArgumentException('Add at least one processing stage')
        if(ordered.findIndexOf{it.kind=='reduce'}>=0&&ordered[-2].kind!='reduce')throw new IllegalArgumentException('Reduction must be terminal: downstream takes would consume the current accumulator')
        if(ordered.count{it.kind=='reduce'}>1)throw new IllegalArgumentException('Use one terminal reduction')
        graph
    }
    static List<Map> ordered(Map graph){validate(graph);List result=[];Map next=graph.nodes.find{it.kind=='input'};while(next){result.add(next);def edge=graph.edges.find{it.from==next.id};next=edge?graph.nodes.find{it.id==edge.to}:null};result}
    static String type(Map node){node.kind=='input'?'Input':'N_'+node.id}
    static Map parse(String json){if(json.getBytes('UTF-8').length>262144)throw new IllegalArgumentException('Workflow description exceeds 256 KiB');def result=WorkspaceStore.JSON.readValue(json,Map);validate(result,false)}
    static String json(Map graph){WorkspaceStore.JSON.writerWithDefaultPrettyPrinter().writeValueAsString(graph)}
    static String parameter(Object value,boolean clj){
        if(value instanceof String&&value.startsWith('$row.'))return clj?'(ai.badmonkey.agentspaces.groovy.console.WorkflowRows/field (.rowsJson row) '+CatalogRecipes.literal(value.substring(5),true)+')':'ai.badmonkey.agentspaces.groovy.console.WorkflowRows.field(row.rowsJson(), '+CatalogRecipes.literal(value.substring(5),false)+')'
        if(value in ['$value','$runId','$key']){String field=value.substring(1);return clj?'(str (.'+field+' row))':'String.valueOf(row.'+field+'())'}
        CatalogRecipes.literal(value,clj)
    }
    static String params(Map values,boolean clj){if(values.isEmpty())return clj?'{}':'[:]';(clj?'{':'[')+values.collect{k,v->CatalogRecipes.literal(k.toString(),clj)+(clj?' ':': ')+parameter(v,clj)}.join(clj?' ':', ')+(clj?'}':']')}
    static void checkParameters(Map graph){
        validate(graph)
        graph.nodes.findAll{it.kind in ['query','invoke']}.each{node->
            node.config.parameters.each{k,v->if(v==~ /<[^>]+>/)throw new IllegalArgumentException(node.id+': replace parameter '+k+' ('+v+') with a value or $value, $runId, $key before generating.')}
        }
    }
    static List<String> fileProblems(Map graph,java.nio.file.Path directory=null){
        List<String> problems=[]
        graph.nodes.findAll{it.config.starter in ['csv','json']}.each{node->
            Map spec=CatalogRecipes.specification(node.config.starter as String,graph.group as String,directory)+(node.config.provider?:[:])
            try{
                def path=java.nio.file.Path.of((node.config.parameters?.path?:spec.path).toString())
                def root=java.nio.file.Path.of(spec.root.toString())
                if(path.isAbsolute()||!java.nio.file.Files.isRegularFile(root.resolve(path)))problems.add(node.id+': file not found under provider.root: '+spec.path+'. Set provider.root/path, or clear those overrides and use the local demo to create sample data.')
            }catch(Exception error){problems.add(node.id+': set a valid provider.root and relative provider.path.')}
        }
        problems
    }
    static Map localDemo(Map raw){
        Map graph=parse(json(raw));checkParameters(graph)
        if(graph.nodes.any{it.kind in ['query','invoke']&&!it.config.starter})throw new IllegalArgumentException('Live services need their original group. Turn off Prepare a local demo peer, then configure the generated notebook to join that group.')
        def directory=java.nio.file.Files.createTempDirectory('workflow-demo-')
        graph.nodes.findAll{it.config.starter in ['csv','json']}.each{node->
            if(!node.config.provider.root&&!node.config.provider.path){
                node.config.provider.root=directory.toString()
                if(node.config.starter=='csv')java.nio.file.Files.writeString(directory.resolve('orders.csv'),'id,region,amount\nS1,East,42\nS2,West,27\n')
                else java.nio.file.Files.writeString(directory.resolve('records.jsonl'),'{"id":"S1","region":"East","amount":42}\n{"id":"S2","region":"West","amount":27}\n')
            }
        }
        def config=directory.resolve('peer.yaml')
        PeerConfiguration.save(config,[agentspaces:[bind:'127.0.0.1:'+LocalPorts.one(),security:[profile:'dev-local'],groups:[[name:graph.group,founding:'workflow-demo-'+UUID.randomUUID(),spaces:([graph.space,'data'].unique().collect{[name:it,'settle-window-millis':100]})]]]])
        Map doc=notebook(graph,directory);doc.session.configRef='peer.yaml'
        def file=directory.resolve('workflow.agconsole.json');new WorkspaceStore().save(file,doc)
        [document:doc,config:config,file:file,directory:directory]
    }
    static Map notebook(Map raw,java.nio.file.Path directory=null){
        Map graph=parse(json(raw));checkParameters(graph);List nodes=ordered(graph);boolean clj=graph.language=='clojure'
        def doc=WorkspaceStore.empty();doc.title=graph.title;doc.session.defaultGroup=graph.group;doc.layout.workflowDesigner=graph
        doc.blocks=[WorkspaceStore.block('markdown','Visual workflow',"# "+graph.title+'\nGenerated from a restricted workflow description. Review provider settings, configure the peer and run the protocol/Publish cells explicitly. Payload fields are runId, key, numeric value and rowsJson. Query stages place the returned rows in rowsJson and their count in value. Invoke stages retain the result JSON and optionally select a numeric result field. Edit the design using New → Workflow designer; generated code edits do not rewrite the design. Reduction is incremental, not a finite-job completion barrier.')]
        List stages=nodes.findAll{!(it.kind in ['input','output'])}
        String fields='String runId, String key, double value, String rowsJson'
        def types=WorkspaceStore.block('code','Workflow protocol','package '+graph.namespace+'\n'+([nodes.first()]+stages).collect{'record '+type(it)+'('+fields+') {}'}.join('\n')+'\n');types.role='setup';doc.blocks.add(types)
        stages.findAll{it.config.starter}.each{node->
            Map spec=CatalogRecipes.specification(node.config.starter as String,graph.group as String,directory)+node.config.provider
            if(node.config.provider.sourceAsset&&!node.config.provider.containsKey('rows'))spec.remove('rows')
            spec.name=graph.id.take(30)+'-'+node.id;spec.group=graph.group
            def block=WorkspaceStore.block('code','Publish provider · '+node.id,clj?'(.publishCatalog console '+CatalogRecipes.literal(spec,true)+')':'console.publishCatalog('+CatalogRecipes.literal(spec,false)+')')
            block.role='publish';block.language=graph.language;block.publication=[kind:spec.type in ['classifier','regressor','anomaly']?'model':'asset'];doc.blocks.add(block)
            String op=spec.type=='anomaly'?'score':'predict'
            node.config.logicalName=spec.name+(spec.type in ['classifier','regressor','anomaly']?'-'+op:'')
        }
        // Provider aliases are generated from node ids; only whitelisted fragments become code.
        String source=clj?"(require '[agentspaces.workflow :as wf])\n(import '("+graph.namespace+' '+([nodes.first()]+stages).collect{type(it)}.join(' ')+"))\n(def visual-definition\n  (wf/workflow {:id "+CatalogRecipes.literal(graph.id,true)+' :defaults {:space '+CatalogRecipes.literal(graph.space,true)+' :key "runId" :lease "2m" :result-lease "10m"}\n':'import '+graph.namespace+'.*\nimport ai.badmonkey.agentspaces.groovy.workflow.Workflows\nvisualDefinition = Workflows.workflow('+CatalogRecipes.literal(graph.id,false)+") {\n    defaults(space: "+CatalogRecipes.literal(graph.space,false)+", key: 'runId', lease: '2m', resultLease: '10m')\n"
        if(clj)source=source.replace('(def visual-definition', '(defn visual-finite [n] (let [v (double n)] (when-not (Double/isFinite v) (throw (IllegalArgumentException. "Non-finite workflow value"))) v))\n(def visual-definition')
        else source=source.replace('visualDefinition =', 'double visualFinite(double n) { if (!Double.isFinite(n)) throw new IllegalArgumentException("Non-finite workflow value"); n }\nvisualDefinition =')
        Map deps=[:]
        stages.findAll{it.kind in ['query','invoke']}.each{node->deps[node.id]=[logicalName:node.config.logicalName,protocol:node.kind=='query'?'aspace:cap/data-query':'aspace:cap/asset-invoke']+(node.config.space ? [space:node.config.space]:[:])+(node.config.issuer ? [issuer:node.config.issuer]:[:])+(node.kind=='invoke' ? [operation:node.config.operation]:[:])}
        if(clj)source+='    :dependencies '+CatalogRecipes.literal(deps,true)+'\n    :stages [\n'
        else deps.each{k,v->source+='    asset('+CatalogRecipes.literal(k,false)+', '+CatalogRecipes.literal(v,false)+')\n'}
        stages.eachWithIndex{node,index->
            Map prior=index==0?nodes.first():stages[index-1];String input=type(prior),out=type(node),name='stage_'+node.id
            String value=clj?'(.value row)':'row.value()',rows=clj?'(.rowsJson row)':'row.rowsJson()',body
            switch(node.kind){
                case 'select':
                    String args=CatalogRecipes.literal(node.config.sortBy,clj)+(clj?' ':', ')+node.config.descending+(clj?' ':', ')+CatalogRecipes.literal(node.config.keyColumn,clj)+(clj?' ':', ')+CatalogRecipes.literal(node.config.valueColumn,clj)
                    body=clj?'(let [picked (ai.badmonkey.agentspaces.groovy.console.WorkflowRows/select (.rowsJson row) '+args+')] ('+out+'. (.runId row) (get picked "key") (double (get picked "value")) (get picked "json")))':'def picked = ai.badmonkey.agentspaces.groovy.console.WorkflowRows.select(row.rowsJson(), '+args+')\n        new '+out+'(row.runId(), picked.key, (double) picked.value, picked.json)'
                    break
                case 'map':value=clj?'(* (.value row) '+node.config.factor+')':'row.value() * '+node.config.factor;break
                case 'filter':body=clj?'(>= (.value row) '+node.config.minimum+')':'row.value() >= '+node.config.minimum;break
                case 'reduce':value=clj?'(+ (if total (.value total) 0.0) (.value row))':'(total == null ? 0d : total.value()) + row.value()';break
                case 'query':rows=clj?'(groovy.json.JsonOutput/toJson result)':'groovy.json.JsonOutput.toJson(result)';value=clj?'(double (count result))':'(double) result.size()';break
                case 'invoke':rows=clj?'(groovy.json.JsonOutput/toJson result)':'groovy.json.JsonOutput.toJson(result)';if(node.config.resultField)value=clj?'(Double/parseDouble (get result '+CatalogRecipes.literal(node.config.resultField,true)+'))':'Double.parseDouble(result['+CatalogRecipes.literal(node.config.resultField,false)+'])';break
            }
            if(!body)body=clj?'('+out+'. (.runId row) (.key row) (visual-finite '+value+') '+rows+')':'new '+out+'(row.runId(), row.key(), visualFinite('+value+'), '+rows+')'
            if(node.kind in ['query','invoke']){
                String call=node.kind=='query'?(clj?'wf/query!':'ctx.query'):(clj?'wf/invoke!':'ctx.invoke')
                String args=CatalogRecipes.literal(node.id,clj)+(node.kind=='invoke'?(clj?' ':', ')+CatalogRecipes.literal(node.config.operation,clj):'')+(clj?' ':', ')+params(node.config.parameters,clj)
                body=clj?'(let [result ('+call+' ctx '+args+' {:timeout "5s"})] '+body+')':'def result = '+call+'('+args+", timeout: '5s')\n        "+body
            }
            String verb=node.kind in ['query','invoke','select']?'take':node.kind
            if(clj)source+='      (wf/'+verb+' :'+name+' '+(verb=='reduce'?out+' ':'')+input+' '+(verb=='reduce'?'{:accumulator-lease "10m"}':'{:returns '+out+'}')+' (fn ['+(verb=='reduce'?'total row':'row ctx')+'] '+body+'))\n'
            else source+='    '+verb+'('+CatalogRecipes.literal(name,false)+', '+(verb=='reduce'?out+', ':'')+input+', '+(verb=='reduce'?"accumulatorLease: '10m'":'returns: '+out)+') { '+(verb=='reduce'?'total, row':'row, ctx')+' ->\n        '+body+'\n    }\n'
        }
        source+=clj?']}))\n(def visual-publication (wf/publish! console '+CatalogRecipes.literal(graph.group,true)+' visual-definition))\nvisual-publication\n':'}\nvisualPublication = console.publishWorkflow([group: '+CatalogRecipes.literal(graph.group,false)+'], visualDefinition)\nvisualPublication\n'
        def publish=WorkspaceStore.block('code','Publish workflow AgentCard',source);publish.role='publish';publish.language=graph.language;publish.publication=[kind:'agent'];doc.blocks.add(publish)
        String last=type(stages.last());boolean reduced=stages.last().kind=='reduce'
        String client=clj?'(let [id (str (java.util.UUID/randomUUID))\n      submission (.submitWorkflow console (get visual-publication "revision") (Input. id id 7.0 "[]"))]\n  '+(reduced?'(loop [deadline (+ (System/nanoTime) 10000000000)] (let [current (.workflowCurrent console (get visual-publication "revision") "stage_'+stages.last().id+'" id)] (if (or (.isPresent current) (>= (System/nanoTime) deadline)) current (do (Thread/sleep 50) (recur deadline)))))':'(wf/await! submission '+last+' {:timeout "10s"})')+')\n':'import '+graph.namespace+'.*\ndef id = UUID.randomUUID().toString()\ndef submission = console.submitWorkflow(visualPublication.revision, new Input(id, id, 7d, "[]"))\n'+(reduced?'def deadline = System.nanoTime() + 10000000000L\ndef current\nwhile (System.nanoTime() < deadline) {\n    current = console.workflowCurrent(visualPublication.revision, "stage_'+stages.last().id+'", id)\n    if (current.present) break\n    Thread.sleep(50)\n}\ncurrent // First snapshot, not a finite-batch completion guarantee.':'submission.await('+last+", timeout: '10s')")+'\n'
        if(clj)client='(let [publication (first (filter #(= (get % "revision") (get visual-publication "revision")) (.publications console)))\n      missing (into {} (filter (fn [[k v]] (not= "ready" (get v "state"))) (get-in publication ["workflow" "dependencies"]))) ]\n  (if (seq missing) {:status "waiting-for-dependencies" :dependencies missing :next "Start the providers or join their group, wait for discovery, then rerun this cell. No input was submitted."}\n    (do '+client+')))\n'
        else client=client.replace('import '+graph.namespace+'.*\n','import '+graph.namespace+'.*\ndef publication = console.publications().find { it.revision == visualPublication.revision }\ndef missing = publication.workflow.dependencies.findAll { alias, dependency -> dependency.state != "ready" }\nif (missing) return [status:"waiting-for-dependencies", dependencies:missing, next:"Start providers or join their group, wait for discovery, then rerun this cell. No input was submitted."]\n')
        def submit=WorkspaceStore.block('code','Submit sample input',client);submit.language=graph.language;doc.blocks.add(submit)
        WorkspaceStore.validate(doc)
    }
}
