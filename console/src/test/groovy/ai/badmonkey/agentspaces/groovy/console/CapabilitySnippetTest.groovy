/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*

class CapabilitySnippetTest {
    @Test @Timeout(35L) void generatedCodeUsesActualDiscoveryAndSemanticClientsWithEscapedInput(){
        def session=new IsolatedSession();def dir=Files.createTempDirectory('capability-snippet-')
        try{
            def source=PeerConfiguration.defaults();source.agentspaces.bind='127.0.0.1:'+ConsolePeerTest.port()
            source.agentspaces.security.profile='dev-local';source.agentspaces.capabilities=['semantic-discovery':true]
            def yaml=dir.resolve('peer.yaml');PeerConfiguration.save(yaml,source)
            session.start(yaml,'shop').get(15,TimeUnit.SECONDS)
            def inspect=SnippetFactory.capability('shop','aspace:cap/semantic-discovery')
            session.evaluate(WorkspaceStore.block('code','providers',inspect)).get(10,TimeUnit.SECONDS)
            def query=SnippetFactory.capability('shop','aspace:cap/semantic-discovery',"a 'quoted' query\nwith \\ and \$ dollars")
            assertThat(query).contains("\\'quoted\\'",'\\n','\\\\')
            session.evaluate(WorkspaceStore.block('code','query',query)).get(10,TimeUnit.SECONDS)
        }finally{session.close();dir.toFile().deleteDir()}
    }
}
