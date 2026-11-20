/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import static org.assertj.core.api.Assertions.*

class CollaborationSessionTest {
    @Test @Timeout(60L) void beaconJoinReplicatesChatCompleteSourcesAndPresenceWithoutExecuting(){
        CollaborationSession host,guest
        try{
            host=CollaborationSession.host('Alice')
            Map doc=WorkspaceStore.empty();doc.session.configRef='/private/secret.yaml';doc.layout.secret='do not publish'
            doc.blocks[0].source="throw new IllegalStateException('must not execute')\n"+('// example 🚚\n'*1000)
            doc.blocks.add(WorkspaceStore.block('markdown','Guide','# Hello'))
            host.send('Hello <script>plain text</script>')
            host.publish(doc,doc.blocks[0].id,doc.blocks[0].id)
            guest=CollaborationSession.join('Bob',host.beaconUrl)
            Map received
            ConsolePeerTest.until{received=guest.poll();received.chat.size()==1&&received.notebooks.size()==1}
            assertThat(received.chat[0].nickname).isEqualTo('Alice')
            assertThat(received.notebooks[0].document.blocks*.source).containsExactlyElementsOf(doc.blocks*.source)
            assertThat(received.notebooks[0].document.session.configRef).isEmpty()
            assertThat(received.notebooks[0].document.layout).doesNotContainKey('secret')
            ConsolePeerTest.until{guest.poll().presence.any{it.selected==doc.blocks[0].id&&it.running==doc.blocks[0].id}}
            guest.editorLocation([notebook:doc.id,owner:host.runtime.identity().peerId().value(),file:'orders.agconsole.json',cell:doc.blocks[0].id,dot:12,mark:4],'#9333ea')
            ConsolePeerTest.until{host.poll().editors.any{it.nickname=='Bob'&&it.dot==12&&it.mark==4&&it.color=='#9333ea'&&it.file=='orders.agconsole.json'}}
            guest.editorLocation(null,'#9333ea')
            ConsolePeerTest.until{host.poll().editors.empty}
            guest.send('Hello Alice')
            ConsolePeerTest.until{host.poll().chat.any{it.nickname=='Bob'&&it.text=='Hello Alice'}}
            doc.blocks[0].source='42';host.publish(doc,doc.blocks[1].id,'')
            ConsolePeerTest.until{guest.poll().notebooks.any{it.document.blocks[0].source=='42'}}
            host.unpublish()
            ConsolePeerTest.until{guest.poll().notebooks.empty}
            assertThatThrownBy{guest.send('x'*4001)}.hasMessageContaining('4000')
        }finally{guest?.close();host?.close()}
    }
    @Test void reportsUnreachableBeaconWithAnAddressAndCause(){
        int unused=ConsolePeerTest.port()
        assertThatThrownBy{CollaborationSession.join('Bob',"http://127.0.0.1:${unused}/.well-known/agentspaces/beacon.json")}
            .hasMessageContaining('Could not read beacon').hasMessageContaining('127.0.0.1:'+unused).hasMessageContaining('Local Network permission')
        assertThat(CollaborationSession.failure(new java.net.ConnectException())).contains('ConnectException')
    }
    @Test void rejectsInvalidConnectionInputsBeforeStartingAPeer(){
        assertThatThrownBy{CollaborationSession.host('')}.hasMessageContaining('nickname')
        assertThatThrownBy{CollaborationSession.join('Bob','file:///etc/passwd')}.hasMessageContaining('beacon URL')
        assertThatThrownBy{CollaborationSession.host('Bob','0.0.0.0')}.hasMessageContaining('concrete')
    }
}
