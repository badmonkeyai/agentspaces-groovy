/*
 * Copyright 2026 Bad Monkey, Inc.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may obtain a copy at https://www.apache.org/licenses/LICENSE-2.0
 */
package ai.badmonkey.agentspaces.groovy.console


import ai.badmonkey.agentspaces.runtime.FleetRuntime
import ai.badmonkey.agentspaces.console.ConsoleView
import ai.badmonkey.agentspaces.console.TrafficPanel
import ai.badmonkey.agentspaces.console.ContentPanel
import ai.badmonkey.agentspaces.api.space.*
import ai.badmonkey.agentspaces.api.ad.*
import java.time.*
import java.util.concurrent.*

/** Bounded local observations; these reads never perform an application write. */
class ObservationAdapter implements AutoCloseable {
    final FleetRuntime runtime
    final Map<String, ConsoleView> views = [:]
    private final Map<String, Subscription> subscriptions = [:]
    private final ArrayDeque<Map> history = new ArrayDeque<>()
    long dropped = 0
    long sequence = 0
    private boolean closed
    final int capacity
    ObservationAdapter(FleetRuntime runtime, int capacity = 5000) {
        this.runtime = runtime
        this.capacity = capacity
        runtime.spaces().groupNames().each { String name ->
            def g = runtime.context(name).group()
            views[name] = ConsoleView.builder().members({ g.runtime().membership().allMembers() })
                    .discovery(g.discovery()).eventCapacity(5000).build()
        }
    }
    Map snapshot() {
        Map budget=SnapshotValues.budget()
        [peer:runtime.identity().peerId().value(), observedAt:Instant.now().toString(),
         groups:views.collect { name,view ->
             def g = runtime.context(name).group()
             def cards=g.discovery().find(Advertisement,{ad->ad instanceof AssetCard||ad instanceof ModelCard||ad instanceof AgentCard||ad instanceof AppCard} as java.util.function.Predicate)
             cards=cards.sort(false){ad->(ad instanceof AssetCard?'0':ad instanceof ModelCard?'1':ad instanceof AgentCard?'2':'3')+ad.id()}
             [name:name, members:view.members().take(1000), ads:view.ads().take(1000), spaces:g.spaceNames().toList().sort(), spaceCatalog:spaceCatalog(name,g,cards),
              cards:cards.take(200).collect{cardRow(name,it,budget)},cardsOmitted:Math.max(0,cards.size()-200)]
         }]
    }
    static List<Map> spaceCatalog(String name,def group,List cards) {
        Map<String,Map> rows=[:]
        def entry={String space -> rows.computeIfAbsent(space){[group:name,space:space,attached:false,advertised:false,types:[],issuers:[],bindings:[]]} }
        group.spaceNames().toList().sort().take(1000).each{entry(it as String).attached=true}
        group.discovery().find(SpaceAdvertisement,{true} as java.util.function.Predicate).take(1000).each { ad ->
            Map row=entry(ad.spaceName())
            Map policy=[strategy:ad.strategy().name(),admission:ad.admission().name(),replication:ad.replication().name()]
            if(row.advertised && policy.any{k,v->row[k]!=v})row.conflicting=true
            row.putAll(policy);row.advertised=true
            row.types.addAll(ad.schemaHints());row.issuers.add(ad.issuer().value())
            row.observedAdvertisement=ad.id();row.expiresAt=ad.issued().plus(ad.ttl()).toString()
        }
        cards.take(200).each { card ->
            Map bound=cardRow(name,card,SnapshotValues.budget())
            bound.spaces.each { space ->
                Map row=entry(space as String);row.bindings.add(bound.title)
                if(space==bound.browseSpace&&bound.browseType)row.types.add(bound.browseType)
            }
        }
        // Created team spaces (harness-spaces): what each is for and who made it, even before the PWS opens one.
        Map<String,Map> infos=HarnessTypes.infos(group)
        infos.each{space,info->if(HarnessTypes.team(space as String)){Map row=entry(space as String);row.putAll(info);row.created=true}}
        rows.values().each{row->
            // The advertised schema names stay in schemas; types are the local class names they and the space's
            // harness records stand for, so a registered type matches them.
            row.schemas=row.types.unique().sort().take(100)
            row.types=(row.types.collect{HarnessTypes.localName(it as String)?:it}.findAll{it!='java.lang.Object'}+HarnessTypes.typesFor(row.space as String,row.kinds as List))
            ['types','issuers','bindings'].each{key->row[key]=row[key].unique().sort().take(100)}
        }
        rows.values().toList().sort{it.space}.take(150)
    }
    static Map cardRow(String group,Advertisement card,Map budget){
        String kind,title;Set<String> spaces=new LinkedHashSet<>()
        String browseSpace=null,browseType=null
        if(card instanceof AssetCard){kind='asset';title=card.asset();spaces.addAll([card.access().space,card.access().entrySpace].findAll{it});browseSpace=card.access().entrySpace?:card.access().space;browseType=card.access().entryType?:card.access().responseType}
        else if(card instanceof ModelCard){kind='model';title=card.name()+'@'+card.version();if(card.limits().space)spaces.add(card.limits().space);browseSpace=card.limits().space;browseType=card.limits().responseType}
        else if(card instanceof AgentCard){kind='agent';title=card.agent().localName();spaces.addAll(card.spaceBindings().values());card.threads()?.each{spaces.add(it.space())};card.actions()?.each{if(it.space())spaces.add(it.space())};browseSpace=spaces.find();browseType=card.produces().find()?:card.consumes().find()}
        else{kind='app';title=card.name()+'@'+card.version();card.reads().each{String ref->spaces.add(ref.startsWith(group+'/')?ref.substring(group.length()+1):ref)};browseSpace=spaces.find()}
        [expiresAt:card.issued().plus(card.ttl()).toString(),observation:'Advertised · admission not asserted',id:card.id(),issued:card.issued().toString(),group:group,kind:kind,title:title,issuer:card.issuer().value(),spaces:spaces.toList().sort(),browseSpace:browseSpace,browseType:browseType,card:SnapshotValues.freeze(card,budget)]
    }
    Map resolveCard(Map row){
        def discovery=runtime.context(row.group as String).group().discovery()
        def current=discovery.find(Advertisement,{ad->ad.id()==row.id&&ad.issuer().value()==row.issuer} as java.util.function.Predicate).find()
        if(current==null)throw new IllegalStateException('Card is no longer advertised; refresh Fleet')
        def full=discovery.resolve(current).get(8,TimeUnit.SECONDS)
        cardRow(row.group as String,full,SnapshotValues.budget())
    }
    Object traffic() { TrafficPanel.of(runtime.node()).data() }
    Object content() {
        ContentPanel.of(runtime.node(), { runtime.spaces().groupNames().collect { runtime.context(it).content().orElse(null) }.findAll { it != null } }).data()
    }
    Map read(String group, String space, Class type, int limit = 200) {
        if (limit < 1 || limit > 200) throw new IllegalArgumentException('browser.limit: 1..200 required')
        def handle = runtime.context(group).group().space(space)
        def template = Template.of(type)
        List rows
        String metadata = 'available'
        try {
            rows = handle.readAllEntries(template, limit).collect { entry ->
                [id:entry.entryId().toString(), issuer:entry.issuer().toString(), type:entry.type(),
                 value:entry.value(), tags:entry.tags(), lease:entry.lease()?.toString(), issued:entry.issued()?.toString()]
            }
        } catch (UnsupportedOperationException ignored) {
            metadata = 'unsupported by this Space implementation'
            rows = handle.readAllIssued(template, limit).collect { entry -> [issuer:entry.issuer().toString(), value:entry.entry()] }
        }
        Object undecodable
        try { undecodable = handle.undecodableEntries(template, limit).size() }
        catch (UnsupportedOperationException ignored) { undecodable = 'unsupported' }
        [group:group, space:space, type:type.name, observedAt:Instant.now().toString(), metadata:metadata,
         visibility:'Local, live, unclaimed, decodable entries; no global completeness guarantee', undecodable:undecodable, entries:rows]
    }
    synchronized void watch(String group, String space, Class type) {
        if (closed) throw new IllegalStateException('Observation closed')
        String key = "$group/$space/${type.name}"
        if (subscriptions.containsKey(key)) return
        if (subscriptions.size() >= 200) throw new IllegalStateException('Maximum 200 watched type/space combinations')
        def handle = runtime.context(group).group().space(space)
        subscriptions[key] = handle.notify(Template.of(type), { event ->
            record([kind:event.kind().name(), group:group, space:space, type:type.name,
                    entryId:event.entryId().toString(), issuer:event.issuer().toString(), actor:event.actor().toString()])
        } as SpaceListener, Lease.of(Duration.ofMinutes(2)))
    }
    synchronized void renew() {
        subscriptions.values().each { it.renew(Duration.ofMinutes(2)) }
    }
    synchronized Map record(Map event) {
        if (closed) return [:]
        Map row = new LinkedHashMap(event)
        row.sequence = ++sequence
        row.observedAt = Instant.now().toString()
        if (history.size() >= capacity) { history.removeFirst(); dropped++ }
        history.addLast(Collections.unmodifiableMap(row))
        row
    }
    synchronized Map events() { [dropped:dropped, events:new ArrayList(history)] }
    @Override synchronized void close() {
        closed = true
        subscriptions.values().each { it.close() }; subscriptions.clear()
        views.values().each { it.close() }; views.clear()
    }
}
