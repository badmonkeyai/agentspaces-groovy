/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import static org.assertj.core.api.Assertions.*
class WorkflowRowsTest {
    @Test void selectionAndRowBindingsAreDeterministicAndBounded(){
        String json='[{"symbol":"BRAV","day":"34","momentum":"0.2"},{"symbol":"ALFA","day":"34","momentum":"-0.1"},{"symbol":"CHAR","day":"33","momentum":"0.5"}]'
        Map selected=WorkflowRows.select(json,'day',true,'symbol','momentum')
        assertThat(selected.key).isEqualTo('ALFA')
        assertThat(selected.value).isEqualTo(-0.1d)
        assertThat(WorkflowRows.field(selected.json,'momentum')).isEqualTo('-0.1')
        assertThatThrownBy{WorkflowRows.field(selected.json,'missing')}.hasMessageContaining('Missing/scalar')
        assertThatThrownBy{WorkflowRows.select('[]','day',true,'symbol','momentum')}.hasMessageContaining('1–200')
        assertThatThrownBy{WorkflowRows.select('[{"symbol":"A","day":"NaN","momentum":1}]','day',true,'symbol','momentum')}.hasMessageContaining('Non-finite')
        ['readiness','market'].each{suite->assertThat(SuiteWorkflows.design(suite)).isEqualTo(SuiteWorkflows.create(suite))}
    }
}
