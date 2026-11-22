/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import javax.swing.tree.*
import java.awt.*
import java.awt.event.*
import static org.assertj.core.api.Assertions.*

@EnabledIfSystemProperty(named='console.desktop',matches='true')
class CompactCapabilityDesktopTest {
    @Test void cellActionsShareHeaderAndCapabilityContextMenuInsertsWithoutExecuting(){
        NotebookWindow window
        try{
            SwingUtilities.invokeAndWait{
                Map doc=WorkspaceStore.empty();doc.blocks=[WorkspaceStore.block('code','Example','21*2')]
                window=new NotebookWindow(doc)
            }
            def page=window.active()
            SwingUtilities.invokeAndWait{
                def state=page.cards[page.document.blocks[0].id].state
                assertThat(state.parent.components.find{it instanceof JButton&&it.accessibleContext.accessibleName=='Run cell'}).isNotNull()
                assertThat(state.parent.components.find{it instanceof JCheckBox&&it.text=='Collapse'}).isNotNull()
                def save=page.runNotebookButton.parent.components.find{it instanceof JButton&&it.accessibleContext.accessibleName=='Save'}
                assertThat(save).isNotNull()
                assertThat(save.text).isEmpty()
                assertThat(save.icon).isInstanceOf(NotebookIcons)
                assertThat(save.toolTipText).isEqualTo('Save')
                def saveAs=page.runNotebookButton.parent.components.find{it instanceof JButton&&it.accessibleContext.accessibleName=='Save as…'}
                assertThat(saveAs.icon.kind).isEqualTo('saveAs')
                assertThat(saveAs.preferredSize.width as int).isLessThan(40)
                assertThat(page.runNotebookButton.text).contains('Run notebook')
                assertThat(save.x).isGreaterThan(page.runNotebookButton.x)
                window.leftViews.selectedIndex=1;page.fleetViews.selectedIndex=1
                page.renderTree([peer:'test',observedAt:'now',groups:[[name:'shop',spaces:[],members:[],ads:[[kind:'capability',title:'aspace:cap/semantic-discovery',issuer:'provider',detail:'v1 via pipe']]]]])
                def root=page.tree.model.root as DefaultMutableTreeNode
                def node=root.breadthFirstEnumeration().toList().find{it.userObject instanceof WorkspaceWindow.CapabilityLabel}
                def path=new TreePath(node.path);page.tree.expandPath(path.parentPath);page.tree.scrollPathToVisible(path)
                def bounds=page.tree.getPathBounds(path)
                page.spacePopup(new MouseEvent(page.tree,MouseEvent.MOUSE_RELEASED,System.currentTimeMillis(),InputEvent.BUTTON3_DOWN_MASK,(int)bounds.x+2,(int)bounds.y+2,1,true,MouseEvent.BUTTON3))
                def menu=MenuSelectionManager.defaultManager().selectedPath.find{it instanceof JPopupMenu}
                assertThat(menu).isNotNull()
                assertThat(menu.components*.text).contains('Insert semantic query code…','Insert provider inspection code')
                menu.components.find{it.text=='Insert provider inspection code'}.doClick()
                assertThat(page.document.blocks).hasSize(2)
                assertThat(page.document.blocks.last().source).contains("group('shop')",'CapabilityAdvertisement','aspace:cap/semantic-discovery')
                assertThat(page.kernel.process).isNull()
                page.insertCapability(node.userObject,'shipping')
                assertThat(page.document.blocks.last().source).contains("remoteQuery('shipping'",'Duration.ofSeconds(5)')
                assertThat(page.kernel.process).isNull()
                page.workflowPalette.selectRecipe('beacon');page.workflowPalette.insert.doClick()
                assertThat(page.document.blocks.last().source).contains('console.manage(new BeaconServer')
                assertThat(page.document.blocks.last().role).isEqualTo('worker')
                assertThat(page.kernel.process).isNull()
                def picture=new java.awt.image.BufferedImage(window.frame.width,window.frame.height,java.awt.image.BufferedImage.TYPE_INT_RGB)
                def graphics=picture.createGraphics();window.frame.printAll(graphics);graphics.dispose()
                javax.imageio.ImageIO.write(picture,'png',new File('/tmp/compact-capability.png'))
            }
        }finally{if(window!=null)SwingUtilities.invokeAndWait{window.dispose()}}
    }
}
