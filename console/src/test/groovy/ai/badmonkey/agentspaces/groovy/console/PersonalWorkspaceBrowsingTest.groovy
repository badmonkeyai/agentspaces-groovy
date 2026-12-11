/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.io.TempDir
import java.nio.file.*
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*

class PersonalWorkspaceBrowsingTest {
    @TempDir Path dir
    static Object run(IsolatedSession session,Map block){session.evaluate(block).get(15,TimeUnit.SECONDS)}

    static Map pwsConfiguration(){
        Map root=PeerConfiguration.defaults();root.agentspaces.security.profile='dev-local'
        root.agentspaces.bind='127.0.0.1:'+LocalPorts.one()
        def founding=ai.badmonkey.agentspaces.peering.node.GroupFounding.found(
            ai.badmonkey.agentspaces.identity.PeerIdentity.generate(),'home',
            ai.badmonkey.agentspaces.api.ad.GroupAdvertisement.MembershipPolicy.OPEN,
            ai.badmonkey.agentspaces.api.space.ConflictStrategyType.LEASE_RACE,
            ai.badmonkey.agentspaces.api.ad.GroupAdvertisement.GossipParameters.defaults(),
            java.time.Instant.now(),java.time.Duration.ofDays(1))
        String document=Base64.encoder.encodeToString(ai.badmonkey.agentspaces.common.codec.CborCodec.defaultCodec().toBytes(founding))
        root.agentspaces.groups=[[name:'home','founding-document':document,spaces:[[name:'files'],[name:'notebook']]]]
        root
    }

    @Test void snippetsEscapeInputsAndNeverInferRemoteSchemas(){
        Map cell=SpaceSnippets.cell('filter',"home'\n",'data\\lane','demo.Item',["batch'": "x'\n",ignored:42])
        assertThat(cell.source).contains("group('home\\'\\n')", "space('data\\\\lane')", "Matchers.eq('x\\'\\n')")
        assertThat(cell.source).doesNotContain('ignored','take(','.write(')
        assertThat(cell.language).isEqualTo('groovy')
        assertThatThrownBy{SpaceSnippets.cell('read','home','data','Bad); System.exit(0)')}.hasMessageContaining('locally registered')
        Map setup=WorkspaceStore.block('code','Types','record Item(String value) {}');setup.role='setup'
        Map notebook=SpaceSnippets.notebook('home','data',[],[setup])
        assertThat(notebook.blocks[1].enabled).isFalse()
        assertThat(setup.enabled).isTrue()
        assertThat(notebook.blocks.last().source).contains('No matching local record type')
        assertThatThrownBy{PersonalWorkspaces.prepare(null,dir.resolve('absent'))}.hasMessageContaining('No personal workspace')
        assertThat(Files.exists(dir.resolve('absent'))).isFalse()
    }

    @Test void attachmentPreservesPolicyAndRefusesIncompletePolicies(){
        Map config=PeerConfiguration.defaults();config.agentspaces.security.profile='dev-local'
        config.agentspaces.content=[enabled:true,store:[backends:['file']]]
        Path source=dir.resolve('original.yaml');PeerConfiguration.save(source,config)
        Map row=[group:'shop',space:'remote',advertised:true,admission:'GROUP',replication:'FULL',strategy:'LEASE_RACE']
        Map result=SpaceNotebooks.configuration(source,row,dir)
        assertThat(result.agentspaces.groups[0].spaces*.name).contains('orders','remote')
        assertThat(result.agentspaces.content.store.backends).containsExactly('memory')
        assertThat(PeerConfiguration.load(source).agentspaces.content.store.backends).containsExactly('file')
        assertThat(PeerConfiguration.load(source).agentspaces.groups[0].spaces*.name).containsExactly('orders')
        assertThatThrownBy{SpaceNotebooks.configuration(source,row+[admission:'ALLOWLIST'],dir)}.hasMessageContaining('explicit admission')
        assertThatThrownBy{SpaceNotebooks.configuration(source,row+[replication:'TAG_SHARDED'],dir)}.hasMessageContaining('shard')
        assertThatThrownBy{SpaceNotebooks.configuration(source,row+[conflicting:true],dir)}.hasMessageContaining('disagree')
    }

    @Test @Timeout(120L) void loadsBeaconGroupDiscoversApplicationSpaceAndExecutesGeneratedCells(){
        def pws=new IsolatedSession(), app=new IsolatedSession(), console=new IsolatedSession(), browser=new IsolatedSession()
        try{
            Map root=pwsConfiguration()
            Path pwsYaml=dir.resolve('pws.yaml');PeerConfiguration.save(pwsYaml,root)
            pws.start(pwsYaml,'home').get(20,TimeUnit.SECONDS)
            Map beacon=WorkspaceStore.block('code','Beacon',SnippetFactory.beacon());beacon.role='worker'
            String url=run(pws,beacon) as String
            String base=url.substring(0,url.indexOf('/.well-known/'))
            Map found=PwsAddress.defaults([AGENTSPACES_PWS:base],dir)
            assertThat(found.error).isNull()
            Map loaded=PersonalWorkspaces.prepare(found,dir.resolve('loaded'))
            assertThat(loaded.document.blocks.every{it.kind=='markdown'}).isTrue()
            assertThat(PeerConfiguration.load(loaded.config).agentspaces.groups[0].join).startsWith('aspace://')
            console.start(loaded.config,'home').get(20,TimeUnit.SECONDS)
            Map appConfig=PwsAddress.configuration(PwsAddress.group(base))
            appConfig.agentspaces.groups[0].spaces=[[name:'application-data']]
            Path appYaml=dir.resolve('app.yaml');PeerConfiguration.save(appYaml,appConfig)
            app.start(appYaml,'home').get(20,TimeUnit.SECONDS)
            Map types=WorkspaceStore.block('code','Types','record WorkspaceItem(String value) {}');types.role='setup'
            run(app,types)
            Map row
            def observation=new RemoteObservation(console)
            ConsolePeerTest.until{
                row=observation.snapshot().groups[0].spaceCatalog.find{it.space=='application-data'}
                row!=null
            }
            assertThat(row.attached).isFalse()
            assertThat(row.advertised).isTrue()
            Map prepared=SpaceNotebooks.prepare(loaded.config,row,['WorkspaceItem'],[types],dir.resolve('browser'))
            browser.start(prepared.config,'home').get(20,TimeUnit.SECONDS)
            assertThat(browser.runtime.identity().peerId().value()).isNotEqualTo(console.runtime.identity().peerId().value())
            run(browser,types)
            ConsolePeerTest.until{new RemoteObservation(browser).snapshot().groups[0].members.size()>=2}
            run(app,WorkspaceStore.block('code','Write',"group('home').space('application-data').write(new WorkspaceItem('hello'), ai.badmonkey.agentspaces.api.space.Lease.of(java.time.Duration.ofMinutes(2)), [batch:'sample']); null"))
            def browsed=new RemoteObservation(browser)
            ConsolePeerTest.until{browsed.read('home','application-data',browser.schemas.resolve('WorkspaceItem')).entries.any{it.value.value=='hello'}}
            assertThat(run(browser,prepared.document.blocks.last())*.value).contains('hello')
            assertThat(run(browser,SpaceSnippets.cell('filter','home','application-data','WorkspaceItem',[batch:'sample']))*.value).contains('hello')
            assertThat(run(browser,SpaceSnippets.cell('metadata','home','application-data','WorkspaceItem'))).isNotNull()
            Map watch=SpaceSnippets.cell('watch','home','application-data','WorkspaceItem')
            run(browser,watch);assertThat(browser.scopes).containsKey(watch.id)
            browser.stopBlock(watch.id as String).get(10,TimeUnit.SECONDS)
            assertThat(browser.scopes).doesNotContainKey(watch.id)
            assertThat(observation.snapshot().groups[0].spaces).doesNotContain('application-data')
        }finally{browser.close();console.close();app.close();pws.close()}
    }
}
