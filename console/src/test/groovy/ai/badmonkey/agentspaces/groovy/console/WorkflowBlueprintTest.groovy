/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*

class WorkflowBlueprintTest {
    @Test void descriptionsAreRestrictedAndGenerationIsStable(){
        Map graph=WorkflowBlueprint.empty()
        assertThat(WorkflowBlueprint.parse(WorkflowBlueprint.json(graph))).isEqualTo(graph)
        assertThat(WorkflowBlueprint.notebook(graph).blocks*.source).isEqualTo(WorkflowBlueprint.notebook(graph).blocks*.source)
        assertThatThrownBy{WorkflowBlueprint.validate(graph+[script:'arbitrary source'])}.hasMessageContaining('unknown fields')
        assertThatThrownBy{WorkflowBlueprint.validate(graph+[namespace:'evil;execute()'])}.hasMessageContaining('namespace')
        Map branch=WorkflowBlueprint.parse(WorkflowBlueprint.json(graph));branch.edges.add([from:'input',to:'output'])
        assertThatThrownBy{WorkflowBlueprint.validate(branch)}.hasMessageContaining('Branches')
        Map disconnected=WorkflowBlueprint.parse(WorkflowBlueprint.json(graph));disconnected.edges.clear()
        assertThatThrownBy{WorkflowBlueprint.validate(disconnected)}.hasMessageContaining('Connect every node')
        Map reduce=WorkflowBlueprint.parse(WorkflowBlueprint.json(graph));reduce.nodes.find{it.id=='input'}.kind='reduce'
        assertThatThrownBy{WorkflowBlueprint.validate(reduce)}.hasMessageContaining('one input')
        Map code=WorkflowBlueprint.parse(WorkflowBlueprint.json(graph));code.nodes.find{it.id=='scale'}.config.factor='System.exit(0)'
        assertThatThrownBy{WorkflowBlueprint.validate(code)}.hasMessageContaining('finite number')
    }
    @Test @Timeout(90L) void localDemoRunsFromItsPreparedConfigurationAndSeedsCsvInBothLanguages(){
        ['groovy','clojure'].each { language ->
            Map graph=WorkflowBlueprint.empty('demo','work');graph.language=language
            def stage=graph.nodes.find{it.id=='scale'}
            stage.kind='query';stage.config=[logicalName:'csv',parameters:[:],starter:'csv',provider:[:]]
            Map prepared=WorkflowBlueprint.localDemo(graph)
            def kernel=new SessionKernel()
            try {
                assertThat(prepared.document.session.configRef).isEqualTo('peer.yaml')
                assertThat(WorkspaceStore.configPath(prepared.file,prepared.document.session.configRef)).isEqualTo(prepared.config.toRealPath())
                assertThat(WorkflowBlueprint.fileProblems(prepared.document.layout.workflowDesigner)).isEmpty()
                kernel.start(prepared.config,'demo').get(15,TimeUnit.SECONDS)
                def result
                prepared.document.blocks.findAll{it.kind=='code'}.each{result=kernel.evaluate(it).get(20,TimeUnit.SECONDS)}
                assertThat(result.present).isTrue()
                assertThat(result.get().value()).isEqualTo(2d)
            }finally{kernel.close();prepared.directory.toFile().deleteDir()}
        }
        Map live=WorkflowBlueprint.empty();live.nodes.find{it.id=='scale'}.putAll([kind:'invoke',config:[logicalName:'live-model',operation:'predict',parameters:[x:'<x>']]])
        assertThatThrownBy{WorkflowBlueprint.notebook(live)}.hasMessageContaining('replace parameter')
        live.nodes.find{it.id=='scale'}.config.parameters.x='$value'
        assertThatThrownBy{WorkflowBlueprint.localDemo(live)}.hasMessageContaining('original group')
    }

    @Test @Timeout(90L) void unavailableCardsReturnGuidanceBeforeSubmittingWork(){
        def root=Files.createTempDirectory('workflow-missing-')
        try{
            ['groovy','clojure'].each{language->
                def kernel=new SessionKernel()
                try{
                    kernel.start(new ConsolePeerTest(temp:root).config(language,LocalPorts.one()),'shop').get(15,TimeUnit.SECONDS)
                    Map graph=WorkflowBlueprint.empty('shop','orders');graph.language=language
                    graph.nodes.find{it.id=='scale'}.putAll([kind:'query',config:[logicalName:'not-started',parameters:[:]]])
                    Map doc=WorkflowBlueprint.notebook(graph)
                    def result
                    doc.blocks.findAll{it.kind=='code'}.each{result=kernel.evaluate(it).get(15,TimeUnit.SECONDS)}
                    assertThat(result.get(language=='clojure'?clojure.lang.Keyword.intern('status'):'status')).isEqualTo('waiting-for-dependencies')
                    assertThat(kernel.publications.snapshots().first().workflow.stages.stage_scale.started).isEqualTo(0)
                }finally{kernel.close()}
            }
        }finally{root.toFile().deleteDir()}
    }

    static Map pipeline(String language){
        Map graph=WorkflowBlueprint.empty('shop','orders');graph.language=language;graph.id='visual-'+language
        graph.nodes=[
            [id:'input',kind:'input',x:20,y:20,config:[:]],
            [id:'query',kind:'query',x:220,y:20,config:[logicalName:'profile',parameters:[:],starter:'profile',provider:[:]]],
            [id:'scale',kind:'map',x:420,y:20,config:[factor:3]],
            [id:'keep',kind:'filter',x:620,y:20,config:[minimum:0]],
            [id:'sum',kind:'reduce',x:820,y:20,config:[:]],
            [id:'output',kind:'output',x:1020,y:20,config:[:]]]
        graph.edges=(0..<(graph.nodes.size()-1)).collect{[from:graph.nodes[it].id,to:graph.nodes[it+1].id]}
        graph
    }
    @Test @Timeout(100L) void generatedNotebooksPublishAndExecuteBothLanguages(){
        def root=Files.createTempDirectory('visual-workflows-')
        try{
            ['groovy','clojure'].each{language->
                def kernel=new SessionKernel()
                try{
                    def fixture=new ConsolePeerTest(temp:root);def config=fixture.config(language,LocalPorts.one())
                    Files.writeString(config,Files.readString(config)+'        - name: data\n          settle-window-millis: 100\n')
                    kernel.start(config,'shop').get(15,TimeUnit.SECONDS)
                    Map doc=WorkflowBlueprint.notebook(pipeline(language),root)
                    Object result
                    doc.blocks.findAll{it.kind=='code'}.each{block->result=kernel.evaluate(block).get(20,TimeUnit.SECONDS)}
                    assertThat(result.present).isTrue()
                    assertThat(result.get().value()).isEqualTo(6d)
                    def workflow=kernel.publications.snapshots().find{it.name=='visual-'+language}
                    assertThat(workflow.kind).isEqualTo('agent')
                    assertThat(workflow.card.actions*.name).contains('stage_query','stage_scale','stage_keep','stage_sum')
                    // Also generate a model operation node, with parameter binding from the input.
                    Map invoke=WorkflowBlueprint.empty('shop','orders');invoke.id='model-'+language;invoke.language=language
                    Map node=invoke.nodes.find{it.id=='scale'};node.kind='invoke';node.config=[logicalName:'model',operation:'predict',resultField:'prediction',parameters:[x:'$value'],starter:'regressor',provider:[:]]
                    kernel.reset().get(15,TimeUnit.SECONDS) // Generated notebooks normally have independent workers.
                    Map modelDoc=WorkflowBlueprint.notebook(invoke,root)
                    modelDoc.blocks.findAll{it.kind=='code'}.each{block->result=kernel.evaluate(block).get(20,TimeUnit.SECONDS)}
                    assertThat(result.present).isTrue()
                    assertThat(result.get().value()).isBetween(10d,25d)
                    assertThat(result.get().rowsJson()).contains('prediction')
                }finally{kernel.close()}
            }
        }finally{root.toFile().deleteDir()}
    }
}
