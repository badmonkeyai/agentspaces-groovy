/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import org.junit.jupiter.api.io.TempDir
import javax.swing.*
import java.nio.file.*
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*

@EnabledIfSystemProperty(named='console.desktop',matches='true')
class SharedWorkspaceDesktopTest {
    @TempDir Path directory
    @Test @Timeout(100L) void sharedNotebookJoinsItsOriginalGroupRunsLocallyAndExchangesApplicationData(){
        NotebookWindow host,guest
        try{
            Path yaml=directory.resolve('private-owner-peer.yaml')
            PeerConfiguration.save(yaml,[agentspaces:[bind:'127.0.0.1:'+ConsolePeerTest.port(),security:[profile:'dev-local'],content:[enabled:true,store:[backends:['memory']]],pdt:[enabled:true,store:[kind:'memory']],groups:[[name:'orders',founding:'shared-order-data-v1',spaces:[[name:'inbox']]]]],privateNote:'must stay local'])
            SwingUtilities.invokeAndWait{
                Map doc=WorkspaceStore.empty();doc.session.defaultGroup='orders';doc.blocks[0].source="space('inbox').write('owner-data', Lease.of(Duration.ofMinutes(2)))"
                host=new NotebookWindow(doc,null,yaml);guest=new NotebookWindow(WorkspaceStore.empty());guest.active().requestClose()
            }
            ConsolePeerTest.until{guest.notebooks.empty}
            host.collaboration.connect(true,'Owner','','127.0.0.1').get(15,TimeUnit.SECONDS)
            SwingUtilities.invokeAndWait{host.collaboration.publishedPage=host.active();host.collaboration.tick()}
            guest.collaboration.connect(false,'Guest',host.collaboration.session.beaconUrl,'127.0.0.1').get(15,TimeUnit.SECONDS)
            ConsolePeerTest.until{!guest.collaboration.sources.empty}
            WorkspaceWindow shared
            SwingUtilities.invokeAndWait{shared=guest.collaboration.editNotebook()}
            ConsolePeerTest.until{shared.sharedLink.runtimeReady==true}
            assertThat(shared.kernel.runtime.spaces().groupNames()).contains('orders')
            assertThat(shared.document.session.defaultGroup).isEqualTo('orders')
            assertThat(shared.runNotebookButton.enabled).isTrue()
            assertThat(shared.kernel.runs).isEmpty();assertThat(host.active().kernel.runs).isEmpty()
            String publicMetadata=WorkspaceStore.JSON.writeValueAsString(guest.collaboration.snapshot.networks)
            assertThat(publicMetadata).doesNotContain('privateNote','private-owner-peer',directory.toString(),'keystore','credential')
            SwingUtilities.invokeAndWait{
                def page=host.active();page.run(page.document.blocks[0],page.cards[page.document.blocks[0].id].editor,false)
            }
            ConsolePeerTest.until{host.active().kernel.runs.values().any{it.state=='succeeded'}}
            String id
            SwingUtilities.invokeAndWait{
                shared.addBlock('code');id=shared.document.blocks.last().id
                shared.cards[id].editor.textEditor.text="assert space('inbox').readAll(Template.of(String),20).contains('owner-data')\nspace('inbox').write('guest-data', Lease.of(Duration.ofMinutes(2)))\n42"
            }
            ConsolePeerTest.until{host.active().document.blocks.any{it.id==id}}
            assertThat(host.active().kernel.runs).doesNotContainKey(id)
            SwingUtilities.invokeAndWait{shared.run(shared.document.blocks.last(),shared.cards[id].editor,false)}
            ConsolePeerTest.until{shared.kernel.runs[id]?.state=='succeeded'}
            assertThat(shared.kernel.runs[id].result).isEqualTo(42)
            ConsolePeerTest.until{
                host.active().kernel.evaluate(WorkspaceStore.block('code','Check shared data',"space('inbox').readAll(Template.of(String),20)")).get(10,TimeUnit.SECONDS).contains('guest-data')
            }
            assertThat(shared.kernel.metadata.peer.id).isNotEqualTo(host.active().kernel.metadata.peer.id)
        }finally{SwingUtilities.invokeAndWait{guest?.dispose();host?.dispose()}}
    }
}
