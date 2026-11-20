/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import java.awt.*
import java.nio.file.*
import static org.assertj.core.api.Assertions.*

@EnabledIfSystemProperty(named='console.desktop',matches='true')
class NotebookPolishDesktopTest {
    static class TestChooser extends JFileChooser {
        int response=JFileChooser.APPROVE_OPTION
        File chosen
        @Override void setSelectedFile(File file){super.setSelectedFile(chosen?:file)}
        @Override int showOpenDialog(Component parent){if(chosen!=null)super.setSelectedFile(chosen);response}
        @Override int showSaveDialog(Component parent){if(chosen!=null)super.setSelectedFile(chosen);response}
        @Override File getSelectedFile(){chosen?:super.getSelectedFile()}
    }
    @Test void configurePeerInAnUntitledNotebookCanSelectOrCancelWithoutConstructorFailure(){
        WorkspaceWindow page
        Path yaml=Files.createTempFile('peer-config-','.yaml')
        try{
            SwingUtilities.invokeAndWait{
                // Reproduce the original overload ambiguity, then exercise the fixed path.
                assertThatThrownBy{new JFileChooser((Object)null)}.hasMessageContaining('JFileChooser(null)')
                assertThat(FileDialogs.chooser(null)).isInstanceOf(JFileChooser)
                page=new WorkspaceWindow(WorkspaceStore.empty())
                def chooser=new TestChooser(chosen:yaml.toFile())
                page.chooserFactory={Path ignored->chooser}
                page.chooseYamlConfig()
                assertThat(page.explicitConfig).isEqualTo(yaml.toAbsolutePath())
                assertThat(page.kernel.runtime).isNull()
                chooser.response=JFileChooser.CANCEL_OPTION;chooser.chosen=new File('ignored.yaml')
                page.chooseYamlConfig()
                assertThat(page.explicitConfig).isEqualTo(yaml.toAbsolutePath())
            }
        }finally{
            Files.deleteIfExists(yaml)
            if(page!=null)SwingUtilities.invokeAndWait{page.timer.stop();page.recoveryTimer.stop();page.browseTimer.stop();page.kernel.close();OutputRouter.detach(page.sessionSink);page.frame.dispose();page.io.shutdownNow();page.persistence.shutdownNow()}
        }
    }
    @Test void eventsKeepScrollAndSelectionUnlessFollowIsEnabled(){
        JFrame frame;EventHistoryPanel panel
        try{
            SwingUtilities.invokeAndWait{
                panel=new EventHistoryPanel();frame=new JFrame();frame.add(panel);frame.setSize(430,640);frame.visible=true
                def rows=(1..150).collect{i->[sequence:i,observedAt:'2026-11-19T12:00:00Z',kind:'WRITTEN',space:'catalogue',type:'shop.Product',entryId:"entry-$i"]}
                panel.update([events:rows,dropped:0]);panel.table.setRowSelectionInterval(8,8)
                panel.scroll.viewport.viewPosition=new Point(0,160)
                String detail=panel.details.text
                rows.add([sequence:151,observedAt:'2026-11-19T12:00:01Z',kind:'COMPLETED',space:'orders',entryId:'new'])
                panel.update([events:rows,dropped:0])
                assertThat(panel.table.selectedRow).isEqualTo(8)
                assertThat(panel.scroll.viewport.viewPosition.y).isEqualTo(160d)
                assertThat(panel.scroll.viewport.viewPosition.x).isZero()
                assertThat(panel.details.text).isEqualTo(detail)
                panel.follow.doClick();assertThat(panel.table.selectedRow).isEqualTo(150)
                panel.follow.doClick();panel.filter.text='orders'
                assertThat(panel.table.rowCount).isEqualTo(1)
            }
        }finally{if(frame!=null)SwingUtilities.invokeAndWait{frame.dispose()}}
    }
    @Test void htmlExportCapturesTheLiveTutorialAndEveryKnownSpaceWithoutWritingNewEntries(){
        NotebookWindow window
        Path temp=Files.createTempDirectory('notebook-presentation-')
        try{
            SwingUtilities.invokeAndWait{window=new NotebookWindow();window.active().runNotebookButton.doClick()}
            def page=window.active()
            ConsolePeerTest.until{page.notebookState.text=='✓ Notebook complete'&&page.objectRows.size()==3&&page.executionOutput.text.contains('Catalogue ready')}
            Map doc,display
            SwingUtilities.invokeAndWait{doc=page.copyDocument();display=page.displayForExport()}
            Map snapshot=page.captureHtmlState(doc,display)
            assertThat(snapshot.spaces.find{it.space=='catalogue'&&it.type=='shop.Product'}.entries).hasSize(3)
            assertThat(snapshot.spaces.find{it.space=='orders'&&it.type=='shop.Shipment'}.entries).isNotEmpty()
            String html=new NotebookHtmlExporter().export(snapshot)
            assertThat(html).contains('Pocket kite','Trail compass','Camp mug','groovy-console','tok-string','Shared spaces','Event history','captured view')
            assertThat(html).doesNotContain('<script','<img')
            if(System.getProperty('console.presentation'))Files.writeString(Path.of(System.getProperty('console.presentation')),html)
            Path target=temp.resolve('shop.html')
            def chooser=new TestChooser(chosen:target.toFile())
            SwingUtilities.invokeAndWait{page.chooserFactory={Path ignored->chooser};page.exportHtml()}
            try{ConsolePeerTest.until{Files.exists(target)&&Files.size(target)>10000}}catch(AssertionError e){throw new AssertionError('Export status: '+page.footer.text+'; diagnostics: '+page.diagnostics.text,e)}
            assertThat(Files.readString(target)).contains('Pocket kite')
            assertThat(page.observations.read('shop','catalogue',page.kernel.schemas.resolve('shop.Product')).entries).hasSize(3)
            if(System.getProperty('console.presentation'))Files.writeString(Path.of(System.getProperty('console.presentation')),html)
            if(System.getProperty('console.screenshot')){
                def image=new java.awt.image.BufferedImage(window.frame.width,window.frame.height,java.awt.image.BufferedImage.TYPE_INT_RGB)
                SwingUtilities.invokeAndWait{def g=image.createGraphics();window.frame.printAll(g);g.dispose()}
                javax.imageio.ImageIO.write(image,'png',new File(System.getProperty('console.screenshot')+'.polished.png'))
            }
        }finally{if(window!=null)SwingUtilities.invokeAndWait{window.dispose()};temp.toFile().deleteDir()}
    }
}
