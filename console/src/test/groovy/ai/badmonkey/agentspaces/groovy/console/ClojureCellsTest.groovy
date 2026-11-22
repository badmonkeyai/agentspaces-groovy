/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*
class ClojureCellsTest {
    Map cell(String source){WorkspaceStore.block('code','Clojure',source)+[language:'clojure']}
    @Test void definitionsPersistWithinOneWorkerAndResetClearsThem(){
        def session=new IsolatedSession(),other=new IsolatedSession()
        try{
            assertThat(session.evaluate(cell('(def answer 40) (+ answer 2)')).get(20,TimeUnit.SECONDS) as long).isEqualTo(42L)
            assertThat(session.evaluate(cell('{:count 2 :status "ready"}')).get(10,TimeUnit.SECONDS)).isEqualTo([':count':2,':status':'ready'])
            assertThat(session.evaluate(cell('(+ answer 3)')).get(10,TimeUnit.SECONDS) as long).isEqualTo(43L)
            assertThatThrownBy{other.evaluate(cell('answer')).get(20,TimeUnit.SECONDS)}.hasCauseInstanceOf(IllegalStateException)
            session.reset().get(10,TimeUnit.SECONDS)
            assertThatThrownBy{session.evaluate(cell('answer')).get(10,TimeUnit.SECONDS)}.isInstanceOf(Exception)
            assertThat(session.evaluate(cell('(+ 1 2)')).get(10,TimeUnit.SECONDS) as long).isEqualTo(3L)
        }finally{session.close();other.close()}
    }
    @Test void clojureUsesTheRealSpaceApiAndCapturesOutput(){
        def session=new IsolatedSession();List<String> output=[]
        session.listeners.add({event->if(event.output)output.add(event.output as String)} as java.util.function.Consumer)
        try{
            session.start(NotebookTemplates.localConfiguration(),'shop').get(15,TimeUnit.SECONDS)
            def result=session.evaluate(cell("""
(import '(ai.badmonkey.agentspaces.api.space Lease Template))
(import '(java.time Duration))
(import '(ai.badmonkey.agentspaces.groovy.console.readiness ReadinessProtocol\$Shipment))
(def lane (.space (aspace-group "shop") "catalogue"))
(.write lane (ReadinessProtocol\$Shipment. "CLJ-1" 0.5 100.0 12.0 1) (Lease/of (Duration/ofSeconds 60)))
(println "Clojure wrote a shared shipment")
(.id (first (.readAll lane (Template/of ReadinessProtocol\$Shipment) 200)))
""")).get(20,TimeUnit.SECONDS)
            assertThat(result).isEqualTo('CLJ-1')
            assertThat(output.join('')).contains('Clojure wrote a shared shipment')
        }finally{session.close()}
    }

}
