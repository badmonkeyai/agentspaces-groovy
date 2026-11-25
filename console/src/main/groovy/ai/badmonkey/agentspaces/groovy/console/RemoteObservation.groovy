/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console


/** Read-only facade over the worker's existing observation APIs. */
class RemoteObservation implements AutoCloseable {
    final IsolatedSession session
    RemoteObservation(IsolatedSession session){this.session=session}
    Map resolveCard(Map row){session.request('resolveCard',[group:row.group,id:row.id,issuer:row.issuer]).get(10,java.util.concurrent.TimeUnit.SECONDS) as Map}
    Map snapshot(){session.request('snapshot').get() as Map}
    Map events(){session.request('events').get() as Map}
    void renew(){session.request('renew').get()}
    Object traffic(){session.request('traffic').get()}
    Object content(){session.request('content').get()}
    Map read(String group,String space,Object type,int limit=200){
        Map read=session.request('read',[group:group,space:space,type:type.name,limit:limit]).get() as Map
        read.entries.each{row->if(row.value instanceof Map)row.value=new RemoteRecord(row.value as Map)}
        read
    }
    void watch(String group,String space,Object type){session.request('watch',[group:group,space:space,type:type.name]).get()}
    void close(){} // The owning session closes its worker; switching UI views must not terminate it.
    static class RemoteRecord extends LinkedHashMap {
        RemoteRecord(Map values){putAll(values)}
        Object methodMissing(String name,Object args){if(containsKey(name))return get(name);throw new MissingMethodException(name,getClass(),(Object[])args)}
    }
}
