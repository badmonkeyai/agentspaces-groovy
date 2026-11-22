/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import java.awt.event.*
import static org.assertj.core.api.Assertions.*

@EnabledIfSystemProperty(named='console.desktop',matches='true')
class RSyntaxScrollingDesktopTest {
    @Test void wheelOverFocusedSyntaxEditorReachesNotebookAtBothBoundaries(){
        String previous=System.getProperty('agentspaces.console.editor')
        NotebookWindow window
        try{
            System.setProperty('agentspaces.console.editor','rsyntax')
            SwingUtilities.invokeAndWait{
                def doc=WorkspaceStore.empty();doc.blocks[0].source=('println "long cell"\n')*200
                doc.blocks.add(WorkspaceStore.block('code','Next cell',('println 42\n')*80))
                window=new NotebookWindow(doc)
            }
            SwingUtilities.invokeAndWait{
                def page=window.active();page.flushLayout();window.frame.validate()
                def text=page.cards[page.document.blocks[0].id].editor.textEditor
                def cell=(JScrollPane)SwingUtilities.getAncestorOfClass(JScrollPane,text)
                def notebook=(JScrollPane)SwingUtilities.getAncestorOfClass(JScrollPane,cell)
                text.requestFocusInWindow()
                // Preferences refreshes all component UIs; the editor must keep routing afterward.
                SwingUtilities.updateComponentTreeUI(window.frame);window.frame.validate()
                cell.verticalScrollBar.value=30
                int before=cell.verticalScrollBar.value
                20.times{ text.dispatchEvent(new MouseWheelEvent(text,MouseEvent.MOUSE_WHEEL,1,0,5,5,5,5,0,false,MouseWheelEvent.WHEEL_UNIT_SCROLL,3,0,0.15d)) }
                assertThat(cell.verticalScrollBar.value).isGreaterThan(before)
                cell.verticalScrollBar.value=cell.verticalScrollBar.maximum-cell.verticalScrollBar.visibleAmount
                notebook.verticalScrollBar.value=0
                text.dispatchEvent(new MouseWheelEvent(text,MouseEvent.MOUSE_WHEEL,1,0,5,5,0,false,MouseWheelEvent.WHEEL_UNIT_SCROLL,3,1))
                assertThat(notebook.verticalScrollBar.value).isGreaterThan(0)
                notebook.verticalScrollBar.value=0
                text.dispatchEvent(new MouseWheelEvent(text,MouseEvent.MOUSE_WHEEL,1,0,5,5,5,5,0,false,MouseWheelEvent.WHEEL_UNIT_SCROLL,3,0,0.5d))
                assertThat(notebook.verticalScrollBar.value).isGreaterThan(0)
                cell.verticalScrollBar.value=0
                notebook.verticalScrollBar.value=100
                text.dispatchEvent(new MouseWheelEvent(text,MouseEvent.MOUSE_WHEEL,2,0,5,5,0,false,MouseWheelEvent.WHEEL_UNIT_SCROLL,3,-1))
                assertThat(notebook.verticalScrollBar.value).isLessThan(100)
            }
        }finally{
            if(window)SwingUtilities.invokeAndWait{window.dispose()}
            if(previous==null)System.clearProperty('agentspaces.console.editor');else System.setProperty('agentspaces.console.editor',previous)
        }
    }
}
