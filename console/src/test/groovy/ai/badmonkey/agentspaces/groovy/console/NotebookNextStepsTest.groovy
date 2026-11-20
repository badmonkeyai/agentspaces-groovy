/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.*
import static org.assertj.core.api.Assertions.*

class NotebookNextStepsTest {
    @TempDir Path temp
    @Test void configurationPreservesAdvancedSettingsAndRejectsInvalidAddressesOrGroups(){
        Map source=PeerConfiguration.defaults()
        source.example=[name:'preserved'];source.agentspaces.'tick-millis'=321
        source.agentspaces.groups[0].spaces[0].'settle-window-millis'=200
        Path yaml=temp.resolve('peer.yaml');PeerConfiguration.save(yaml,source)
        Map loaded=PeerConfiguration.load(yaml)
        assertThat(loaded.example.name).isEqualTo('preserved')
        assertThat(loaded.agentspaces.groups[0].spaces[0].'settle-window-millis').isEqualTo(200)
        loaded.agentspaces.bind='localhost:99999'
        assertThatThrownBy{PeerConfiguration.save(yaml,loaded)}.hasMessageContaining('bind')
        assertThat(PeerConfiguration.load(yaml).agentspaces.bind).isEqualTo('127.0.0.1:7751')
        loaded.agentspaces.bind='[::1]:7751';PeerConfiguration.validate(loaded)
        loaded.agentspaces.groups.add(new LinkedHashMap(loaded.agentspaces.groups[0]))
        assertThatThrownBy{PeerConfiguration.validate(loaded)}.hasMessageContaining('duplicate group')
    }
    @Test void reorderingAndLiteralReplacementPreserveCellIdsAndAreTransactional(){
        Map doc=WorkspaceStore.empty();doc.blocks=[WorkspaceStore.block('code','one','kite KITE'),WorkspaceStore.block('markdown','two','kite'),WorkspaceStore.block('code','three','42')]
        def ids=doc.blocks*.id
        NotebookEdits.move(doc,ids[0],3);assertThat(doc.blocks*.id).containsExactly(ids[1],ids[2],ids[0])
        NotebookEdits.move(doc,ids[0],0);assertThat(doc.blocks*.id).containsExactlyElementsOf(ids)
        assertThat(NotebookEdits.replace(doc,'kite', '$literal',false)).isEqualTo(3)
        assertThat(doc.blocks[0].source).isEqualTo('$literal $literal')
        String before=doc.blocks[0].source
        assertThatThrownBy{NotebookEdits.replace(doc,'$literal','x'*262145)}.hasMessageContaining('256 KiB')
        assertThat(doc.blocks[0].source).isEqualTo(before)
    }
    @Test void workerFramingRejectsUnboundedInputBeforeReadingOrDeserializing(){
        def bytes=new ByteArrayOutputStream();new DataOutputStream(bytes).writeInt(WorkerFrames.MAX_BYTES+1)
        assertThatThrownBy{WorkerFrames.read(new DataInputStream(new ByteArrayInputStream(bytes.toByteArray())))}.hasMessageContaining('frame size')
    }
}
