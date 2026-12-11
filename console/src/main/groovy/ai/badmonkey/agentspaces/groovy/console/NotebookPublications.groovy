/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import ai.badmonkey.agentspaces.api.ad.*
import ai.badmonkey.agentspaces.api.space.*
import ai.badmonkey.agentspaces.cards.AssetCalls
import ai.badmonkey.agentspaces.cards.ChatApprovals
import ai.badmonkey.examples.cards.CatalogHost
import ai.badmonkey.examples.cards.models.TribuoClassifierModel
import ai.badmonkey.agentspaces.connect.*
import ai.badmonkey.agentspaces.connect.DataQueryEntries.*
import ai.badmonkey.agentspaces.connect.AssetInvocations.*
import ai.badmonkey.agentspaces.identity.AdvertisementSigner
import ai.badmonkey.agentspaces.groovy.Agents
import ai.badmonkey.agentspaces.groovy.console.publication.PublicationProtocol.*
import java.time.*
import java.security.MessageDigest
import java.util.concurrent.*

/** Live publication ownership stays in the notebook worker; only inert descriptors leave it. */
class NotebookPublications {
    final Object activation=new Object()
    final Map<String,String> activeRevisions=[:]
    final SessionKernel kernel
    final Map<String,Handle> handles=new ConcurrentHashMap<>()
    NotebookPublications(SessionKernel kernel){this.kernel=kernel}
    static String digest(Object payload){MessageDigest.getInstance('SHA-256').digest(payload as byte[]).encodeHex().toString()}
    static Map options(Map input){
        Map result=[:]
        input.each { key, value -> result.put(key.toString().replaceFirst('^:', ''), value) }
        return result
    }
    static Map strings(Object value,String field){
        if(value==null)return [:]
        if(!(value instanceof Map))throw new IllegalArgumentException(field+' must be a map')
        options(value as Map).collectEntries{k,v->
            if(v==null||!(v instanceof CharSequence||v instanceof Number||v instanceof Boolean))throw new IllegalArgumentException(field+'.'+k+' must be a scalar value')
            [(k):v.toString()]
        }
    }
    static Map metadata(Object value,Map managed,String field){
        Map declared=strings(value,field)
        managed.each{k,v->if(declared.containsKey(k)&&declared[k]!=String.valueOf(v))throw new IllegalArgumentException(field+'.'+k+' is derived from the running provider')}
        declared+managed
    }
    static Map definition(Closure code){
        def builder=new Definition()
        Closure configured=code.rehydrate(builder,code.owner,code.thisObject);configured.resolveStrategy=Closure.DELEGATE_FIRST;configured.call()
        builder.spec
    }
    static class Definition {
        final Map spec=[:]
        def methodMissing(String name,Object arguments){Object[] args=(Object[])arguments;if(args.length!=1)throw new IllegalArgumentException(name+' takes one value');spec[name]=args[0]}
        void snapshot(Map metadata,List rows){spec.putAll(metadata);spec.snapshot=rows}
        void query(Map metadata,Class request){spec.space=metadata.space;spec.requestType=request;spec.responseType=metadata.returns}
    }
    static Map context(Map doc){[id:doc.id,title:doc.title,sourceHash:digest(WorkspaceStore.JSON.writeValueAsBytes(doc))]}
    List<Map> snapshots(){handles.values().collect{it.snapshot()}.sort{it.name+it.revision}}
    Handle prepare(String kind,Map raw){
        if(kernel.runtime==null)throw new IllegalStateException('Start the notebook peer before publishing')
        kernel.requireScope()
        if(kernel.currentRole!='publish')throw new IllegalStateException('Set this cell role to publish before publishing a service')
        handles.values().findAll{it.closed}.sort{it.data.started}.take(Math.max(0,handles.size()-200)).each{handles.remove(it.data.revision)}
        if(handles.values().count{!it.closed}>=512)throw new IllegalStateException('Stop an existing publication before adding more')
        Map spec=options(raw)
        ['id','issuer','issued','ttl','spill'].each{field->if(spec.containsKey(field))throw new IllegalArgumentException(field+' is managed by the notebook runtime')}

        if(!spec.name?.toString()?.trim()||!spec.group?.toString()?.trim())throw new IllegalArgumentException('Publication name and group are required')
        def group=kernel.runtime.context(spec.group as String).group()
        String revision=UUID.randomUUID().toString()
        String cell=kernel.evaluatingBlock
        Map descriptor=[kind:kind,name:spec.name.toString(),version:(spec.version?:'1').toString(),revision:revision,
            group:spec.group.toString(),cell:cell,sourceHash:kernel.runs[cell]?.sourceHash,notebook:kernel.currentNotebook?:[:],
            state:'preparing',started:Instant.now().toString(),requestTag:'notebook.publication',requestTagValue:revision]
        new Handle(this,spec,descriptor,group)
    }
    Map workflow(Map raw,ai.badmonkey.agentspaces.groovy.workflow.WorkflowDefinition definition){
        Handle h=prepare('agent',options(raw)+[name:definition.name,version:definition.version])
        try{
            h.workflowDefinition=definition
            h.data.workflow=definition.validate(h.group)
            h.factory={h.workflowRun.card()}
            h.data.state='prepared'
            kernel.requireScope().manage(h);handles[h.data.revision as String]=h
            kernel.pendingPublications.add(h)
            h.snapshot()
        }catch(Throwable error){h.close();throw error}
    }
    Map catalog(Map raw){
        Map spec=options(raw)
        if(spec.root instanceof java.nio.file.Path)spec.root=spec.root.toString()
        spec=PublicationData.copy(spec) as Map
        String kind=spec.type=='chart-app'?'app':spec.type in ['classifier','regressor','anomaly']?'model':'asset'
        Handle h=prepare(kind,spec)
        try{
            def host=new CatalogHost(spec.group.toString(),h.group.id(),h.group.identity(),h.group.clock(),h.group.space('data'),h.group.discovery(),{String name->h.group.space(name)} as java.util.function.Function)
            h.catalog=host.prepare(spec.type as String,spec)
            h.resources.add(h.catalog)
            [DataQuery,DataResult,AssetInvocation,AssetInvocationResult,TribuoClassifierModel.PredictionRequest,TribuoClassifierModel.PredictionResult,ai.badmonkey.examples.cards.models.CatalogModel.Input,ai.badmonkey.examples.cards.models.CatalogModel.Output].each{kernel.schemas.register(it)}
            h.data.putAll([catalogType:spec.type,url:h.catalog.snapshot().url])
            h.activate{h.catalog.primaryCard()}
            h.snapshot()
        }catch(Throwable error){h.close();throw error}
    }
    AssetCalls.ApprovalVerifier chatApprovals(String groupName,String spaceName){
        if(kernel.runtime==null)throw new IllegalStateException('Start the peer before creating a chat verifier')
        def lane=kernel.runtime.context(groupName).group().space(spaceName)
        new ChatApprovals({->lane.readAllEntries(Template.of(Object),2000).findAll{it.type().tokenize('#')[0].endsWith('ChatMessage')}.collect{entry->new ChatApprovals.Line(PublicationData.copy(entry.value()) as Map,entry.issuer().peer().value())}} as java.util.function.Supplier)
    }
    Map standardAsset(Map raw){
        Handle h=prepare('asset',raw)
        try{
            Map spec=h.spec
            if(spec.space!='data')throw new IllegalArgumentException('Standard notebook assets use the shared data space')
            boolean readable=spec.snapshot instanceof List
            List rows=readable?PublicationData.copy(spec.snapshot) as List:[]
            if(rows.size()>200)throw new IllegalArgumentException('Asset snapshot exceeds 200 rows')
            String json=WorkspaceStore.JSON.writeValueAsString(rows)
            if(json.getBytes('UTF-8').length>2097152)throw new IllegalArgumentException('Asset snapshot exceeds 2 MiB')
            List<Map<String,String>> table=rows.collect{row->
                if(!(row instanceof Map))throw new IllegalArgumentException('Standard query rows must be records or maps')
                row.collectEntries{k,v->if(v==null)throw new IllegalArgumentException('Standard row values must not be null');[(k.toString()):v.toString()]}
            }
            Map operations=spec.operations?:[:]
            if(!readable&&operations.isEmpty())throw new IllegalArgumentException('Declare snapshot or operations')
            // Content-versioned wire asset identity prevents stale cache reuse on replacement.
            String asset=readable?spec.name+'@'+digest(json.getBytes('UTF-8')):spec.name.toString()
            Map access=[mode:readable?(operations.isEmpty()?'read-only':'read-invoke'):'invoke',protocol:readable?'aspace:cap/data-query':AssetInvocations.CAPABILITY,
                space:'data',logicalName:spec.name.toString(),version:h.data.version,
                requestType:readable?DataQuery.name:AssetInvocation.name,responseType:readable?DataResult.name:AssetInvocationResult.name]
            if(readable)access.putAll([query:'aspace:cap/data-query',parameters:'',required:''])
            if(!operations.isEmpty())access.putAll([invoke:AssetInvocations.CAPABILITY,'invoke-ops':operations.keySet().join(',')])
            if(spec.inputSchema)access['input-schema']=spec.inputSchema.toString()
            if(spec.entrySpace)access.putAll([entrySpace:spec.entrySpace.toString(),entryType:spec.entryType.name])
            (spec.effects?:[:]).each{k,v->if(!operations.containsKey(k.toString()))throw new IllegalArgumentException('Unknown effects operation '+k);access['effects.'+k]=AssetCalls.effects(v)}
            (spec.confirm?:[:]).each{k,v->if(!operations.containsKey(k.toString())||!(v=='chat'||v=='alert'||v.toString().startsWith('#')))throw new IllegalArgumentException('Invalid confirmation operation/policy '+k);access['hitl.'+k]=v.toString()}
            access=metadata(spec.access,access,'access')
            def verifier=spec.approvalVerifier
            if(verifier!=null&&!(verifier instanceof AssetCalls.ApprovalVerifier))throw new IllegalArgumentException('approvalVerifier must implement ApprovalVerifier')
            if(readable&&operations.isEmpty()&&access.parameters)throw new IllegalArgumentException('Snapshot queries accept no named parameters')
            Duration freshness=Duration.parse((spec.freshness?:'PT30S').toString())
            if(freshness.zero||freshness.negative)throw new IllegalArgumentException('Standard query freshness must be positive')
            Closure factory={new AssetCard(h.cardId(),h.group.identity().peerId(),h.group.id(),h.group.clock().instant(),h.ttl(),asset,
                (spec.uri?:h.cardId()).toString(),(spec.description?:spec.name).toString(),(spec.shape?:'table:snapshot:'+((table?table[0].keySet():[]).join(','))).toString(),
                freshness.toString(),strings(spec.costHints,'costHints')+[rows:rows.size().toString()],access)}
            AssetProvider adapter=[
                describeAssets:{group,issuer,now->[factory.call()]},
                query:{String requested,Map params->
                    if(requested!=asset||!readable)return AssetProvider.QueryResult.failed('Unknown query asset')
                    if(!AssetCalls.decode(access,params).values().isEmpty())return AssetProvider.QueryResult.failed('This snapshot accepts no parameters')
                    AssetProvider.QueryResult.of(table)
                },
                invoke:{String requested,String operation,Map params,String invocationId,def requester,def signer=null,def attestingKey=null-> // map coercion routes every invoke overload here, the 7-argument one included
                    if(requested!=asset||!operations.containsKey(operation))return AssetProvider.InvokeResult.failed('unknown-operation','notebook','Unknown operation')
                    try{
                        def decoded=AssetCalls.decode(access,params)
                        def permit=AssetCalls.authorize(factory.call(),operation,decoded,invocationId,requester,verifier)
                        try{
                            Map result=PublicationData.copy(invoke(operations[operation],decoded.values(),invocationId)) as Map
                            def response=AssetProvider.InvokeResult.of(result.collectEntries{k,v->[(k.toString()):String.valueOf(v)]})
                            permit.commit();response
                        }finally{permit.close()}
                    }catch(AssetCalls.ConfirmationRequired e){AssetProvider.InvokeResult.failed('confirmation-required','notebook',e.message)}catch(IllegalArgumentException e){AssetProvider.InvokeResult.failed('bad-params','notebook',e.message)}
                }
            ] as AssetProvider
            [DataQuery,DataResult,AssetInvocation,AssetInvocationResult].each{kernel.schemas.register(it)}
            h.connector=new ConnectorRuntime(h.group.space('data'),h.group.discovery(),h.group.identity(),
                'notebook-'+h.data.revision,adapter,h.group.id(),h.group.clock(),Duration.ofSeconds(30))
            h.resources.add(h.connector)
            h.data.putAll([protocol:access.protocol,asset:asset,rows:rows.size(),snapshotHash:digest(json.getBytes('UTF-8'))])
            h.activate(factory)
            h.snapshot()
        }catch(Throwable error){h.close();throw error}
    }
    Map asset(Map raw){
        if(options(raw).protocol in ['data-query','asset-invoke'])return standardAsset(raw)

        Handle h=prepare('asset',raw)
        try{
            Map s=h.spec
            if(!(s.snapshot instanceof List)||s.snapshot.size()>200)throw new IllegalArgumentException('Asset snapshot must be a list of at most 200 rows')
            if(s.schema instanceof Class&&!s.snapshot.every{s.schema.isInstance(it)})throw new IllegalArgumentException('Asset rows must match the declared schema')
            String shape=(s.shape?:((s.schema instanceof Class)?s.schema.name:null))
            if(!shape)throw new IllegalArgumentException('Declare asset schema or shape')
            String json=WorkspaceStore.JSON.writeValueAsString(PublicationData.copy(s.snapshot))
            if(json.getBytes('UTF-8').length>2097152)throw new IllegalArgumentException('Asset snapshot exceeds 2 MiB; publish a content reference instead')
            h.data.putAll([rows:s.snapshot.size(),snapshotHash:digest(json.getBytes('UTF-8')),shape:shape])
            Class request=s.requestType?:DatasetQuery,response=s.responseType?:DatasetReply
            if((request!=DatasetQuery||response!=DatasetReply)&&s.reply==null)throw new IllegalArgumentException('Custom asset wire types require a reply handler')
            h.bind(request,response,{req->s.reply!=null?invoke(s.reply,req,json):new DatasetReply(req.requestId(),s.name as String,h.data.revision as String,json)})
            Map access=metadata(s.access,h.route()+[mode:'read-only',version:h.data.version,snapshotHash:h.data.snapshotHash,rows:h.data.rows.toString()],'access')
            if(s.entrySpace)access.putAll([entrySpace:s.entrySpace.toString(),entryType:(s.entryType instanceof Class)?s.entryType.name:s.entryType?.toString()?:shape])
            h.activate{new AssetCard(h.cardId(),h.group.identity().peerId(),h.group.id(),h.group.clock().instant(),h.ttl(),s.name as String,
                (s.uri?:h.cardId()) as String,(s.description?:s.name) as String,shape,(s.freshness?:'snapshot') as String,strings(s.costHints,'costHints')+[rows:h.data.rows.toString()],access)}
            h.snapshot()
        }catch(Throwable e){h.close();throw e}
    }
    Map model(Map raw){
        Handle h=prepare('model',raw)
        try{
            Map s=h.spec
            if(!(s.requestType instanceof Class)||!(s.responseType instanceof Class)||s.predict==null)throw new IllegalArgumentException('Model requires requestType, responseType and predict')
            h.bind(s.requestType as Class,s.responseType as Class,{req->invoke(s.predict,req)})
            h.data.metrics=options((s.metrics?:[:]) as Map)
            Map managedLimits=h.route()
            if(s.toolName)managedLimits.toolAsset=s.toolName.toString()
            Map limits=metadata(s.limits,managedLimits,'limits')
            if(s.features!=null)limits.features=s.features.toString()
            Map provenance=strings(s.provenance,'provenance')
            if(provenance.admittedBy)throw new IllegalArgumentException('provenance.admittedBy requires registry admission; the notebook cannot assert it')
            provenance=metadata(provenance,[notebookHash:(h.data.notebook.sourceHash?:h.data.sourceHash?:'').toString()],'provenance')
            provenance.upstream=(s.upstream?:provenance.upstream?:'notebook').toString()
            if(s.servers!=null && s.servers.collect{it.toString()} != [h.group.identity().peerId().value()])throw new IllegalArgumentException('servers must identify this notebook serving peer')
            Map evaluations=strings(s.evals,'evals')+strings(s.metrics,'metrics')
            h.activate{new ModelCard(h.cardId(),h.group.identity().peerId(),h.group.id(),h.group.clock().instant(),h.ttl(),s.name as String,h.data.version as String,
                (s.tasks?:['classify']) as List,(s.modality?:'tabular') as String,limits,(s.licence?:'') as String,
                provenance,evaluations,strings(s.costHints,'costHints'),strings(s.residency,'residency'),(s.engine?:'notebook') as String,[h.group.identity().peerId()])}
            if(s.toolName){
                if(s.toolRequest==null)throw new IllegalArgumentException('toolName requires toolRequest')
                standardAsset([effects:[predict:'reads'],name:s.toolName,group:s.group,version:s.version,space:'data',protocol:'asset-invoke',
                    description:'Prediction tool for '+s.name,inputSchema:s.inputSchema,
                    operations:[predict:{Map params,String id->invoke(s.predict,invoke(s.toolRequest,params.collectEntries{k,v->[(k):v==null?null:v.toString()]},id))}]])
            }
            h.snapshot()
        }catch(Throwable e){h.close();throw e}
    }
    /** The agent binder owns the actual AgentCard, keys, action metadata and renewal. */
    Map agent(Map raw){
        Handle h=prepare('agent',raw)
        try{
            def binding=h.spec.binding
            if(binding==null||!binding.isRunning())throw new IllegalArgumentException('Supply a running bound agent as binding')
            if(binding.card().group()!=h.group.id()||binding.card().issuer()!=h.group.identity().peerId())throw new IllegalArgumentException('Adopt a binding owned by this notebook peer and group')
            def overrides=AgentCard.recordComponents*.name.findAll{h.spec.containsKey(it)&&!(it in ['group'])}
            if(overrides)throw new IllegalArgumentException('Configure AgentCard attributes on the binding before publication: '+overrides.join(', '))
            h.resources.add(binding);h.provider=binding;h.data.card=SnapshotValues.freeze(binding.card());h.data.state='prepared'
            kernel.requireScope().manage(h);handles[h.data.revision as String]=h
            h.factory={binding.card()};kernel.pendingPublications.add(h)
            h.snapshot()
        }catch(Throwable e){h.close();throw e}
    }
    Map contentCollection(Map raw){
        Handle h=prepare('asset',raw)
        try{
            def content=kernel.runtime.context(h.spec.group.toString()).content().orElseThrow{new IllegalStateException('Enable content before publishing a collection')}
            def collection=new ai.badmonkey.agentspaces.content.CollectionAssetProvider(content,[ai.badmonkey.agentspaces.content.CollectionAssetProvider.Collection.all(h.spec.name.toString(),'Notebook artifact collection')])
            Closure cards={group,issuer,now->collection.describeAssets(group,issuer,now).collect{c->new AssetCard(c.id(),c.issuer(),c.group(),c.issued(),c.ttl(),c.asset(),c.uri(),c.description(),c.shape(),c.freshness(),c.costHints(),c.access()+[query:'aspace:cap/data-query',space:'data',logicalName:h.spec.name.toString()])}}
            def provider=[describeAssets:cards,query:{String asset,Map params->collection.query(asset,params)}] as AssetProvider
            h.connector=new ConnectorRuntime(h.group.space('data'),h.group.discovery(),h.group.identity(),'collection-'+h.data.revision,provider,h.group.id(),h.group.clock(),Duration.ofSeconds(30))
            h.resources.add(h.connector);h.activate{cards(h.group.id(),h.group.identity().peerId(),h.group.clock().instant()).first()};h.snapshot()
        }catch(Throwable e){h.close();throw e}
    }
    Map surfaceApp(Map raw){
        Handle h=prepare('app',raw)
        try{
            Map spec=h.spec
            if(!(spec.binding?.isRunning()))throw new IllegalArgumentException('Supply a live surface-feed binding')
            if(spec.binding.card().issuer()!=h.group.identity().peerId()||spec.binding.card().group()!=h.group.id())throw new IllegalArgumentException('Feed must be owned by this peer and group')
            h.resources.add(spec.binding)
            def ui=new AppCard.Ui('a2ui','1.0',[ai.badmonkey.agentspaces.a2ui.Surface.BASIC_CATALOG,ai.badmonkey.agentspaces.a2ui.VizCatalog.ID],spec.binding.card().agent().localName(),'views',['main'])
            h.activate{new AppCard(h.cardId(),h.group.identity().peerId(),h.group.id(),h.group.clock().instant(),h.ttl(),spec.name.toString(),'fed','a2ui',h.group.identity().peerId().value(),[spec.group+'/views'],['refresh'],'','','',h.data.version,[],ui,null,null,null,null)}
            h.snapshot()
        }catch(Throwable e){h.close();throw e}
    }
    Map app(Map raw){
        Handle h=prepare('app',raw)
        try{
            Map spec=h.spec
            if(spec.kind!=null&&spec.kind!='assembled'||spec.shape!=null&&spec.shape!='static')throw new IllegalArgumentException('publishApp serves assembled/static HTML; other app connections need their own provider')
            ['reads','actions','views'].each{field->if(spec[field])throw new IllegalArgumentException('Static HTML does not declare live '+field)}
            if(spec.ui!=null||spec.idpClient)throw new IllegalArgumentException('Static HTML does not provide an A2UI feed or identity-provider sign-on')
            if(spec.formats!=null&&spec.formats!=['text/html'])throw new IllegalArgumentException('Static HTML serves text/html')
            if(spec.origin!=null&&!(spec.origin instanceof AppCard.Origin)&&!(spec.origin instanceof Map))throw new IllegalArgumentException('origin must be an AppCard.Origin or map')
            AppCard.Origin origin=spec.origin instanceof AppCard.Origin?spec.origin:spec.origin instanceof Map?
                new AppCard.Origin(spec.origin.system as String,spec.origin.ref as String,(spec.origin.version?:'') as String,spec.origin.attrs==null?null:strings(spec.origin.attrs,'origin.attrs')):null
            String html=h.spec.html
            if(html==null)throw new IllegalArgumentException('App publication requires an HTML presentation')
            byte[] bytes=html.getBytes('UTF-8')
            if(bytes.length>16777216)throw new IllegalArgumentException('App presentation exceeds 16 MiB')
            String host=(h.spec.host?:'127.0.0.1') as String
            String advertised=(h.spec.advertisedHost?:host) as String
            if(advertised in ['0.0.0.0','::'])throw new IllegalArgumentException('Set advertisedHost to a reachable address when binding all interfaces')
            def server=com.sun.net.httpserver.HttpServer.create(new InetSocketAddress(host,0),0)
            h.resources.add({server.stop(0)} as AutoCloseable)
            server.createContext('/'){exchange->
                exchange.responseHeaders.set('Content-Type','text/html; charset=utf-8')
                exchange.responseHeaders.set('Content-Security-Policy',"default-src 'none'; style-src 'unsafe-inline'; img-src data:; base-uri 'none'; form-action 'none'")
                exchange.sendResponseHeaders(200,bytes.length);exchange.responseBody.withCloseable{it.write(bytes)}
            };server.start()
            h.data.url=new URI('http',null,advertised,server.address.port,'/',null,null).toString()
            h.data.artifactHash=digest(bytes)
            h.activate{new AppCard(h.cardId(),h.group.identity().peerId(),h.group.id(),h.group.clock().instant(),h.ttl(),h.spec.name as String,
                'assembled','static',(spec.owner?:h.group.identity().peerId().value()).toString(),[],[],'',h.data.url as String,(spec.pkg?:'').toString(),h.data.version as String,[],null,
                new AppCard.Host(h.data.url as String,server.address.port,h.group.identity().peerId().value(),'/','none',h.group.identity().peerId().value(),Instant.parse(h.data.started as String),'serving'),origin,['text/html'],null)}
            h.snapshot()
        }catch(Throwable e){h.close();throw e}
    }
    static Object invoke(Object callback,Object... args){
        if(callback instanceof Closure)return callback.call(*args)
        if(callback instanceof clojure.lang.IFn){if(args.length==1)return callback.invoke(args[0]);if(args.length==2)return callback.invoke(args[0],args[1])}
        throw new IllegalArgumentException('Handler must be a Groovy closure or Clojure function')
    }
    static Object invokeAgentAction(def group,AgentCard card,String name,Object request,Class response,Duration timeout){
        if(group.id()!=card.group())throw new IllegalArgumentException('Card belongs to another group')
        if(timeout==null||timeout.zero||timeout.negative||timeout>Duration.ofMinutes(5))throw new IllegalArgumentException('Timeout must be positive and at most five minutes')
        def action=card.actions()?.find{it.name()==name}
        if(action==null||!(action.kind() in ['take','notify','ordered-take','embabel-action']))throw new IllegalArgumentException('Choose an invocable declared action')
        def schema=group.schemaRegistry()
        if(request==null||!request.class.isRecord()||!response.isRecord())throw new IllegalArgumentException('Supply locally defined request and response records')
        String input=schema.register(request.class),output=schema.register(response)
        if(!action.consumes().any{it==input||it==request.class.name}||!action.produces().any{it==output||it==response.name})throw new IllegalArgumentException('Local types do not match the declared action')
        String lane=action.space()?:card.spaceBindings()[input]?:card.spaceBindings()[request.class.name]
        if(!lane&&group.spaceNames().size()==1)lane=group.spaceNames().first()
        if(!lane)throw new IllegalArgumentException('Action has no unambiguous input space')
        String resultLane=card.spaceBindings()[output]?:card.spaceBindings()[response.name]?:lane
        def shared=(request.class.recordComponents*.name).intersect(response.recordComponents*.name)
        if(shared.empty)throw new IllegalArgumentException('Use a correlated request/reply action; chat actions use their thread')
        Map tags = [:]
        if(action.kind()=='embabel-action')tags.put('aspace.action',card.agent().localName()+'.'+name)
        def resultSpace=group.space(resultLane)
        def template=Template.of(response)
        shared.each{field->template=template.where(field.toString(),Matchers.eq(request.getClass().getMethod(field.toString()).invoke(request)))}
        def prior=resultSpace.readAllEntries(template,200)
        if(prior.size()>=200)throw new IllegalStateException('Too many matching prior results; use a fresh correlation id')
        Set baseline=prior.collect{it.entryId()} as Set
        group.space(lane).write(request,Lease.of(Duration.ofSeconds(30)),tags)
        def correlation=ai.badmonkey.agentspaces.agent.remote.Correlation.sharedFields()
        long deadline=System.nanoTime()+timeout.toNanos()
        while(System.nanoTime()<deadline){
            def result=resultSpace.readAllEntries(template,200).find{!baseline.contains(it.entryId())&&it.issuer().peer()==card.issuer()&&correlation.matches(request,it.value())}
            if(result)return Optional.of(result.value())
            Thread.sleep(20)
        }
        Optional.empty()
    }
    static Object request(def group,Advertisement card,Object request,Class response,Duration timeout){
        if(timeout==null||timeout.zero||timeout.negative)throw new IllegalArgumentException('Request timeout must be positive')
        if(group.id()!=card.group())throw new IllegalArgumentException('Card belongs to a different group')
        Map route=card instanceof AssetCard?card.access():card instanceof ModelCard?card.limits():null
        if(route==null||!route.space)throw new IllegalArgumentException('Card does not declare a typed space request endpoint')
        if(route.requestType!=request.getClass().name||route.responseType!=response.name)throw new IllegalArgumentException('Request/response types do not match card')
        def lane=group.space(route.space as String)
        Map tags=route.requestTag ? [(route.requestTag as String):route.requestTagValue as String]:[:]
        lane.write(request,Lease.of(Duration.ofSeconds(30)),tags)
        def template=Template.of(response).where('requestId',Matchers.eq(request.requestId()))
        long deadline=System.nanoTime()+timeout.toNanos()
        while(System.nanoTime()<deadline){
            def issued=lane.readAllIssued(template,200).find{it.issuer().peer()==card.issuer()}
            if(issued)return Optional.of(issued.entry())
            Thread.sleep(20)
        }
        Optional.empty()
    }
    static class Handle implements AutoCloseable {
        final NotebookPublications registry
        final Map spec,data
        final def group
        final List<AutoCloseable> resources=[]
        volatile boolean closed
        def provider
        ScheduledExecutorService scheduler
        ai.badmonkey.agentspaces.groovy.workflow.WorkflowDefinition workflowDefinition
        ai.badmonkey.agentspaces.groovy.workflow.WorkflowRun workflowRun
        CatalogHost.HostedCard catalog
        ConnectorRuntime connector
        ai.badmonkey.agentspaces.discovery.AppCardPublisher appPublisher
        boolean connectorStarted=false
        Closure factory
        Handle(NotebookPublications registry,Map spec,Map data,def group){this.registry=registry;this.spec=spec;this.data=data;this.group=group}
        Duration ttl(){Duration.ofSeconds(60)}
        String cardId(){'aspace://'+group.id().value()+'/'+data.kind+'/'+URLEncoder.encode(data.name as String,'UTF-8')+'@'+URLEncoder.encode(data.version as String,'UTF-8')+'/peer/'+group.identity().peerId().value()}
        Map route(){[space:spec.space.toString(),requestType:spec.requestType?.name?:DatasetQuery.name,responseType:spec.responseType?.name?:DatasetReply.name,requestTag:data.requestTag,requestTagValue:data.requestTagValue,correlationField:'requestId']}
        void bind(Class request,Class response,Closure handler){
            if(!spec.space)throw new IllegalArgumentException('Declare request space')
            group.space(spec.space as String)
            registry.kernel.schemas.register(request);registry.kernel.schemas.register(response)
            if(!request.recordComponents.any{it.name=='requestId'&&it.type==String}||!response.recordComponents.any{it.name=='requestId'&&it.type==String})throw new IllegalArgumentException('Published request and response records require String requestId')
            Map options=[space:spec.space.toString(),pollTimeout:'200ms',tags:[data.requestTag+'='+data.requestTagValue],returns:response]
            Class input=request
            provider=group.bind(Agents.agent([description:(spec.description?:spec.name).toString(),goals:['Serve '+spec.name]],'notebook-'+data.revision){take(options,input){req->Object result=handler.call(req);if(!response.isInstance(result)||result.requestId()!=req.requestId())throw new IllegalStateException('Publication returned an incompatible or uncorrelated response');result}})
            resources.add(provider)
        }
        void activate(Closure<Advertisement> factory){
            this.factory=factory
            data.card=SnapshotValues.freeze(factory.call()) // validate without advertising
            data.state='prepared'
            registry.kernel.requireScope().manage(this)
            registry.handles[data.revision as String]=this
            registry.kernel.pendingPublications.add(this)
        }
        void commit(){
            String key=data.group+':'+data.kind+':'+data.name+':'+data.version
            Closure publish={synchronized(registry.activation){synchronized(this){
                if(registry.activeRevisions[key]!=data.revision)return
                if(closed||provider!=null&&!provider.isRunning())throw new IllegalStateException('Publication provider stopped')
                if(workflowDefinition!=null&&workflowRun==null){
                    workflowRun=workflowDefinition.start(group,'workflow-'+data.name+'-v'+data.version)
                    provider=workflowRun;resources.add(workflowRun)
                }
                Advertisement card=factory.call()
                Advertisement advertised=card
                if(catalog!=null){catalog.start();def status=catalog.snapshot();if(status.state=='degraded')throw new IllegalStateException(status.error as String);advertised=catalog.advertisedCard()}else if(connector!=null){
                    if(!connectorStarted){connector.start();connectorStarted=true}else connector.refreshCards()
                }else if(card instanceof AppCard){
                    if(appPublisher==null)appPublisher=new ai.badmonkey.agentspaces.discovery.AppCardPublisher(group.identity(),group.discovery())
                    advertised=appPublisher.publish(card).get(10,TimeUnit.SECONDS)
                }else group.discovery().publish(new AdvertisementSigner().sign(card,group.identity()))
                synchronized(data){data.card=SnapshotValues.freeze(advertised);data.locallyObserved=group.discovery().find(Advertisement,{ad->ad.id()==advertised.id()&&ad.issuer()==advertised.issuer()&&ad.issued()==advertised.issued()} as java.util.function.Predicate).size()>0;data.state='active';data.lastRenewed=Instant.now().toString();data.remove('error')}
            }}}
            synchronized(registry.activation){
                String previous=registry.activeRevisions[key]
                Handle prior=previous==null?null:registry.handles[previous]
                String priorBinding=null
                if(workflowDefinition!=null&&prior?.workflowRun!=null&&!prior.closed){
                    priorBinding=prior.workflowRun.card().agent().localName()
                    prior.workflowRun.close() // The binder forbids two definitions under one agent identity.
                }
                registry.activeRevisions[key]=data.revision
                try{
                    publish.call()
                    if(priorBinding!=null)prior.close()
                }catch(Throwable error){
                    workflowRun?.close()
                    if(previous!=null)registry.activeRevisions[key]=previous;else registry.activeRevisions.remove(key)
                    if(priorBinding!=null){
                        try{
                            prior.workflowRun=prior.workflowDefinition.start(prior.group,priorBinding)
                            prior.provider=prior.workflowRun;prior.resources.add(prior.workflowRun)
                            prior.data.card=SnapshotValues.freeze(prior.workflowRun.card());prior.data.state='active'
                        }catch(Throwable rollback){error.addSuppressed(rollback);prior.data.state='degraded';prior.data.error='Workflow rollback failed: '+rollback.message;ConsoleLog.error('Workflow rollback failed',rollback)}
                    }
                    throw error
                }
            }
            scheduler=Executors.newSingleThreadScheduledExecutor(Thread.ofVirtual().factory())
            scheduler.scheduleWithFixedDelay({try{publish.call()}catch(Throwable e){synchronized(data){data.state='degraded';data.error=e.message};ConsoleLog.error('Publication renewal failed: '+data.name,e)}} as Runnable,20,20,TimeUnit.SECONDS)
        }
        Map snapshot(){synchronized(data){
            data.serviceState=data.state
            data.admission='Not asserted · notebook-hosted capability'
            if(data.card instanceof Map){data.cardExpiresAt=Instant.parse(data.card.issued as String).plus(Duration.parse(data.card.ttl as String)).toString();data.discoveryState=closed?'Lapsing · cached card expires at '+data.cardExpiresAt:'Published locally · remote discovery is eventual'}
            if(workflowRun!=null)data.workflow=workflowRun.snapshot();WorkspaceStore.JSON.readValue(WorkspaceStore.JSON.writeValueAsBytes(data),Map)}}
        @Override synchronized void close(){
            if(closed)return
            closed=true;scheduler?.shutdownNow()
            if(appPublisher!=null){appPublisher.withdraw(cardId());appPublisher.close()}
            resources.reverseEach{try{it.close()}catch(Exception e){ConsoleLog.error('Publication cleanup failed',e)}}
            synchronized(data){data.state='stopped';data.stopped=Instant.now().toString()}
        }
    }
}
