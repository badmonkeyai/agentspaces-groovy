/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import ai.badmonkey.agentspaces.bootstrap.UrlLocator
import ai.badmonkey.agentspaces.api.spi.BeaconRequest
import ai.badmonkey.agentspaces.common.id.PeerId
import ai.badmonkey.agentspaces.runtime.PropertiesLoader
import java.nio.file.Path

/** Resolve explicitly configured beacon URLs before the ordinary runtime joins. */
class NotebookBootstrap {
    static Map coreTree(Map root){
        Map copy=new LinkedHashMap(root);copy.remove('bootstrap')
        copy.groups=(root.groups?:[]).collect{Map group->Map g=new LinkedHashMap(group);g.remove('bootstrap');g}
        copy
    }
    static def properties(Path yaml){
        Map tree=PropertiesLoader.tree(yaml)
        Map root=(tree.containsKey('agentspaces')?tree.agentspaces:tree) as Map
        (root.groups?:[]).each{Map group->
            Map settings=[:];settings.putAll((root.bootstrap?:[:]) as Map);settings.putAll((group.bootstrap?:[:]) as Map)
            if(!settings.url)return
            if(settings.order && !(settings.order.contains('url')))return
            def options=UrlLocator.Options.defaults()
                .withAllowPlain(settings['url-allow-plain']==true)
                .withAllowPrivate(settings['url-allow-private']==true)
            if(settings['beacon-peer'])options=options.withBeaconPeer(new PeerId(settings['beacon-peer'] as String))
            List urls=settings.url instanceof List?settings.url:[settings.url]
            if(urls.size()>16)throw new IllegalArgumentException('bootstrap.url: at most 16 URLs')
            String scheme=root.security?.profile=='dev-local'?'tcp':'tls'
            def hint=new UrlLocator(urls.collect{URI.create(it as String)},options,null)
                .locate(new BeaconRequest(group.name as String,Optional.empty(),scheme,[scheme] as Set))
            if(hint.empty)throw new IllegalStateException('Beacon has no usable seeds for '+group.name)
            // Retain the configured founding/join: a URL cannot silently change group identity.
            group.seeds=((group.seeds?:[])+hint.endpoints().collect{it.transport()+'://'+it.address()}).unique()
        }
        PropertiesLoader.map(coreTree(root))
    }
}
