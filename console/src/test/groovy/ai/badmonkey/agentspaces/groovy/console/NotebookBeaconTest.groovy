/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import ai.badmonkey.agentspaces.bootstrap.UrlLocator
import ai.badmonkey.agentspaces.api.spi.BeaconRequest
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*

class NotebookBeaconTest {
    @Test @Timeout(60L) void managedBeaconPublishesSignedDocumentAndAnotherNotebookJoinsUsingItsUrl(){
        def first=new IsolatedSession();def second=new IsolatedSession()
        def dir=Files.createTempDirectory('notebook-beacon-')
        try{
            Map config=PeerConfiguration.defaults();config.agentspaces.security.profile='dev-local'
            config.agentspaces.bind='127.0.0.1:'+ConsolePeerTest.port()
            def yaml=dir.resolve('first.yaml');PeerConfiguration.save(yaml,config)
            first.start(yaml,'shop').get(15,TimeUnit.SECONDS)
            def block=WorkspaceStore.block('code','Beacon',SnippetFactory.beacon());block.role='worker'
            String url=first.evaluate(block).get(10,TimeUnit.SECONDS) as String
            assertThat(url).startsWith('http://127.0.0.1:').endsWith('/.well-known/agentspaces/beacon.json')
            def request=new BeaconRequest('shop',Optional.empty(),'tcp',['tcp'] as Set)
            def options=UrlLocator.Options.defaults().withAllowPlain(true).withAllowPrivate(true)
            def hint=new UrlLocator([URI.create(url)],options,null).locate(request)
            assertThat(hint.endpoints()).isNotEmpty()
            assertThatThrownBy{new UrlLocator([URI.create(url)],UrlLocator.Options.defaults(),null).locate(request)}.isInstanceOf(Exception)
            config.agentspaces.bind='127.0.0.1:'+ConsolePeerTest.port()
            config.agentspaces.groups[0].bootstrap=[url:url,'url-allow-plain':true,'url-allow-private':true]
            def joining=dir.resolve('joining.yaml');PeerConfiguration.save(joining,config)
            second.start(joining,'shop').get(15,TimeUnit.SECONDS)
            String types='record BeaconPing(String value) {}'
            first.evaluate(WorkspaceStore.block('code','Types',types)).get(10,TimeUnit.SECONDS)
            second.evaluate(WorkspaceStore.block('code','Types',types)).get(10,TimeUnit.SECONDS)
            // Give the real TCP peers time to discover each other before one write.
            ConsolePeerTest.until{new RemoteObservation(first).snapshot().groups[0].members.size()>0}
            second.evaluate(WorkspaceStore.block('code','Send',"group('shop').space('orders').write(new BeaconPing('joined'), ai.badmonkey.agentspaces.api.space.Lease.of(java.time.Duration.ofSeconds(60))); null")).get(10,TimeUnit.SECONDS)
            ConsolePeerTest.until{new RemoteObservation(first).read('shop','orders',first.schemas.resolve('BeaconPing')).entries.any{it.value.value=='joined'}}
            first.stopBlock(block.id as String).get(6,TimeUnit.SECONDS)
            assertThat(first.runtime.isRunning()).isTrue()
            assertThatThrownBy{new UrlLocator([URI.create(url)],options,null).locate(request)}.isInstanceOf(Exception)
            String replacement=first.evaluate(block).get(10,TimeUnit.SECONDS) as String
            assertThat(new UrlLocator([URI.create(replacement)],options,null).locate(request).endpoints()).isNotEmpty()
        }finally{second.close();first.close();dir.toFile().deleteDir()}
    }
}
