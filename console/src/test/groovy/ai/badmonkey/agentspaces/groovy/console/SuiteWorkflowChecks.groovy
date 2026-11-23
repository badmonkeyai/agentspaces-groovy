/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*
class SuiteWorkflowChecks {
    static void run(String suite,java.nio.file.Path config){
        def session=new IsolatedSession()
        try{
            Map doc=suite=='readiness'?ReadinessNotebooks.document('workflow'):MarketNotebooks.document('workflow')
            assertThat(doc.layout.workflowDesigner).isEqualTo(SuiteWorkflows.design(suite).tap{g->g.nodes.find{it.id=='validate'}.config.logicalName=g.id+'-validate'})
            session.start(config,suite).get(15,TimeUnit.SECONDS)
            session.runNotebook(doc.blocks.findAll{it.kind=='code'&&it.title!='Submit sample input'}).get(25,TimeUnit.SECONDS)
            Map client=new LinkedHashMap(doc.blocks.last())
            if(suite=='readiness')client.source+='\ndef proof = submission.await(N_predict, timeout:"5s")\nif (!proof.present) return [status:"waiting"]\n[key:proof.get().key(), value:proof.get().value(), json:proof.get().rowsJson()]\n'
            else client.source='(let [result (do '+client.source+')] (if (instance? java.util.Optional result) (if (.isPresent result) {"key" (.key (.get result)) "value" (.value (.get result)) "json" (.rowsJson (.get result))} {"status" "waiting"}) result))'
            Map result
            ConsolePeerTest.until{result=session.evaluate(client).get(20,TimeUnit.SECONDS) as Map;result.key!=null}
            assertThat(result.key).isEqualTo(suite=='readiness'?'S0':'ALFA')
            assertThat(result.value as double).isIn(0d,1d)
            assertThat(result.json).contains(suite=='readiness'?'readiness-cart':'market-direction-cart','label')
            assertThat(session.metadata.publications.findAll{it.kind=='agent'&&it.state=='active'}).hasSize(1)
            assertThat(session.metadata.publications.findAll{it.catalogType=='validate'&&it.state=='active'}).hasSize(1)
        }finally{session.close()}
    }
}
