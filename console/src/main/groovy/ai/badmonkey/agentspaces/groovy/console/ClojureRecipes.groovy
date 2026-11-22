/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
/** The checked-in .clj files are also the bundled palette sources. */
class ClojureRecipes {
    static final List<Map> ENTRIES=[
        [id:'clj-space',title:'Typed space write / read',category:'Clojure AgentSpaces'],
        [id:'clj-take',title:'Leased task / complete',category:'Clojure AgentSpaces'],
        [id:'clj-reply',title:'Correlated request / reply',category:'Clojure AgentSpaces'],
        [id:'clj-discovery',title:'Discover AssetCards / ModelCards',category:'Clojure AgentSpaces'],
        [id:'clj-beacon',title:'Start a managed beacon',category:'Clojure AgentSpaces'],
        [id:'clj-data-map',title:'Space → map → space',category:'Clojure Data'],
        [id:'clj-data-filter',title:'Space → filter → space',category:'Clojure Data'],
        [id:'clj-data-reduce',title:'Space → group / reduce → space',category:'Clojure Data'],
        [id:'clj-data-report',title:'Generate a regional report',category:'Clojure Data'],
        [id:'clj-collections',title:'Collections and transformations',category:'Clojure Recipes'],
        [id:'clj-json',title:'JSON and Java / keyword maps',category:'Clojure Recipes'],
        [id:'clj-connect',title:'REST with bounded timeouts',category:'Clojure Connect'],
        [id:'clj-chart',title:'XChart category plot',category:'Clojure Charts']
    ].collect{it+[summary:'Clojure · '+it.title+'. Inserts editable source; nothing executes on insertion.']}.asImmutable()
    static List<Map> build(String id,String group,String input,String output){
        Map entry=ENTRIES.find{it.id==id};if(entry==null)throw new IllegalArgumentException('Unknown Clojure recipe')
        String source=ClojureRecipes.getResourceAsStream('/recipes/clojure/'+id+'.clj').withCloseable{it.getText('UTF-8')}
        if(id.startsWith('clj-data-')||id in ['clj-space','clj-take','clj-reply','clj-discovery']){
            if(!group||!input)throw new IllegalArgumentException('Select a group and space first')
            source=source.replace('"shop"',WorkspaceStore.JSON.writeValueAsString(group)).replace('"orders"',WorkspaceStore.JSON.writeValueAsString(input)).replace('"results"',WorkspaceStore.JSON.writeValueAsString(output?:input))
        }
        Map code=WorkspaceStore.block('code',entry.title,source);code.language='clojure';if(id=='clj-beacon')code.role='worker'
        [WorkspaceStore.block('markdown',entry.title,'## '+entry.title+'\n'+entry.summary+'\n\nSpace examples require a running peer and existing target spaces. Data examples seed three small inputs; output writes use a 60-second lease. Repeated output writes are explicit new entries. REST needs a reachable endpoint; edit the URL before running.'),code]
    }
}
