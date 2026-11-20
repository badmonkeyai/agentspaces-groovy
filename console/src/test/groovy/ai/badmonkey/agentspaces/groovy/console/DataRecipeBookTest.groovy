/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.util.concurrent.TimeUnit
import java.nio.file.Files
import static org.assertj.core.api.Assertions.*

class DataRecipeBookTest {
    @Test @Timeout(90L) void dataExamplesReadTaggedInputAndWriteTypedOutputAndEscapedReports(){
        def session=new IsolatedSession()
        try{
            session.start(NotebookTemplates.localConfiguration(),'shop').get(15,TimeUnit.SECONDS)
            DataRecipes.ENTRIES.each{entry->
                def blocks=RecipeBook.build(entry.id,'shop','catalogue','orders')
                session.runNotebook(blocks).get(20,TimeUnit.SECONDS)
                String ns=blocks[1].source.readLines().first().substring(8)
                Map result=session.evaluate(WorkspaceStore.block('code','Verify data recipe',"""import ${ns}.*
def input = group('shop').space('catalogue')
def output = group('shop').space('orders')
[customers:input.readAll(Template.of(Customer),200).size(), orders:input.readAll(Template.of(SalesOrder),200).size(), stock:input.readAll(Template.of(Inventory),200).size(),
 mapped:output.readAll(Template.of(EnrichedOrder),200).collect { [it.id(),it.customer()] }, eligible:output.readAll(Template.of(EligibleOrder),200)*.id(),
 revenue:output.readAll(Template.of(Revenue),200).collectEntries { [(it.customerId()): it.amount().toString()] }, reports:output.readAll(Template.of(Report),200).collect { [body:it.body(), rows:it.rowCount()] }]
""")).get(10,TimeUnit.SECONDS) as Map
                assertThat(result.customers).isEqualTo(2);assertThat(result.orders).isEqualTo(3);assertThat(result.stock).isEqualTo(1)
                switch(entry.id){
                    case 'data-map':assertThat(result.mapped).hasSize(3);assertThat(result.mapped*.last()).contains('Mina & Co');break
                    case 'data-filter':assertThat(result.eligible).containsExactly('o1');break
                    case 'data-reduce':assertThat(new BigDecimal(result.revenue.c1)).isEqualByComparingTo('170');assertThat(new BigDecimal(result.revenue.c2)).isEqualByComparingTo('80');break
                    case 'data-report':assertThat(result.reports).hasSize(1);assertThat(result.reports[0].rows).isEqualTo(3);assertThat(result.reports[0].body).contains('Mina &amp; Co','250.00').doesNotContain('Mina & Co');break
                }
            }
        }finally{session.close()}
    }
    @Test @Timeout(30L) void groovyExamplesExecuteWithoutAPeer(){
        def session=new IsolatedSession()
        try{GroovyRecipes.ENTRIES.each{entry->session.runNotebook(RecipeBook.build(entry.id,null,null,null)).get(10,TimeUnit.SECONDS)};assertThat(session.runtime).isNull()}
        finally{session.close()}
    }
    @Test @Timeout(70L) void additionalFeatureExamplesUseTheirRealApisAndReleaseResources(){
        def session=new IsolatedSession();def dir=Files.createTempDirectory('recipe-features-')
        try{
            Map config=PeerConfiguration.load(NotebookTemplates.localConfiguration())
            config.agentspaces.content=[enabled:true,'store':[backends:['memory']]]
            config.agentspaces.groups[0].spaces<<[name:'votes']
            def path=dir.resolve('peer.yaml');PeerConfiguration.save(path,config)
            session.start(path,'shop').get(15,TimeUnit.SECONDS)
            FeatureRecipes.ENTRIES.each{entry->
                def blocks=RecipeBook.build(entry.id,'shop','orders','catalogue')
                session.runNotebook(blocks).get(15,TimeUnit.SECONDS)
                blocks.findAll{it.role=='worker'}.each{session.stopBlock(it.id).get(6,TimeUnit.SECONDS);assertThat(session.scopes).doesNotContainKey(it.id)}
            }
        }finally{session.close();dir.toFile().deleteDir()}
    }
}
