/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import java.nio.file.*
import java.util.concurrent.*
import ai.badmonkey.agentspaces.api.ad.*
import ai.badmonkey.agentspaces.api.space.Template

/** Explicit source execution with no Swing initialization; providers live in isolated workers. */
class NotebookServer implements AutoCloseable {
    final List<IsolatedSession> sessions=[]
    static void awaitInputs(SessionKernel kernel,List<Map> inputs){
        inputs.each{input->
            String group=input.group
            def g=kernel.runtime.context(group).group()
            ReadinessExamples.awaitAvailable('declared notebook input '+input,java.time.Duration.ofSeconds((input.timeoutSeconds?:20) as long)){
                if(input.assetLogicalName)return g.discovery().find(AssetCard){it.access().logicalName==input.assetLogicalName}.find()
                if(input.asset)return g.discovery().find(AssetCard){it.asset()==input.asset}.find()
                if(input.model)return g.discovery().find(ModelCard){it.name()==input.model}.find()
                if(input.space&&input.type){
                    Class type=kernel.schemas.resolve(input.type as String)
                    int count=g.space(input.space as String).readAll(Template.of(type),200).size()
                    return count>=(input.minCount?:1)?count:null
                }
                throw new IllegalArgumentException('Input requires asset, model, or space/type/minCount')
            }
        }
    }
    void run(Map doc,Path config,boolean requirePublication=true){
        WorkspaceStore.validate(doc)
        if(config==null)throw new IllegalArgumentException('Serving requires a peer YAML configuration')
        def session=new IsolatedSession();sessions.add(session)
        session.start(config,doc.session.defaultGroup as String).get(30,TimeUnit.SECONDS)
        List<Map> cells=doc.blocks.findAll{it.kind=='code'&&it.enabled}
        List ids=doc.layout.serve?.cells
        if(ids!=null){
            if(ids.toSet().size()!=ids.size()||!ids.every{id->cells.any{it.id==id}})throw new IllegalArgumentException('Serve profile must name distinct enabled code cells')
            cells=ids.collect{id->cells.find{it.id==id}}
        }
        Map context=NotebookPublications.context(doc)
        cells=cells.collect{new LinkedHashMap(it)+[notebookIdentity:context]}
        session.runNotebook(cells.findAll{it.role=='setup'}).get(60,TimeUnit.SECONDS)
        List inputs=(doc.layout.serve?.waitFor?:[]).collect{new LinkedHashMap(it)+[group:it.group?:doc.session.defaultGroup]}
        session.request('awaitInputs',[inputs:inputs]).get(120,TimeUnit.SECONDS)
        session.runNotebook(cells.findAll{it.role!='setup'}).get(120,TimeUnit.SECONDS)
        if(requirePublication&&!(session.metadata.publications?:[]).any{it.state=='active'})throw new IllegalStateException('Notebook completed without an active publication. Check not-ready results and Publish cells.')
    }
    List<Map> publications(){sessions.collectMany{it.metadata.publications?:[]}}
    @Override synchronized void close(){sessions.reverseEach{it.close()};sessions.clear()}
    static void launch(String[] args){
        List<String> options=args.toList()
        boolean project=options.remove('--serve-project')
        options.remove('--serve')
        Path yaml=null
        int index=options.indexOf('--yaml')
        if(index>=0){if(index+1>=options.size())throw new IllegalArgumentException('--yaml requires a file');yaml=Path.of(options[index+1]).toAbsolutePath();options.remove(index+1);options.remove(index)}
        if(options.size()!=1)throw new IllegalArgumentException('Use --serve notebook.agconsole.json [--yaml peer.yaml] or --serve-project project.json')
        def server=new NotebookServer()
        Runtime.runtime.addShutdownHook(new Thread({server.close()} as Runnable,'notebook-server-shutdown'))
        try{
            Path file=Path.of(options[0]).toAbsolutePath()
            if(project){
                Map loaded=ProjectActions.prepare(file)
                loaded.entries.each{entry->Path config=entry.config;if(config==null&&entry.document.session.configRef&&entry.file)config=WorkspaceStore.configPath(entry.file,entry.document.session.configRef as String);server.run(entry.document as Map,config,false)}
                if(!server.publications().any{it.state=='active'})throw new IllegalStateException('Project has no active publications')
            }else{
                Map doc=NotebookFiles.open(file)
                Path config=yaml?:((doc.session.configRef)?WorkspaceStore.configPath(file,doc.session.configRef as String):null)
                server.run(doc,config)
            }
            println 'PUBLICATIONS '+WorkspaceStore.JSON.writeValueAsString(server.publications())
            while(!Thread.currentThread().interrupted){
                if(server.sessions.any{it.process==null||!it.process.alive})throw new IllegalStateException('Notebook worker exited; serving stopped')
                Thread.sleep(1000)
            }
        }finally{server.close()}
    }
}
