/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import static org.assertj.core.api.Assertions.*
@EnabledIfSystemProperty(named='console.desktop',matches='true')
class WorkspaceLayoutDesktopTest {
    @Test void sidebarTabsAndErrorsNavigateAcrossNotebooks(){
        NotebookWindow window
        try{
            SwingUtilities.invokeAndWait{
                window=new NotebookWindow(WorkspaceStore.empty())
                assertThat((0..<window.leftViews.tabCount).collect{window.leftViews.getTitleAt(it)}).containsExactly('Project','Fleet','Recipes')
                assertThat((0..<window.rightViews.tabCount).collect{window.rightViews.getTitleAt(it)}).containsExactly('Space Details','Shared Files','Chat')
                assertThat(window.leftSplit.leftComponent).isSameAs(window.left)
                assertThat(window.leftSplit.rightComponent).isSameAs(window.outputSplit)
                def first=window.active();first.cards[first.document.blocks[0].id].editor.textEditor.text='throw new IllegalStateException("broken cell")';first.runNotebook()
                Map clj=NotebookFiles.clojure('(+ 20 22)');clj.layout.mode='stack'
                def cljPage=window.addNotebook(clj);cljPage.addBlock('code')
                assertThat(cljPage.document.blocks.last().language).isEqualTo('clojure')
                assertThat(cljPage.cards[cljPage.document.blocks.last().id].editor.textEditor.syntaxEditingStyle).isEqualTo('text/clojure')
            }
            ConsolePeerTest.until{window.errors.rows.size()>0}
            SwingUtilities.invokeAndWait{
                assertThat(window.active()).isSameAs(window.notebooks[1])
                window.errors.table.setRowSelectionInterval(0,0);window.errors.navigate()
                assertThat(window.active()).isSameAs(window.notebooks[0])
                assertThat(window.errors.detail.text).contains('broken cell')
                window.showChat();assertThat(window.rightViews.getTitleAt(window.rightViews.selectedIndex)).isEqualTo('Chat')
                window.frame.validate()
                def target=window.frame.rootPane
                def image=new java.awt.image.BufferedImage(target.width,target.height,java.awt.image.BufferedImage.TYPE_INT_RGB)
                def g=image.createGraphics();try{target.printAll(g)}finally{g.dispose()}
                javax.imageio.ImageIO.write(image,'png',new File('/tmp/console-reorganized-layout.png'))
            }
        }finally{if(window)SwingUtilities.invokeAndWait{window.dispose()}}
    }
}
