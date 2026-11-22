/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console


/** Freeze inspectable values without serializing arbitrary runtime objects or following cycles. */
class SnapshotValues {
    static Map budget(){[nodes:0,characters:0,maxNodes:20000,maxCharacters:2097152,exhausted:false]}
    static Object freeze(Object value,Map budget){freeze(value,0,Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>()),budget)}
    static Object freeze(Object value,int depth=0,Set<Object> path=Collections.newSetFromMap(new IdentityHashMap<Object,Boolean>()),Map budget=SnapshotValues.budget()){
        if(budget.nodes++>=budget.maxNodes){budget.exhausted=true;return '[snapshot value budget exhausted]'}
        if(value==null||value instanceof Boolean||value instanceof Number)return value
        if(value instanceof CharSequence){
            String text=value.toString();int available=Math.max(0,(budget.maxCharacters-budget.characters) as int)
            int length=Math.min(32768,Math.min(available,text.length()));budget.characters+=length
            if(available<text.length())budget.exhausted=true
            return length<text.length()?text.take(length)+' [value truncated]':text
        }
        if(value instanceof Enum||value instanceof UUID||value instanceof java.time.temporal.TemporalAccessor||value instanceof java.time.Duration)return value.toString()
        if(depth>=8)return '[depth limit]'
        if(!path.add(value))return '[cyclic reference]'
        try{
            if(value instanceof Map){
                Map result=[:];int count=0
                for(def entry:value.entrySet()){
                    if(count++>=200){result['…']='remaining fields omitted';break}
                    String key=(entry.key instanceof CharSequence||entry.key instanceof clojure.lang.Keyword||entry.key instanceof clojure.lang.Symbol)?entry.key.toString():'['+entry.key?.getClass()?.simpleName+']'
                    result[key]=freeze(entry.value,depth+1,path,budget)
                };return result
            }
            if(value instanceof Collection||value.getClass().isArray()){
                List result=[];int count=0
                for(def element:value){if(count++>=200){result.add('[remaining values omitted]');break};result.add(freeze(element,depth+1,path,budget))};return result
            }
            if(value.getClass().isRecord()){
                Map result=['@type':value.getClass().name]
                value.getClass().recordComponents.each{c->result[c.name]=freeze(c.accessor.invoke(value),depth+1,path,budget)}
                return result
            }
            return '['+value.getClass().name+' · live object, not serialized]'
        }finally{path.remove(value)}
    }
}
