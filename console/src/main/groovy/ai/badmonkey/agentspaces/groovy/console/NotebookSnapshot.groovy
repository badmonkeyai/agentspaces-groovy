/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console


import java.time.Instant

/** Read-only local observations. No source evaluation, renewal, fetch, or distributed write. */
class NotebookSnapshot {
    static Map capture(Map document,Map display,SessionKernel kernel,ObservationAdapter observations){
        long generation=kernel.generation
        Map budget=SnapshotValues.budget()
        Map snapshot=[formatVersion:1,capturedAt:Instant.now().toString(),document:document,
                      display:display,peer:null,bindings:[:],spaces:[],events:[],eventsDropped:0,
                      limits:[entriesPerTypeAndSpace:200,spaceTypeViews:256,eventHistory:5000,valueItems:200,valueDepth:8,valueTextCharacters:32768,totalInspectableCharacters:2097152,valueNodes:20000],
                      observation:'Best-effort local observations; data and membership may change during capture.']
        if(kernel.evaluationThread==null){
            try{
                Map variables=new LinkedHashMap(kernel.binding.variables)
                variables.findAll{k,v->!(k in ['fleet','spaces','space','group','agent','bind','console','out','args'])}.each{k,v->snapshot.bindings[k]=SnapshotValues.freeze(v,budget)}
                snapshot.bindingStatus='Captured inspectable user binding values; live runtime objects remain descriptive placeholders.'
            }catch(Exception ignored){snapshot.bindingStatus='Binding changed during capture; retry after evaluation stops.'}
        }else snapshot.bindingStatus='Evaluation is running; binding values were not read concurrently.'
        def runtime=kernel.runtime
        if(observations!=null&&runtime!=null){
            try{snapshot.peer=SnapshotValues.freeze(observations.snapshot(),budget)}catch(Exception e){snapshot.peer=[status:'unavailable',reason:e.message]}
            Map history=observations.events()
            // History is already bounded. Freeze rows individually to preserve all retained rows.
            snapshot.events=(history.events?:[]).collect{SnapshotValues.freeze(it,budget)};snapshot.eventsDropped=history.dropped
            int views=0
            runtime.spaces().groupNames().toList().sort().each{g->
                runtime.context(g).group().spaceNames().toList().sort().each{s->
                    kernel.schemas.names().each{t->
                        if(views++<256){
                            try{
                                Map read=observations.read(g,s,kernel.schemas.resolve(t),200)
                                snapshot.spaces.add([group:g,space:s,type:t,observedAt:read.observedAt,metadata:read.metadata,
                                    undecodable:read.undecodable,visibility:read.visibility,
                                    entries:read.entries.collect{SnapshotValues.freeze(it,budget)}])
                            }catch(Exception e){snapshot.spaces.add([group:g,space:s,type:t,status:'unavailable',reason:e.message])}
                        }
                    }
                }
            }
            snapshot.spaceViewsOmitted=Math.max(0,views-256)
        }
        snapshot.publications=kernel.publications.snapshots()
        snapshot.generation=generation;snapshot.generationChanged=kernel.generation!=generation
        snapshot.valueBudget=budget
        snapshot.finishedAt=Instant.now().toString()
        snapshot
    }
}
