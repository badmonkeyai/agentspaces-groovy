/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import java.nio.file.*
import static org.assertj.core.api.Assertions.*
@EnabledIfSystemProperty(named='console.desktop',matches='true')
class ProjectDesktopTest {
    @Test void restoringProjectPreservesUnsavedCellsOrderAndIdentityWithoutStartingPeers(){
        Path root=Files.createTempDirectory('console-project-desktop-')
        NotebookWindow original,restored
        try{
            Map configs=ReadinessNotebooks.configurations(root)
            Map draft
            SwingUtilities.invokeAndWait{
                original=new NotebookWindow(ReadinessNotebooks.document('operations'),null,configs.operations as Path,root)
                original.addNotebook(ReadinessNotebooks.document('data'),null,configs.data as Path);original.addNotebook(ReadinessNotebooks.document('ml'),null,configs.ml as Path)
                original.collaboration.nickname.text='Alice';original.collaboration.joinUrl.text='http://localhost:9999/beacon'
                original.active().document.blocks[2].source+='\n// unsaved project edit'
                draft=original.projects.capture()
            }
            ConsoleProject.write(root.resolve('project.json'),ProjectActions.complete(draft,root))
            Map loaded=ProjectActions.prepare(root.resolve('project.json'))
            def restoredConfigs=loaded.entries.collect{PeerConfiguration.load(it.config as Path)}
            assertThat(restoredConfigs*.agentspaces*.bind.toSet()).hasSize(3)
            assertThat(restoredConfigs[1].agentspaces.groups[0].seeds).containsExactly(restoredConfigs[0].agentspaces.bind)
            assertThat(restoredConfigs[2].agentspaces.groups[0].seeds).containsExactly(restoredConfigs[0].agentspaces.bind)
            assertThat(restoredConfigs[0].agentspaces.bind).isNotEqualTo(PeerConfiguration.load(configs.operations as Path).agentspaces.bind)
            SwingUtilities.invokeAndWait{
                restored=ProjectActions.restore(loaded)
                assertThat(restored.notebooks*.document*.title).containsExactly('Readiness · operations','Readiness · data','Readiness · ml')
                assertThat(restored.active().document.blocks[2].source).contains('unsaved project edit')
                assertThat(restored.collaboration.nickname.text).isEqualTo('Alice')
                assertThat(restored.collaboration.joinUrl.text).contains('9999')
                assertThat(restored.notebooks*.kernel*.process).containsOnlyNulls()
                assertThat(restored.collaboration.session).isNull()
                assertThat(restored.notebooks*.explicitConfig).doesNotContainNull()
                assertThat(PeerConfiguration.load(restored.active().explicitConfig).agentspaces.groups[0].name).isEqualTo('readiness')
                restored.frame.validate()
                def target=restored.frame.rootPane
                def picture=new java.awt.image.BufferedImage(target.width,target.height,java.awt.image.BufferedImage.TYPE_INT_RGB)
                def graphics=picture.createGraphics();try{target.printAll(graphics)}finally{graphics.dispose()}
                javax.imageio.ImageIO.write(picture,'png',new File('/tmp/console-project-toolbar.png'))
            }
        }finally{
            SwingUtilities.invokeAndWait{original?.dispose();restored?.dispose()}
            Files.walk(root).withCloseable{it.sorted(Comparator.reverseOrder()).forEach{Files.deleteIfExists(it)}}
        }
    }
}
