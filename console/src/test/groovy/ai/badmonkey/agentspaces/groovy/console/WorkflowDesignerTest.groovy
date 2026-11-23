/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import javax.swing.*
import java.awt.*
import java.awt.image.BufferedImage
import java.awt.event.MouseEvent
import javax.imageio.ImageIO
import java.nio.file.Path
import static org.assertj.core.api.Assertions.*

class WorkflowDesignerTest {
    @Test void canvasDescriptionInspectorAndGenerationShareOneModel(){
        SwingUtilities.invokeAndWait{
            def editor=new WorkflowDesigner(null,WorkflowBlueprint.empty())
            assertThat(editor.palette.model.size()).isGreaterThan(15)
            editor.choose(editor.graph.nodes.find{it.id=='scale'})
            editor.properties.text='{"factor": 5}'
            editor.applyProperties(true)
            assertThat(editor.graph.nodes.find{it.id=='scale'}.config.factor).isEqualTo(5)
            editor.views.selectedIndex=1
            Map edited=WorkflowBlueprint.parse(editor.description.text);edited.nodes.find{it.id=='scale'}.config.factor=3
            editor.description.text=WorkflowBlueprint.json(edited);editor.views.selectedIndex=0
            assertThat(editor.graph.nodes.find{it.id=='scale'}.config.factor).isEqualTo(3)
            Map document=editor.generated()
            assertThat(document.layout.workflowDesigner.nodes.find{it.id=='scale'}.config.factor).isEqualTo(3)
            assertThat(document.blocks.find{it.role=='publish'}.source).contains('row.value() * 3')
            editor.setSize(1200,700)
            layout(editor)
            BufferedImage image=new BufferedImage(1200,700,BufferedImage.TYPE_INT_RGB)
            def graphics=image.createGraphics();try{editor.paint(graphics)}finally{graphics.dispose()}
            ImageIO.write(image,'png',Path.of('target/workflow-designer.png').toFile())
        }
    }
    @Test void draggingPortsConnectsWithoutMovingBoxesAndInsertionKeepsThePipeline(){
        SwingUtilities.invokeAndWait {
            def editor=new WorkflowDesigner(null,WorkflowBlueprint.empty())
            Map scale=editor.graph.nodes.find{it.id=='scale'},out=editor.graph.nodes.find{it.id=='output'}
            editor.choose(scale);editor.disconnectSelected()
            assertThat(editor.connectNodes('input','scale')).isTrue()
            def canvas=editor.canvas
            int x=scale.x+170,y=scale.y+38,tx=out.x,ty=out.y+38
            canvas.dispatchEvent(new MouseEvent(canvas,MouseEvent.MOUSE_PRESSED,0,0,x,y,1,false,MouseEvent.BUTTON1))
            canvas.dispatchEvent(new MouseEvent(canvas,MouseEvent.MOUSE_DRAGGED,1,MouseEvent.BUTTON1_DOWN_MASK,tx,ty,0,false,MouseEvent.NOBUTTON))
            paintPreview(canvas)
            canvas.dispatchEvent(new MouseEvent(canvas,MouseEvent.MOUSE_RELEASED,2,0,tx,ty,1,false,MouseEvent.BUTTON1))
            assertThat(editor.graph.edges).contains([from:'scale',to:'output'])
            assertThat(editor.graph.nodes.find{it.id=='scale'}.x).isEqualTo(230)
            editor.graph.edges.removeAll{it.from=='scale'}
            canvas.dispatchEvent(new MouseEvent(canvas,MouseEvent.MOUSE_PRESSED,3,0,tx,ty,1,false,MouseEvent.BUTTON1))
            canvas.dispatchEvent(new MouseEvent(canvas,MouseEvent.MOUSE_DRAGGED,4,MouseEvent.BUTTON1_DOWN_MASK,x,y,0,false,MouseEvent.NOBUTTON))
            paintPreview(canvas)
            canvas.dispatchEvent(new MouseEvent(canvas,MouseEvent.MOUSE_RELEASED,5,0,x,y,1,false,MouseEvent.BUTTON1))
            assertThat(editor.graph.edges).contains([from:'scale',to:'output'])

            assertThat(editor.connectNodes('scale','output')).isFalse()
            assertThat(editor.message.text).contains('already connected')
            assertThat(editor.connectNodes('output','input')).isFalse()
            editor.choose(editor.graph.nodes.find{it.id=='scale'})
            editor.palette.selectedIndex=(0..<editor.palette.model.size()).find{editor.palette.model.getElementAt(it).kind=='filter'}
            editor.insertSelected()
            assertThat(editor.graph.nodes).hasSize(4)
            assertThat(WorkflowBlueprint.ordered(editor.graph)*.kind).containsExactly('input','map','filter','output')
            // Valid inspector edits survive selection changes.
            editor.choose(editor.graph.nodes.find{it.id=='scale'});editor.properties.text='{"factor": 9}'
            editor.choose(editor.graph.nodes.find{it.id=='scale'})
            assertThat(editor.graph.nodes.find{it.id=='scale'}.config.factor).isEqualTo(9)
            editor.choose(editor.graph.nodes.find{it.kind=='filter'})
            assertThat(editor.graph.nodes.find{it.id=='scale'}.config.factor).isEqualTo(9)
        }
    }

    @Test void generateActionOpensPreparedNotebookAndReportsFailures(){
        SwingUtilities.invokeAndWait {
            def editor=new WorkflowDesigner(null,WorkflowBlueprint.empty())
            Map opened
            editor.openNotebook={Map document,java.nio.file.Path file,java.nio.file.Path config->opened=[document:document,file:file,config:config]}
            editor.generate()
            try {
                assertThat(opened).isNotNull()
                assertThat(editor.message.text).startsWith('Ready:')
                assertThat(WorkspaceStore.configPath(opened.file,opened.document.session.configRef)).isEqualTo(opened.config.toRealPath())
            }finally{if(opened)opened.file.parent.toFile().deleteDir()}
            editor.graph.edges.clear();opened=null
            editor.generate()
            assertThat(opened).isNull()
            assertThat(editor.message.text).contains('Connect every node')
        }
    }
    @Test void suitePresetsOpenAsEditableExistingGroupDesigns(){
        SwingUtilities.invokeAndWait {
            def editor=new WorkflowDesigner(null,WorkflowBlueprint.empty())
            ['readiness','market'].each{suite->
                editor.loadSuite(suite)
                assertThat(editor.demoPeer.selected).isFalse()
                assertThat(editor.groupField.text).isEqualTo(suite)
                assertThat(WorkflowBlueprint.ordered(editor.graph)*.kind).containsExactly('input','query','query','select','invoke','output')
                Map doc=editor.generated()
                assertThat(doc.blocks.find{it.title=='Publish workflow AgentCard'}.source).contains('WorkflowRows')
            }
        }
    }

    static void paintPreview(WorkflowDesigner.Canvas canvas){
        assertThat(canvas.linkFrom).isNotNull()
        canvas.setSize(1000,600)
        def image=new BufferedImage(1000,600,BufferedImage.TYPE_INT_RGB)
        def graphics=image.createGraphics()
        try{canvas.paint(graphics)}finally{graphics.dispose()}
    }

    static void layout(Container parent){parent.doLayout();parent.components.findAll{it instanceof Container}.each{layout(it as Container)}}
}
