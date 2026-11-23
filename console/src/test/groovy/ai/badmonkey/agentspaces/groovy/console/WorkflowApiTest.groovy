/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*

class WorkflowApiTest {
    @Test void definitionsAreInertImmutableAndRejectUnknownBinderOptions(){
        def calls=new java.util.concurrent.atomic.AtomicInteger()
        def flow=ai.badmonkey.agentspaces.groovy.workflow.Workflows.workflow('inert-flow') {
            defaults(space:'orders',key:'requestId')
            take('copy',ai.badmonkey.agentspaces.connect.DataQueryEntries.DataQuery,
                    returns:ai.badmonkey.agentspaces.connect.DataQueryEntries.DataQuery) { input ->
                calls.incrementAndGet();input
            }
        }
        assertThat(calls.get()).isZero()
        assertThatThrownBy {
            ai.badmonkey.agentspaces.groovy.workflow.Workflows.workflow('loop-flow') {
                defaults(space:'orders')
                map('loop',String,returns:String) { input -> input }
            }
        }.hasMessageContaining('distinct type or resultSpace')

        assertThatThrownBy { flow.stages.first().options.space='other' }.isInstanceOf(UnsupportedOperationException)
        assertThatThrownBy {
            ai.badmonkey.agentspaces.groovy.workflow.Workflows.workflow('invalid-flow') {
                take('bad',String,spce:'wrong') { input -> input }
            }
        }.hasMessageContaining('spce')
    }

    @Test @Timeout(90L) void bothPaletteStartersAreExecutable(){
        def root=Files.createTempDirectory('workflow-recipes-')
        def kernel=new SessionKernel()
        try{
            kernel.start(new ConsolePeerTest(temp:root).config('recipes',LocalPorts.one()),'shop').get(15,TimeUnit.SECONDS)
            ManagedWorkflowRecipes.ENTRIES.each{entry->
                def cells=RecipeBook.build(entry.id,'shop','orders','orders')
                Object result
                cells.findAll{it.kind=='code'}.each{cell->result=kernel.evaluate(cell).get(15,TimeUnit.SECONDS)}
                if(result instanceof Optional)result=result.orElseThrow()
                if(entry.id.startsWith('workflow-mapreduce-'))assertThat(result.value()).isEqualTo(8)
                else assertThat(result.text()).isEqualTo('Processed value: 14')
            }
        }finally{kernel.close();root.toFile().deleteDir()}
    }

    @Test @Timeout(120L) void workflowCardsComposeServicesAndClojureUsesTheSameBinder(){
        def root=Files.createTempDirectory('workflow-api-')
        def owner=new SessionKernel(), reader=new SessionKernel()
        try{
            def fixture=new ConsolePeerTest(temp:root)
            int port=LocalPorts.one()
            def config={String name,int bind,int seed->def p=fixture.config(name,bind,seed);Files.writeString(p,Files.readString(p)+'        - name: data\n          settle-window-millis: 100\n');p}
            owner.start(config('owner',port,0),'shop').get(15,TimeUnit.SECONDS)
            reader.start(config('reader',LocalPorts.one(),port),'shop').get(15,TimeUnit.SECONDS)
            def eval={SessionKernel kernel,String title,String source,String role='action'->
                def result=kernel.evaluate(WorkspaceStore.block('code',title,source)+[role:role,language:title.startsWith('Clojure')?'clojure':'groovy']).get(20,TimeUnit.SECONDS)
                assertThat(kernel.runs.values().last().state).isNotEqualTo('failed')
                result
            }
            String types='package workflowtest\nrecord Request(String runId, int value) {}\nrecord Prepared(String runId, int value) {}\nrecord Report(String runId, String text) {}'
            eval(owner,'Types',types);eval(reader,'Types',types)
            eval(owner,'Asset',"console.publishCatalog([group:'shop',type:'profile',name:'flow-data',rows:[[amount:'42'],[amount:'27']]])",'publish')
            eval(owner,'Model',"console.publishCatalog([group:'shop',type:'regressor',name:'flow-model',features:['x'],rows:(0..<32).collect{[x:it,target:2*it+5]}])",'publish')
            String source='''import ai.badmonkey.agentspaces.groovy.workflow.Workflows
import workflowtest.*
def flow = Workflows.workflow('report-flow', version: 1) {
    defaults(space:'orders', key:'runId', lease:'5s', pollTimeout:'100ms', resultLease:'2m')
    asset('dataset', logicalName:'flow-data', protocol:'aspace:cap/data-query')
    asset('predictor', logicalName:'flow-model-predict', protocol:'aspace:cap/asset-invoke', operation:'predict')
    take('prepare', Request, returns:Prepared) { request ->
        new Prepared(request.runId(), request.value() * 2)
    }
    take('report', Prepared, returns:Report) { data, ctx ->
        def rows = ctx.query('dataset', [:], timeout:'3s')
        def prediction = ctx.invoke('predictor', 'predict', [x:data.value()], timeout:'3s')
        assert prediction.model == 'flow-model'
        new Report(data.runId(), "value=" + data.value() + ", columns=" + rows.size())
    }
}
publication = console.publishWorkflow([group:'shop'], flow)
publication
'''
            def published=eval(owner,'Workflow',source,'publish')
            assertThat(published.kind).isEqualTo('agent')
            eval(reader,'Remote client','''import workflowtest.*
import ai.badmonkey.agentspaces.api.space.*
import java.time.Duration
def lane=group('shop').space('orders')
lane.write(new Request('remote-run',7), Lease.of(Duration.ofMinutes(2)), [flow:'report-flow',flowVersion:'1'])
def answer=lane.read(Report, timeout:'10s', where:[runId:'remote-run'])
assert answer.present
assert answer.get().text() == 'value=14, columns=1'
answer.get()
''')
            def status=owner.publications.snapshots().find{it.name=='report-flow'}
            assertThat(status.card.actions*.name).contains('prepare','report')
            assertThat(status.workflow.stages.report.completed).isEqualTo(1)
            eval(owner,'Submit','''import workflowtest.*
def result=console.submitWorkflow(publication.revision,new Request('local-run',3)).await(Report,timeout:'5s')
assert result.present
assert result.get().text().startsWith('value=6')
result.get()
''')
            // No matching flowVersion: the workflow leaves this entry untouched.
            eval(reader,'Version isolation', '''import workflowtest.*
import ai.badmonkey.agentspaces.api.space.*
import java.time.Duration
def lane=group('shop').space('orders')
lane.write(new Request('other-version',9),Lease.of(Duration.ofMinutes(1)),[flow:'report-flow',flowVersion:'2'])
assert !lane.read(Report,timeout:'300ms',where:[runId:'other-version']).present
true
''')
            eval(owner,'Clojure workflow','''(require '[agentspaces.workflow :as wf])
(import '(workflowtest Request Report))
(def clj-flow
  (wf/workflow {:id "clojure-flow" :version 1
    :defaults {:space "orders" :key "runId" :lease "5s" :poll-timeout "100ms"}
    :dependencies {:dataset {:logical-name "flow-data" :protocol "aspace:cap/data-query"}
                   :predictor {:logical-name "flow-model-predict" :protocol "aspace:cap/asset-invoke" :operation "predict"}}
    :stages [(wf/take :report Request {:returns Report}
               (fn [input ctx]
                 (let [rows (wf/query! ctx :dataset {} {:timeout "3s"})
                       prediction (wf/invoke! ctx :predictor :predict {:x "8"} {:timeout "3s"})]
                   (assert (= 1 (count rows)))
                   (assert (= "flow-model" (get prediction "model")))
                   (Report. (.runId input) (str "clojure:" (.value input))))))]}))
(def clj-publication (wf/publish! console "shop" clj-flow))
clj-publication
''','publish')
            eval(owner,'Clojure submit','''(let [run (.submitWorkflow console (get clj-publication "revision") (Request. "clj-run" 8))
      result (wf/await! run Report {:timeout "5s"})]
  (assert (.isPresent result))
  (assert (= "clojure:8" (.text (.get result))))
  (.get result))
''')
            eval(owner,'Branch type','package workflowtest\nrecord Branch(String runId, int value) {}')
            eval(owner,'Join workflow','''import workflowtest.*
import ai.badmonkey.agentspaces.groovy.workflow.Workflows
def joinedFlow=Workflows.workflow('joined-flow') {
    defaults(space:'orders',key:'runId',lease:'5s',pollTimeout:'100ms')
    notify('fork',Request,produces:[Prepared,Branch]) { input ->
        [new Prepared(input.runId(),input.value()),new Branch(input.runId(),input.value()*2)]
    }
    join('assemble',mode:'leased',parts:[[value:Prepared],[value:Branch]],returns:Report) { parts ->
        new Report(parts.key(),'sum='+(parts.get(Prepared).value()+parts.get(Branch).value()))
    }
}
joinPublication=console.publishWorkflow([group:'shop'],joinedFlow)
joinPublication
''','publish')
            eval(owner,'Join client','''import workflowtest.*
def reply=console.submitWorkflow(joinPublication.revision,new Request('join-run',4)).await(Report,timeout:'5s')
assert reply.present && reply.get().text()=='sum=12'
reply.get()
''')
            eval(owner,'Reduce workflow','''import workflowtest.*
import ai.badmonkey.agentspaces.groovy.workflow.Workflows
def totals=Workflows.workflow('totals-flow') {
    defaults(space:'orders',key:'runId',lease:'5s',pollTimeout:'100ms')
    reduce('total',Prepared,Request,accumulatorLease:'2m') { acc,input ->
        new Prepared(input.runId(),(acc==null?0:acc.value())+input.value())
    }
}
reducePublication=console.publishWorkflow([group:'shop'],totals)
reducePublication
''','publish')
            eval(owner,'Reduce client','''import workflowtest.*
console.submitWorkflow(reducePublication.revision,new Request('total-run',3))
console.submitWorkflow(reducePublication.revision,new Request('total-run',4))
def answer=group('shop').space('orders').read(Prepared,timeout:'5s',where:[runId:'total-run',value:7])
assert answer.present
answer.get()
''')
            // A failed Publish cell never starts the workflow binding.
            assertThatThrownBy { owner.evaluate(WorkspaceStore.block('code','Failed publication',source.replace("'report-flow'","'rollback-flow'")+'\nthrow new IllegalStateException("rollback")')+[role:'publish']).get(20,TimeUnit.SECONDS) }.hasRootCauseMessage('rollback')
            assertThat(owner.publications.snapshots().find{it.name=='rollback-flow'}.state).isEqualTo('stopped')
            owner.stopBlock(published.cell as String).get(10,TimeUnit.SECONDS)
            assertThat(owner.publications.snapshots().find{it.revision==published.revision}.state).isEqualTo('stopped')
        }finally{reader.close();owner.close();root.toFile().deleteDir()}
    }
}
