/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import static org.assertj.core.api.Assertions.*

@EnabledIfSystemProperty(named='console.desktop',matches='true')
class WorkflowPaletteDesktopTest {
    @Test void groovyRecipesAppendToSimpleGroovyWithoutReplacingItsSource(){
        NotebookWindow window
        try{
            SwingUtilities.invokeAndWait{
                window=new NotebookWindow(NotebookTemplates.simple("println 'original'\n"))
                def page=window.active();page.workflowPalette.selectRecipe('groovy-dates');page.workflowPalette.insert.doClick()
                assertThat(page.document.blocks).hasSize(1)
                assertThat(page.document.blocks[0].source).contains("println 'original'",'LocalDate.parse')
                assertThat(page.kernel.process).isNull()
                page.runNotebookButton.doClick()
            }
            ConsolePeerTest.until{window.active().notebookState.text=='✓ Notebook complete'}
            assertThat(window.active().kernel.runtime).isNull()
        }finally{if(window!=null)SwingUtilities.invokeAndWait{window.dispose()}}
    }

    @Test void selectingExplainsAndInsertingAddsAnInertEditableRecipe(){
        NotebookWindow window
        try{
            SwingUtilities.invokeAndWait{window=new NotebookWindow()}
            def page=window.active();int initial=page.document.blocks.size()
            SwingUtilities.invokeAndWait{
                def root=page.workflowPalette.recipes.model.root
                assertThat(root.children().toList()*.userObject).containsExactly('AgentSpaces Features','Data Recipes','Groovy Recipes','Connect','Charts')
                page.workflowPalette.recipes.selectionPath=new javax.swing.tree.TreePath(root.getChildAt(1).path)
                assertThat(page.workflowPalette.insert.enabled).isFalse()
            }
            SwingUtilities.invokeAndWait{
                page.workflowPalette.selectRecipe('forkjoin')
                assertThat(page.workflowPalette.description.text).contains('correlation')
                assertThat(page.document.blocks.size()).isEqualTo(initial)
                page.workflowPalette.insert.doClick()
                assertThat(page.document.blocks.size()).isEqualTo(initial+4)
                assertThat(page.document.blocks[-4..-1]*.role).contains('setup','worker','action')
                assertThat(page.document.blocks[-2].source).contains("group('shop')", "space: 'catalogue'",'join(')
                assertThat(page.kernel.process).isNull()
            }
            String firstCode=page.document.blocks[-3].id
            NotebookInsertionDesktopTest.visibleHeader(page,firstCode)
            SwingUtilities.invokeAndWait{
                page.workflowPalette.selectRecipe('data-map')
                assertThat(page.workflowPalette.outputTarget.visible).isTrue()
                page.workflowPalette.outputSpace.text='orders'
                page.workflowPalette.insert.doClick()
                assertThat(page.document.blocks.last().source).contains("space('catalogue')", "space('orders')",'EnrichedOrder')
                assertThat(page.kernel.process).isNull()
                page.workflowPalette.selectRecipe('groovy-collections')
                assertThat(page.workflowPalette.outputTarget.visible).isFalse()
                page.workflowPalette.selectRecipe('data-map')
            }
            NotebookInsertionDesktopTest.visibleHeader(page,page.document.blocks[-3].id)
            SwingUtilities.invokeAndWait{
                def picture=new java.awt.image.BufferedImage(window.frame.width,window.frame.height,java.awt.image.BufferedImage.TYPE_INT_RGB)
                def graphics=picture.createGraphics();window.frame.printAll(graphics);graphics.dispose()
                javax.imageio.ImageIO.write(picture,'png',new File('/tmp/workflow-palette.png'))
            }
        }finally{if(window!=null)SwingUtilities.invokeAndWait{window.dispose()}}
    }
}
