/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import java.nio.file.*
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*

class ReadinessSuiteTest {
    @Test void discoveryWaitHandlesLatePublicationTimeoutAndInterruption(){
        int attempts=0
        assertThat(ReadinessExamples.awaitAvailable('test provider',java.time.Duration.ofSeconds(1)){++attempts==3?'ready':null}).isEqualTo('ready')
        assertThat(attempts).isEqualTo(3)
        assertThatThrownBy{ReadinessExamples.awaitAvailable('AssetCard; run Data',java.time.Duration.ofMillis(30)){null}}.hasMessageContaining('Timed out').hasMessageContaining('run Data')
        try{
            Thread.currentThread().interrupt()
            assertThatThrownBy{ReadinessExamples.awaitAvailable('test provider',java.time.Duration.ofSeconds(1)){null}}.isInstanceOf(InterruptedException)
        }finally{Thread.interrupted()}
    }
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
        ['operations','data','ml','report'].each{assertThat(ReadinessNotebooks.document(it).blocks).isNotEmpty()}
    }
    @Test @Timeout(150L)
    void fourSeparatePeersComposeAssetModelAndReportCards(){
        def ops=new IsolatedSession();def data=new IsolatedSession();def ml=new IsolatedSession();def report=new IsolatedSession()
        Path dir=Files.createTempDirectory('readiness-it-')
        try{
            def configs=ReadinessNotebooks.configurations(dir)
            ops.start(configs.operations,'readiness').get(15,TimeUnit.SECONDS)
            ops.runNotebook(ReadinessNotebooks.document('operations').blocks).get(20,TimeUnit.SECONDS)
            assertThat(ops.schemas.names()).contains('ai.badmonkey.agentspaces.groovy.console.readiness.ReadinessProtocol$Shipment')
            report.start(configs.report,'readiness').get(15,TimeUnit.SECONDS)
            def reportDocument=ReadinessNotebooks.document('report')
            report.runNotebook(reportDocument.blocks).get(20,TimeUnit.SECONDS)
            assertThat(report.lastResult.status).isEqualTo('not ready')
            data.start(configs.data,'readiness').get(15,TimeUnit.SECONDS)
            ConsolePeerTest.until{data.evaluate(WorkspaceStore.block('code','Count','group("readiness").space("shipments").all(ai.badmonkey.agentspaces.groovy.console.readiness.ReadinessProtocol.Shipment,limit:200).size()')).get(5,TimeUnit.SECONDS)==32}
            ml.start(configs.ml,'readiness').get(15,TimeUnit.SECONDS)
            def mlDocument=ReadinessNotebooks.document('ml')
            ml.runNotebook(mlDocument.blocks).get(20,TimeUnit.SECONDS)
            assertThat(ml.lastResult.status).isEqualTo('not ready')
            assertThat(ml.evaluate(WorkspaceStore.block('code','No stale input','trainingRows == null && readinessModel == null'))
                .get(5,TimeUnit.SECONDS)).isEqualTo(true)
            data.runNotebook(ReadinessNotebooks.document('data').blocks).get(25,TimeUnit.SECONDS)
            ConsolePeerTest.until{
                ml.evaluate(mlDocument.blocks[2]).get(5,TimeUnit.SECONDS).status=='ready'
            }
            ml.runNotebook(mlDocument.blocks).get(25,TimeUnit.SECONDS)
            ConsolePeerTest.until{ops.evaluate(WorkspaceStore.block('code','Discover','group("readiness").discovery().find(ai.badmonkey.agentspaces.api.ad.ModelCard){it.name()=="readiness-cart"}.size()')).get(5,TimeUnit.SECONDS)>0}
            assertThat(ops.evaluate(WorkspaceStore.block('code','Model engine','group("readiness").discovery().find(ai.badmonkey.agentspaces.api.ad.ModelCard){it.name()=="readiness-cart"}.find().engine()')).get(5,TimeUnit.SECONDS)).isEqualTo('tribuo')
            def clients=ReadinessNotebooks.document('operations').blocks.findAll{it.kind=='code'&&!it.enabled}
            clients.each{block->ops.evaluate(block).get(15,TimeUnit.SECONDS)}
            assertThat(ops.lastResult.model).isEqualTo('readiness-cart')
            assertThat(ops.lastResult.late).isIn(0,1)
            def metrics=ml.evaluate(WorkspaceStore.block('code','Metrics','readinessMetrics')).get(5,TimeUnit.SECONDS)
            assertThat(metrics.trainingRows).isEqualTo(24);assertThat(metrics.holdoutRows).isEqualTo(8)
            assertThat(metrics.holdoutAccuracy as double).isBetween(0d,1d)
            assertThat(metrics.truePositive + metrics.trueNegative + metrics.falsePositive + metrics.falseNegative).isEqualTo(8)
            assertThat(metrics.atRiskSupport as int).isGreaterThan(0)
            assertThat(metrics.readySupport as int).isGreaterThan(0)
            assertThat(metrics.majorityBaselineAccuracy as double).isLessThan(1d)
            def evaluationType=ml.schemas.resolve('ai.badmonkey.agentspaces.groovy.console.readiness.ReadinessProtocol$EvaluationResult')
            def reports=new RemoteObservation(ml).read('readiness','model-evaluation',evaluationType).entries
            assertThat(reports).hasSize(8)
            assertThat(reports*.value*.shipmentId.toSet()).hasSize(8)
            assertThat(reports.count{it.value.correct}).isEqualTo(metrics.truePositive + metrics.trueNegative)
            // Rerunning training replaces this model's previous report instead of duplicating it.
            ml.evaluate(mlDocument.blocks[3]).get(10,TimeUnit.SECONDS)
            assertThat(new RemoteObservation(ml).read('readiness','model-evaluation',evaluationType).entries).hasSize(8)
            Map chart=ml.evaluate(mlDocument.blocks.find{it.title.startsWith('XChart')}).get(10,TimeUnit.SECONDS)
            assertThat(chart.x).hasSize(4);assertThat(chart.y.sum() as double).isEqualTo(8d)
            assertThat(chart.yMin).isEqualTo(0);assertThat(chart.yMax).isEqualTo(8)
            assertThat(javax.imageio.ImageIO.read(new ByteArrayInputStream(NotebookCharts.png(chart))).width).isEqualTo(760)
            WorkspaceStore.JSON.writeValue(new File('target/readiness-validation.json'),[metrics:metrics,prediction:ops.lastResult])
            // A fourth JVM has neither training variables nor local copied asset data.
            ConsolePeerTest.until{report.evaluate(reportDocument.blocks[2]).get(35,TimeUnit.SECONDS).status=='ready'}
            def summary=report.evaluate(WorkspaceStore.block('code','Inspect report','reportSummary')).get(5,TimeUnit.SECONDS)
            assertThat(summary.sourceRows).isEqualTo(32)
            assertThat(summary.reviewed).isEqualTo(8)
            assertThat(summary.assetIssuer).isNotEqualTo(summary.modelIssuer)
            assertThat(summary.modelVersion).isEqualTo(ReadinessExamples.VERSION)
            assertThat(summary.elapsedMs as double).isGreaterThan(0d)
            def reportChart=report.evaluate(reportDocument.blocks[3]).get(10,TimeUnit.SECONDS)
            assertThat(reportChart.y.sum() as int).isEqualTo(8)
            def published=report.evaluate(reportDocument.blocks[4]).get(10,TimeUnit.SECONDS)
            String html=new URL(published.url).text
            Files.writeString(Path.of('target/readiness-card-report.html'),html)
            assertThat(html).contains('data:image/png;base64,')
            assertThat(html).contains('Readiness dispatch brief','S0','readiness-cart','logistics-readiness')
            ConsolePeerTest.until{ops.evaluate(WorkspaceStore.block('code','Discover report','group("readiness").discovery().find(ai.badmonkey.agentspaces.api.ad.AppCard){it.name()=="readiness-dispatch-brief"}.size()')).get(5,TimeUnit.SECONDS)>0}
            WorkspaceStore.JSON.writeValue(new File('target/readiness-report-validation.json'),[summary:summary,publication:published])
            SuiteWorkflowChecks.run('readiness',configs.workflow)
            def service=ReadinessNotebooks.document('ml').blocks.find{it.role=='publish'}
            ml.stopBlock(service.id).get(6,TimeUnit.SECONDS)
            assertThat(ml.scopes).doesNotContainKey(service.id)
        }finally{report.close();ml.close();data.close();ops.close();dir.toFile().deleteDir()}
    }
}
