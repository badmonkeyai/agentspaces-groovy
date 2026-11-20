/*
 * Copyright 2026 Bad Monkey, Inc.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may obtain a copy at https://www.apache.org/licenses/LICENSE-2.0
 */
package ai.badmonkey.agentspaces.groovy.console


class SnippetFactory {
    static String literal(String value) { "'" + value.replace('\\','\\\\').replace("'", "\\'").replace('\r','\\r').replace('\n','\\n') + "'" }
    static String read(String group, String space, String type) {
        if (!(type ==~ /[A-Za-z_$][\w$]*(\.[A-Za-z_$][\w$]*)*/)) throw new IllegalArgumentException('Choose a locally registered type')
        "group(${literal(group)}).space(${literal(space)}).readAll(Template.of($type), 200)\n"
    }
    static String write(String group, String space, String type) {
        read(group,space,type) // validate type
        "// Fill the record constructor before running.\ngroup(${literal(group)}).space(${literal(space)}).write(new $type(/* fields */),\n    ai.badmonkey.agentspaces.api.space.Lease.of(java.time.Duration.ofSeconds(60)))\n"
    }
    static String capability(String group,String type,String query=null){
        String target="group(${literal(group)})"
        if(query!=null && type=='aspace:cap/semantic-discovery'){
            return """// Queries this group's providers; it does not pin the selected advertiser.
// Requires agentspaces.capabilities.semantic-discovery=true in the peer YAML.
import ai.badmonkey.agentspaces.agent.capability.SemanticClient
import java.time.Duration

def semantic = ${target}.capability(SemanticClient)
semantic.remoteQuery(${literal(query)}, 10, Duration.ofSeconds(5)).each { println it }
"""
        }
        """// Inspect currently observed providers. This does not invoke their service.
import ai.badmonkey.agentspaces.api.ad.CapabilityAdvertisement

${target}.discovery().find(CapabilityAdvertisement) { ad ->
    ad.capabilityType() == ${literal(type)}
}.take(200).each { println it }
"""
    }
    static String beacon(){
        '''// Start this notebook's peer with Run notebook before running this cell.
// Loopback is for local development. For LAN use, change the HTTP host and
// configure a reachable peer bind/advertise address in Configure peer first.
import ai.badmonkey.agentspaces.beacon.BeaconDocumentSource
import ai.badmonkey.agentspaces.beacon.BeaconServer
import java.net.InetSocketAddress

def beaconSource = BeaconDocumentSource.of(fleet.node(), fleet.identity())
def beacon = console.manage(new BeaconServer(beaconSource, 50d, null))
beacon.start(new InetSocketAddress('127.0.0.1', 0))
println "Beacon URL: ${beacon.url()}"
println "Document signer: ${fleet.identity().peerId()}"
fleet.properties().groups.each { configured ->
    println "Group: ${configured.name}; founding: ${configured.founding}; join: ${configured.join}"
}
println 'In another notebook, keep the same founding/join and add this to its group YAML:'
println "  bootstrap:"
println "    url: ${beacon.url()}"
println '    url-allow-plain: true   # local HTTP development only'
println '    url-allow-private: true # loopback/private network only'
println 'Stop this cell to close the beacon; the notebook peer stays running.'
beacon.url()
'''
    }
}
