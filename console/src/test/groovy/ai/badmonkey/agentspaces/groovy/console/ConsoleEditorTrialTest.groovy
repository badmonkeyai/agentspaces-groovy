/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import javax.swing.*
import static org.assertj.core.api.Assertions.*
class ConsoleEditorTrialTest {
    @Test void trialProvidesFoldingSelectionUndoAndRangePatches(){
        String previous=System.getProperty('agentspaces.console.editor')
        try{
            System.setProperty('agentspaces.console.editor','rsyntax')
            SwingUtilities.invokeAndWait{
                def editor=ConsoleAdapter.editor('def value = "hello"\nprintln value')
                assertThat(editor).isInstanceOf(ConsoleAdapter.SyntaxEditor)
                def text=editor.textEditor
                assertThat(text.syntaxEditingStyle).isEqualTo('text/groovy');assertThat(text.codeFoldingEnabled).isTrue()
                text.select(text.text.indexOf('println'),text.document.length)
                assertThat(ConsoleAdapter.selectionLine(editor)).isEqualTo(2)
                assertThat(ConsoleAdapter.selection(editor)).isEqualTo('println value')
                def document=text.document
                assertThat(ConsoleAdapter.patchText(text,'// remote\n'+text.text)).isTrue()
                assertThat(text.document).isSameAs(document)
                assertThat(text.selectedText).isEqualTo('println value')
                assertThat(ConsoleAdapter.patchText(text,text.text)).isFalse()
                text.append('\n42');assertThat(text.canUndo()).isTrue();text.undoLastAction()
                assertThat(text.text).doesNotEndWith('\n42')
                text.select(0,2);String selected=text.selectedText
                ConsoleAdapter.patchText(text,'// before selection\n'+text.text)
                assertThat(text.selectedText).isEqualTo(selected)
                text.select(0,text.document.length);selected=text.selectedText
                ConsoleAdapter.patchText(text,text.text+'\n// after selection')
                assertThat(text.selectedText).isEqualTo(selected)
            }
        }finally{if(previous==null)System.clearProperty('agentspaces.console.editor');else System.setProperty('agentspaces.console.editor',previous)}
    }
}
