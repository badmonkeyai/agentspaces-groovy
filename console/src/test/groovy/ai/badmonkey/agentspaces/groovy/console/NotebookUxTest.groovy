/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import java.nio.file.*
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*

@EnabledIfSystemProperty(named='console.desktop',matches='true')
class NotebookUxTest {
    @Test void closingLastTabKeepsApplicationControlsAndCanCreateAnotherNotebook(){
        NotebookWindow window
        try{
            SwingUtilities.invokeAndWait{window=new NotebookWindow(WorkspaceStore.empty());window.active().requestClose()}
            ConsolePeerTest.until{window.notebooks.empty}
            SwingUtilities.invokeAndWait{
                assertThat(window.frame.showing).isTrue()
                assertThat(window.header.showing).isTrue()
                assertThat(window.workspaceDeck.components.find{it.accessibleContext?.accessibleName=='No notebooks open'}.showing).isTrue()
                assertThat(window.closeTabButton.enabled).isFalse()
                NotebookInsertionDesktopTest.descendants(window.header).find{it instanceof JButton&&it.text=='New'}.doClick()
                def menu=MenuSelectionManager.defaultManager().selectedPath.find{it instanceof JPopupMenu}
                menu.components.find{it instanceof JMenuItem&&it.text=='New notebook'}.doClick()
                MenuSelectionManager.defaultManager().clearSelectedPath()
                assertThat(window.notebooks).hasSize(1)
                assertThat(window.active().notebookPanel.showing).isTrue()
                assertThat(window.closeTabButton.enabled).isTrue()
            }
        }finally{if(window!=null)SwingUtilities.invokeAndWait{window.dispose()}}
    }
    @Test void runTutorialBrowseCreateObjectsInsertMarkdownAndSwitchIndependentTabs(){
        NotebookWindow window
        try {
            SwingUtilities.invokeAndWait{window=new NotebookWindow()}
            def page=window.active()
            assertThat(page.kernel.runtime).isNull()
            assertThat(page.document.blocks.count{it.kind=='markdown'}).isGreaterThan(3)
            SwingUtilities.invokeAndWait{page.runNotebookButton.doClick()}
            ConsolePeerTest.until{page.notebookState.text=='✓ Notebook complete'}
            ConsolePeerTest.until{page.objectRows.size()==3 && page.executionOutput.text.contains('Catalogue ready')}
            assertThat(page.objectRows*.value*.sku()).containsExactlyInAnyOrder('kite','compass','mug')
            SwingUtilities.invokeAndWait{
                window.leftViews.selectedIndex=1;page.fleetViews.selectedIndex=1
                assertThat(page.objects.columnCount).isEqualTo(4)
                assertThat(page.executionOutput.text).contains('Catalogue ready')
                def node=((javax.swing.tree.DefaultMutableTreeNode)page.tree.model.root).breadthFirstEnumeration().toList().find{it.userObject instanceof WorkspaceWindow.TargetLabel && it.userObject.space=='catalogue'}
                def path=new javax.swing.tree.TreePath(node.path)
                page.tree.expandPath(path.parentPath);page.tree.scrollPathToVisible(path)
                def bounds=page.tree.getPathBounds(path)
                page.spacePopup(new java.awt.event.MouseEvent(page.tree,java.awt.event.MouseEvent.MOUSE_RELEASED,System.currentTimeMillis(),java.awt.event.InputEvent.BUTTON3_DOWN_MASK,(int)bounds.x+4,(int)bounds.y+4,1,true,java.awt.event.MouseEvent.BUTTON3))
                def add=MenuSelectionManager.defaultManager().selectedPath.find{it instanceof JPopupMenu}?.components?.find{it instanceof JMenuItem&&it.text=='New object…'}
                assertThat(add).isNotNull();add.doClick()
            }
            def form=page.objectForm
            SwingUtilities.invokeAndWait{
                assertThat(form.types.selectedItem).isEqualTo('shop.Product')
                form.fields.sku.text='tent';form.fields.name.text='Backpack tent';form.fields.stock.text='4';form.fields.price.text='119.5'
                form.create.doClick()
            }
            ConsolePeerTest.until{page.objectRows.size()==4}
            assertThat(page.objectRows*.value*.sku()).contains('tent')
            int before=page.document.blocks.size()
            SwingUtilities.invokeAndWait{page.addBlock('markdown',1)}
            assertThat(page.document.blocks[1].kind).isEqualTo('markdown')
            assertThat(page.document.blocks.size()).isEqualTo(before+1)
            // Markdown renders source as inert text, including remote image/script markup.
            String html=MarkdownView.html('# Title\n**hello**\n<script>bad()</script>\n<img src="https://example.invalid/a.png">')
            assertThat(html).contains('<h1>Title</h1>','<b>hello</b>','&lt;script&gt;').doesNotContain('<script>','<img')
            WorkspaceWindow simple
            SwingUtilities.invokeAndWait{
                simple=window.addNotebook(NotebookTemplates.simple('answer=41; println answer+1'))
                assertThat(window.active()).isSameAs(simple)
                assertThat(((java.awt.BorderLayout)window.spaceDetails.layout).getLayoutComponent(java.awt.BorderLayout.CENTER)).isSameAs(simple.toolsPanel)
                simple.runNotebookButton.doClick()
            }
            ConsolePeerTest.until{simple.notebookState.text=='✓ Notebook complete'}
            assertThat(simple.kernel.runtime).isNull()
            assertThat(simple.document.blocks).hasSize(1)
            assertThat(simple.kernel.binding.hasVariable('answer')).isTrue()
            assertThat(page.kernel.binding.hasVariable('answer')).isFalse()
            SwingUtilities.invokeAndWait{
                window.editors.selectedIndex=0
                assertThat(window.active()).isSameAs(page)
                assertThat(((java.awt.BorderLayout)window.spaceDetails.layout).getLayoutComponent(java.awt.BorderLayout.CENTER)).isSameAs(page.toolsPanel)
                assertThat(window.notebookOutput.getComponent(0)).isSameAs(page.outputPanel)
            }
            Path saved=Files.createTempFile('notebook-with-markdown-','.json')
            try{new WorkspaceStore().save(saved,page.document);assertThat(new WorkspaceStore().load(saved).blocks[1].kind).isEqualTo('markdown')}
            finally{Files.deleteIfExists(saved)}
            if(System.getProperty('console.screenshot')){
                def image=new java.awt.image.BufferedImage(window.frame.width,window.frame.height,java.awt.image.BufferedImage.TYPE_INT_RGB)
                SwingUtilities.invokeAndWait{def g=image.createGraphics();window.frame.printAll(g);g.dispose()}
                javax.imageio.ImageIO.write(image,'png',new File(System.getProperty('console.screenshot')+'.notebooks.png'))
            }
            Path source=Files.createTempFile('simple-notebook-', '.groovy')
            try{
                SwingUtilities.invokeAndWait{
                    simple.file=source
                    def editor=simple.cards[simple.document.blocks[0].id].editor
                    editor.textEditor.text="println 'saved as ordinary Groovy'"
                    simple.save(false)
                }
                ConsolePeerTest.until{Files.readString(source).contains('saved as ordinary Groovy') && simple.revision==simple.savedRevision}
                SwingUtilities.invokeAndWait{simple.requestClose()}
                ConsolePeerTest.until{window.notebooks.size()==1}
                assertThat(page.kernel.runtime.isRunning()).isTrue()
            }finally{Files.deleteIfExists(source);Files.deleteIfExists(WorkspaceStore.recovery(source))}
        } finally {if(window!=null)SwingUtilities.invokeAndWait{window.dispose()}}
    }
}
