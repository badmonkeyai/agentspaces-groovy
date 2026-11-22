/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import java.nio.file.*
import static org.assertj.core.api.Assertions.*
@EnabledIfSystemProperty(named='console.desktop',matches='true')
class WorkingFilesDesktopTest {
    @Test void unsavedNotebooksScriptsAndMarkdownAppearInWorkingFiles(){
        NotebookWindow window;Path root=Files.createTempDirectory('working-files-')
        try{
            Path md=root.resolve('notes.md');Files.writeString(md,'# Notes')
            SwingUtilities.invokeAndWait{
                window=new NotebookWindow(WorkspaceStore.empty(),null,null,root)
                window.addNotebook(NotebookTemplates.simple('println 42'));window.addNotebook(NotebookFiles.clojure('(+ 20 22)'))
                window.projectExplorer.views.show(md,ProjectFileViews.load(md))
                window.projectExplorer.refreshWorking()
                def rows=window.projectExplorer.workingModel.elements().toList()
                assertThat(rows).hasSize(4);assertThat(rows*.title).contains('notes.md','Clojure notebook')
                assertThat(rows.findAll{it.page}).hasSize(3)
                MarketNotebooks.openAll(window)
                assertThat(window.projectExplorer.workingModel.size()).isEqualTo(7)
                assertThat(window.notebooks.takeRight(3)*.kernel*.process).containsOnlyNulls()
                window.frame.validate()
                def target=window.frame.rootPane
                def picture=new java.awt.image.BufferedImage(target.width,target.height,java.awt.image.BufferedImage.TYPE_INT_RGB)
                def graphics=picture.createGraphics();try{target.printAll(graphics)}finally{graphics.dispose()}
                javax.imageio.ImageIO.write(picture,'png',new File('/tmp/market-working-files.png'))
            }
        }finally{if(window)SwingUtilities.invokeAndWait{window.dispose()};Files.walk(root).withCloseable{it.sorted(Comparator.reverseOrder()).forEach{Files.deleteIfExists(it)}}}
    }
}
