/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import static org.assertj.core.api.Assertions.*

@EnabledIfSystemProperty(named='console.desktop',matches='true')
class ReadinessDesktopTest {
    @Test @org.junit.jupiter.api.Timeout(100L) void setupStartsThePeerAndClassifierCallsTheLiveModel(){
        NotebookWindow window
        try{
            SwingUtilities.invokeAndWait{window=new NotebookWindow();ReadinessNotebooks.openAll(window)}
            def pages=window.notebooks.takeRight(5),ops=pages[0],data=pages[1],ml=pages[2]
            Map classifier=ops.document.blocks[7],seed=ops.document.blocks[2],setup=ops.document.blocks[1]
            SwingUtilities.invokeAndWait{ops.run(setup,ops.cards[setup.id].editor,false)}
            ConsolePeerTest.until{ops.kernel.runs[setup.id]?.state=='succeeded'}
            SwingUtilities.invokeAndWait{
                Map coldRun=new LinkedHashMap(classifier)
                coldRun.source=classifier.source.replace("awaitModel(group('readiness'))","awaitModel(group('readiness'), java.time.Duration.ofMillis(200))")
                ops.run(coldRun,ops.cards[classifier.id].editor,false)
            }
            ConsolePeerTest.until{ops.kernel.runs[classifier.id]?.state=='failed'}
            assertThat(ops.kernel.runtime).isNotNull()
            assertThat(ops.kernel.runs[classifier.id].error.message).contains('ModelCard readiness-cart','Tribuo notebook').doesNotContain('MissingMethodException')
            SwingUtilities.invokeAndWait{ops.run(seed,ops.cards[seed.id].editor,false)}
            ConsolePeerTest.until{ops.kernel.runs[seed.id]?.state=='succeeded'}
            SwingUtilities.invokeAndWait{data.startSession()}
            ConsolePeerTest.until{data.kernel.runtime!=null&&!data.peerStarting}
            ConsolePeerTest.until{data.kernel.evaluate(WorkspaceStore.block('code','Wait for shipments','group("readiness").space("shipments").all(ai.badmonkey.agentspaces.groovy.console.readiness.ReadinessProtocol.Shipment,limit:200).size()')).get(5,java.util.concurrent.TimeUnit.SECONDS)==32}
            SwingUtilities.invokeAndWait{data.runNotebook()}
            ConsolePeerTest.until{data.notebookState.text=='✓ Notebook complete'}
            SwingUtilities.invokeAndWait{ml.startSession()}
            ConsolePeerTest.until{ml.kernel.runtime!=null&&!ml.peerStarting}
            ConsolePeerTest.until{ml.kernel.evaluate(WorkspaceStore.block('code','Wait for asset','group("readiness").discovery().find(ai.badmonkey.agentspaces.api.ad.AssetCard){it.access().logicalName=="logistics-readiness"}.size()')).get(5,java.util.concurrent.TimeUnit.SECONDS)>0}
            SwingUtilities.invokeAndWait{ml.runNotebook()}
            ConsolePeerTest.until{ml.notebookState.text=='✓ Notebook complete'}
            ConsolePeerTest.until{ml.objectRows.size()==8}
            SwingUtilities.invokeAndWait{
                assertThat(ml.space.selectedItem).isEqualTo('model-evaluation')
                assertThat(ml.objects.columnCount).isEqualTo(8)
                assertThat(ml.browserStatus.text).contains('8 object(s)')
            }
            ConsolePeerTest.until{ops.kernel.evaluate(WorkspaceStore.block('code','Wait for model','group("readiness").discovery().find(ai.badmonkey.agentspaces.api.ad.ModelCard){it.name()=="readiness-cart"}.size()')).get(5,java.util.concurrent.TimeUnit.SECONDS)>0}
            SwingUtilities.invokeAndWait{ops.run(classifier,ops.cards[classifier.id].editor,false)}
            ConsolePeerTest.until{ops.kernel.runs[classifier.id]?.state=='succeeded'}
            assertThat(ops.kernel.lastResult.model).isEqualTo('readiness-cart')
            assertThat(ops.kernel.lastResult.late).isIn(0,1)
        }finally{if(window!=null)SwingUtilities.invokeAndWait{window.dispose()}}
    }
    @Test void suiteOpensFourIndependentPeersAsSourceWithoutStartingAnything(){
        NotebookWindow window
        try{
            SwingUtilities.invokeAndWait{
                window=new NotebookWindow()
                ReadinessNotebooks.openAll(window)
                def pages=window.notebooks.takeRight(5)
                assertThat(pages*.document*.title).containsExactly('Readiness · operations','Readiness · data','Readiness · ml','Readiness · report','Readiness · workflow')
                assertThat(pages*.kernel*.process).containsOnlyNulls()
                assertThat(pages*.explicitConfig.toSet()).hasSize(5)
                assertThat(pages.collect{PeerConfiguration.load(it.explicitConfig).agentspaces.bind}.toSet()).hasSize(5)
                assertThat(window.active()).isSameAs(pages[0])
                def ml=pages[2]
                NotebookInsertionDesktopTest.descendants(ml.toolsPanel).find{it instanceof JButton&&it.accessibleContext.accessibleName=='Refresh objects'}.doClick()
                assertThat(ml.browserStatus.text).contains('start a session')

                def picture=new java.awt.image.BufferedImage(window.frame.width,window.frame.height,java.awt.image.BufferedImage.TYPE_INT_RGB)
                window.frame.validate();def graphics=picture.createGraphics();window.frame.printAll(graphics);graphics.dispose()
                javax.imageio.ImageIO.write(picture,'png',new File('/tmp/readiness-notebooks.png'))
            }
        }finally{if(window!=null)SwingUtilities.invokeAndWait{window.dispose()}}
    }
}
