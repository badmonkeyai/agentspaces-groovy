/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import org.junit.jupiter.api.io.TempDir
import javax.swing.*
import java.nio.file.*
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*

/** GP-L-06 on the desktop: the Shared Files panel lists a share, downloads the selected file, and removes it. */
@EnabledIfSystemProperty(named='console.desktop',matches='true')
class SharedFilesDesktopTest {
    @TempDir Path directory
    static JButton button(JComponent root,String text){NotebookInsertionDesktopTest.descendants(root).find{it instanceof JButton&&it.text==text} as JButton}
    @Test void theSharedFilesPanelDownloadsAndRemovesTheSelectedFile(){
        NotebookWindow window
        try{
            Path csv=directory.resolve('report.csv');Files.writeString(csv,'a,b\n1,2\n')
            SwingUtilities.invokeAndWait{window=new NotebookWindow(NotebookTemplates.tutorial(),null,null,directory);window.active().runNotebookButton.doClick()}
            ConsolePeerTest.until{window.active().notebookState.text=='✓ Notebook complete'}
            def page=window.active()
            def share=page.kernel instanceof IsolatedSession
                ?page.kernel.request('shareFile',[project:directory.toString(),file:csv.toString(),group:'shop',space:'catalogue',generation:page.kernel.workerGeneration])
                :page.kernel.operation{FileShareService.publish(page.kernel,directory,csv,'shop','catalogue')}
            assertThat((share.get(30,TimeUnit.SECONDS) as Map).key).isEqualTo('catalogue/report.csv')
            SharedFilesPanel panel=page.sharedFilesPanel as SharedFilesPanel
            Path folder=directory.resolve('downloads')
            panel.chooseFolder={->folder}
            panel.confirmRemove={String text->text.contains('Remove 1 file(s) from shop/catalogue')}

            SwingUtilities.invokeAndWait{button(panel,'Download…').doClick()}
            assertThat(panel.status.text).isEqualTo('Select one or more shared files first')
            SwingUtilities.invokeAndWait{button(panel,'Refresh shared files').doClick()}
            ConsolePeerTest.until{panel.rows*.key.contains('catalogue/report.csv')}
            SwingUtilities.invokeAndWait{
                int row=panel.rows.findIndexOf{it.key=='catalogue/report.csv'}
                panel.files.setRowSelectionInterval(row,row)
                button(panel,'Download…').doClick()
            }
            ConsolePeerTest.until{Files.exists(folder.resolve('report.csv'))&&panel.status.text.startsWith('Downloaded 1 file(s)')}
            assertThat(Files.readString(folder.resolve('report.csv'))).isEqualTo('a,b\n1,2\n')

            SwingUtilities.invokeAndWait{
                int row=panel.rows.findIndexOf{it.key=='catalogue/report.csv'}
                panel.files.setRowSelectionInterval(row,row)
                button(panel,'Remove from space').doClick()
            }
            ConsolePeerTest.until{panel.status.text.startsWith('Removed 1 file(s) from shop/catalogue')}
            assertThat(panel.rows*.key).doesNotContain('catalogue/report.csv')
        }finally{if(window!=null)SwingUtilities.invokeAndWait{window.dispose()}}
    }
}
