/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import javax.swing.undo.UndoManager
import java.nio.file.*
import static org.assertj.core.api.Assertions.*

@EnabledIfSystemProperty(named='console.desktop',matches='true')
class ConsoleRenderingDesktopTest {
    void edt(Closure action){SwingUtilities.invokeAndWait(action as Runnable)}
    @Test void oneCellEditMeasuresOneCellAndCollapsedHeadersStayCompact(){
        NotebookWindow window
        try{
            edt{
                Map doc=WorkspaceStore.empty();doc.blocks=(0..<50).collect{WorkspaceStore.block('code','Cell '+it,'println '+it)}
                window=new NotebookWindow(doc)
            }
            def page=window.active()
            ConsolePeerTest.until{page.layoutMeasurements>=50}
            List<Long> times=[]
            long[] measured=[0]
            edt{
                page.flushLayout();long initial=page.layoutMeasurements
                def view=page.cards[page.document.blocks[0].id]
                12.times{
                    long start=System.nanoTime()
                    view.editor.textEditor.document.insertString(view.editor.textEditor.document.length,'\nprintln 42',null)
                    page.flushLayout();times.add(System.nanoTime()-start)
                }
                measured[0]=page.layoutMeasurements-initial
                assertThat(measured[0]).isEqualTo(12)
                int expanded=view.card.preferredSize.height
                view.collapse.doClick();page.flushLayout()
                assertThat((int)view.card.preferredSize.height).isLessThan(120)
                assertThat((int)view.card.preferredSize.height).isLessThan(expanded)
                view.collapse.doClick();page.flushLayout()
                assertThat((int)view.card.preferredSize.height).isEqualTo(expanded)
            }
            List<Long> sorted=times.sort()
            Path output=Path.of('target/console-rendering-profile.json')
            WorkspaceStore.JSON.writerWithDefaultPrettyPrinter().writeValue(output.toFile(),[backend:ConsoleAdapter.backend(),cells:50,edits:12,measuredCells:measured[0],edtEditAndLayoutP95Millis:sorted[(int)Math.ceil(sorted.size()*0.95)-1]/1000000d,note:'Controlled document mutation plus layout work on EDT; not end-to-end typing-to-paint latency or an old/new speedup benchmark.'])
        }finally{if(window)edt{window.dispose()}}
    }
    @Test void remoteReconciliationKeepsDocumentsSelectionsAndUndoAcrossStructuralChanges(){
        NotebookWindow window
        try{
            edt{
                Map doc=WorkspaceStore.empty();doc.blocks.add(WorkspaceStore.block('code','Second','println 2'))
                window=new NotebookWindow(doc)
                def page=window.active(),first=page.cards[doc.blocks[0].id],second=page.cards[doc.blocks[1].id]
                def area=first.editor.textEditor,document=area.document
                if(first.editor instanceof ConsoleAdapter.SyntaxEditor)area.discardAllEdits();else first.editor.undoManager.discardAllEdits()
                document.insertString(document.length,' // local',null);area.select(1,4)
                Map next=page.copyDocument();next.blocks[1].source='println 42';next.blocks.add(0,WorkspaceStore.block('markdown','Remote introduction','# Updated'))
                page.reconcileDocument(next)
                assertThat(page.cards[doc.blocks[0].id].editor).isSameAs(first.editor)
                assertThat(page.cards[doc.blocks[1].id].editor).isSameAs(second.editor)
                assertThat(area.document).isSameAs(document)
                assertThat(area.selectionStart).isEqualTo(1);assertThat(area.selectionEnd).isEqualTo(4)
                assertThat(second.editor.textEditor.text).isEqualTo('println 42')
                if(first.editor instanceof ConsoleAdapter.SyntaxEditor){assertThat(area.canUndo()).isTrue();area.undoLastAction()}else{assertThat(first.editor.undoManager.canUndo()).isTrue();first.editor.undoManager.undo()}
                assertThat(area.text).doesNotContain('// local')
                assertThat(page.kernel.runs).isEmpty()
            }
        }finally{if(window)edt{window.dispose()}}
    }
    @Test void unchangedPresenceRetainsHighlightsAndInactiveTabsKeepRecovery(){
        NotebookWindow window
        try{
            edt{
                window=new NotebookWindow(WorkspaceStore.empty());def page=window.active();String id=page.document.blocks[0].id
                def location=[issuer:'friend/group',owner:'owner',notebook:page.document.id,cell:id,nickname:'Priya',color:'#9333ea',dot:4,mark:1]
                EditorPresenceView.render(page,[location],'owner',null)
                def original=new ArrayList(page.cards[id].remoteCursorTags)
                EditorPresenceView.render(page,[location],'owner',null)
                assertThat(page.cards[id].remoteCursorTags[0]).isSameAs(original[0])
                assertThat(page.cards[id].remoteCursorTags[1]).isSameAs(original[1])
                EditorPresenceView.render(page,[],'owner',null);assertThat(page.cards[id].remoteCursorTags).isEmpty()
                window.addNotebook(WorkspaceStore.empty())
                assertThat(page.viewActive).isFalse();assertThat(page.timer.delay).isEqualTo(1000)
                assertThat(page.recoveryTimer.running).isTrue();assertThat(page.kernel.process).isNull()
                window.editors.selectedIndex=0
                assertThat(page.viewActive).isTrue();assertThat(page.timer.delay).isEqualTo(250)
            }
        }finally{if(window)edt{window.dispose()}}
    }
    @Test void preferencesKeepExistingEditorsAndApplyTheTrialToNewCells(){
        NotebookWindow window
        String previous=System.getProperty('agentspaces.console.editor'),density=System.getProperty('agentspaces.console.compact')
        try{
            System.setProperty('agentspaces.console.editor','groovy')
            edt{
                window=new NotebookWindow(WorkspaceStore.empty())
                def page=window.active(),original=page.cards[page.document.blocks[0].id].editor
                def choose=new javax.swing.Timer(60,null)
                choose.addActionListener{
                    def dialog=java.awt.Window.windows.find{it instanceof JDialog&&it.title=='Console preferences'&&it.showing}
                    if(dialog){
                        def controls=NotebookInsertionDesktopTest.descendants(dialog)
                        controls.find{it instanceof JComboBox}.selectedIndex=1
                        controls.find{it instanceof JCheckBox}.selected=false
                        controls.find{it instanceof JOptionPane}.value=JOptionPane.OK_OPTION;choose.stop()
                    }
                }
                choose.start();try{NotebookPreferences.show(window)}finally{choose.stop()}
                assertThat(ConsoleAdapter.backend()).isEqualTo('rsyntax');assertThat(NotebookTheme.compact()).isFalse()
                assertThat(page.cards[page.document.blocks[0].id].editor).isSameAs(original)
                page.addBlock('code')
                assertThat(page.cards[page.document.blocks.last().id].editor).isInstanceOf(ConsoleAdapter.SyntaxEditor)
            }
        }finally{
            if(window)edt{window.dispose()}
            if(previous==null)System.clearProperty('agentspaces.console.editor');else System.setProperty('agentspaces.console.editor',previous)
            if(density==null)System.clearProperty('agentspaces.console.compact');else System.setProperty('agentspaces.console.compact',density)
            edt{NotebookTheme.applyDensity()}
        }
    }
    @Test void spaceTableUpdatesRetainSortAndColumnState(){
        edt{
            def model=new SpaceTableModel(['value']);model.update(['a','b'],[['1'],['2']])
            def table=new JTable(model);table.autoCreateRowSorter=true;table.rowSorter.sortsOnUpdates=true;table.rowSorter.toggleSortOrder(0);table.columnModel.getColumn(0).preferredWidth=218
            def sorter=table.rowSorter;int[] events=[0];model.addTableModelListener{events[0]++}
            model.update(['a','b'],[['1'],['2']]);assertThat(events[0]).isZero()
            model.update(['a','b'],[['3'],['2']]);assertThat(events[0]).isEqualTo(1)
            assertThat(table.rowSorter).isSameAs(sorter);assertThat(table.rowSorter.sortKeys).hasSize(1)
            assertThat(table.columnModel.getColumn(0).preferredWidth).isEqualTo(218)
            assertThat(table.getValueAt(0,0)).isEqualTo('2')
        }
    }
}
