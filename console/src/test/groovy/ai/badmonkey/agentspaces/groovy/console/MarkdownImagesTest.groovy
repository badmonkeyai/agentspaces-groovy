/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.*
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import javax.swing.text.html.HTML
import javax.swing.text.html.HTMLDocument
import static org.assertj.core.api.Assertions.*
class MarkdownImagesTest {
    @TempDir Path root
    @Test void rendersLocalImagesAndEmbedsThemInEachExportChapter(){
        Files.createDirectories(root.resolve('images'))
        Path image=root.resolve('images/a chart.png')
        ImageIO.write(new BufferedImage(20,10,BufferedImage.TYPE_INT_RGB),'png',image.toFile())
        String source='## Diagram\n![My & chart](<images/a chart.png>)\n`![literal](missing.png)`\n```\n![code](missing.png)\n```'
        String html=MarkdownView.html(source,root)
        assertThat(html).contains('<img src="file:','My &amp; chart','width="20"','<code>![literal](missing.png)</code>')
        assertThat(html.count('<img ')).isEqualTo(1)
        def pane=MarkdownView.render(source,root)
        def images=(pane.document as HTMLDocument).getIterator(HTML.Tag.IMG)
        assertThat(images.valid).isTrue()
        assertThat(images.attributes.getAttribute(HTML.Attribute.SRC).toString()).startsWith('file:')
        def doc=WorkspaceStore.empty();doc.blocks=[WorkspaceStore.block('markdown','Diagram',source)]
        Map snapshot=[document:doc,markdownBase:root.toString(),display:[:],spaces:[],events:[],bindings:[:]]
        String exported=new NotebookHtmlExporter().exportAll([snapshot,snapshot],'Images')
        assertThat(exported).contains('data:image/png;base64,').doesNotContain('src="file:')
        assertThat(exported.count('data:image/png;base64,')).isEqualTo(2)
    }
    @Test void missingUnsafeAndOversizedImagesHaveReadableFallbacks(){
        ['https://example.com/a.png','file:///etc/passwd','/tmp/image.png','missing.png'].each{ref->
            String html=MarkdownView.html('![description]('+ref+')',root,true)
            assertThat(html).contains('Image unavailable: description').doesNotContain('<img ')
        }
        Path huge=root.resolve('huge.png');new RandomAccessFile(huge.toFile(),'rw').withCloseable{it.setLength(9*1024*1024)}
        assertThat(MarkdownView.html('![big](huge.png)',root,true)).contains('8 MiB')
    }
}
