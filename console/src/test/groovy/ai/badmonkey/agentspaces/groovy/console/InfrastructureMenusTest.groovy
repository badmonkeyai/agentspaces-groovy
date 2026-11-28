package ai.badmonkey.agentspaces.groovy.console

import javax.swing.*
import org.junit.jupiter.api.Test
import static org.assertj.core.api.Assertions.*

class InfrastructureMenusTest {
 @Test void nestedMenusKeepEachLanguageActionDistinct(){
  def calls=[]
  def menu=new JPopupMenu()
  NotebookWindow.populateMenu(menu,['Example':['Groovy':{calls<<'groovy'},'Clojure':{calls<<'clojure'}]])
  JMenu child=menu.getComponent(0) as JMenu
  child.getItem(0).doClick()
  child.getItem(1).doClick()
  assertThat(calls).containsExactly('groovy','clojure')
  assertThat(InfrastructureRecipes.ENTRIES).hasSize(10)
  assertThat(CatalogRecipes.ENTRIES).hasSize(36)
 }
}
