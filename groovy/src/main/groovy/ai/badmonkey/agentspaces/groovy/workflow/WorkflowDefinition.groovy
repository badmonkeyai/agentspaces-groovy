/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.workflow

import ai.badmonkey.agentspaces.groovy.Agents

/** A reusable local definition. Bodies are never transported to other peers. */
class WorkflowDefinition {
    final String name,version
    final Map options,defaults,dependencies
    final List<Map> stages
    WorkflowDefinition(String name,Map options,Map defaults,Map dependencies,List<Map> stages){
        this.name=name;this.version=options.getOrDefault('version',1).toString()
        this.options=Workflows.freeze(options) as Map
        this.defaults=Workflows.freeze(defaults) as Map
        this.dependencies=Workflows.freeze(dependencies) as Map
        this.stages=Workflows.freeze(stages) as List<Map>
        if(!stages)throw new IllegalArgumentException('Workflow needs at least one stage')
        // Generate an inert proxy now: option/type errors precede activation.
        agent(new WorkflowContext(null,dependencies),[:],name)
    }
    Map tags(){[flow:name,flowVersion:version]}
    Map stageOptions(Map stage){
        Map common=new LinkedHashMap(defaults);common.remove('key')
        if(stage.verb=='reduce')common.remove('resultLease') // reduction state uses accumulatorLease
        if(stage.verb=='notify'){common.remove('pollTimeout');common.remove('lease')}
        if(stage.verb=='join'&&defaults.key)common.key=defaults.key
        if(stage.verb=='reduce'&&defaults.key)common.key=defaults.key
        Map result=common+stage.options+[name:stage.name]
        result.remove('accumulator')
        if(stage.verb in ['map','filter'] && stage.cue==stage.options.returns && (!result.resultSpace || result.resultSpace==result.space))throw new IllegalArgumentException('Map/filter output must use a distinct type or resultSpace to avoid consuming its own output')
        if(stage.verb=='join'){
            result.parts=(result.parts?:[]).collect{part->
                Map p=part instanceof Class ? [value:part] : new LinkedHashMap(part)
                p.tags=(p.tags?:[])+tags().collect{k,v->k+'='+v};p
            }
        }else result.tags=(result.tags?:[])+tags().collect{k,v->k+'='+v}
        result
    }
    Object agent(WorkflowContext context,Map metrics,String bindingName){
        def definition=this
        Agents.agent([description:(options.description?:'Workflow '+name+' version '+version).toString(),goals:options.goals?:['Coordinate '+name]],bindingName){
            definition.stages.each{stage->
                Map opts=definition.stageOptions(stage)
                Closure invoke={input,extra=null->
                    def stat=metrics[stage.name]
                    try{
                        if(stat!=null){stat.started.incrementAndGet();stat.inFlight.incrementAndGet()}
                        Object result
                        if(stage.body instanceof java.util.function.BiFunction)result=stage.body.apply(input,stage.verb=='reduce'?extra:context)
                        else if(stage.verb=='reduce')result=stage.body.call(input,extra)
                        else result=stage.body.maximumNumberOfParameters>1?stage.body.call(input,context):stage.body.call(input)
                        if(stat!=null)stat.completed.incrementAndGet()
                        result
                    }catch(Throwable error){if(stat!=null){stat.failed.incrementAndGet();stat.error=error.toString()};throw error}
                    finally{if(stat!=null)stat.inFlight.decrementAndGet()}
                }
                // Wrapper arity is explicit: the proxy supplies binder context to a second parameter.
                Closure unary={input->invoke.call(input)}
                switch(stage.verb){
                    case 'map':case 'filter':case 'take':take(opts,stage.cue,unary);break
                    case 'notify':notify(opts,stage.cue,unary);break
                    case 'orderedTake':orderedTake(opts,stage.cue,unary);break
                    case 'join':join(opts,unary);break
                    case 'reduce':reduce(opts,stage.options.accumulator,stage.cue,{acc,item->invoke.call(acc,item)});break
                }
            }
        }
    }
    Map validate(def group){
        stages.each{stage->Map opts=stageOptions(stage);group.space(opts.space as String);if(opts.resultSpace)group.space(opts.resultSpace as String)}
        [id:name,version:version,stages:stages.collect{[name:it.name,verb:it.verb,input:it.cue?.name,output:it.options.returns?.name]},dependencies:new WorkflowContext(group,dependencies).status()]
    }
    WorkflowRun start(def group){start(group,name)}
    WorkflowRun start(def group,String bindingName){
        validate(group)
        def run=new WorkflowRun(this,group)
        try{
            run.binding=group.binder().bind(agent(run.context,run.metrics,bindingName),bindingName,[:],tags())
            run
        }catch(Throwable error){run.close();throw error}
    }
}
