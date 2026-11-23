/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import java.util.concurrent.*
import static org.assertj.core.api.Assertions.*
@EnabledIfSystemProperty(named='console.desktop',matches='true')
class RunAllDesktopTest {
    @Test @Timeout(50L) void toolbarRunsRealTabsAndFlashesCompletedHeaders(){
        NotebookWindow window
        try{
            SwingUtilities.invokeAndWait{
                Map one=WorkspaceStore.empty();one.title='First';one.blocks=[WorkspaceStore.block('code','One','answer = 1; answer')]
                window=new NotebookWindow(one)
                Map two=WorkspaceStore.empty();two.title='Second';two.blocks=[WorkspaceStore.block('code','Two','answer = 2; answer')]
                window.addNotebook(two)
                def menu=window.runAllButton.parent
                int index=menu.components.toList().indexOf(window.runAllButton)
                assertThat(menu.components[index+1].accessibleContext.accessibleName).isEqualTo('Export all notebooks as HTML')
                window.runAllButton.doClick()
                assertThat(window.runAllButton.enabled).isFalse()
            }
            ConsolePeerTest.until{window.runAll.completion?.done}
            window.runAll.completion.get(1,TimeUnit.SECONDS)
            SwingUtilities.invokeAndWait{
                assertThat(window.notebooks*.notebookState*.text).containsOnly('✓ Notebook complete')
                assertThat(window.editors.selectedIndex).isEqualTo(1)
                assertThat(window.tabFlashes.containsKey(window.notebooks[1])).isTrue()
                assertThat(window.editors.getTabComponentAt(1).background).isEqualTo(NotebookTheme.MINT)
                assertThat(window.runAllButton.enabled).isTrue()
            }
            ConsolePeerTest.until{window.tabFlashes.isEmpty()}
        }finally{if(window)SwingUtilities.invokeAndWait{window.dispose()}}
    }
}
