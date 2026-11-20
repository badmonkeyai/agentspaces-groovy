/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import java.time.Instant
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*

class NotebookPresentationTest {
    @Test void snapshotValuesPreserveRecordsAndBoundCyclesWithoutSerializingLiveObjects(){
        Map cyclic=[:];cyclic.self=cyclic
        assertThat(SnapshotValues.freeze(cyclic).self).isEqualTo('[cyclic reference]')
        assertThat(SnapshotValues.freeze(new shop.Order('one','kite'))).containsEntry('orderId','one').containsEntry('@type','shop.Order')
        def live=new Object(){String getPrivateKey(){throw new AssertionError('Must not inspect live host objects')}}
        assertThat(SnapshotValues.freeze(live).toString()).contains('live object, not serialized')
        assertThat(SnapshotValues.freeze('x'*40000).toString()).endsWith('[value truncated]')
        Map budget=SnapshotValues.budget();budget.maxCharacters=50;budget.maxNodes=10
        def bounded=SnapshotValues.freeze(['a'*40,'b'*40],budget)
        assertThat(budget.characters).isLessThanOrEqualTo(50)
        assertThat(budget.exhausted).isTrue()
        assertThat(bounded[1]).endsWith('[value truncated]')
    }
    @Test void syntaxHighlightingIsEscapedUnicodeSafeAndNeverEvaluatesSource(){
        String source="@Grab('unresolvable:do-not-resolve:0')\nprintln '🐒 café <script>bad()</script>'\nint answer = 42 // hello\n"
        String html=GroovyHighlight.html(source)
        assertThat(html).contains('tok-string','🐒 café &lt;script&gt;','42','hello').doesNotContain('<script>')
    }
    @Test void offlineExportContainsUnsavedSourceOutputResultsBindingsAndNeverRunsCode(){
        def kernel=new SessionKernel()
        try{
            Map doc=NotebookTemplates.simple("answer=42; println 'current output'; answer")
            Map block=doc.blocks[0]
            kernel.runNotebook(doc.blocks).get(10,TimeUnit.SECONDS)
            Map run=new LinkedHashMap(kernel.runs[block.id]);run.result=SnapshotValues.freeze(run.result)
            block.source="System.setProperty('notebook.export.executed','bad')\n// edited, not yet run"
            Map snapshot=NotebookSnapshot.capture(doc,[runs:[(block.id):run],outputs:[(block.id):'current output <img src=x>',__execution__:'current output'],statuses:[(block.id):'succeeded']],kernel,null)
            String html=new NotebookHtmlExporter().export(snapshot)
            assertThat(html).startsWith('<!doctype html>').contains('<style>','current output &lt;img src=x&gt;','Source changed after its last run','Notebook variables','answer','42','Source used for last run')
            assertThat(html).doesNotContain('<script','<img','fonts.googleapis','<link ')
            assertThat(System.getProperty('notebook.export.executed')).isNull()
            assertThat(snapshot.bindings).containsEntry('answer',42)
        }finally{kernel.close()}
    }
}
