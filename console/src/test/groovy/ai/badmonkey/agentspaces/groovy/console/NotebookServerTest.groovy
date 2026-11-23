/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.nio.file.*
import java.util.concurrent.TimeUnit
import java.time.Duration
import ai.badmonkey.agentspaces.api.ad.AssetCard
import ai.badmonkey.agentspaces.groovy.console.publication.PublicationProtocol.*
import static org.assertj.core.api.Assertions.*
class NotebookServerTest {
    @Test @Timeout(60L) void launcherServesTheNotebookWithoutADesktopAndAnswersAnotherPeer(){
        Path directory=Files.createTempDirectory('headless-publication-')
        def fixture=new ConsolePeerTest(temp:directory)
        int port=LocalPorts.one();Path config=fixture.config('server',port)
        Map doc=WorkspaceStore.empty();doc.session=[defaultGroup:'shop',configRef:'server.yaml']
        doc.blocks=[WorkspaceStore.block('code','Publish asset',"console.publishAsset { name 'served'; group 'shop'; space 'orders'; shape 'demo.v1'; snapshot([[value:42]]) }")+[role:'publish']]
        Path file=directory.resolve('served.agconsole.json');new WorkspaceStore().save(file,doc)
        Path log=directory.resolve('server.log')
        Process process
        def reader=new SessionKernel()
        try{
            process=new ProcessBuilder(Path.of(System.getProperty('java.home'),'bin','java').toString(),'-Djava.awt.headless=true','-cp',System.getProperty('java.class.path'),FleetConsoleLauncher.name,'--serve',file.toString()).redirectErrorStream(true).redirectOutput(log.toFile()).start()
            ConsolePeerTest.until{if(!process.alive)throw new AssertionError(Files.readString(log));Files.exists(log)&&Files.readString(log).contains('PUBLICATIONS ')}
            assertThat(process.alive).withFailMessage(Files.readString(log)).isTrue()
            reader.start(fixture.config('reader',LocalPorts.one(),port),'shop').get(15,TimeUnit.SECONDS)
            def group=reader.runtime.context('shop').group();AssetCard card
            ConsolePeerTest.until{card=group.discovery().find(AssetCard,{it.asset()=='served'} as java.util.function.Predicate).find();card!=null}
            def reply=NotebookPublications.request(group,card,new DatasetQuery(UUID.randomUUID().toString(),'served'),DatasetReply,Duration.ofSeconds(3)).orElseThrow()
            assertThat(reply.rowsJson()).contains('42')
        }finally{reader.close();if(process){process.destroy();if(!process.waitFor(10,TimeUnit.SECONDS))process.destroyForcibly()};Files.walk(directory).withCloseable{it.sorted(Comparator.reverseOrder()).forEach{Files.deleteIfExists(it)}}}
    }
    @Test @Timeout(100L) void marketProjectServesItsAssetModelAndReportInTabOrder(){
        Path directory=Files.createTempDirectory('served-market-')
        def server=new NotebookServer()
        try{
            Map configs=MarketNotebooks.configurations(directory)
            Map project=[projectVersion:1,workspaceLocation:'.',files:[],notebooks:['operations','data','ml','report'].collect{name->[document:MarketNotebooks.document(name),configuration:PeerConfiguration.load(configs[name] as Path)]}]
            Path manifest=directory.resolve('project.json');ConsoleProject.write(manifest,project)
            Map loaded=ProjectActions.prepare(manifest)
            loaded.entries.each{entry->server.run(entry.document as Map,entry.config as Path,false)}
            assertThat(server.publications().findAll{it.state=='active'}*.kind).containsExactlyInAnyOrder('asset','model','asset','app')
        }finally{server.close();Files.walk(directory).withCloseable{it.sorted(Comparator.reverseOrder()).forEach{Files.deleteIfExists(it)}}}
    }

}
