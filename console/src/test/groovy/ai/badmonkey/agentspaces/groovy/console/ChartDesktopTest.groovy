/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import static org.assertj.core.api.Assertions.*

@EnabledIfSystemProperty(named='console.desktop',matches='true')
class ChartDesktopTest {
    @Test void chartRecipeRendersInlineOpensLargerAndSurvivesEditorRebuild(){
        NotebookWindow window
        try{
            SwingUtilities.invokeAndWait{
                window=new NotebookWindow(WorkspaceStore.empty())
                def page=window.active();page.workflowPalette.selectRecipe('chart-bar');page.workflowPalette.insert.doClick()
                assertThat(page.kernel.process).isNull();page.runNotebookButton.doClick()
            }
            def page=window.active();String id=page.document.blocks.last().id
            ConsolePeerTest.until{page.notebookState.text=='✓ Notebook complete'&&page.cards[id].resultTabs.indexOfTab('Chart')>=0}
            ConsolePeerTest.until{
                boolean sized=false
                SwingUtilities.invokeAndWait{def preview=NotebookInsertionDesktopTest.descendants(page.cards[id].resultTabs).find{it.accessibleContext?.accessibleName=='Chart: Revenue by region'};def viewport=SwingUtilities.getAncestorOfClass(JViewport,page.stack) as JViewport;sized=preview!=null&&preview.height>250&&viewport.viewRect.contains(SwingUtilities.convertPoint(preview,10,preview.height.intdiv(2),page.stack))};sized
            }
            SwingUtilities.invokeAndWait{
                def tabs=page.cards[id].resultTabs
                NotebookInsertionDesktopTest.descendants(tabs.selectedComponent).find{it instanceof JButton&&it.text=='Open chart…'}.doClick()
                assertThat(page.chartDialogs).hasSize(1);assertThat(page.chartDialogs[0].visible).isTrue()
                page.chartDialogs[0].dispose()
                window.frame.validate()
                def picture=new java.awt.image.BufferedImage(window.frame.width,window.frame.height,java.awt.image.BufferedImage.TYPE_INT_RGB)
                def graphics=picture.createGraphics();window.frame.printAll(graphics);graphics.dispose()
                javax.imageio.ImageIO.write(picture,'png',new File('/tmp/chart-notebook.png'))
                page.addBlock('code')
                assertThat(page.cards[id].resultTabs.indexOfTab('Chart')).isGreaterThanOrEqualTo(0)
            }
        }finally{if(window!=null)SwingUtilities.invokeAndWait{window.dispose()}}
    }
}
