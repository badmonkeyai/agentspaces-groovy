package ai.badmonkey.agentspaces.groovy.console
import ai.badmonkey.agentspaces.api.ad.*
import ai.badmonkey.agentspaces.common.id.*
import ai.badmonkey.agentspaces.groovy.workflow.WorkflowContext
import java.time.*
import org.junit.jupiter.api.Test
import static org.assertj.core.api.Assertions.*
class PlatformCardResolutionTest {
    @Test @org.junit.jupiter.api.Timeout(50L) void ordinaryPlatformProviderIsCallableThroughDefaultDataSpace(){
        def dir=java.nio.file.Files.createTempDirectory('platform-provider-')
        def owner=new SessionKernel(),reader=new SessionKernel();def connector
        try{
            def fixture=new ConsolePeerTest(temp:dir);int port=LocalPorts.one()
            def config={String name,int bind,int seed->def path=fixture.config(name,bind,seed);java.nio.file.Files.writeString(path,java.nio.file.Files.readString(path)+'        - name: data\n          settle-window-millis: 100\n');path}
            owner.start(config('owner',port,0),'shop').get(15,java.util.concurrent.TimeUnit.SECONDS)
            reader.start(config('reader',LocalPorts.one(),port),'shop').get(15,java.util.concurrent.TimeUnit.SECONDS)
            def host=owner.runtime.context('shop').group()
            def provider=[describeAssets:{g,issuer,now->[new AssetCard('plain',issuer,g,now,Duration.ofMinutes(1),'plain-tool','uri','Platform-style tool','mcp:tool:plain','PT1M',[:],[mode:'invoke','invoke-ops':'call','input-schema':'{}'])]},
              query:{a,p->ai.badmonkey.agentspaces.connect.AssetProvider.QueryResult.failed('not-readable')},
              invoke:{a,op,p,id,requester,signer=null,attestingKey=null->def args=ai.badmonkey.agentspaces.cards.AssetCalls.decode(['input-schema':'{}'],p);ai.badmonkey.agentspaces.connect.AssetProvider.InvokeResult.of([value:args.values().value.toString()])}] as ai.badmonkey.agentspaces.connect.AssetProvider
            connector=new ai.badmonkey.agentspaces.connect.ConnectorRuntime(host.space('data'),host.discovery(),host.identity(),'plain-provider',provider,host.id(),host.clock(),Duration.ofSeconds(30));connector.start()
            def ctx=new WorkflowContext(reader.runtime.context('shop').group(),[tool:[logicalName:'plain-tool',protocol:'aspace:cap/asset-invoke',operation:'call']])
            ConsolePeerTest.until{try{ctx.resolve('tool')!=null}catch(IllegalStateException e){false}}
            assertThat(ctx.invoke('tool','call',[value:4])).containsEntry('value','4')
        }finally{connector?.close();reader.close();owner.close();dir.toFile().deleteDir()}
    }

    @Test void platformCardMetadataResolvesWithoutConsoleProtocolOrSpace(){
        def gid=new GroupId('group'),pid=new PeerId('issuer')
        [[mode:'invoke','invoke-ops':'call'],[mode:'read-only',query:'aspace:cap/data-query']].each{access->
            def card=new AssetCard('id',pid,gid,Instant.now(),Duration.ofMinutes(1),'remote','uri','test','query:test','PT1M',[:],access)
            def discovery=new Expando(find:{Class type,java.util.function.Predicate p->[card].findAll{p.test(it)}})
            def group=new Expando(id:{gid},discovery:{discovery})
            Map dep=[logicalName:'remote',protocol:access.mode=='invoke'?'aspace:cap/asset-invoke':'aspace:cap/data-query']
            if(access.mode=='invoke')dep.operation='call'
            assertThat(new WorkflowContext(group,[remote:dep]).resolve('remote')).isSameAs(card)
            dep.issuer='other'
            assertThatThrownBy{new WorkflowContext(group,[remote:dep]).resolve('remote')}.hasMessageContaining('found 0')
        }
    }
}
