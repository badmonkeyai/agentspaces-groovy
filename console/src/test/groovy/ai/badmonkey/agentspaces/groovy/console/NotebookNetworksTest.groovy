/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import static org.assertj.core.api.Assertions.*

class NotebookNetworksTest {
    static Map network(){[profile:'dev-local',peer:'public-peer',defaultGroup:'orders',groups:[[name:'orders',founding:'orders-v1',seeds:['tcp://127.0.0.1:12345'],spaces:['inbox']]],content:true,pdt:true]}
    @Test void recipientConfigurationCopiesPublicIdentityWithoutPrivateSettings(){
        Map descriptor=network();descriptor.keystore='/private/owner/identity';descriptor.credential='do-not-copy';descriptor.groups[0].joinCredential='do-not-copy'
        Map result=NotebookNetworks.configuration(descriptor,'127.0.0.1')
        assertThat(result.agentspaces.groups[0].name).isEqualTo('orders')
        assertThat(result.agentspaces.groups[0].founding).isEqualTo('orders-v1')
        assertThat(result.agentspaces.groups[0].spaces*.name).containsExactly('inbox')
        assertThat(result.agentspaces.bind).startsWith('127.0.0.1:')
        assertThat(WorkspaceStore.JSON.writeValueAsString(result)).doesNotContain('private/owner','do-not-copy','keystore','joinCredential')
        assertThat(result.agentspaces.security.profile).isEqualTo('dev-local')
    }
    @Test void unsupportedSecurityAndCredentialBearingEndpointsAreRejected(){
        Map descriptor=network();descriptor.profile='mtls'
        assertThatThrownBy{NotebookNetworks.configuration(descriptor,'127.0.0.1')}.hasMessageContaining('Unsupported')
        descriptor=network();descriptor.groups[0].seeds=['tcp://user:secret@127.0.0.1:12345']
        assertThatThrownBy{NotebookNetworks.configuration(descriptor,'127.0.0.1')}.hasMessageContaining('public TCP')
    }
}
