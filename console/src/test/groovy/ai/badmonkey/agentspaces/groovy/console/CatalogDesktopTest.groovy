/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import static org.assertj.core.api.Assertions.*
@EnabledIfSystemProperty(named='console.desktop',matches='true')
class CatalogDesktopTest {
    @Test void expandedAndAgentStartersOpenWithoutExecuting(){
        NotebookWindow window
        List roots=[]
        try{
            SwingUtilities.invokeAndWait{
                window=new NotebookWindow()
                CatalogWorkbench.open(window,'clojure','ginq')
                InfrastructureNotebooks.open(window,'llm','groovy')
                InfrastructureNotebooks.open(window,'recovery','clojure')
                def pages=window.notebooks.takeRight(3)
                roots=pages*.file*.parent
                assertThat(pages*.kernel*.process).containsOnlyNulls()
                assertThat(pages*.document*.title).containsExactly('New ginq service','LLM task agent · groovy','Recoverable batch workflow · clojure')
                assertThat(pages.every{it.document.blocks.any{it.role=='publish'}}).isTrue()
            }
        }finally{if(window)SwingUtilities.invokeAndWait{window.dispose()};roots.each{it.toFile().deleteDir()}}
    }
    @Test void guidedBooksOpenAsSourceAndCatalogStarterSetsTheCardRole(){
        NotebookWindow window;List roots=[]
        try{
            SwingUtilities.invokeAndWait{
                window=new NotebookWindow()
                CatalogNotebooks.open(window,'groovy');CatalogNotebooks.open(window,'clojure')
                def pages=window.notebooks.takeRight(2);roots=pages*.file*.parent
                assertThat(pages*.kernel*.process).containsOnlyNulls()
                assertThat(pages*.document*.title).containsExactly('Card catalog · groovy','Card catalog · clojure')
                assertThat(CatalogRecipes.ENTRIES).hasSize(36)
                def page=window.active();int before=page.document.blocks.size()
                page.insertWorkflow('catalog-clojure-chart-app')
                assertThat(page.document.blocks.size()).isEqualTo(before+2)
                assertThat(page.document.blocks.last().language).isEqualTo('clojure')
                assertThat(page.document.blocks.last().role).isEqualTo('publish')
                assertThat(page.document.publication.role).isEqualTo('app')
                assertThat(RecipeBook.CATEGORIES).contains('Card Catalog')
                assertThat(NotebookInsertionDesktopTest.descendants(page.toolsPanel).find{it instanceof JButton&&it.text=='Open application'}).isNotNull()
            }
        }finally{if(window)SwingUtilities.invokeAndWait{window.dispose()};roots.each{it.toFile().deleteDir()}}
    }
}
