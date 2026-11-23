/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console

import javax.swing.*
import java.util.concurrent.CompletableFuture

/** Sequential notebook runs; pauses use Swing timers rather than blocking the EDT. */
class NotebookRunAll implements AutoCloseable {
    final Closure snapshot,execute,finished,changed
    final int pauseMillis=2000
    boolean running
    int generation,index
    List queue=[]
    javax.swing.Timer delay
    CompletableFuture completion
    NotebookRunAll(Closure snapshot,Closure execute,Closure finished,Closure changed){this.snapshot=snapshot;this.execute=execute;this.finished=finished;this.changed=changed}
    CompletableFuture start(){
        if(running)return completion
        queue=new ArrayList(snapshot.call());index=0;generation++;completion=new CompletableFuture()
        if(queue.empty){completion.complete(null);changed.call('No notebooks to run',false);return completion}
        running=true;next(generation);completion
    }
    private void next(int ticket){
        if(!running||ticket!=generation)return
        if(index>=queue.size()){running=false;changed.call('✓ All notebooks complete',false);completion.complete(null);return}
        Object page=queue[index++]
        if(!snapshot.call().contains(page)){next(ticket);return}
        changed.call('Running notebook '+index+' of '+queue.size(),true)
        try{
            execute.call(page).whenComplete{value,error->WorkspaceWindow.later{
                if(!running||ticket!=generation)return
                if(error!=null){running=false;changed.call('Run all stopped: '+WorkspaceWindow.rootCause(error).message,false);completion.completeExceptionally(error);return}
                finished.call(page)
                if(index>=queue.size()){next(ticket);return}
                changed.call('Notebook '+index+' complete · next tab in 2 seconds',true)
                delay=new javax.swing.Timer(pauseMillis,{event->delay.stop();next(ticket)} as java.awt.event.ActionListener);delay.repeats=false;delay.start()
            }}
        }catch(Throwable error){running=false;changed.call('Run all stopped: '+error.message,false);completion.completeExceptionally(error)}
    }
    void close(){boolean wasRunning=running;generation++;delay?.stop();running=false;completion?.cancel(false);if(wasRunning)changed.call('Run all cancelled',false)}
}
