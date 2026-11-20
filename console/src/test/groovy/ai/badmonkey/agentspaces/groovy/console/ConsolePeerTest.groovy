/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import ai.badmonkey.agentspaces.runtime.FleetRuntime
import ai.badmonkey.agentspaces.runtime.PropertiesLoader
import ai.badmonkey.agentspaces.api.space.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.io.TempDir
import java.nio.file.*
import java.time.Duration
import java.util.concurrent.*
import static org.assertj.core.api.Assertions.*

class ConsolePeerTest {
    @TempDir Path temp
    static int port(){new ServerSocket(0).withCloseable{it.localPort}}
    Path config(String name,int port,int seed=0) {
        Path path=temp.resolve(name+'.yaml')
        Files.writeString(path,"""agentspaces:
  bind: 127.0.0.1:$port
  tick-millis: 100
  security:
    profile: dev-local
  groups:
    - name: shop
      founding: groovy-console-test-v1
      ${seed ? "seeds: ['127.0.0.1:$seed']" : ''}
      spaces:
        - name: orders
          settle-window-millis: 100
""")
        path
    }
    static void until(Closure condition) {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(20)
        while(System.nanoTime()<deadline){if(condition())return;Thread.sleep(50)}
        assertThat(condition()).isTrue()
    }
    @Test @Timeout(60L) void typedComposerAndJavaPeerExchangeOverTcp() {
        int seedPort=port();def kernel=new SessionKernel();FleetRuntime javaPeer=null;ObservationAdapter obs=null
        try {
            kernel.start(config('console',seedPort),'shop').get(15,TimeUnit.SECONDS)
            kernel.evaluate(WorkspaceStore.block('code','Types','package shop\nrecord Order(String orderId, String item) {}\nrecord Shipment(String orderId, String item, String by) {}')).get(15,TimeUnit.SECONDS)
            obs=new ObservationAdapter(kernel.runtime,10)
            Class shipment=kernel.schemas.resolve('shop.Shipment');Class order=kernel.schemas.resolve('shop.Order')
            obs.watch('shop','orders',shipment)
            javaPeer=FleetRuntime.start(PropertiesLoader.yaml(config('java',port(),seedPort)))
            javaPeer.bind(new shop.JavaFulfiller())
            until{kernel.runtime.context('shop').group().runtime().membership().allMembers().any { it.id() == javaPeer.identity().peerId() }}
            def workbench=new MessageWorkbench(kernel,obs)
            Map draft=workbench.draft('shop','orders','shop.Order','{"orderId":"o-1","item":"kite"}')
            Map accepted=workbench.submit(draft)
            assertThat(accepted.kind).isEqualTo('LOCAL_ACCEPTED')
            assertThatThrownBy{workbench.submit(draft)}.hasMessageContaining('already submitted')
            until{!kernel.runtime.context('shop').group().space('orders').readAll(Template.of(shipment),10).empty}
            Map read=obs.read('shop','orders',shipment)
            assertThat(read.entries).hasSize(1)
            assertThat(read.entries[0].value.by()).isEqualTo('java')
            assertThat(obs.snapshot().groups[0].members.size()).isGreaterThanOrEqualTo(1)
            assertThat(obs.traffic()).isNotNull()
            assertThat(obs.content()).isNotNull()
            assertThat(obs.events().events*.kind).contains('LOCAL_ACCEPTED','WRITTEN')
            // UI refresh and non-destructive browsing never submit another operation.
            20.times{obs.read('shop','orders',shipment)}
            assertThat(obs.events().events.count{it.kind=='LOCAL_ACCEPTED'}).isEqualTo(1)
            20.times{obs.record([kind:'TEST'])}
            assertThat(obs.events().events).hasSize(10)
            assertThat(obs.events().dropped).isGreaterThan(0L)
        }finally{obs?.close();javaPeer?.close();kernel.close()}
    }
    @Test @Timeout(45L) void managedWorkerReplacementAndLateJoinHaveNoConsoleResend() {
        def producer=new SessionKernel();def late=new SessionKernel();ObservationAdapter obs=null
        try{
            int p=port();producer.start(config('a',p),'shop').get(15,TimeUnit.SECONDS)
            String types='package shop\nrecord Order(String orderId, String item) {}\nrecord Shipment(String orderId, String item, String by) {}'
            producer.evaluate(WorkspaceStore.block('code','Types',types)).get(10,TimeUnit.SECONDS)
            obs=new ObservationAdapter(producer.runtime)
            def workbench=new MessageWorkbench(producer,obs)
            workbench.submit(workbench.draft('shop','orders','shop.Order','{"orderId":"late","item":"kite"}'))
            assertThat(obs.read('shop','orders',producer.schemas.resolve('shop.Order')).entries).hasSize(1)
            // Missing remote copy is normal; the editor remains usable.
            assertThat(producer.evaluate(WorkspaceStore.block('code','Offline edit','42')).get(10,TimeUnit.SECONDS)).isEqualTo(42)
            late.start(config('late',port(),p),'shop').get(15,TimeUnit.SECONDS)
            late.evaluate(WorkspaceStore.block('code','Types',types)).get(10,TimeUnit.SECONDS)
            Map worker=WorkspaceStore.block('code','Worker',"""import shop.Order
import shop.Shipment
bind agent('fulfiller') {
    take(Order, space: 'orders', lease: '30s', returns: Shipment) { Order o -> new Shipment(o.orderId(), o.item(), 'groovy') }
}
""")
            late.evaluate(worker).get(10,TimeUnit.SECONDS)
            Class shipment=producer.schemas.resolve('shop.Shipment')
            until{!producer.runtime.context('shop').group().space('orders').readAll(Template.of(shipment),10).empty}
            late.evaluate(worker).get(10,TimeUnit.SECONDS)
            assertThat(late.scopes).hasSize(2) // Types scope plus one live worker scope.
            late.stopBlock(worker.id).get(10,TimeUnit.SECONDS)
            assertThat(late.scopes.containsKey(worker.id)).isFalse()
            assertThat(obs.events().events.count{it.kind=='LOCAL_ACCEPTED'}).isEqualTo(1)
        }finally{obs?.close();late.close();producer.close()}
    }
    @Test @Timeout(45L) void exportedProducerRunsUnderTheNormalGroovyCli() {
        def peer=FleetRuntime.start(PropertiesLoader.yaml(config('worker',port())))
        try {
            peer.bind(new shop.JavaFulfiller())
            int seedPort=peer.properties().bind.tokenize(':').last().toInteger()
            Path yaml=config('export',port(),seedPort)
            Map doc=WorkspaceStore.empty()
            doc.blocks=[
                WorkspaceStore.block('code','Types','package shop\nrecord Order(String orderId, String item) {}\nrecord Shipment(String orderId, String item, String by) {}'),
                WorkspaceStore.block('code','Send',"""package shop
// Wait for membership rather than dropping a producer before replication.
long until = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10)
while (group('shop').runtime().membership().allMembers().empty && System.nanoTime() < until) Thread.sleep(50)
group('shop').space('orders').write(new Order('exported', 'kite'), ai.badmonkey.agentspaces.api.space.Lease.of(Duration.ofSeconds(60)))
println group('shop').space('orders').read(Template.of(Shipment), Duration.ofSeconds(15)).orElseThrow()
""")]
            Map exported=new ScriptExporter().export(doc)
            Path script=temp.resolve('application.groovy');Files.writeString(script,exported.source as String)
            String cp=System.getProperty('java.class.path')
            Path log=temp.resolve('export.log')
            Process process=new ProcessBuilder(Path.of(System.getProperty('java.home'),'bin','java').toString(),'-cp',cp,'groovy.ui.GroovyMain',script.toString(),yaml.toString()).redirectErrorStream(true).redirectOutput(log.toFile()).start()
            if(!process.waitFor(25,TimeUnit.SECONDS)){process.destroyForcibly();throw new AssertionError('Export timed out: '+Files.readString(log))}
            assertThat(process.exitValue()).withFailMessage(Files.readString(log)).isZero()
            assertThat(Files.readString(log)).contains('exported','kite','java')
        }finally{peer.close()}
    }

}
