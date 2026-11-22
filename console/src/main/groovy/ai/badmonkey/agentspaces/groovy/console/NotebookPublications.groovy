/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import ai.badmonkey.agentspaces.api.ad.*
import ai.badmonkey.agentspaces.api.space.*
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
        if(!spec.name?.toString()?.trim()||!spec.group?.toString()?.trim())throw new IllegalArgumentException('Publication name and group are required')
        def group=kernel.runtime.context(spec.group as String).group()
        String revision=UUID.randomUUID().toString()
        String cell=kernel.evaluatingBlock
        Map descriptor=[kind:kind,name:spec.name.toString(),version:(spec.version?:'1').toString(),revision:revision,
            group:spec.group.toString(),cell:cell,sourceHash:kernel.runs[cell]?.sourceHash,notebook:kernel.currentNotebook?:[:],
            state:'preparing',started:Instant.now().toString(),requestTag:'notebook.publication',requestTagValue:revision]
        new Handle(this,spec,descriptor,group)
    }
    Map asset(Map raw){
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
            Map access=h.route()+[mode:'read-only',version:h.data.version,snapshotHash:h.data.snapshotHash,rows:h.data.rows.toString()]
            if(s.entrySpace)access.putAll([entrySpace:s.entrySpace.toString(),entryType:(s.entryType instanceof Class)?s.entryType.name:s.entryType?.toString()?:shape])
            h.activate{new AssetCard(h.cardId(),h.group.identity().peerId(),h.group.id(),h.group.clock().instant(),h.ttl(),s.name as String,
                (s.uri?:h.cardId()) as String,(s.description?:s.name) as String,shape,(s.freshness?:'snapshot') as String,[rows:h.data.rows.toString()],access)}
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
            Map limits=h.route()+[features:(s.features?:'').toString()]
            h.activate{new ModelCard(h.cardId(),h.group.identity().peerId(),h.group.id(),h.group.clock().instant(),h.ttl(),s.name as String,h.data.version as String,
                (s.tasks?:['classify']) as List,(s.modality?:'tabular') as String,limits,(s.licence?:'') as String,
                [upstream:(s.upstream?:'notebook').toString(),notebookHash:(h.data.notebook.sourceHash?:h.data.sourceHash?:'').toString()],
                h.data.metrics.collectEntries{k,v->[(k):String.valueOf(v)]},[:],(s.residency?:[:]) as Map,(s.engine?:'notebook') as String,[h.group.identity().peerId()])}
            h.snapshot()
        }catch(Throwable e){h.close();throw e}
    }
    /** The agent binder owns the actual AgentCard, keys, action metadata and renewal. */
    Map agent(Map raw){
        Handle h=prepare('agent',raw)
        try{
            def binding=h.spec.binding
            if(binding==null||!binding.isRunning())throw new IllegalArgumentException('Supply a running bound agent as binding')
            h.resources.add(binding);h.provider=binding;h.data.card=SnapshotValues.freeze(binding.card());h.data.state='prepared'
            kernel.requireScope().manage(h);handles[h.data.revision as String]=h
            h.factory={binding.card()};kernel.pendingPublications.add(h)
            h.snapshot()
        }catch(Throwable e){h.close();throw e}
    }
    Map app(Map raw){
        Handle h=prepare('app',raw)
        try{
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
                'assembled','static',h.group.identity().peerId().value(),[],[],'',h.data.url as String,'',h.data.version as String,[],null,null,null,['text/html'],null)}
            h.snapshot()
        }catch(Throwable e){h.close();throw e}
    }
    static Object invoke(Object callback,Object... args){
        if(callback instanceof Closure)return callback.call(*args)
        if(callback instanceof clojure.lang.IFn){if(args.length==1)return callback.invoke(args[0]);if(args.length==2)return callback.invoke(args[0],args[1])}
        throw new IllegalArgumentException('Handler must be a Groovy closure or Clojure function')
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
        lane.read(Template.of(response).where('requestId',Matchers.eq(request.requestId())),timeout)
    }
    static class Handle implements AutoCloseable {
        final NotebookPublications registry
        final Map spec,data
        final def group
        final List<AutoCloseable> resources=[]
        volatile boolean closed
        def provider
        ScheduledExecutorService scheduler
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
                Advertisement card=factory.call()
                group.discovery().publish(new AdvertisementSigner().sign(card,group.identity()))
                synchronized(data){data.card=SnapshotValues.freeze(card);data.state='active';data.lastRenewed=Instant.now().toString();data.remove('error')}
            }}}
            synchronized(registry.activation){
                String previous=registry.activeRevisions[key]
                registry.activeRevisions[key]=data.revision
                try{publish.call()}catch(Throwable error){if(previous!=null)registry.activeRevisions[key]=previous;else registry.activeRevisions.remove(key);throw error}
            }
            scheduler=Executors.newSingleThreadScheduledExecutor(Thread.ofVirtual().factory())
            scheduler.scheduleWithFixedDelay({try{publish.call()}catch(Throwable e){synchronized(data){data.state='degraded';data.error=e.message};ConsoleLog.error('Publication renewal failed: '+data.name,e)}} as Runnable,20,20,TimeUnit.SECONDS)
        }
        Map snapshot(){synchronized(data){WorkspaceStore.JSON.readValue(WorkspaceStore.JSON.writeValueAsBytes(data),Map)}}
        @Override synchronized void close(){
            if(closed)return
            closed=true;scheduler?.shutdownNow()
            resources.reverseEach{try{it.close()}catch(Exception e){ConsoleLog.error('Publication cleanup failed',e)}}
            synchronized(data){data.state='stopped';data.stopped=Instant.now().toString()}
        }
    }
}
