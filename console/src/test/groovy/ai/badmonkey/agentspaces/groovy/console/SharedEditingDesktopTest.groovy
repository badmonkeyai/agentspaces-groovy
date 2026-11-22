/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*

@EnabledIfSystemProperty(named='console.desktop',matches='true')
class SharedEditingDesktopTest {
    @Test @Timeout(90L) void blankGuestJoinsAndGetsADedicatedDataPeerWithoutExecutingCells(){
        NotebookWindow host,guest
        try{
            SwingUtilities.invokeAndWait{
                Map doc=WorkspaceStore.empty();doc.title='Shared project';doc.blocks[0].source='total = 1'
                host=new NotebookWindow(doc);guest=new NotebookWindow(WorkspaceStore.empty());guest.active().requestClose()
            }
            ConsolePeerTest.until{guest.notebooks.empty}
            host.collaboration.connect(true,'Owner','','127.0.0.1').get(15,TimeUnit.SECONDS)
            SwingUtilities.invokeAndWait{
                host.collaboration.publishedPage=host.active();host.collaboration.tick()
                NotebookInsertionDesktopTest.descendants(guest.workspaceDeck).find{it instanceof JButton&&it.text=='Join share…'}.doClick();assertThat(guest.collaboration.shareModes.selectedIndex).isEqualTo(1);guest.collaboration.nickname.text='Guest';guest.collaboration.joinUrl.text=host.collaboration.session.beaconUrl
                NotebookInsertionDesktopTest.descendants(guest.collaboration.shareDialog).find{it instanceof JButton&&it.text=='Join share'}.doClick()
            }
            ConsolePeerTest.until{guest.collaboration.session!=null&&!guest.collaboration.sources.empty}
            WorkspaceWindow shared
            SwingUtilities.invokeAndWait{
                assertThat(guest.collaboration.panel.showing).isTrue()
                assertThat(guest.notebooks).isEmpty()
                NotebookInsertionDesktopTest.descendants(guest.collaboration.panel).find{it instanceof JButton&&it.text=='Edit shared notebook'}.doClick();shared=guest.active()
                assertThat(shared.sharedLink).isNotNull()
                assertThat(shared.recoveryPath()).isNotEqualTo(host.active().recoveryPath())
                shared.addBlock('code');shared.cards[shared.document.blocks.last().id].editor.textEditor.text="println 'guest unsaved cell'"
            }
            ConsolePeerTest.until{shared.sharedLink.runtimeReady==true}
            assertThat(shared.kernel.runs).isEmpty();assertThat(host.active().kernel.runs).isEmpty()
            ConsolePeerTest.until{host.active().document.blocks.any{it.source?.contains('guest unsaved cell')}}
            ConsolePeerTest.until{shared.sharedLink.pending==null&&shared.sharedLink.status.text.contains('synchronized')}
            SwingUtilities.invokeAndWait{
                assertThat(host.active().document.blocks).hasSize(2)
                assertThat(host.active().kernel.process).isNotNull()
                assertThat(shared.kernel.process).isNotNull()
                host.active().cards[host.active().document.blocks[0].id].editor.textEditor.text='total = 2 // owner edit'
            }
            ConsolePeerTest.until{shared.document.blocks[0].source=='total = 2 // owner edit'}
            String guestCell=shared.document.blocks.last().id
            SwingUtilities.invokeAndWait{
                shared.selectedBlock=guestCell
                shared.cards[guestCell].editor.textEditor.select(2,8)
                guest.collaboration.editorColor.selectedItem='#9333ea'
            }
            ConsolePeerTest.until{host.active().cards[guestCell].remotePresenceLabel?.text?.contains('Guest · 1:9')&&host.active().cards[guestCell].remoteCursorTags?.size()==2}
            SwingUtilities.invokeAndWait{
                host.active().selectedBlock=host.active().document.blocks[0].id
                host.active().cards[host.active().selectedBlock].editor.textEditor.caretPosition=5
            }
            ConsolePeerTest.until{shared.cards[shared.document.blocks[0].id].remotePresenceLabel?.text?.contains('Owner · 1:6')}
            assertThat(shared.cards[guestCell].editor.textEditor.caretPosition).isEqualTo(8)
            // Deliberately start from the same base on both sides. The draft is never overwritten.
            SwingUtilities.invokeAndWait{
                host.collaboration.timer.stop();guest.collaboration.timer.stop()
                host.collaboration.sourceChanges.stop();guest.collaboration.sourceChanges.stop()
                host.active().cards[host.active().document.blocks[0].id].editor.textEditor.text='total = 3 // owner concurrent'
                shared.cards[shared.document.blocks[0].id].editor.textEditor.text='total = 4 // guest draft'
                host.collaboration.sourceChanges.stop();guest.collaboration.sourceChanges.stop()
                guest.collaboration.tick()
            }
            ConsolePeerTest.until{shared.sharedLink.pending?.request!=null}
            String conflictingRequest=shared.sharedLink.pending.request
            ConsolePeerTest.until{
                SwingUtilities.invokeAndWait{host.collaboration.tick()}
                host.collaboration.handledEdits.any{it.endsWith('/'+conflictingRequest)}
            }
            ConsolePeerTest.until{
                SwingUtilities.invokeAndWait{guest.collaboration.tick()}
                shared.sharedLink.conflict==true
            }
            assertThat(shared.document.blocks[0].source).isEqualTo('total = 4 // guest draft')
            assertThat(host.active().document.blocks[0].source).isEqualTo('total = 3 // owner concurrent')
        }finally{SwingUtilities.invokeAndWait{guest?.dispose();host?.dispose()}}
    }
}
