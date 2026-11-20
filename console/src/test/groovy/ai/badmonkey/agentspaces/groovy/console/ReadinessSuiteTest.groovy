/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import java.nio.file.*
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*

class ReadinessSuiteTest {
    @Test void defaultMlRuntimeUsesTribuoAndExcludesSmile(){
        assertThat(org.tribuo.classification.dtree.CARTClassificationTrainer.protectionDomain.codeSource.location.toString()).contains('tribuo-classification-tree-4.3.2')
        assertThatThrownBy{Class.forName('smile.classification.KNN')}.isInstanceOf(ClassNotFoundException)
    }

    @Test void librariesMergeAndQueryAndXchartActuallyRun(){
        def rows=ReadinessExamples.merge(ReadinessExamples.sample())
        assertThat(rows).hasSize(32);assertThat(rows*.shipment_id.toSet()).hasSize(32)
        assertThat(ReadinessExamples.sql(rows,'select count(*) as n from shipments')[0].n as int).isEqualTo(32)
        Map spec=NotebookCharts.plot('bar','Readiness',['Ready','Late'],[20,12]);spec.renderer='xchart'
        assertThat(javax.imageio.ImageIO.read(new ByteArrayInputStream(NotebookCharts.png(spec))).width).isEqualTo(760)
        ['operations','data','ml'].each{assertThat(ReadinessNotebooks.document(it).blocks).isNotEmpty()}
    }
    @Test @Timeout(100L)
    void threeSeparatePeersDiscoverQueryAndUseTheActualTribuoModel(){
        def ops=new IsolatedSession();def data=new IsolatedSession();def ml=new IsolatedSession()
        Path dir=Files.createTempDirectory('readiness-it-')
        try{
            def configs=ReadinessNotebooks.configurations(dir)
            ops.start(configs.operations,'readiness').get(15,TimeUnit.SECONDS)
            ops.runNotebook(ReadinessNotebooks.document('operations').blocks).get(20,TimeUnit.SECONDS)
            assertThat(ops.schemas.names()).contains('ai.badmonkey.agentspaces.groovy.console.readiness.ReadinessProtocol$Shipment')
            data.start(configs.data,'readiness').get(15,TimeUnit.SECONDS)
            ConsolePeerTest.until{data.evaluate(WorkspaceStore.block('code','Count','group("readiness").space("shipments").all(ai.badmonkey.agentspaces.groovy.console.readiness.ReadinessProtocol.Shipment,limit:200).size()')).get(5,TimeUnit.SECONDS)==32}
            data.runNotebook(ReadinessNotebooks.document('data').blocks).get(25,TimeUnit.SECONDS)
            ml.start(configs.ml,'readiness').get(15,TimeUnit.SECONDS)
            ConsolePeerTest.until{ml.evaluate(WorkspaceStore.block('code','Discover','group("readiness").discovery().find(ai.badmonkey.agentspaces.api.ad.AssetCard){it.asset()=="logistics-readiness"}.size()')).get(5,TimeUnit.SECONDS)>0}
            ml.runNotebook(ReadinessNotebooks.document('ml').blocks).get(25,TimeUnit.SECONDS)
            ConsolePeerTest.until{ops.evaluate(WorkspaceStore.block('code','Discover','group("readiness").discovery().find(ai.badmonkey.agentspaces.api.ad.ModelCard){it.name()=="readiness-cart"}.size()')).get(5,TimeUnit.SECONDS)>0}
            assertThat(ops.evaluate(WorkspaceStore.block('code','Model engine','group("readiness").discovery().find(ai.badmonkey.agentspaces.api.ad.ModelCard){it.name()=="readiness-cart"}.find().engine()')).get(5,TimeUnit.SECONDS)).isEqualTo('tribuo')
            def clients=ReadinessNotebooks.document('operations').blocks.findAll{it.kind=='code'&&!it.enabled}
            clients.each{block->ops.evaluate(block).get(15,TimeUnit.SECONDS)}
            assertThat(ops.lastResult.model).isEqualTo('readiness-cart')
            assertThat(ops.lastResult.late).isIn(0,1)
            def metrics=ml.evaluate(WorkspaceStore.block('code','Metrics','readinessMetrics')).get(5,TimeUnit.SECONDS)
            assertThat(metrics.trainingRows).isEqualTo(24);assertThat(metrics.holdoutRows).isEqualTo(8)
            assertThat(metrics.holdoutAccuracy as double).isBetween(0d,1d)
            WorkspaceStore.JSON.writeValue(new File('target/readiness-validation.json'),[metrics:metrics,prediction:ops.lastResult])
            def service=ReadinessNotebooks.document('ml').blocks.find{it.role=='worker'}
            ml.stopBlock(service.id).get(6,TimeUnit.SECONDS)
            assertThat(ml.scopes).doesNotContainKey(service.id)
        }finally{ml.close();data.close();ops.close();dir.toFile().deleteDir()}
    }
}
