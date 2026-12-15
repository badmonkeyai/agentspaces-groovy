/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console


import java.nio.file.Path
import java.util.concurrent.*
import java.util.function.Consumer

/** The entire peer/compiler lives here. stdin/stdout carry framed local commands only. */
class ConsoleWorkerMain {
    final SessionKernel kernel=new SessionKernel()
    ObservationAdapter observations
    final BlockingQueue<Map> outgoing=new ArrayBlockingQueue<>(512)
    volatile boolean closing
    long droppedOutput
    Map meta(){
        Map m=[publications:kernel.publications.snapshots(),generation:kernel.generation,schemas:kernel.schemas.names().collect{n->Class c=kernel.schemas.resolve(n);[name:n,fields:c.recordComponents.collect{[name:it.name,type:it.type.name]}]},
               declarations:new LinkedHashMap(kernel.declarations),scopes:kernel.scopes.collectEntries{k,v->[(k):v.size()]},
               unresponsive:kernel.unresponsive,cleanupFailed:kernel.cleanupFailed,bindingNames:[]]
        try{m.bindingNames=kernel.binding.variables.keySet().toList()}catch(Exception ignored){}
        if(kernel.runtime!=null)m.peer=[id:kernel.runtime.identity().peerId().value(),bind:kernel.runtime.properties().bind,groups:kernel.runtime.spaces().groupNames().collectEntries{g->[(g):kernel.runtime.context(g).group().spaceNames().toList()]}]
        m
    }
    void emit(Map frame,boolean output=false){
        if(output){if(!outgoing.offer(frame))droppedOutput++}
        else outgoing.put(frame)
    }
    Map event(Map source){
        Map copy=new LinkedHashMap(source)
        if(copy.containsKey('result'))copy.result=SnapshotValues.freeze(copy.result)
        if(copy.error){def text=new StringWriter();copy.error.printStackTrace(new PrintWriter(text));copy.error=text.toString().take(65536)}
        copy
    }
    static void main(String[] args){ConsoleLog.start('notebook-worker');new ConsoleWorkerMain().serve()}
    void serve(){
        def protocol=new DataOutputStream(new BufferedOutputStream(System.out))
        // Logging and unattributed user output cannot contaminate protocol stdout.
        System.setOut(new PrintStream(System.err,true,'UTF-8'))
        OutputRouter.install()
        kernel.listeners.add({Map e->
            if(e.output){String text=e.output as String;for(int i=0;i<text.length();i+=8192)emit([event:event(e+[output:text.substring(i,Math.min(text.length(),i+8192))])],true)}
            else emit([event:event(e),meta:meta()])
        } as Consumer<Map>)
        Thread.ofVirtual().name('worker-protocol-writer').start{
            try{while(!closing)WorkerFrames.write(protocol,outgoing.take())}catch(Throwable ignored){System.exit(3)}
        }
        def commands=Executors.newVirtualThreadPerTaskExecutor()
        try{
            def input=new DataInputStream(new BufferedInputStream(System.in))
            while(true){Map request=WorkerFrames.read(input);commands.submit{dispatch(request)}}
        }catch(EOFException ignored){}finally{closing=true;commands.shutdownNow();kernel.close()}
    }
    void dispatch(Map request){
        try{
            Object value=handle(request.command as String,(Map)(request.args?:[:]))
            if(value instanceof CompletableFuture){value.whenComplete{v,e->respond(request.id as String,v,e)}}
            else respond(request.id as String,value,null)
        }catch(Throwable e){respond(request.id as String,null,e)}
    }
    void respond(String id,Object value,Throwable error){
        if(error!=null){ConsoleLog.error('Worker command failed',error);while(error.cause!=null&&error.cause!=error)error=error.cause;emit([id:id,error:error.message?:error.class.simpleName,meta:meta()])}
        else {
            Map reply=[id:id,value:value,meta:meta(),droppedOutput:droppedOutput]
            if(WorkspaceStore.JSON.writeValueAsBytes(reply).length>WorkerFrames.MAX_BYTES)emit([id:id,error:'Worker response exceeds 16 MiB; reduce retained output before exporting',meta:meta()])
            else emit(reply)
        }
    }
    Object handle(String command,Map args){
        switch(command){
            case 'awaitInputs':return kernel.operation{NotebookServer.awaitInputs(kernel,(args.inputs?:[]) as List);null}
            case 'hello':return [pid:ProcessHandle.current().pid()]
            case 'start':return kernel.start(Path.of(args.path as String),args.group as String).thenApply{observations?.close();observations=new ObservationAdapter(kernel.runtime);null}
            case 'evaluate':return kernel.evaluate(args.block as Map,args.selected as String,(args.firstLine?:1) as int).thenApply{SnapshotValues.freeze(it)}
            case 'interrupt':kernel.interrupt();return null
            case 'stopBlock':return kernel.stopBlock(args.id as String)
            case 'reset':return kernel.reset().thenApply{observations?.close();observations=kernel.runtime==null?null:new ObservationAdapter(kernel.runtime);null}
            case 'stopPeer':observations?.close();observations=null;return kernel.stopPeer()
            case 'snapshot':return SnapshotValues.freeze(observations.snapshot())
            case 'resolveCard':return observations.resolveCard(args)
            case 'events':return observations.events()
            case 'renew':observations.renew();return null
            case 'read':return freezeRead(observations.read(args.group as String,args.space as String,kernel.schemas.resolve(args.type as String),(args.limit?:200) as int))
            case 'watch':observations.watch(args.group as String,args.space as String,kernel.schemas.resolve(args.type as String));return null
            case 'traffic':return SnapshotValues.freeze(observations.traffic())
            case 'content':return SnapshotValues.freeze(observations.content())
            case 'send':return kernel.operation{
                if((args.generation as long)!=kernel.generation)throw new IllegalStateException('Draft belongs to an old context; reopen it')
                def composer=new MessageWorkbench(kernel,observations)
                observations.watch(args.group as String,args.space as String,kernel.schemas.resolve(args.type as String))
                composer.submit(composer.draft(args.group as String,args.space as String,args.type as String,args.payload as String,args.lease as String,args.tags as String))
            }
            case 'sharedFiles':return FileShareService.list(kernel)
            case 'shareFile':return kernel.operation{if((args.generation as long)!=kernel.generation)throw new IllegalStateException('Peer changed; reopen Add to space');FileShareService.publish(kernel,Path.of(args.project as String),Path.of(args.file as String),args.group as String,args.space as String)}
            case 'downloadFiles':return kernel.operation{if(args.generation!=null&&(args.generation as long)!=kernel.generation)throw new IllegalStateException('Peer changed; refresh shared files');FileShareService.download(kernel,args.group as String,args.space as String,(args.keys?:[]) as List<String>,args.folder?Path.of(args.folder as String):null)}
            case 'removeFiles':return kernel.operation{if(args.generation!=null&&(args.generation as long)!=kernel.generation)throw new IllegalStateException('Peer changed; refresh shared files');FileShareService.remove(kernel,args.group as String,args.space as String,(args.keys?:[]) as List<String>)}
            case 'notebookNetwork':return NotebookNetworks.describe(kernel.runtime,args.defaultGroup as String)
            case 'awaitNotebookNetwork':return kernel.operation{NotebookNetworks.awaitMembership(kernel.runtime,args.network as Map)}
            case 'capture':return NotebookSnapshot.capture(args.document as Map,args.display as Map,kernel,observations)
            default:throw new IllegalArgumentException('Unknown local worker command: '+command)
        }
    }
    static Map freezeRead(Map read){Map result=new LinkedHashMap(read);result.entries=read.entries.collect{row->Map copy=new LinkedHashMap(row);copy.value=SnapshotValues.freeze(row.value);copy};result}
}
