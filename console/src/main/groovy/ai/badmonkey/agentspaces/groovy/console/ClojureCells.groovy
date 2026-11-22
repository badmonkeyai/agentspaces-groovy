/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import clojure.java.api.Clojure
import clojure.lang.*
/** A private namespace per compiler generation; the existing worker owns execution. */
class ClojureCells {
    static final Set<String> active=java.util.concurrent.ConcurrentHashMap.newKeySet()
    static void clear(String name){if(active.remove(name))Namespace.remove(Symbol.intern(name))}
    static Object evaluate(String name,String source,Map bindings,PrintWriter output){
        active.add(name)
        Namespace ns=Namespace.findOrCreate(Symbol.intern(name))
        Var.pushThreadBindings(RT.map(RT.CURRENT_NS,ns,RT.OUT,output,RT.ERR,output))
        try{
            Clojure.var('clojure.core','refer').invoke(Symbol.intern('clojure.core'))
            ['fleet','console'].each{key->if(bindings.containsKey(key))Var.intern(ns,Symbol.intern(key),bindings[key])}
            ['group','space'].each{key->if(bindings[key] instanceof Closure){Closure action=bindings[key];Var.intern(ns,Symbol.intern('aspace-'+key),new AFn(){@Override Object invoke(Object value){action.call(value)}})}}
            Clojure.var('clojure.core','load-string').invoke(source)
        }finally{output.flush();Var.popThreadBindings()}
    }
}
