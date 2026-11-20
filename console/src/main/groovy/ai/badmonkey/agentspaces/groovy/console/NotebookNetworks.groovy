/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import ai.badmonkey.agentspaces.runtime.FleetRuntime
import java.nio.file.*
import java.util.concurrent.TimeUnit

/** Public TCP connection metadata only. Never copies keystores, credentials, or local paths. */
class NotebookNetworks {
    static String endpoint(String value){
        URI uri=URI.create(value.contains('://')?value:'tcp://'+value)
        if(uri.scheme!='tcp'||!uri.host||uri.port<1||uri.port>65535||uri.userInfo||uri.query||uri.fragment)throw new IllegalArgumentException('Notebook sharing requires a public TCP endpoint')
        'tcp://'+uri.authority
    }
    static Map describe(FleetRuntime runtime,String preferred=''){
        if(runtime==null)throw new IllegalStateException('Notebook peer is not started')
        if(runtime.properties().security.profile!='dev-local')return [error:'Configure peer locally for this notebook’s security profile; credentials are not shared.']
        if(runtime.properties().groups.any{it.membership!=null&&it.membership!='open'||it.joinCredential})return [error:'This notebook requires group admission credentials. Configure peer locally; credentials are not shared.']
        List self=runtime.node().advertisedEndpoints().findAll{it.transport()=='tcp'}.collect{endpoint(it.address())}
        if(self.empty)return [error:'Owner notebook peer has no advertised TCP endpoint. Configure a reachable bind/advertise address.']
        List groups=runtime.properties().groups.collect{g->
            Map result=[name:g.name,seeds:(self+(g.seeds?:[]).collect{endpoint(it as String)}).unique(),spaces:runtime.context(g.name).group().spaceNames().toList().sort()]
            if(g.founding)result.founding=g.founding
            else if(g.join)result.join=g.join
            else result.founding=g.name
            result
        }
        [peer:runtime.identity().peerId().value(),profile:'dev-local',defaultGroup:preferred?:groups[0].name,groups:groups,content:runtime.properties().content.enabled,pdt:runtime.properties().pdt.enabled]
    }
    static Map configuration(Map network,String host){
        if(network.error)throw new IllegalStateException(network.error as String)
        if(network.profile!='dev-local'||!(network.groups instanceof List)||network.groups.empty||network.groups.size()>16)throw new IllegalArgumentException('Unsupported shared notebook connection settings')
        List groups=network.groups.collect{g->
            if(!(g.name instanceof String)||g.name.length()>256)throw new IllegalArgumentException('Invalid shared group name')
            List names=(g.spaces?:['data']) as List
            if(names.size()>200||names.any{!(it instanceof String)||it.length()>256})throw new IllegalArgumentException('Invalid shared space names')
            if(!(g.seeds instanceof List)||g.seeds.empty||g.seeds.size()>32)throw new IllegalArgumentException('Invalid shared seed list')
            Map result=[name:g.name,seeds:g.seeds.collect{endpoint(it as String)},spaces:(names?:['data']).collect{[name:it]}]
            if(g.founding instanceof String&&g.founding.length()<4096)result.founding=g.founding
            else if(g.join instanceof String&&g.join.startsWith('aspace://')&&g.join.length()<4096)result.join=g.join
            else throw new IllegalArgumentException('Shared group has no public founding/join identity')
            result
        }
        if(!(network.defaultGroup in groups*.name))throw new IllegalArgumentException('Shared default group is not joined')
        [agentspaces:[bind:host+':'+CollaborationSession.freePort(host),'tick-millis':100,security:[profile:'dev-local'],content:[enabled:network.content==true,store:[backends:['memory']]],pdt:[enabled:network.pdt==true,store:[kind:'memory']],groups:groups]]
    }
    static Path write(Map root){
        Path file=Files.createTempFile('console-workspace-peer-','.yaml');file.toFile().deleteOnExit();PeerConfiguration.save(file,root);file
    }
    static Path workspace(CollaborationSession session,String alias='workspace'){
        String host=session.runtime.properties().bind.substring(0,session.runtime.properties().bind.lastIndexOf(':'))
        Map network=[profile:'dev-local',defaultGroup:alias,content:true,pdt:true,groups:[[name:alias,founding:session.group,seeds:session.runtime.node().advertisedEndpoints().findAll{it.transport()=='tcp'}.collect{'tcp://'+it.address()},spaces:['data','files']]]]
        write(configuration(network,host))
    }
    static Map awaitMembership(FleetRuntime runtime,Map network){
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(12)
        while(true){
            boolean ready=(network.groups as List).every{g->runtime.context(g.name as String).group().runtime().membership().allMembers().any{it.id()!=runtime.identity().peerId()}}
            if(ready)return [groups:network.groups*.name,peer:runtime.identity().peerId().value()]
            if(System.nanoTime()>deadline)throw new IllegalStateException('Notebook data groups did not connect to another member. Check the advertised addresses and TCP ports.')
            Thread.sleep(50)
        }
    }
}
