/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import java.nio.file.*
import javax.swing.*
import static org.assertj.core.api.Assertions.*
@EnabledIfSystemProperty(named='console.desktop',matches='true')
class ProjectNamingDesktopTest {
    @Test void createRenamePreservesOpenEditsAndRejectsOverwriteAndTraversal(){
        Path root=Files.createTempDirectory('project-names-');NotebookWindow window
        try{
            Path file=ProjectFileActions.create(root,root,'analysis','.clj')
            assertThat(file.fileName.toString()).isEqualTo('analysis.clj')
            assertThatThrownBy{ProjectFileActions.create(root,root,'analysis','.clj')}.isInstanceOf(FileAlreadyExistsException)
            assertThatThrownBy{ProjectFileActions.create(root,root,'../outside','.groovy')}.hasMessageContaining('directory separators')
            Path notebook=ProjectFileActions.create(root,root,'analysis-book','.agconsole.json')
            assertThat(NotebookFiles.open(notebook).blocks).hasSize(1)
            SwingUtilities.invokeAndWait{
                window=new NotebookWindow(NotebookFiles.open(file),file,null,root)
                def page=window.active();page.cards[page.document.blocks[0].id].editor.textEditor.text='(+ 20 22)'
                Path renamed=ProjectFileActions.rename(root,file,'renamed.clj');window.projectExplorer.renamed(file,renamed)
                assertThat(page.file).isEqualTo(renamed)
                assertThat(page.document.blocks[0].source).isEqualTo('(+ 20 22)')
                assertThat(page.kernel.process).isNull()
                assertThat(window.projectExplorer.workingModel.get(0).path).endsWith('renamed.clj')
                assertThat(window.projectExplorer.menu(renamed).components.findAll{it instanceof JMenuItem}*.text).contains('Rename…')
                page.insertWorkflow('clj-collections')
                assertThat(page.document.blocks[0].source).contains('(def orders')
            }
            assertThatThrownBy{ProjectFileActions.rename(root,root.resolve('renamed.clj'),'analysis-book.agconsole.json')}.isInstanceOf(FileAlreadyExistsException)
        }finally{if(window)SwingUtilities.invokeAndWait{window.dispose()};Files.walk(root).withCloseable{it.sorted(Comparator.reverseOrder()).forEach{Files.deleteIfExists(it)}}}
    }
    @Test void externalWorkingFileCanBeRenamedAndSavedAsOutsideTheExplorerRoot(){
        Path root=Files.createTempDirectory('project-root-'),external=Files.createTempDirectory('external-clj-')
        NotebookWindow window
        try{
            Path source=external.resolve('original.clj');Files.writeString(source,'(+ 1 2)')
            Path target=external.resolve('copy.clj')
            SwingUtilities.invokeAndWait{
                window=new NotebookWindow(NotebookFiles.open(source),source,null,root)
                def page=window.active();page.cards[page.document.blocks[0].id].editor.textEditor.text='(+ 20 22)'
                Path renamed=ProjectFileActions.rename(root,source,'renamed.clj')
                window.projectExplorer.renamed(source,renamed)
                assertThat(page.file.fileName.toString()).isEqualTo('renamed.clj')
                assertThat(page.document.blocks[0].source).isEqualTo('(+ 20 22)')
                def chooser=new JFileChooser(){@Override int showSaveDialog(java.awt.Component parent){selectedFile=target.toFile();JFileChooser.APPROVE_OPTION}}
                page.chooserFactory={Path ignored->chooser};page.save(true)
            }
            ConsolePeerTest.until{Files.exists(target)&&Files.readString(target)=='(+ 20 22)'}
            assertThat(Files.readString(external.resolve('renamed.clj'))).isEqualTo('(+ 1 2)')
            assertThatThrownBy{ProjectFileActions.rename(root,external.resolve('renamed.clj'),'../escape.clj')}.hasMessageContaining('directory separators')
            assertThatThrownBy{ProjectFileActions.create(root,external,'new','.clj')}.hasMessageContaining('inside this project')
        }finally{
            if(window)SwingUtilities.invokeAndWait{window.dispose()}
            [root,external].each{dir->Files.walk(dir).withCloseable{it.sorted(Comparator.reverseOrder()).forEach{Files.deleteIfExists(it)}}}
        }
    }

}
