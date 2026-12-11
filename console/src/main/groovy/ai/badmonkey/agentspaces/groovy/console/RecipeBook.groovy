/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

class RecipeBook {
    static final List<String> CATEGORIES=['AgentSpaces Features','Data Recipes','Groovy Recipes','Clojure AgentSpaces','Clojure Data','Clojure Recipes','Clojure Connect','Clojure Charts','Card Catalog','Workflows','Agents and Infrastructure',HarnessRecipes.CATEGORY,'Connect','Charts'].asImmutable()
    static final List<Map> ENTRIES=(InfrastructureRecipes.ENTRIES+ManagedWorkflowRecipes.ENTRIES+CatalogRecipes.ENTRIES+WorkflowRecipes.ENTRIES.collect{it+[category:CATEGORIES[0]]}+FeatureRecipes.ENTRIES.collect{it+[category:CATEGORIES[0]]}+DataRecipes.ENTRIES.collect{it+[category:CATEGORIES[1]]}+GroovyRecipes.ENTRIES.collect{it+[category:CATEGORIES[2]]}+ConnectRecipes.ENTRIES.collect{it+[category:'Connect']}+ChartRecipes.ENTRIES.collect{it+[category:'Charts']}+ClojureRecipes.ENTRIES+PublicationRecipes.ENTRIES.collect{it+[category:CATEGORIES[0]]}+HarnessRecipes.ENTRIES).collect{Collections.unmodifiableMap(it)}.asImmutable()
    static List<Map> build(String id,String group,String input,String output){
        if(id.startsWith('harness-'))return HarnessRecipes.build(id,group,input)
        if(id.startsWith('infra-'))return InfrastructureRecipes.build(id,group)
        if(id.startsWith('workflow-'))return ManagedWorkflowRecipes.build(id,group,input)
        if(id.startsWith('catalog-'))return CatalogRecipes.build(id,group)
        if(id.startsWith('publish-'))return PublicationRecipes.build(id,group,input)
        if(id.startsWith('clj-'))return ClojureRecipes.build(id,group,input,output)
        if(id.startsWith('connect-'))return ConnectRecipes.build(id,group,input)
        if(id.startsWith('chart-'))return ChartRecipes.build(id,group,input)
        if(id.startsWith('data-'))return DataRecipes.build(id,group,input,output)
        if(id.startsWith('groovy-'))return GroovyRecipes.build(id)
        if(id.startsWith('feature-'))return FeatureRecipes.build(id,group,input)
        WorkflowRecipes.build(id,group,input)
    }
}
