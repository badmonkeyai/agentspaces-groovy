/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import ai.badmonkey.agentspaces.groovy.Coercions

/** Inert payload examples and validation shared by local and isolated composers. */
class ComposerDrafts {
    static Map object(String json,String label,int max=65536){
        if(json.getBytes('UTF-8').length>max)throw new IllegalArgumentException(label+' exceeds 64 KiB')
        def value=WorkspaceStore.JSON.readValue(json,Object)
        if(!(value instanceof Map))throw new IllegalArgumentException(label+' must be a JSON object')
        value as Map
    }
    static void fields(String name,Map values,List components){
        Set expected=components*.name as Set
        if(values.keySet()!=expected)throw new IllegalArgumentException('Expected fields for '+name+': '+expected+'. Missing: '+(expected-values.keySet())+'. Unexpected: '+(values.keySet()-expected)+'. Use "Use type fields" to generate a matching draft.')
    }
    static String example(Object schemas,String name){
        Map values=[:]
        schemas.resolve(name).recordComponents.each{field->
            Class type=field.type
            if(type==String)values[field.name]=''
            else if(type in [Boolean,Boolean.TYPE])values[field.name]=false
            else if(type in [Integer,Integer.TYPE,Long,Long.TYPE])values[field.name]=0
            else if(type in [Double,Double.TYPE])values[field.name]=0d
            else throw new IllegalArgumentException('Use a code cell for complex field '+field.name)
        }
        WorkspaceStore.JSON.writerWithDefaultPrettyPrinter().writeValueAsString(values)
    }
    static void options(String lease,String tags){
        def duration=Coercions.duration(lease)
        if(duration.zero||duration.negative)throw new IllegalArgumentException('Write lease must be positive')
        Map values=object(tags,'Tags')
        if(!values.every{k,v->k instanceof String&&v instanceof String})throw new IllegalArgumentException('Tags must map strings to strings')
    }
}
