/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import java.awt.*
import java.awt.event.*
import java.nio.file.*
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*

/** Opt-in real desktop lane, also run under xvfb on Linux. */
@EnabledIfSystemProperty(named='console.desktop', matches='true')
class ConsoleDesktopTest {
    @Test void opensEditsRunsReordersAndClosesTheRealWorkspace() {
        WorkspaceWindow window
        Map doc=WorkspaceStore.empty();doc.blocks[0].source="answer = 40; println 'desktop ready'; answer + 2"
        try {
            SwingUtilities.invokeAndWait { window=new WorkspaceWindow(doc) }
            def view=window.cards[doc.blocks[0].id]
            SwingUtilities.invokeAndWait {
                assertThat(ConsoleAdapter.text(view.editor)).contains('desktop ready')
                window.run(doc.blocks[0],view.editor,false)
            }
            long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(10)
            while(window.kernel.runs[doc.blocks[0].id]?.state!='succeeded'&&System.nanoTime()<deadline)Thread.sleep(50)
            assertThat(window.kernel.runs[doc.blocks[0].id]?.state).isEqualTo('succeeded')
            Thread.sleep(500)
            SwingUtilities.invokeAndWait {
                assertThat(view.out.text).contains('desktop ready').contains('42')
                assertThat(view.out).isInstanceOf(JTextPane)
                int originalHeight=view.card.preferredSize.height
                view.editor.textEditor.text=(1..35).collect{'println '+it}.join('\n')
                window.fitCodeCells()
                assertThat((int)view.card.preferredSize.height).isGreaterThan(originalHeight)
                window.addBlock('note')
                assertThat(window.document.blocks).hasSize(2)
                window.move(window.document.blocks[1],-1)
                assertThat(window.document.blocks[0].kind).isEqualTo('note')
                // An editor shortcut must dispatch to the workspace rather than AbstractAction.
                def codeView=window.cards[window.document.blocks[1].id]
                codeView.editor.textEditor.actionMap.get('runBlock').actionPerformed(new ActionEvent(codeView.editor,1,'run'))
            }
            Thread.sleep(500)
            if(System.getProperty('console.screenshot')) {
                def rendered=new java.awt.image.BufferedImage(window.frame.width,window.frame.height,java.awt.image.BufferedImage.TYPE_INT_RGB)
                SwingUtilities.invokeAndWait {def g=rendered.createGraphics();window.frame.printAll(g);g.dispose()}
                javax.imageio.ImageIO.write(rendered,'png',new File(System.getProperty('console.screenshot')+'.editing.png'))
            }
        } finally {
            window?.kernel?.close()
            SwingUtilities.invokeAndWait {window?.timer?.stop();window?.recoveryTimer?.stop();window?.frame?.dispose();window?.io?.shutdownNow();window?.persistence?.shutdownNow();if(window!=null)OutputRouter.detach(window.sessionSink)}
        }
    }
    @Test void shippedExampleRunsInsideTheDesktopAndPopulatesTheBrowser() {
        WorkspaceWindow window
        Path temporary=Files.createTempDirectory('console-desktop-')
        def fixture=new ConsolePeerTest(temp:temporary)
        Path yaml=fixture.config('worker',ConsolePeerTest.port())
        Path sample=Path.of('../examples/console-orders/worker.agconsole.json').toAbsolutePath()
        Map doc=new WorkspaceStore().load(sample)
        try {
            SwingUtilities.invokeAndWait {window=new WorkspaceWindow(doc,temporary.resolve('worker.agconsole.json'),yaml);window.startSession()}
            ConsolePeerTest.until{window.observations!=null}
            def types=doc.blocks.find{it.title.startsWith('Types')}
            def worker=doc.blocks.find{it.role=='worker'}
            window.kernel.evaluate(types).get(10,TimeUnit.SECONDS)
            window.kernel.evaluate(worker).get(10,TimeUnit.SECONDS)
            window.kernel.evaluate(doc.blocks.find{it.title=='Send one order'}).get(10,TimeUnit.SECONDS)
            ConsolePeerTest.until{!window.observations.read('shop','orders',window.kernel.schemas.resolve('shop.Shipment')).entries.empty}
            SwingUtilities.invokeAndWait {window.group.selectedItem='shop';window.space.selectedItem='orders';window.type.selectedItem='shop.Shipment';window.browse()}
            ConsolePeerTest.until{window.entries.text.contains('groovy-console')&&window.cards[worker.id].state.text.contains('active')}
            SwingUtilities.invokeAndWait {
                assertThat(window.tree.rowCount).isGreaterThan(1)
                assertThat(window.banner.text).contains('shop')
                assertThat(window.cards[worker.id].state.text).contains('active')
            }
            if(System.getProperty('console.screenshot')) {
                def rendered=new java.awt.image.BufferedImage(window.frame.width,window.frame.height,java.awt.image.BufferedImage.TYPE_INT_RGB)
                SwingUtilities.invokeAndWait {def g=rendered.createGraphics();window.frame.printAll(g);g.dispose()}
                javax.imageio.ImageIO.write(rendered,'png',new File(System.getProperty('console.screenshot')))
            }
            // A saturated data-read budget must not strand pane flags or block reset.
            window.jobs.acquire(8)
            try {
                long before=window.kernel.generation
                SwingUtilities.invokeAndWait {window.browse();assertThat(window.browserBusy).isFalse();window.resetContext()}
                ConsolePeerTest.until{window.kernel.generation>before&&window.observations!=null}
                assertThat(window.kernel.schemas.names()).isEmpty()
            }finally{window.jobs.release(8)}
        }finally{
            window?.observations?.close();window?.kernel?.close()
            SwingUtilities.invokeAndWait{window?.timer?.stop();window?.recoveryTimer?.stop();window?.frame?.dispose();window?.io?.shutdownNow();window?.persistence?.shutdownNow();if(window!=null)OutputRouter.detach(window.sessionSink)}
            temporary.toFile().deleteDir()
        }
    }

}
