/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*

class WorkflowRecipesTest {
    @Test @Timeout(150L) void everyExecutablePatternProducesItsDocumentedResultAndStopsItsWorker(){
        def session=new IsolatedSession()
        Map expected=[queue:'processed:7',pubsub:'observed:7',pipeline:'stage-two:14',route:'high',forkjoin:'joined:21',reduce:7,reply:'processed:7']
        try{
            session.start(NotebookTemplates.localConfiguration(),'shop').get(15,TimeUnit.SECONDS)
            expected.each{id,value->
                List<Map> recipe=WorkflowRecipes.build(id,'shop','orders')
                assertThat(recipe*.kind).containsExactly('markdown','code','code','code')
                session.runNotebook(recipe).get(25,TimeUnit.SECONDS)
                String namespace=recipe[1].source.readLines().first().substring('package '.length())
                String type=namespace+'.'+(id=='reduce'?'Total':'Result')
                def values=session.evaluate(WorkspaceStore.block('code','Check result',"group('shop').space('orders').readAll(Template.of(${type}), 200).collect { it.value() }")).get(10,TimeUnit.SECONDS)
                assertThat(values as List).as(id).contains(value)
                if(id=='route')assertThat(values as List).contains('low')
                if(id=='pubsub'){
                    def remaining=session.evaluate(WorkspaceStore.block('code','Check input',"group('shop').space('orders').readAll(Template.of(${namespace}.Input), 200).size()")).get(10,TimeUnit.SECONDS)
                    assertThat(remaining).isEqualTo(1)
                }
                session.stopBlock(recipe[2].id as String).get(6,TimeUnit.SECONDS)
                assertThat(session.scopes).doesNotContainKey(recipe[2].id)
            }
        }finally{session.close()}
    }
    @Test void everyInsertionHasFreshTypesAndEscapedTargets(){
        def a=WorkflowRecipes.build('queue',"a'\\b",'orders')
        def b=WorkflowRecipes.build('queue',"a'\\b",'orders')
        assertThat(a[1].source).isNotEqualTo(b[1].source)
        assertThat(a[2].source).contains("group('a\\'\\\\b')")
        assertThat(WorkflowRecipes.ENTRIES*.id.toSet()).hasSize(9)
        assertThat(WorkflowRecipes.build('beacon',null,null).last().source).contains('console.manage(new BeaconServer')
        assertThat(WorkflowRecipes.build('semantic','shop','orders').last().source).contains('SemanticClient','remoteQuery')
    }
}
