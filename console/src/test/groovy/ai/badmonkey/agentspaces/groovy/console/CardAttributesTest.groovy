/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*
class CardAttributesTest {
    Map publish(String source){WorkspaceStore.block('code','Publish attributes',source)+[role:'publish']}
    @Test @Timeout(50L) void publishersKeepDeclaredAttributesAndDeriveProviderOwnedValues(){
        def kernel=new SessionKernel()
        try{
            kernel.start(NotebookTemplates.localConfiguration(),'shop').get(15,TimeUnit.SECONDS)
            def model=kernel.evaluate(publish('''import ai.badmonkey.agentspaces.groovy.console.market.MarketProtocol.*
console.publishModel([name:'classifier',group:'shop',version:'2',space:'orders',requestType:PredictionRequest,responseType:PredictionResult,
 tasks:['classify'],modality:'tabular',licence:'Apache-2.0',engine:'tribuo',
 limits:[batch:'8'],provenance:[upstream:'synthetic',weightHash:'sha256:demo'],evals:[accuracy:'0.7'],
 costHints:[latencyMs:12],residency:[sites:'local'],predict:{r->new PredictionResult(r.requestId(),'classifier',1,'UP')}])''')).get(15,TimeUnit.SECONDS)
            assertThat(model.card.limits.batch).isEqualTo('8')
            assertThat(model.card.limits.requestType).endsWith('PredictionRequest')
            assertThat(model.card.provenance.weightHash).isEqualTo('sha256:demo')
            assertThat(model.card.evals.accuracy).isEqualTo('0.7')
            assertThat(model.card.costHints.latencyMs).isEqualTo('12')
            assertThat(model.card.residency.sites).isEqualTo('local')
            assertThat(model.card.servers).hasSize(1)
            def asset=kernel.evaluate(publish("console.publishAsset([name:'data',group:'shop',space:'orders',shape:'rows',snapshot:[[value:1]],uri:'demo://data',costHints:[size:'small'],access:[classification:'synthetic']])")).get(15,TimeUnit.SECONDS)
            assertThat(asset.card.uri).isEqualTo('demo://data')
            assertThat(asset.card.costHints.size).isEqualTo('small')
            assertThat(asset.card.access.classification).isEqualTo('synthetic')
            def app=kernel.evaluate(publish("console.publishApp([name:'brief',group:'shop',html:'<h1>Brief</h1>',owner:'analytics',pkg:'demo-report',origin:[system:'notebook',ref:'brief',version:'2',attrs:['notebook.source':'synthetic']]])")).get(15,TimeUnit.SECONDS)
            assertThat(app.card.owner).isEqualTo('analytics')
            assertThat(app.card.pkg).isEqualTo('demo-report')
            assertThat(app.card.origin.attrs['notebook.source']).isEqualTo('synthetic')
            assertThat(app.card.host.url).isEqualTo(app.url)
            assertThat(app.card.host.signOn).isEqualTo('none')
            assertThat(app.card.host.status).isEqualTo('serving')
            assertThat(app.locallyObserved).isEqualTo(true)
            assertThat(app.admission as String).contains('Not asserted')
            assertThat(app.cardExpiresAt as String).isNotBlank()
            ["console.publishApp([name:'bad',group:'shop',html:'x',reads:['shop/orders']])",
             "console.publishAsset([name:'bad',group:'shop',space:'orders',shape:'rows',snapshot:[],access:[space:'elsewhere']])",
             "console.publishAsset([name:'bad',group:'shop',space:'orders',shape:'rows',snapshot:[],issuer:'someone'])"].each{source->
                assertThatThrownBy{kernel.evaluate(publish(source)).get(10,TimeUnit.SECONDS)}.isInstanceOf(Exception)
            }
        }finally{kernel.close()}
    }
}
