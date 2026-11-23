/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import static org.assertj.core.api.Assertions.*
@EnabledIfSystemProperty(named='console.desktop',matches='true')
class ClearCellOutputDesktopTest {
    @Test void contextActionClearsEveryInterpretationWithoutChangingExecutionState(){
        NotebookWindow window
        try{
            SwingUtilities.invokeAndWait{
                def doc=WorkspaceStore.empty();doc.blocks=[WorkspaceStore.block('code','Chart','42'),WorkspaceStore.block('code','Other','99')]
                window=new NotebookWindow(doc)
                def page=window.active();String id=doc.blocks[0].id,other=doc.blocks[1].id
                Map chart=NotebookCharts.plot('bar','Example',['a','b'],[1,2])
                page.kernel.runs[id]=[id:'run-1',state:'succeeded',result:chart]
                page.kernel.runs[other]=[id:'run-2',state:'succeeded',result:99]
                page.append(id,'old output');page.append(other,'other output')
                page.cards[id].objects.setSnapshot(chart)
                page.outputObjects.setSnapshot(chart);page.outputObjectsCell=id
                page.renderChart(id,chart)
                def view=page.cards[id]
                assertThat(view.resultTabs.indexOfTab('Chart')).isGreaterThanOrEqualTo(0)
                assertThat(view.objects.tree.componentPopupMenu).isNotNull()
                def clear=view.out.componentPopupMenu.components.find{it instanceof JMenuItem&&it.text=='Clear output'}
                clear.doClick()
                assertThat(view.out.text).isEmpty()
                assertThat(view.objects.tree.model.root.value).isNull()
                assertThat(view.resultTabs.indexOfTab('Chart')).isEqualTo(-1)
                assertThat(page.outputObjects.tree.model.root.value).isNull()
                assertThat(page.kernel.runs[id].state).isEqualTo('succeeded')
                assertThat(page.kernel.runs[id].result).isEqualTo(chart)
                assertThat(page.displayForExport().runs[id]).doesNotContainKey('result')
                assertThat(page.output[other].toString()).contains('other output')
                page.document.blocks[0].language='clojure';page.rebuild()
                assertThat(page.cards[id].resultTabs.indexOfTab('Chart')).isEqualTo(-1)
                assertThat(page.cards[id].objects.tree.model.root.toString()).doesNotContain('chartVersion')
                page.handleEvent([block:id,state:'compiling'])
                assertThat(page.clearedResults).doesNotContain(id)
            }
        }finally{if(window)SwingUtilities.invokeAndWait{window.dispose()}}
    }
}
