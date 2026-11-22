/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import java.nio.file.*
import javax.swing.*
import javax.swing.text.html.ImageView
import javax.swing.text.View
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import static org.assertj.core.api.Assertions.*
@EnabledIfSystemProperty(named='console.desktop',matches='true')
class MarkdownImagesDesktopTest {
    @TempDir Path root
    static ImageView image(View view){
        if(view instanceof ImageView)return view
        for(int i=0;i<view.viewCount;i++){def child=image(view.getView(i));if(child)return child}
        null
    }
    @Test void unsavedNotebookUsesProjectFolderAndSwingLoadsTheRaster(){
        def picture=new BufferedImage(240,100,BufferedImage.TYPE_INT_RGB)
        def g=picture.createGraphics();g.color=java.awt.Color.GREEN;g.fillRect(0,0,240,100);g.dispose()
        ImageIO.write(picture,'png',root.resolve('diagram.png').toFile())
        NotebookWindow window
        try{
            SwingUtilities.invokeAndWait{
                Map doc=WorkspaceStore.empty();doc.blocks=[WorkspaceStore.block('markdown','Project image','## Project image\n![Green diagram](diagram.png)')]
                window=new NotebookWindow(doc,null,null,root)
                def pane=window.active().cards[doc.blocks[0].id].markdown
                def view=image(pane.getUI().getRootView(pane))
                assertThat(view).isNotNull()
                view.loadsSynchronously=true
                assertThat(view.image.getWidth(null)).isEqualTo(240)
                assertThat(window.active().markdownBase()).isEqualTo(root)
                assertThat(window.active().kernel.process).isNull()
            }
        }finally{if(window)SwingUtilities.invokeAndWait{window.dispose()}}
    }
    @Test
    @EnabledIfSystemProperty(named='console.image.sample',matches='.+')
    void realProjectJpegRendersAndExportsWithoutExternalImageFiles(){
        Path sample=Path.of(System.getProperty('console.image.sample')).toAbsolutePath()
        Path notebook=Path.of('target/image-preview.agconsole.json').toAbsolutePath()
        Files.createDirectories(notebook.parent)
        String reference=notebook.parent.relativize(sample).toString().replace('\\','/')
        Map doc=WorkspaceStore.empty()
        doc.title='Project image · office banner'
        doc.blocks=[WorkspaceStore.block('markdown','Office banner',
            '# Project image test\n![Office banner]('+reference+')\nThis JPEG is resolved relative to the saved notebook and embedded in the exported HTML.')]
        new WorkspaceStore().save(notebook,doc)
        NotebookWindow window
        try{
            SwingUtilities.invokeAndWait{
                window=new NotebookWindow(doc,notebook,null,sample.parent)
                def pane=window.active().cards[doc.blocks[0].id].markdown
                def view=image(pane.getUI().getRootView(pane))
                assertThat(view).isNotNull()
                view.loadsSynchronously=true
                assertThat(view.image.getWidth(null)).isGreaterThan(0)
                assertThat(view.getPreferredSpan(View.X_AXIS)).isLessThanOrEqualTo(760f)
                window.frame.validate()
                def screenshot=new BufferedImage(window.frame.width,window.frame.height,BufferedImage.TYPE_INT_RGB)
                def graphics=screenshot.createGraphics();window.frame.printAll(graphics);graphics.dispose()
                ImageIO.write(screenshot,'png',notebook.parent.resolve('markdown-banner-preview.png').toFile())
            }
            String html=new NotebookHtmlExporter().export([document:doc,markdownBase:notebook.parent.toString(),display:[:],spaces:[],events:[],bindings:[:]])
            assertThat(html).contains('data:image/jpeg;base64,').doesNotContain('src="file:','Image unavailable:')
            Files.writeString(notebook.parent.resolve('markdown-banner-preview.html'),html)
        }finally{if(window)SwingUtilities.invokeAndWait{window.dispose()}}
    }

}
