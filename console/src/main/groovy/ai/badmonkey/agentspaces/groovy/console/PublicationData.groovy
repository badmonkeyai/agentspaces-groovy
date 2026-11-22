/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
/** Copy data only, without truncation or arbitrary bean getters. Clojure keys become JSON names. */
class PublicationData {
    static Object copy(Object value,int depth=0,Set path=Collections.newSetFromMap(new IdentityHashMap()),Map budget=[nodes:0]){
        if(++budget.nodes>50000||depth>16)throw new IllegalArgumentException('Asset data exceeds nesting/item limits')
        if(value==null||value instanceof String||value instanceof Boolean)return value
        if(value instanceof Number){if(!Double.isFinite(value.doubleValue()))throw new IllegalArgumentException('Asset numbers must be finite');return value}
        if(value instanceof Enum||value instanceof java.time.temporal.TemporalAccessor||value instanceof java.time.Duration||value instanceof UUID)return value.toString()
        if(!path.add(value))throw new IllegalArgumentException('Asset data contains a cycle')
        try{
            if(value instanceof Map){
                Map result=[:]
                value.each{k,v->
                    String key
                    if(k instanceof clojure.lang.Keyword)key=k.getNamespace()?k.getNamespace()+'/'+k.getName():k.getName()
                    else if(k instanceof String||k instanceof Number||k instanceof clojure.lang.Symbol)key=k.toString()
                    else throw new IllegalArgumentException('Asset map keys must be strings, keywords, symbols or numbers')
                    if(result.containsKey(key))throw new IllegalArgumentException('Duplicate normalized asset key: '+key)
                    result[key]=copy(v,depth+1,path,budget)
                };return result
            }
            if(value instanceof List)return value.collect{copy(it,depth+1,path,budget)}
            if(value.getClass().isRecord())return value.getClass().recordComponents.collectEntries{field->[(field.name):copy(field.accessor.invoke(value),depth+1,path,budget)]}
            throw new IllegalArgumentException('Asset snapshots require plain maps, ordered lists, values or records')
        }finally{path.remove(value)}
    }
}
