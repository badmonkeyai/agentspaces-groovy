/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import org.junit.jupiter.api.io.TempDir
import javax.swing.*
import javax.swing.tree.*
import java.nio.file.*
import static org.assertj.core.api.Assertions.*

@EnabledIfSystemProperty(named='console.desktop',matches='true')
class ProjectExplorerDesktopTest {
    @TempDir Path directory
    @Test void commandLineCreatesMultipleNotebookTabsAndSavesBothFormats(){
        Path script=directory.resolve('new.groovy'),notebook=directory.resolve('new.agconsole.json')
        def process=new ProcessBuilder(Path.of(System.getProperty('java.home'),'bin','java').toString(),'-Dagentspaces.console.logDirectory='+directory.resolve('logs'),'-cp',System.getProperty('java.class.path'),LauncherFilesProbe.name,'--project',directory.toString(),script.toString(),notebook.toString()).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(directory.resolve('launcher-error.log').toFile()).start()
        try{
            assertThat(process.waitFor(20,java.util.concurrent.TimeUnit.SECONDS)).isTrue()
            assertThat(process.exitValue()).withFailMessage(Files.readString(directory.resolve('launcher-error.log'))).isEqualTo(0)
            assertThat(Files.readString(script)).isEqualTo("println 'CLI script'")
            assertThat(new WorkspaceStore().load(notebook).blocks[0].source).isEqualTo('42')
            assertThat(Files.readString(directory.resolve('logs/aspace-groovy.'+process.pid()+'.log'))).contains('role=desktop')
        }finally{process.destroyForcibly()}
    }
    @Test void listsProjectOpensNotebookAndAddsAFileThroughItsContextMenu(){
        NotebookWindow window
        try{
            Map doc=WorkspaceStore.empty();doc.title='Saved project notebook'
            Path notebook=directory.resolve('sample.agconsole.json');new WorkspaceStore().save(notebook,doc)
            Path csv=directory.resolve('report.csv');Files.writeString(csv,'a,b\n1,2\n')
            SwingUtilities.invokeAndWait{window=new NotebookWindow(NotebookTemplates.tutorial(),null,null,directory)}
            ConsolePeerTest.until{window.projectExplorer.tree.model.root.childCount==2}
            SwingUtilities.invokeAndWait{
                assertThat(window.projectExplorer.tree.model.root.children().toList()*.userObject*.path).containsExactlyInAnyOrder(notebook,csv)
                window.openPath(notebook)
            }
            ConsolePeerTest.until{window.notebooks.size()==2}
            // addNotebook adds the page before it selects its tab, in one EDT task: read the selection on the EDT
            SwingUtilities.invokeAndWait{assertThat(window.active().document.title).isEqualTo('Saved project notebook')}
            SwingUtilities.invokeAndWait{window.editors.selectedIndex=0;window.active().runNotebookButton.doClick()}
            ConsolePeerTest.until{window.active().notebookState.text=='✓ Notebook complete'}
            def page=window.active()
            SwingUtilities.invokeAndWait{
                page.space.selectedItem='catalogue'
                def confirm=new javax.swing.Timer(100,null)
                confirm.addActionListener{
                    def dialog=java.awt.Window.windows.find{it instanceof JDialog&&it.title=='Add file to space'&&it.showing}
                    if(dialog){def pane=NotebookInsertionDesktopTest.descendants(dialog).find{it instanceof JOptionPane};pane.value=JOptionPane.OK_OPTION;confirm.stop()}
                }
                confirm.start()
                window.projectExplorer.menu(csv).components.find{it instanceof JMenuItem&&it.text=='Add to space…'}.doClick()
            }
            ConsolePeerTest.until{page.type.selectedItem==ai.badmonkey.agentspaces.groovy.console.files.SharedFile.name&&page.objectRows.any{it.value.get('key')=='catalogue/report.csv'}}
            SwingUtilities.invokeAndWait{
                window.editors.selectedIndex=1
                def editor=window.active().cards[doc.blocks[0].id].editor.textEditor;editor.text='42';window.active().save(false)
            }
            ConsolePeerTest.until{new WorkspaceStore().load(notebook).blocks[0].source=='42'}
            SwingUtilities.invokeAndWait{
                def picture=new java.awt.image.BufferedImage(window.frame.width,window.frame.height,java.awt.image.BufferedImage.TYPE_INT_RGB)
                def graphics=picture.createGraphics();window.frame.printAll(graphics);graphics.dispose();javax.imageio.ImageIO.write(picture,'png',new File('/tmp/console-project.png'))
            }
        }finally{if(window!=null)SwingUtilities.invokeAndWait{window.dispose()}}
    }
}
