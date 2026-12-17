/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.workflow

import ai.badmonkey.agentspaces.api.ad.AssetCard
import ai.badmonkey.agentspaces.connect.DataQueryClient
import ai.badmonkey.agentspaces.connect.SchemaCards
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
                (spec.protocol=='aspace:cap/asset-invoke' ? ai.badmonkey.agentspaces.cards.AssetCalls.invocable(card.access()) : ai.badmonkey.agentspaces.cards.AssetCalls.readable(card))
        } as java.util.function.Predicate).findAll{card->!spec.operation || (card.access()['invoke-ops']?:'').split(',').contains(spec.operation)}
        if(cards.size()!=1)throw new IllegalStateException('Dependency '+alias+' needs one compatible live provider; found '+cards.size()+'. Wait for discovery or pin issuer.')
        def card=cards.first()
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
    List<Map<String,String>> query(String alias,Map parameters){query([:],alias,parameters)}
    List<Map<String,String>> query(Map options=[:],String alias,Map parameters=[:]){
        if(dependencies[alias]?.protocol!='aspace:cap/data-query')throw new IllegalArgumentException('Dependency does not declare DataQuery: '+alias)
        def card=resolve(alias)
        def result=new DataQueryClient(group.space(ai.badmonkey.agentspaces.cards.AssetCalls.space(card.access(),dependencies[alias].space?.toString())),'workflow-client',Set.of(card.issuer())).fetch(card.asset(),strings(parameters),timeout(options))
        if(result.empty)throw new IllegalStateException('DataQuery timed out: '+alias)
        if(result.get().result().error())throw new IllegalStateException('DataQuery failed: '+result.get().result().error())
        result.get().result().rows()
    }
    /**
     * Reads a DataQuery dependency's items (SPEC §6.1a), as Spring AI's {@code FleetDiscoveryTools.preferItems} reads:
     * typed items from a card whose {@code results} key lists {@code items}, text rows from any other card, so a provider
     * that predates typed results is still read (srad/a2ui-remix.md §6.8). Each live item's value, tombstones left out:
     * a typed value keeps its types (numbers, booleans, nested maps and lists), a text row is its string map.
     *
     * <p>Typed results are checked by default (srad/a2ui-remix.md §6.8, Phase C decision 2) with {@code SchemaCards.check},
     * the schema cards resolved through the group's discovery: a result whose issuer, declaration or digest does not hold
     * fails the call ({@code untrusted-result}), and an item that fails its schema is left out. {@code check: false} opts out.
     */
    List<Map<String,Object>> items(String alias,Map parameters){items([:],alias,parameters)}
    List<Map<String,Object>> items(Map options=[:],String alias,Map parameters=[:]){
        if(dependencies[alias]?.protocol!='aspace:cap/data-query')throw new IllegalArgumentException('Dependency does not declare DataQuery: '+alias)
        def card=resolve(alias)
        boolean check=options.getOrDefault('check',true)!=false
        Duration wait=timeout(options.findAll{it.key!='check'})
        def client=new DataQueryClient(group.space(ai.badmonkey.agentspaces.cards.AssetCalls.space(card.access(),dependencies[alias].space?.toString())),'workflow-client',Set.of(card.issuer())).checkSchemas(check)
        if(check)client.schemaCards(new SchemaCards(schemaCardsOf(group.discovery()),null,SchemaCards.Querier.of(client,DataQueryClient.DEFAULT_SCHEMA_WAIT),null,null))
        def result=client.items(card,strings(parameters),wait)
        if(result.empty)throw new IllegalStateException('DataQuery timed out: '+alias)
        if(result.get().result().error())throw new IllegalStateException('DataQuery failed: '+result.get().result().error())
        result.get().items().findAll{!it.deleted()}.collect{it.value()}
    }
    /** The schema cards a workflow's group holds: its discovery cache, then a scoped query of the group. */
    static SchemaCards.Cards schemaCardsOf(def discovery){
        [local:{String shape->discovery.find(AssetCard,{AssetCard c->c.shape()==shape} as java.util.function.Predicate)},
         remote:{String shape->discovery.remoteFind(AssetCard,[shape:shape],Duration.ofSeconds(2))}] as SchemaCards.Cards
    }
    Map<String,String> invoke(String alias,String operation,Map parameters){invoke([:],alias,operation,parameters)}
    Map<String,String> invoke(Map options=[:],String alias,String operation,Map parameters=[:]){
        if(dependencies[alias]?.protocol!='aspace:cap/asset-invoke'||dependencies[alias]?.operation!=operation)throw new IllegalArgumentException('Operation was not declared for '+alias)
        if(options.keySet()-['timeout','approval'])throw new IllegalArgumentException('Unknown invocation options')
        def card=resolve(alias);Duration limit=timeout(options.findAll{k,v->k=='timeout'})
        def result=AssetInvocations.invoke(group.space(ai.badmonkey.agentspaces.cards.AssetCalls.space(card.access(),dependencies[alias].space?.toString())),card,operation,ai.badmonkey.agentspaces.cards.AssetCalls.encode(card,parameters,options.approval?.toString()),limit).get(limit.toMillis()+100,TimeUnit.MILLISECONDS)
        if(!result.ok())throw new IllegalStateException('AssetInvocation failed: '+result)
        result.result()
    }
    private static Map<String,String> strings(Map values){values.collectEntries{k,v->if(v==null)throw new IllegalArgumentException('Null parameter');[(k.toString()):v.toString()]}}
}
