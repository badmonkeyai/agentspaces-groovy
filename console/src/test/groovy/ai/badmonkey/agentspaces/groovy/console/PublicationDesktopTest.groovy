/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import static org.assertj.core.api.Assertions.*
@EnabledIfSystemProperty(named='console.desktop',matches='true')
class PublicationDesktopTest {
    @Test void panelShowsLivePublicationAndPendingEdits(){
        NotebookWindow window
        try{
            SwingUtilities.invokeAndWait{
                Map doc=WorkspaceStore.empty();doc.session.defaultGroup='shop'
                doc.blocks=[WorkspaceStore.block('code','Publish',"console.publishAsset([name:'inventory',group:'shop',space:'orders',shape:'row.v1',snapshot:[[value:42]]])")+[role:'publish']]
                window=new NotebookWindow(doc,null,NotebookTemplates.localConfiguration());window.active().runNotebook()
            }
            def page=window.active()
            ConsolePeerTest.until{page.notebookState.text=='✓ Notebook complete'&&page.kernel.metadata.publications?.find{it.state=='active'}}
            SwingUtilities.invokeAndWait{
                page.publicationPanel.refresh()
                assertThat(page.publicationPanel.rows[0].state).isEqualTo('active')
                def area=page.cards[page.document.blocks[0].id].editor.textEditor
                area.document.insertString(area.document.length,'\n// Pending change',null)
                page.publicationPanel.refresh()
                assertThat(page.publicationPanel.rows[0].state).contains('changes pending')
                if(page.toolsPanel instanceof JTabbedPane)page.toolsPanel.selectedIndex=2
                window.frame.validate()
                def target=window.frame.rootPane
                def picture=new java.awt.image.BufferedImage(target.width,target.height,java.awt.image.BufferedImage.TYPE_INT_RGB)
                def graphics=picture.createGraphics();try{target.printAll(graphics)}finally{graphics.dispose()}
                javax.imageio.ImageIO.write(picture,'png',new File('/tmp/notebook-publications.png'))
            }
        }finally{if(window)SwingUtilities.invokeAndWait{window.dispose()}}
    }
}
