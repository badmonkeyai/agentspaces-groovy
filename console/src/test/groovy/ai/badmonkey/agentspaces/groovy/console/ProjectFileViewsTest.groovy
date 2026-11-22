/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import javax.swing.text.*
import java.nio.file.*
import java.awt.image.BufferedImage
import javax.imageio.ImageIO
import static org.assertj.core.api.Assertions.*
class ProjectFileViewsTest {
    @TempDir Path directory
    Path file(String name,String text){Path path=directory.resolve(name);Files.writeString(path,text);path}
    @Test void routesNotebooksKnownFormatsAndUnknownFiles(){
        ['x.groovy':'notebook','x.agconsole.json':'notebook','x.CSV':'table','x.tsv':'table','x.json':'json','x.java':'source','x.clj':'notebook','x.md':'markdown','x.PNG':'image','x.pdf':'system','x.bin':'system'].each{name,kind->assertThat(ProjectFileViews.kind(directory.resolve(name))).isEqualTo(kind)}
    }
    @Test void csvPreservesQuotedCommasNewlinesUnicodeAndRaggedRows(){
        Map data=ProjectFileViews.load(file('orders.csv','\uFEFFname,qty,notes\r\n"A,B",10,"first\nsecond"\r\n🚚,2\r\nextra,3,note,tail\r\n'))
        assertThat(data.headers).containsExactly('name','qty','notes','Column 4')
        assertThat(data.rows[0]).containsExactly('A,B','10','first\nsecond','')
        assertThat(data.rows[1]).containsExactly('🚚','2','','')
        SwingUtilities.invokeAndWait{
            def panel=ProjectFileViews.component(data)
            JTable table=descendants(panel).find{it instanceof JTable} as JTable
            assertThat(table.isCellEditable(0,0)).isFalse()
            table.rowSorter.toggleSortOrder(1)
            assertThat(table.getValueAt(0,1)).isEqualTo('2')
            JTextField search=descendants(panel).find{it instanceof JTextField} as JTextField
            search.text='a,b';assertThat(table.rowCount).isEqualTo(1)
            search.text='[';assertThat(table.rowCount).isZero() // Literal filter, not a regex.
        }
        assertThat(ProjectFileViews.load(file('empty.csv','')).rows).isEmpty()
        assertThat(ProjectFileViews.load(file('data.tsv','a\tb\n1\t2')).rows[0]).containsExactly('1','2')
    }
    @Test void jsonMarkdownAndSourceRenderAsDataWithoutExecutingOrEmbeddingHtml(){
        Map json=ProjectFileViews.load(file('data.json','{"name":"<html>hello</html>","items":[1,true,null]}'))
        assertThat(json.source).contains('\n','"items"')
        SwingUtilities.invokeAndWait{
            def tabs=ProjectFileViews.component(json) as JTabbedPane
            assertThat(tabs.tabCount).isEqualTo(2)
            assertThat(descendants(tabs).find{it instanceof JTree}).isNotNull()
            ['java':'public class Demo { String name = "hello"; }','clj':'(ns demo)\n(defn answer [] 42)'].each{ext,text->
                def source=ProjectFileViews.component([kind:'source',source:text,extension:ext])
                JTextPane pane=descendants(source).find{it instanceof JTextPane} as JTextPane
                assertThat(pane.text).isEqualTo(text);assertThat(pane.editable).isFalse()
                int pos=text.indexOf(ext=='java'?'public':'ns')
                assertThat(StyleConstants.getForeground(pane.styledDocument.getCharacterElement(pos).attributes)).isEqualTo(new java.awt.Color(0x6b34a0))
            }
            def md=ProjectFileViews.component(ProjectFileViews.load(file('readme.md','# Title\n<script>no</script>'))) as JTabbedPane
            assertThat(md.getTitleAt(0)).isEqualTo('Preview')
        }
        assertThatThrownBy{ProjectFileViews.load(file('bad.json','{invalid'))}.isInstanceOf(Exception)
        assertThatThrownBy{ProjectFileViews.load(file('binary.java','abc\u0000def'))}.hasMessageContaining('Binary')
    }
    @Test void jsonPreservesDecimalPrecisionAndBoundsItsTreeWithoutTruncatingFormattedContent(){
        Map data=ProjectFileViews.load(file('precision.json','{"value":1.234567890123456789,"items":['+(1..1100).join(',')+']}'))
        assertThat(data.source).contains('1.234567890123456789','1100')
        assertThat(data.tree.getChildAt(1).childCount).isEqualTo(1001)
        assertThat(data.tree.getChildAt(1).lastChild.toString()).contains('Tree preview limited')
    }
    @Test void imageIsDecodedAndUnsupportedImageProducesActionableError(){
        Path png=directory.resolve('photo.png');ImageIO.write(new BufferedImage(12,8,BufferedImage.TYPE_INT_RGB),'png',png.toFile())
        Map data=ProjectFileViews.load(png)
        assertThat(data.image.width).isEqualTo(12);assertThat(data.image.height).isEqualTo(8)
        SwingUtilities.invokeAndWait{assertThat(ProjectFileViews.component(data)).isNotNull()}
        assertThatThrownBy{ProjectFileViews.load(file('invalid.png','not an image'))}.hasMessageContaining('decoder')
        Path huge=directory.resolve('huge.txt');new RandomAccessFile(huge.toFile(),'rw').withCloseable{it.setLength(ProjectFileViews.MAX_TEXT+1)}
        assertThatThrownBy{ProjectFileViews.load(huge)}.hasMessageContaining('preview limit')
    }
    @Test @EnabledIfSystemProperty(named='console.desktop',matches='true') void explorerOpensPreviewsAndDispatchesUnknownFilesToTheSystem(){
        NotebookWindow window
        try{
            Path csv=file('report.csv','name,value\nA,10'),unknown=file('report.unknown','data')
            List<Path> launched=Collections.synchronizedList([])
            SwingUtilities.invokeAndWait{
                window=new NotebookWindow(WorkspaceStore.empty(),null,null,directory)
                window.projectExplorer.views.systemOpener={Path path->launched.add(path)}
                window.openPath(csv)
            }
            ConsolePeerTest.until{window.projectExplorer.views.dialogs[csv]?.showing==true}
            SwingUtilities.invokeAndWait{
                def dialog=window.projectExplorer.views.dialogs[csv]
                def image=new BufferedImage(dialog.width,dialog.height,BufferedImage.TYPE_INT_RGB)
                def graphics=image.createGraphics();try{dialog.printAll(graphics)}finally{graphics.dispose()}
                ImageIO.write(image,'png',new File('/tmp/console-csv-preview.png'))
                assertThat(window.notebooks).hasSize(1)
                assertThat(window.projectExplorer.menu(csv).components*.text).contains('Preview file','Open in system app','Add to space…')
                window.openPath(unknown)
            }
            ConsolePeerTest.until{launched.contains(unknown)}
            SwingUtilities.invokeAndWait{window.projectExplorer.menu(csv).components.find{it.text=='Open in system app'}.doClick()}
            ConsolePeerTest.until{launched.contains(csv)}
        }finally{if(window)SwingUtilities.invokeAndWait{window.dispose()}}
    }
    static List<java.awt.Component> descendants(java.awt.Container c){c.components.toList().collectMany{[it]+(it instanceof java.awt.Container?descendants(it):[])}}
}
