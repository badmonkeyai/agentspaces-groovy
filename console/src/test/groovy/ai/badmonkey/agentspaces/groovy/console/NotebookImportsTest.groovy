/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*
class NotebookImportsTest {
    def run(SessionKernel kernel,Map block){kernel.evaluate(block).get(10,TimeUnit.SECONDS)}
    Map code(String source){WorkspaceStore.block('code','Imports test',source)}
    @Test void importsAliasesAndStaticsCarryAcrossCellsAndResetWithTheNotebook(){
        def kernel=new SessionKernel(),other=new SessionKernel()
        try{
            run(kernel,code('''import java.time.*
import ai.badmonkey.agentspaces.groovy.console.readiness.ReadinessProtocol.*
import java.net.URI as Endpoint
import static java.lang.Math.sqrt
import static java.lang.Math.PI
import static java.util.Collections.*
'''))
            def action=code('[record: Shipment.simpleName, seconds: Duration.ofSeconds(5).seconds, host: new Endpoint("https://example.test").host, root: sqrt(9), pi: PI, values: singletonList("x")]')
            def result=run(kernel,action)
            assertThat(result.record).isEqualTo('Shipment');assertThat(result.seconds).isEqualTo(5L);assertThat(result.host).isEqualTo('example.test')
            assertThat(result.root).isEqualTo(3d);assertThat(result.values).containsExactly('x')
            assertThatThrownBy{run(other,code('new Endpoint("https://example.test")'))}.hasMessageContaining('Endpoint')
            kernel.reset().get(10,TimeUnit.SECONDS)
            assertThatThrownBy{run(kernel,code('new Endpoint("https://example.test")'))}.hasMessageContaining('Endpoint')
        }finally{kernel.close();other.close()}
    }
    @Test void changingAnAliasRecompilesDependentSourceAndFailedCellsDoNotPublishImports(){
        def kernel=new SessionKernel()
        try{
            Map setup=code('import java.util.Date as Value'),dependent=code('new Value(0L).class.name')
            run(kernel,setup);assertThat(run(kernel,dependent)).isEqualTo('java.util.Date')
            setup.source='import java.sql.Date as Value'
            run(kernel,setup);assertThat(run(kernel,dependent)).isEqualTo('java.sql.Date')
            assertThatThrownBy{run(kernel,code('import java.net.URI as Broken\nthrow new IllegalStateException("failed setup")'))}.hasMessageContaining('failed setup')
            assertThatThrownBy{run(kernel,code('new Broken("https://example.test")'))}.hasMessageContaining('Broken')
        }finally{kernel.close()}
    }
}
