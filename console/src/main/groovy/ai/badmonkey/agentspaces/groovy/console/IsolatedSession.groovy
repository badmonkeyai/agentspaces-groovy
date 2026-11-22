/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console


import java.nio.file.*
import java.util.concurrent.*
import java.util.concurrent.atomic.AtomicLong
import java.util.function.Consumer

/** One headless child JVM per notebook. Hard stop never depends on that JVM's cooperation. */
class IsolatedSession implements AutoCloseable {
    final RemoteSchemaCatalog schemas=new RemoteSchemaCatalog()
    final Map<String,Map> runs=new ConcurrentHashMap<>()
    final Map<String,String> declarations=new ConcurrentHashMap<>()
    final Map<String,RemoteScope> scopes=new ConcurrentHashMap<>()
    final List<Consumer<Map>> listeners=new CopyOnWriteArrayList<>()
    final Map<String,CompletableFuture> pending=new ConcurrentHashMap<>()
    final ExecutorService commands=Executors.newSingleThreadExecutor(Thread.ofVirtual().name('notebook-worker-commands').factory())
    final AtomicLong epoch=new AtomicLong(0)
    volatile Process process
    volatile DataOutputStream input
    volatile RemoteRuntime runtime
    volatile long generation=1
    volatile long workerGeneration=1
    volatile boolean closed,unresponsive,cleanupFailed
    volatile String evaluatingBlock
    volatile Object lastResult
    volatile long droppedOutput
    volatile Map metadata=[:]
    Path configuration
    String defaultGroup=''
    Object getEvaluationThread(){evaluatingBlock==null?null:evaluatingBlock}
    Object getBinding(){[hasVariable:{String name->(metadata.bindingNames?:[]).contains(name)}]}
    synchronized void launch(){
        if(closed)throw new IllegalStateException('Notebook is closed')
        if(process?.alive)return
        long serial=epoch.get()
        String java=Path.of(System.getProperty('java.home'),'bin',System.getProperty('os.name').startsWith('Windows')?'java.exe':'java').toString()
        String heap=System.getProperty('agentspaces.console.worker.heap','512m')
        if(!(heap==~/\d+[mMgG]/))throw new IllegalArgumentException('agentspaces.console.worker.heap must be a JVM heap size, for example 512m')
        Process child=new ProcessBuilder(java,'--enable-native-access=ALL-UNNAMED','-Xmx'+heap,'-Djava.awt.headless=true','-cp',System.getProperty('java.class.path'),ConsoleWorkerMain.name).start()
        process=child;input=new DataOutputStream(new BufferedOutputStream(child.outputStream))
        Thread.ofVirtual().name('notebook-worker-reader').start{
            try{def stream=new DataInputStream(new BufferedInputStream(child.inputStream));while(true){Map frame=WorkerFrames.read(stream);receive(frame,serial)}}
            catch(Throwable e){disconnected('Worker exited or its protocol failed: '+e.message,serial)}
        }
        Thread.ofVirtual().name('notebook-worker-stderr').start{
            def reader=child.errorReader()
            char[] buffer=new char[4096];int count
            try{while((count=reader.read(buffer))>=0){if(epoch.get()==serial)signal([message:new String(buffer,0,count)])}}catch(IOException ignored){}
        }
    }
    CompletableFuture request(String command,Map args=[:]){
        CompletableFuture future=new CompletableFuture()
        if(closed){future.completeExceptionally(new IllegalStateException('Notebook is closed'));return future}
        if(pending.size()>=256){future.completeExceptionally(new IllegalStateException('Worker request budget exhausted'));return future}
        String id=UUID.randomUUID().toString();long serial=epoch.get()
        pending[id]=future
        try{commands.submit{
            try{
                if(serial!=epoch.get())throw new IllegalStateException('Worker was restarted')
                launch();WorkerFrames.write(input,[id:id,command:command,args:args])
            }catch(Throwable e){pending.remove(id);future.completeExceptionally(e)}
        }}catch(RejectedExecutionException e){pending.remove(id);future.completeExceptionally(e)}
        future
    }
    synchronized void receive(Map frame,long serial){
        if(epoch.get()!=serial)return
        if(frame.meta)update(frame.meta as Map)
        if(frame.droppedOutput!=null&&(frame.droppedOutput as long)>droppedOutput){droppedOutput=frame.droppedOutput as long;signal([message:'Worker output dropped '+droppedOutput+' chunks under load'])}
        if(frame.event){
            Map event=new LinkedHashMap(frame.event as Map)
            if(event.generation!=null){if((event.generation as long)!=workerGeneration)return;event.generation=generation}
            if(event.error)event.error=new IllegalStateException(event.error as String)
            if(event.block){
                if(event.output==null){Map run=runs.computeIfAbsent(event.block as String){[:]};run.putAll(event)}
                if(event.state in ['compiling','running'])evaluatingBlock=event.block
                if(event.state in ['succeeded','active','failed','cancelled'])evaluatingBlock=null
                if(event.containsKey('result'))lastResult=event.result
            }
            signal(event)
        }
        if(frame.id){def f=pending.remove(frame.id as String);if(f!=null){if(frame.error)f.completeExceptionally(new IllegalStateException(frame.error as String));else f.complete(frame.value)}}
    }
    void update(Map m){
        metadata=m;workerGeneration=(m.generation?:1) as long;generation=epoch.get()*1000000+workerGeneration
        schemas.update((List<Map>)(m.schemas?:[]));declarations.clear();declarations.putAll((Map)(m.declarations?:[:]))
        scopes.clear();((Map)(m.scopes?:[:])).each{k,v->scopes[k]=new RemoteScope(count:v as int)}
        runtime=m.peer?new RemoteRuntime(data:m.peer as Map):null
        unresponsive=m.unresponsive==true;cleanupFailed=m.cleanupFailed==true
    }
    CompletableFuture start(Path yaml,String group=''){configuration=yaml.toAbsolutePath();defaultGroup=group;request('start',[path:configuration.toString(),group:group])}
    CompletableFuture evaluate(Map block,String selected=null,int firstLine=1){request('evaluate',[block:new LinkedHashMap(block),selected:selected,firstLine:firstLine])}
    CompletableFuture runNotebook(List<Map> blocks){chain(blocks.findAll{it.kind=='code'&&it.enabled})}
    CompletableFuture runAll(List<Map> blocks){chain(blocks.findAll{it.kind=='code'&&it.enabled&&!(it.role in ['worker','publish'])})}
    private CompletableFuture chain(List<Map> blocks){CompletableFuture f=CompletableFuture.completedFuture(null);blocks.each{b->f=f.thenCompose{evaluate(b)}};f}
    CompletableFuture stopBlock(String id){process==null?CompletableFuture.completedFuture(null):request('stopBlock',[id:id])}
    CompletableFuture reset(){request('reset').thenApply{runs.clear();lastResult=null;null}}
    CompletableFuture stopPeer(){
        CompletableFuture f=new CompletableFuture()
        Thread.ofVirtual().name('notebook-hard-stop').start{try{terminate();f.complete(null)}catch(Throwable e){f.completeExceptionally(e)}};f
    }
    void interrupt(){request('interrupt')}
    CompletableFuture send(Map draft){
        if(draft.generation!=generation)return CompletableFuture.failedFuture(new IllegalStateException('Draft belongs to an old context'))
        request('send',draft+[generation:workerGeneration])
    }
    Map draft(String group,String space,String type,String payload,String lease='60s',String tags='{}'){
        if(runtime==null)throw new IllegalStateException('Start a peer first')
        if(!group?.trim()||!space?.trim())throw new IllegalArgumentException('Choose a target group and space first')
        schemas.decode(type,payload)
        ComposerDrafts.options(lease,tags)
        [group:group,space:space,type:type,payload:payload,lease:lease,tags:tags,generation:generation]
    }
    Map capture(Map doc,Map display){request('capture',[document:doc,display:display]).get(15,TimeUnit.SECONDS) as Map}
    void signal(Map event){listeners.each{try{it.accept(Collections.unmodifiableMap(new LinkedHashMap(event)))}catch(Exception ignored){}}}
    private synchronized void disconnected(String reason,long serial){
        if(epoch.get()!=serial||closed)return
        ConsoleLog.error('Notebook worker disconnected',new IllegalStateException(reason))
        String failed=evaluatingBlock
        try{terminate(reason)}catch(Exception ignored){}
        unresponsive=true
        if(failed)signal([block:failed,state:'failed',error:new IllegalStateException(reason)])
        signal([state:'worker-exited',message:reason+' · Run notebook or Restart peer to continue.'])
    }
    synchronized void terminate(String reason='Worker stopped'){
        Map<String,CompletableFuture> obsolete=new LinkedHashMap<>(pending)
        epoch.incrementAndGet()
        Process child=process;process=null
        if(child!=null){
            child.toHandle().descendants().forEach{it.destroy()};child.destroy()
            if(!child.waitFor(1000,TimeUnit.MILLISECONDS)){child.toHandle().descendants().forEach{it.destroyForcibly()};child.destroyForcibly();if(!child.waitFor(3000,TimeUnit.MILLISECONDS))throw new IllegalStateException('Worker process did not exit')}
        }
        runtime=null;schemas.clear();declarations.clear();scopes.clear();runs.clear();evaluatingBlock=null;lastResult=null;unresponsive=false;cleanupFailed=false
        generation=epoch.get()*1000000+1
        obsolete.each{id,f->if(pending.remove(id,f))f.completeExceptionally(reason=='Worker stopped'?new CancellationException(reason):new IllegalStateException(reason))}
        signal([state:'worker-stopped',message:'Worker stopped. Notebook source is preserved.'])
    }
    @Override void close(){if(closed)return;closed=true;terminate();commands.shutdownNow()}
    static class RemoteScope {int count;int size(){count}}
    static class RemoteRuntime {
        Map data
        Object identity(){[peerId:{->[value:{->data.id}]}]}
        Object properties(){[bind:data.bind]}
        Object spaces(){[groupNames:{->data.groups.keySet().toList()}]}
        Object context(String group){if(!data.groups.containsKey(group))throw new IllegalArgumentException('Unknown group '+group);[group:{->[spaceNames:{->data.groups[group]}]}]}
        boolean isRunning(){true}
    }
}
