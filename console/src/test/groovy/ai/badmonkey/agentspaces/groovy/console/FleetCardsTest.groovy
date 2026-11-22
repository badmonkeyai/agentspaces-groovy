/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import java.nio.file.*
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*
class FleetCardsTest {
    @Test void observerSeesRemoteCardsAndBindingsWithoutRegisteringWireTypes(){
        Path directory=Files.createTempDirectory('fleet-cards-')
        def owner=new SessionKernel(),reader=new SessionKernel()
        try{
            def fixture=new ConsolePeerTest(temp:directory);int port=LocalPorts.one()
            owner.start(fixture.config('owner',port),'shop').get(10,TimeUnit.SECONDS)
            reader.start(fixture.config('reader',LocalPorts.one(),port),'shop').get(10,TimeUnit.SECONDS)
            owner.evaluate(WorkspaceStore.block('code','Publish',"console.publishAsset([name:'remote-data',group:'shop',space:'orders',shape:'row.v1',snapshot:[[value:42]]])")+[role:'publish']).get(15,TimeUnit.SECONDS)
            def observations=new ObservationAdapter(reader.runtime)
            try{
                Map snapshot
                ConsolePeerTest.until{snapshot=observations.snapshot();snapshot.groups[0].cards.any{it.kind=='asset'&&it.title=='remote-data'}}
                Map card=snapshot.groups[0].cards.find{it.kind=='asset'}
                assertThat(card.spaces).contains('orders')
                assertThat(card.card.access.requestType).endsWith('DatasetQuery')
                assertThat(card.issuer).isEqualTo(owner.runtime.identity().peerId().value())
                assertThat(reader.schemas.names()).isEmpty()
                assertThat(snapshot.groups[0].cards*.kind).contains('agent')
            }finally{observations.close()}
        }finally{reader.close();owner.close();Files.walk(directory).withCloseable{it.sorted(Comparator.reverseOrder()).forEach{Files.deleteIfExists(it)}}}
    }
}
