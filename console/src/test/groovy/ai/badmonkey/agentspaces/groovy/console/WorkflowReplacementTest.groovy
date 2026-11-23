/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import ai.badmonkey.agentspaces.api.ad.AgentCard
import static org.assertj.core.api.Assertions.*

class WorkflowReplacementTest {
    @Test @Timeout(90L) void rerunKeepsOneAgentCardAndReplacesItsImplementation(){
        def root=Files.createTempDirectory('workflow-replace-')
        def kernel=new SessionKernel()
        try{
            kernel.start(new ConsolePeerTest(temp:root).config('replace',LocalPorts.one()),'shop').get(15,TimeUnit.SECONDS)
            ['groovy','clojure'].each{language->
                Map graph=WorkflowBlueprint.empty('shop','orders');graph.language=language;graph.id='replacement-'+language
                Map doc=WorkflowBlueprint.notebook(graph)
                Map types=doc.blocks.find{it.role=='setup'},publish=doc.blocks.find{it.title=='Publish workflow AgentCard'},client=doc.blocks.last()
                kernel.evaluate(types).get(15,TimeUnit.SECONDS)
                def first=kernel.evaluate(publish).get(15,TimeUnit.SECONDS)
                String id=first.card.id
                Object agent=first.card.agent
                // Rerun the same Publish cell, then edit and run it again.
                def second=kernel.evaluate(publish).get(15,TimeUnit.SECONDS)
                assertThat(second.revision).isNotEqualTo(first.revision)
                assertThat(second.card.id).isEqualTo(id)
                assertThat(second.card.agent).isEqualTo(agent)
                publish.source=publish.source.replace(language=='groovy'?'row.value() * 2':'(.value row) 2',language=='groovy'?'row.value() * 3':'(.value row) 3')
                def third=kernel.evaluate(publish).get(15,TimeUnit.SECONDS)
                assertThat(third.card.id).isEqualTo(id)
                def result=kernel.evaluate(client).get(15,TimeUnit.SECONDS)
                assertThat(result.orElseThrow().value()).isEqualTo(21d)
                def advertised=kernel.runtime.context('shop').group().discovery().find(AgentCard,{it.agent().localName()==('workflow-'+graph.id+'-v1')} as java.util.function.Predicate)
                assertThat(advertised).hasSize(1)
                assertThat(kernel.publications.snapshots().findAll{it.name==graph.id&&it.state=='active'}).hasSize(1)
                // A bind-time failure restores the previous worker and its stable identity.
                Map bad=new LinkedHashMap(publish)
                bad.source=bad.source.replace(language=='groovy'?"    map('stage_scale'":'(wf/map :stage_scale',language=='groovy'?"    orderedTake('stage_scale'":'(wf/ordered-take :stage_scale')
                assertThatThrownBy{kernel.evaluate(bad).get(15,TimeUnit.SECONDS)}.isInstanceOf(java.util.concurrent.ExecutionException)
                Map restoredClient=new LinkedHashMap(client)
                restoredClient.source=client.source.replace(language=='groovy'?'visualPublication.revision':'(get visual-publication "revision")',CatalogRecipes.literal(third.revision,language=='clojure'))
                assertThat(kernel.evaluate(restoredClient).get(15,TimeUnit.SECONDS).orElseThrow().value()).isEqualTo(21d)
                assertThat(kernel.publications.snapshots().findAll{it.name==graph.id&&it.state=='active'}).hasSize(1)
                kernel.reset().get(15,TimeUnit.SECONDS)
            }
        }finally{kernel.close();root.toFile().deleteDir()}
    }
}
