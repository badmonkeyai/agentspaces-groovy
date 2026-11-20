/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console


import java.util.concurrent.ConcurrentHashMap

/** Descriptors are local worker data, never class names loaded by the editor. */
class RemoteSchemaCatalog {
    volatile Map<String,RemoteType> types=[:]
    static final Map<String,Class> PRIMITIVES=['java.lang.String':String,'int':Integer.TYPE,'long':Long.TYPE,'double':Double.TYPE,'boolean':Boolean.TYPE,
                                             'java.lang.Integer':Integer,'java.lang.Long':Long,'java.lang.Double':Double,'java.lang.Boolean':Boolean]
    void update(List<Map> descriptors){Map next=[:];descriptors.each{d->next[d.name]=new RemoteType(name:d.name,recordComponents:d.fields.collect{new RemoteComponent(name:it.name,type:PRIMITIVES[it.type]?:Object)})};types=Collections.unmodifiableMap(next)}
    void clear(){types=[:]}
    List<String> names(){types.keySet().toList().sort()}
    RemoteType resolve(String name){def t=types[name];if(t==null)throw new IllegalArgumentException('Run the Types cell first: '+name);t}
    Object decode(String name,String json){
        if(json.getBytes('UTF-8').length>65536)throw new IllegalArgumentException('Payload exceeds 64 KiB')
        Map values=WorkspaceStore.JSON.readValue(json,Map)
        def fields=resolve(name).recordComponents
        if(values.keySet()!=(fields*.name as Set))throw new IllegalArgumentException('Expected fields: '+fields*.name)
        fields.each{c->
            if(c.type==Object)throw new IllegalArgumentException('Use a script for complex field '+c.name)
            def v=values[c.name]
            if(v==null&&c.type.primitive)throw new IllegalArgumentException(c.name+': required')
            if(v!=null&&c.type==String&&!(v instanceof String))throw new IllegalArgumentException(c.name+': expected text')
            if(v!=null&&c.type in [Boolean,Boolean.TYPE]&&!(v instanceof Boolean))throw new IllegalArgumentException(c.name+': expected boolean')
            WorkspaceStore.JSON.convertValue(v,c.type)
        };values
    }
    static class RemoteType {String name;List<RemoteComponent> recordComponents}
    static class RemoteComponent {String name;Class type}
}
