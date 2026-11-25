/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.workflow

/** Local definitions become ordinary binder clauses; definition never starts work. */
class Workflows {
    static Object freeze(Object value) {
        if(value instanceof Map)return Collections.unmodifiableMap(value.collectEntries{k,v->[(k):freeze(v)]})
        if(value instanceof List)return Collections.unmodifiableList(value.collect{freeze(it)})
        value
    }
    static WorkflowDefinition workflow(Map options=[:], String name, Closure body) {
        def builder=new WorkflowBuilder(name,options)
        def code=body.rehydrate(builder,body.owner,body.thisObject)
        code.resolveStrategy=Closure.DELEGATE_FIRST
        code.call()
        builder.build()
    }
    static WorkflowDefinition define(Map spec) {
        if(spec.keySet()-['id','version','description','goals','defaults','dependencies','stages'])throw new IllegalArgumentException('Unknown workflow definition keys')
        def builder=new WorkflowBuilder(spec.id as String,spec.findAll{k,v->k in ['version','description','goals']})
        builder.defaults(spec.defaults?:[:])
        (spec.dependencies?:[:]).each{k,v->builder.asset(k.toString(),v as Map)}
        (spec.stages?:[]).each{stage->builder.add(stage.verb as String,stage.name as String,stage.cue as Class,stage.options?:[:],stage.body)}
        builder.build()
    }
}

class WorkflowBuilder {
    final String name
    final Map options
    final Map settings=[:], dependencies=[:]
    final List<Map> stages=[]
    WorkflowBuilder(String name,Map options) {
        if(!name || !(name==~ /[A-Za-z0-9._-]{1,80}/))throw new IllegalArgumentException('Workflow id must be 1–80 identifier characters')
        if(options.keySet()-['version','description','goals'])throw new IllegalArgumentException('Unknown workflow options')
        if(!(options.getOrDefault('version',1).toString()==~ /[1-9][0-9]*/))throw new IllegalArgumentException('Workflow version must be positive')
        this.name=name;this.options=new LinkedHashMap(options)
    }
    void defaults(Map values) {
        if(values.keySet()-['space','key','lease','resultLease','pollTimeout'])throw new IllegalArgumentException('Unknown workflow defaults')
        settings.putAll(values)
    }
    void asset(Map spec,String alias){asset(alias,spec)}
    void asset(String alias,Map spec) {
        if(!alias||dependencies.containsKey(alias))throw new IllegalArgumentException('Duplicate or empty dependency alias')
        if(spec.keySet()-['logicalName','protocol','operation','issuer','space'])throw new IllegalArgumentException('Unknown card dependency options')
        if(!spec.logicalName || !(spec.protocol in ['aspace:cap/data-query','aspace:cap/asset-invoke']))throw new IllegalArgumentException('Declare logicalName and a supported standard protocol')
        if(spec.protocol=='aspace:cap/asset-invoke'&&!spec.operation)throw new IllegalArgumentException('Invocation dependency needs operation')
        dependencies[alias]=new LinkedHashMap(spec)
    }
    void map(Map opts=[:],String name,Class cue,Closure body){add('map',name,cue,opts,body)}
    void filter(Map opts=[:],String name,Class cue,Closure body){add('filter',name,cue,opts,body)}
    void take(Map opts=[:],String name,Class cue,Closure body){add('take',name,cue,opts,body)}
    void notify(Map opts=[:],String name,Class cue,Closure body){add('notify',name,cue,opts,body)}
    void orderedTake(Map opts=[:],String name,Class cue,Closure body){add('orderedTake',name,cue,opts,body)}
    void join(Map opts,String name,Closure body){add('join',name,null,opts,body)}
    void reduce(Map opts,String name,Class accumulator,Class cue,Closure body){add('reduce',name,cue,opts+[accumulator:accumulator],body)}
    void add(String verb,String name,Class cue,Map opts,Object body) {
        if(!(verb in ['take','notify','orderedTake','join','reduce','map','filter']))throw new IllegalArgumentException('Unsupported workflow verb: '+verb)
        if(!name||stages.any{it.name==name})throw new IllegalArgumentException('Duplicate or empty stage name: '+name)
        if(!(body instanceof Closure || body instanceof java.util.function.BiFunction))throw new IllegalArgumentException('Stage needs a closure or BiFunction')
        if(verb!='join'&&cue==null)throw new IllegalArgumentException('Declare a concrete input class')
        if(verb in ['map','filter']){
            if(!(opts.returns instanceof Class))throw new IllegalArgumentException(verb+' needs an explicit returns class')
            Class output=opts.returns
            if(verb=='filter' && (!cue.isRecord() || !output.isRecord() ||
                cue.recordComponents.collect{[it.name,it.type]}!=output.recordComponents.collect{[it.name,it.type]}))
                throw new IllegalArgumentException('Filter input/output must be JVM records with matching fields and types')
            def transform=body
            body={input,context->
                Object result=transform instanceof java.util.function.BiFunction?transform.apply(input,context):transform.maximumNumberOfParameters>1?transform.call(input,context):transform.call(input)
                if(verb=='filter'){
                    if(!(result instanceof Boolean))throw new IllegalArgumentException('Filter predicate must return Boolean')
                    return result?ai.badmonkey.agentspaces.groovy.Coercions.record(output,ai.badmonkey.agentspaces.groovy.Coercions.map(input)):null
                }
                if(result==null||!output.isInstance(result))throw new IllegalArgumentException('Map must return '+output.name)
                result
            }
        }
        stages.add([verb:verb,name:name,cue:cue,options:new LinkedHashMap(opts),body:body])
    }
    WorkflowDefinition build(){new WorkflowDefinition(name,options,settings,dependencies,stages)}
}
