/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.workflow

import ai.badmonkey.agentspaces.api.ad.AssetCard
import ai.badmonkey.agentspaces.connect.DataQueryClient
import ai.badmonkey.agentspaces.connect.AssetInvocations
import java.time.Duration
import java.util.concurrent.TimeUnit

/** Resolves fresh signed discovery metadata; never loads advertised code or classes. */
class WorkflowContext {
    final def group
    final Map dependencies
    WorkflowContext(def group,Map dependencies){this.group=group;this.dependencies=dependencies}
    AssetCard resolve(String alias){
        Map spec=dependencies[alias]
        if(spec==null)throw new IllegalArgumentException('Unknown dependency '+alias)
        def cards=group.discovery().find(AssetCard,{AssetCard card->
            card.group()==group.id() && (card.access().logicalName==spec.logicalName || card.asset()==spec.logicalName) &&
                (!spec.issuer || card.issuer().value()==spec.issuer) &&
                (spec.protocol=='aspace:cap/asset-invoke' ? card.access().invoke==spec.protocol || card.access().protocol==spec.protocol : card.access().protocol==spec.protocol)
        } as java.util.function.Predicate).findAll{card->!spec.operation || (card.access()['invoke-ops']?:'').split(',').contains(spec.operation)}
        if(cards.size()!=1)throw new IllegalStateException('Dependency '+alias+' needs one compatible live provider; found '+cards.size()+'. Wait for discovery or pin issuer.')
        def card=cards.first()
        if(!card.access().space)throw new IllegalStateException('Dependency '+alias+' does not declare a space')
        card
    }
    Map status(){dependencies.collectEntries{k,v->try{def c=resolve(k.toString());[(k):[state:'ready',asset:c.asset(),issuer:c.issuer().value()]]}catch(IllegalStateException error){[(k):[state:'waiting',reason:error.message]]}}}
    static Duration timeout(Map options){
        if(options.keySet()-['timeout'])throw new IllegalArgumentException('Unknown call options')
        def raw=options.getOrDefault('timeout','5s')
        Duration value=raw instanceof Duration?raw:ai.badmonkey.agentspaces.groovy.Coercions.duration(raw)
        if(value.isNegative()||value.isZero()||value>Duration.ofMinutes(5))throw new IllegalArgumentException('Timeout must be positive and at most five minutes')
        value
    }
    List<Map<String,String>> query(Map options=[:],String alias,Map parameters=[:]){
        if(dependencies[alias]?.protocol!='aspace:cap/data-query')throw new IllegalArgumentException('Dependency does not declare DataQuery: '+alias)
        def card=resolve(alias)
        def result=new DataQueryClient(group.space(card.access().space),'workflow-client',Set.of(card.issuer())).fetch(card.asset(),strings(parameters),timeout(options))
        if(result.empty)throw new IllegalStateException('DataQuery timed out: '+alias)
        if(result.get().result().error())throw new IllegalStateException('DataQuery failed: '+result.get().result().error())
        result.get().result().rows()
    }
    Map<String,String> invoke(Map options=[:],String alias,String operation,Map parameters=[:]){
        if(dependencies[alias]?.protocol!='aspace:cap/asset-invoke'||dependencies[alias]?.operation!=operation)throw new IllegalArgumentException('Operation was not declared for '+alias)
        def card=resolve(alias);Duration limit=timeout(options)
        def result=AssetInvocations.invoke(group.space(card.access().space),card,operation,strings(parameters),limit).get(limit.toMillis()+100,TimeUnit.MILLISECONDS)
        if(!result.ok())throw new IllegalStateException('AssetInvocation failed: '+result)
        result.result()
    }
    private static Map<String,String> strings(Map values){values.collectEntries{k,v->if(v==null)throw new IllegalArgumentException('Null parameter');[(k.toString()):v.toString()]}}
}
