/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import javax.imageio.ImageIO
import java.awt.image.BufferedImage
import static org.assertj.core.api.Assertions.*
@EnabledIfSystemProperty(named='console.desktop',matches='true')
class NotebookOrganizationDesktopTest {
    void edt(Closure action){SwingUtilities.invokeAndWait(action as Runnable)}
    @Test void paneControlsFocusAndRestoreWithoutReplacingTheNotebook(){
        NotebookWindow window
        try{
            edt{window=new NotebookWindow(WorkspaceStore.empty())}
            edt{
                def page=window.active(),editor=page.cards[page.document.blocks[0].id].editor
                window.paneButtons.left.doClick()
                assertThat(window.leftSplit.leftComponent).isNull()
                assertThat(window.leftVisible).isFalse()
                window.focusButton.doClick()
                assertThat(window.rightSplit.rightComponent).isNull();assertThat(window.outputSplit.bottomComponent).isNull()
                window.focusButton.doClick()
                assertThat(window.leftVisible).isFalse();assertThat(window.rightVisible).isTrue();assertThat(window.bottomVisible).isTrue()
                window.paneButtons.left.doClick();window.paneButtons.right.doClick()
                window.showChat();assertThat(window.rightVisible).isTrue()
                assertThat(page.cards[page.document.blocks[0].id].editor).isSameAs(editor)
                assertThat(page.kernel.process).isNull()
                window.addNotebook(WorkspaceStore.empty())
                assertThat(window.leftSplit.leftComponent).isSameAs(window.left)
            }
        }finally{if(window)edt{window.dispose()}}
    }
    @Test void resultObjectsTabShowsTheActualWorkerResult(){
        NotebookWindow window
        try{
            edt{
                Map doc=WorkspaceStore.empty();doc.blocks[0].source="[shipments: [[id: 'S1', route: [origin: 'BOS', destination: 'NYC']]], count: 1]"
                window=new NotebookWindow(doc);window.active().runNotebook()
            }
            def page=window.active();String id=page.document.blocks[0].id
            ConsolePeerTest.until{page.notebookState.text=='✓ Notebook complete'&&page.cards[id].objects.tree.model.root instanceof ResultObjectTree.ValueNode}
            edt{
                def view=page.cards[id]
                assertThat(view.resultTabs.getTitleAt(1)).isEqualTo('Objects')
                view.resultTabs.selectedIndex=1;page.flushLayout()
                def root=view.objects.tree.model.root
                assertThat(root.value.count).isEqualTo(1)
                view.objects.expand(root.firstChild);view.objects.expand(root.firstChild.firstChild)
                assertThat(root.firstChild.firstChild.childCount).isEqualTo(2)
                assertThat((int)view.resultTabs.preferredSize.height).isGreaterThanOrEqualTo(350)
                window.frame.validate()
                def target=window.frame.rootPane
                def image=new BufferedImage(target.width,target.height,BufferedImage.TYPE_INT_RGB)
                def graphics=image.createGraphics();try{target.printAll(graphics)}finally{graphics.dispose()}
                ImageIO.write(image,'png',new File('/tmp/console-result-objects.png'))
            }
        }finally{if(window)edt{window.dispose()}}
    }
}
