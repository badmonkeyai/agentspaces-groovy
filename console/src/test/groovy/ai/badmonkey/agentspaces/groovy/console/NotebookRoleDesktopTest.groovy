/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import static org.assertj.core.api.Assertions.*
@EnabledIfSystemProperty(named='console.desktop',matches='true')
class NotebookRoleDesktopTest {
    @Test void roleChoiceGuidesAuthorsWithoutStartingOrPublishingAnything(){
        NotebookWindow window
        try{
            SwingUtilities.invokeAndWait{
                window=new NotebookWindow(WorkspaceStore.empty())
                def page=window.active(),view=page.rolePanel
                assertThat(view.choices.visible).isTrue()
                view.choose('asset')
                assertThat(page.document.publication.role).isEqualTo('asset')
                assertThat(view.role.text).isEqualTo('AssetCard')
                assertThat(view.guidance.text).contains('data engineering')
                assertThat(window.editors.getTabComponentAt(0).getClientProperty('notebookRole').text).isEqualTo('AssetCard')
                view.choose('model');assertThat(view.guidance.text).contains('train and evaluate')
                view.choose('agent');assertThat(view.guidance.text).startsWith('Advanced:')
                view.choose('app');assertThat(view.guidance.text).contains('static HTML')
                assertThat(page.kernel.process).isNull()
                assertThat(page.document.blocks).hasSize(1)
                assertThat(page.copyDocument().publication.role).isEqualTo('app')
                view.choose(null);assertThat(view.choices.visible).isTrue()
                def data=window.addNotebook(ReadinessNotebooks.document('data'))
                assertThat(data.rolePanel.role.text).isEqualTo('AssetCard')
                window.frame.validate()
                def target=window.frame.rootPane
                def picture=new java.awt.image.BufferedImage(target.width,target.height,java.awt.image.BufferedImage.TYPE_INT_RGB)
                def graphics=picture.createGraphics();try{target.printAll(graphics)}finally{graphics.dispose()}
                javax.imageio.ImageIO.write(picture,'png',new File('/tmp/notebook-card-paths.png'))
            }
        }finally{if(window)SwingUtilities.invokeAndWait{window.dispose()}}
    }
}
