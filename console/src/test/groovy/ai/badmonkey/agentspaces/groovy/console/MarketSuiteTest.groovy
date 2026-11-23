/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.nio.file.*
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*
class MarketSuiteTest {
    @Test @Timeout(170L) void fourClojurePeersComposeAssetModelAndWatchlistCards(){
        Path root=Files.createTempDirectory('market-test-')
        def ops=new IsolatedSession(),data=new IsolatedSession(),ml=new IsolatedSession(),report=new IsolatedSession()
        def doc={name->MarketNotebooks.document(name)}
        def value={session,source->session.evaluate(WorkspaceStore.block('code','Inspect',source)+[language:'clojure']).get(10,TimeUnit.SECONDS)}
        try{
            def config=MarketNotebooks.configurations(root)
            ops.start(config.operations,'market').get(15,TimeUnit.SECONDS)
            ops.runNotebook(doc('operations').blocks).get(20,TimeUnit.SECONDS)
            assertThat(value(ops,'(count observed-bars)') as int).isEqualTo(108)
            report.start(config.report,'market').get(15,TimeUnit.SECONDS)
            report.runNotebook(doc('report').blocks).get(20,TimeUnit.SECONDS)
            assertThat(report.lastResult[':status']).isEqualTo('not ready')
            data.start(config.data,'market').get(15,TimeUnit.SECONDS)
            ml.start(config.ml,'market').get(15,TimeUnit.SECONDS)
            ml.runNotebook(doc('ml').blocks).get(20,TimeUnit.SECONDS)
            assertThat(value(ml,'(nil? market-model)')).isEqualTo(true)
            data.evaluate(doc('data').blocks[1]).get(10,TimeUnit.SECONDS)
            ConsolePeerTest.until{value(data,'(count (.readAll (.space g "bars") (Template/of MarketProtocol$Bar) 200))')==108}
            data.runNotebook(doc('data').blocks).get(20,TimeUnit.SECONDS)
            assertThat(value(data,'(count feature-rows)') as int).isEqualTo(90)
            ConsolePeerTest.until{ml.evaluate(doc('ml').blocks[2]).get(5,TimeUnit.SECONDS);value(ml,'(count training-rows)')==90}
            doc('ml').blocks.drop(3).each{ml.evaluate(it).get(20,TimeUnit.SECONDS)}
            assertThat(value(ml,'(:trainingRows metrics)') as int).isEqualTo(60)
            assertThat(value(ml,'(:holdoutRows metrics)') as int).isEqualTo(30)
            assertThat(value(ml,'(:accuracy metrics)') as double).isBetween(0d,1d)
            assertThat(value(ml,'(count (.readAll (.space g "evaluation") (Template/of MarketProtocol$Evaluation) 200))') as int).isEqualTo(30)
            ConsolePeerTest.until{value(ops,'(boolean (MarketServices/findModel g))')==true}
            ops.evaluate(doc('operations').blocks.last()).get(10,TimeUnit.SECONDS)
            assertThat(ops.lastResult[':status']).isEqualTo('model replied')
            assertThat(ops.lastResult[':result'].model).isEqualTo(MarketServices.MODEL)
            assertThat(ops.lastResult[':result'].up).isIn(0,1)
            ml.evaluate(doc('ml').blocks[3]).get(20,TimeUnit.SECONDS)
            assertThat(value(ml,'(count (.readAll (.space g "evaluation") (Template/of MarketProtocol$Evaluation) 200))') as int).isEqualTo(30)
            def metrics=value(ml,'metrics')
            assertThat(metrics[':truePositive']+metrics[':trueNegative']+metrics[':falsePositive']+metrics[':falseNegative']).isEqualTo(30)
            ConsolePeerTest.until{report.evaluate(doc('report').blocks[2]).get(20,TimeUnit.SECONDS);value(report,'(count report-rows)')==3}
            def summary=value(report,'report-summary')
            assertThat(summary[':sourceRows']).isEqualTo(90)
            assertThat(summary[':symbols']).isEqualTo(3)
            assertThat(summary[':assetIssuer']).isNotEqualTo(summary[':modelIssuer'])
            assertThat(value(report,'(mapv :day report-rows)')).containsExactly(34,34,34)
            assertThat(value(report,'(mapv :symbol report-rows)')).containsExactly('ALFA','BRAV','CHAR')
            report.evaluate(doc('report').blocks[3]).get(10,TimeUnit.SECONDS)
            def published=report.evaluate(doc('report').blocks[4]).get(10,TimeUnit.SECONDS)
            String html=new URL(published.url).text
            Files.writeString(Path.of('target/market-card-report.html'),html)
            assertThat(html).contains('data:image/png;base64,')
            assertThat(html).contains('Coordinated market watchlist','ALFA','market-direction-cart','synthetic-market-features')
            ConsolePeerTest.until{ops.evaluate(WorkspaceStore.block('code','Discover report','group("market").discovery().find(ai.badmonkey.agentspaces.api.ad.AppCard){it.name()=="market-watchlist"}.size()')).get(5,TimeUnit.SECONDS)>0}
            WorkspaceStore.JSON.writeValue(new File('target/market-report-validation.json'),[summary:summary,publication:published])
            SuiteWorkflowChecks.run('market',config.workflow)
            WorkspaceStore.JSON.writeValue(new File('target/market-validation.json'),[metrics:metrics,prediction:ops.lastResult])
        }finally{report.close();ml.close();data.close();ops.close();Files.walk(root).withCloseable{it.sorted(Comparator.reverseOrder()).forEach{Files.deleteIfExists(it)}}}
    }
}
