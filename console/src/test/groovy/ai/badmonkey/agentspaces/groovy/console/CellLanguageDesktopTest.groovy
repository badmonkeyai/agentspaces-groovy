/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import static org.assertj.core.api.Assertions.*
@EnabledIfSystemProperty(named='console.desktop',matches='true')
class CellLanguageDesktopTest {
    @Test void languageMenuReplacesHeaderAndEditorWithoutChangingSourceOrOtherCells(){
        NotebookWindow window
        try{
            SwingUtilities.invokeAndWait{
                window=new NotebookWindow(WorkspaceStore.empty())
                def page=window.active();page.addBlock('code')
                Map block=page.document.blocks.last();String id=block.id
                def other=page.cards[page.document.blocks.first().id].editor
                page.cards[id].editor.textEditor.text='(+ 20 22)'
                def choose={String language->
                    JButton actions=NotebookInsertionDesktopTest.descendants(page.cards[id].heading).find{it instanceof JButton&&it.accessibleContext.accessibleName=='Cell actions'}
                    actions.doClick()
                    def popup=MenuSelectionManager.defaultManager().selectedPath.find{it instanceof JPopupMenu}
                    JMenu languages=popup.components.find{it instanceof JMenu&&it.text=='Language'}
                    languages.menuComponents.find{it instanceof JMenuItem&&it.text==language}.doClick()
                    MenuSelectionManager.defaultManager().clearSelectedPath()
                }
                choose('clojure')
                assertThat(NotebookInsertionDesktopTest.descendants(page.cards[id].heading).findAll{it instanceof JLabel}*.text.join(' ')).contains('02  /  CLOJURE')
                assertThat(page.cards[id].editor.textEditor.syntaxEditingStyle).isEqualTo('text/clojure')
                assertThat(page.cards[id].editor.textEditor.text).isEqualTo('(+ 20 22)')
                choose('groovy')
                assertThat(NotebookInsertionDesktopTest.descendants(page.cards[id].heading).findAll{it instanceof JLabel}*.text.join(' ')).contains('02  /  GROOVY')
                assertThat(page.cards[id].editor.textEditor.text).isEqualTo('(+ 20 22)')
                assertThat(page.cards[page.document.blocks.first().id].editor).isSameAs(other)
            }
        }finally{if(window)SwingUtilities.invokeAndWait{window.dispose()}}
    }
}
