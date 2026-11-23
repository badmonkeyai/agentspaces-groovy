/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.workflow

import ai.badmonkey.agentspaces.api.space.Lease
import ai.badmonkey.agentspaces.api.space.Template
import ai.badmonkey.agentspaces.api.space.Matchers
import java.time.Duration
import java.util.concurrent.atomic.AtomicLong

/** Local bindings and diagnostics; the spaces retain all work and results. */
class WorkflowRun implements AutoCloseable {
    final WorkflowDefinition definition
    final def group
    final WorkflowContext context
    final Map metrics=new java.util.concurrent.ConcurrentHashMap()
    def binding
    volatile boolean closed
    WorkflowRun(WorkflowDefinition definition,def group){
        this.definition=definition;this.group=group;context=new WorkflowContext(group,definition.dependencies)
        definition.stages.each{metrics[it.name]=new java.util.concurrent.ConcurrentHashMap([started:new AtomicLong(),completed:new AtomicLong(),failed:new AtomicLong(),inFlight:new AtomicLong()])}
    }
    boolean isRunning(){!closed&&binding?.isRunning()}
    def card(){binding.card()}
    Map snapshot(){[id:definition.name,version:definition.version,state:isRunning()?'active':'stopped',dependencies:context.status(),stages:metrics.collectEntries{k,v->[(k):[started:v.started.get(),completed:v.completed.get(),failed:v.failed.get(),inFlight:v.inFlight.get(),error:v.error]]}]}
    Optional current(String stageName,String key){
        def stage=definition.stages.find{it.name==stageName&&it.verb=='reduce'}
        if(stage==null)throw new IllegalArgumentException('Unknown reduction stage '+stageName)
        def opts=definition.stageOptions(stage)
        ai.badmonkey.agentspaces.agent.reduce.Reductions.current(group.space(opts.space as String),stage.options.accumulator,
            card().agent().localName()+'.'+stageName,key).map({it.value()} as java.util.function.Function)
    }
    Submission submit(Map options=[:],Object entry){
        if(!isRunning())throw new IllegalStateException('Workflow is stopped')
        if(options.keySet()-['stage'])throw new IllegalArgumentException('Unknown submit options')
        def matches=definition.stages.findAll{it.cue==entry.class&&(!options.stage||it.name==options.stage)}
        if(matches.size()!=1)throw new IllegalArgumentException('Choose one input stage for '+entry.class.name)
        Map stage=matches.first(),opts=definition.stageOptions(stage)
        String key=(definition.defaults.key?:'runId').toString()
        Object id=entry."$key"()
        if(id==null||id.toString().isBlank())throw new IllegalArgumentException('Input requires a nonempty correlation key '+key)
        group.space(opts.space as String).write(entry,Lease.of(Duration.ofMinutes(10)),definition.tags())
        new Submission(this,key,id,opts.space as String)
    }
    @Override void close(){if(!closed){closed=true;binding?.close()}}
    static class Submission {
        final WorkflowRun run
        final String key,space
        final Object id
        Submission(WorkflowRun run,String key,Object id,String space){this.run=run;this.key=key;this.id=id;this.space=space}
        Optional await(Map options=[:],Class type){
            if(options.keySet()-['timeout','space'])throw new IllegalArgumentException('Unknown await options')
            def template=Template.of(type).where(key,Matchers.eq(id))
            run.definition.tags().each{k,v->template=template.whereTag(k,Matchers.eq(v))}
            run.group.space((options.space?:space) as String).read(template,WorkflowContext.timeout(options.findAll{k,v->k=='timeout'}))
        }
    }
}
