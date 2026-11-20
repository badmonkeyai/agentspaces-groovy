/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import java.awt.*
import java.util.List
import static org.assertj.core.api.Assertions.*

@EnabledIfSystemProperty(named='console.desktop',matches='true')
class NotebookInsertionDesktopTest {
    static List<Component> descendants(Container root){
        root.components.toList().collectMany{Component c->[c]+(c instanceof Container?descendants(c):[])}
    }
    static void visibleHeader(WorkspaceWindow page,String id){
        ConsolePeerTest.until{
            boolean visible=false
            SwingUtilities.invokeAndWait{
                def card=page.cards[id]?.card
                def viewport=SwingUtilities.getAncestorOfClass(JViewport,page.stack) as JViewport
                visible=card!=null&&viewport!=null&&viewport.viewRect.contains(new Point(1,card.y+15))
            };visible
        }
    }
    @Test void defaultNotebookSnippetAndBottomInsertionRevealTheirNewEditor(){
        NotebookWindow window
        try{
            SwingUtilities.invokeAndWait{window=new NotebookWindow();window.active().runNotebookButton.doClick()}
            def page=window.active()
            ConsolePeerTest.until{page.notebookState.text=='✓ Notebook complete'&&page.objectRows.size()==3}
            SwingUtilities.invokeAndWait{
                assertThat(descendants(page.toolsPanel).findAll{it instanceof JButton}.collect{it.text}).doesNotContain('Insert read code','Insert write code')
                descendants(page.toolsPanel).find{it instanceof JButton&&it.accessibleContext.accessibleName=='Refresh objects'}.doClick()
            }
            String added;int before=page.document.blocks.size()
            SwingUtilities.invokeAndWait{
                def viewport=SwingUtilities.getAncestorOfClass(JViewport,page.stack) as JViewport
                viewport.viewPosition=new Point(0,Math.max(0,page.stack.height-viewport.extentSize.height as int))
                def bottom=page.stack.components.last() as JPanel
                bottom.components.find{it instanceof JButton&&it.text=='+ Code'}.doClick()
                assertThat(window.status.text).contains('Added Untitled code')
                added=page.document.blocks.last().id
                assertThat(page.document.blocks.size()).isEqualTo(before+1)
            }
            visibleHeader(page,added)
            SwingUtilities.invokeAndWait{
                def editor=page.cards[added].editor.textEditor
                editor.text='42'
                assertThat(page.document.blocks.last().source).isEqualTo('42')

            }
        }finally{if(window!=null)SwingUtilities.invokeAndWait{window.dispose()}}
    }
}
