/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console

class MapReduceRecipes {
    static final List<Map> ENTRIES=['groovy','clojure'].collect{language->[id:'workflow-mapreduce-'+language,title:(language=='groovy'?'Groovy':'Clojure')+' · Map / filter / reduce job',category:'Workflows',summary:'Double values, retain positives and sum per batch through typed space entries.']}.asImmutable()
    static List<Map> build(String id,String group,String space){
        if(!ENTRIES.any{it.id==id}||!group||!space)throw new IllegalArgumentException('Select a workflow recipe, group and space')
        boolean clj=id.endsWith('clojure')
        String token=UUID.randomUUID().toString().replace('-',''),pkg='jobs.j'+token,name='job-'+token
        Closure quote={String text->WorkspaceStore.JSON.writeValueAsString(text)}
        def types=WorkspaceStore.block('code','Job protocol',"package ${pkg}\nrecord Input(String batchId, int value) {}\nrecord Mapped(String batchId, int value) {}\nrecord Accepted(String batchId, int value) {}\nrecord Total(String batchId, int value) {}\n")
        String groovy="""import ${pkg}.*
import ai.badmonkey.agentspaces.groovy.workflow.Workflows
jobDefinition = Workflows.workflow('${name}') {
    defaults(space: ${quote(space)}, key: 'batchId', lease: '2m', resultLease: '10m')
    map('scale', Input, returns: Mapped) { row ->
        new Mapped(row.batchId(), row.value() * 2)
    }
    filter('positive', Mapped, returns: Accepted) { row -> row.value() > 0 }
    reduce('sum', Total, Accepted, accumulatorLease: '10m') { total, row ->
        new Total(row.batchId(), (total == null ? 0 : total.value()) + row.value())
    }
}
jobPublication = console.publishWorkflow([group: ${quote(group)}], jobDefinition)
jobPublication
"""
        String clojure="""(require '[agentspaces.workflow :as wf])
(import '(${pkg} Input Mapped Accepted Total))
(def job-definition
  (wf/workflow {:id "${name}"
    :defaults {:space ${quote(space)} :key "batchId" :lease "2m" :result-lease "10m"}
    :stages
    [(wf/map :scale Input {:returns Mapped}
       (fn [row ctx] (Mapped. (.batchId row) (* 2 (.value row)))))
     (wf/filter :positive Mapped {:returns Accepted}
       (fn [row ctx] (pos? (.value row))))
     (wf/reduce :sum Total Accepted {:accumulator-lease "10m"}
       (fn [total row]
         (Total. (.batchId row) (+ (if total (.value total) 0) (.value row)))))]}))
(def job-publication (wf/publish! console ${quote(group)} job-definition))
job-publication
"""
        def publish=WorkspaceStore.block('code','Publish map/reduce AgentCard',clj?clojure:groovy)
        publish.role='publish';publish.publication=[kind:'agent'];publish.language=clj?'clojure':'groovy'
        String clientGroovy="""import ${pkg}.*
def batch = UUID.randomUUID().toString()
[1, -2, 3].each { value ->
    console.submitWorkflow(jobPublication.revision, new Input(batch, value))
}
// The sample knows its expected total; this is not a general end-of-input detector.
def deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10)
def current
while (System.nanoTime() < deadline) {
    current = console.workflowCurrent(jobPublication.revision, 'sum', batch)
    if (current.present && current.get().value() == 8) break
    Thread.sleep(50)
}
assert current.present && current.get().value() == 8
current.get()
"""
        String clientClj="""(let [batch (str (java.util.UUID/randomUUID))
      deadline (+ (System/nanoTime) (.toNanos java.util.concurrent.TimeUnit/SECONDS 10))]
  (doseq [value [1 -2 3]]
    (.submitWorkflow console (get job-publication "revision") (Input. batch value)))
  ;; Expected total is known for this sample; a live reduction has no implicit end.
  (loop []
    (let [current (.workflowCurrent console (get job-publication "revision") "sum" batch)]
      (cond
        (and (.isPresent current) (= 8 (.value (.get current)))) (.get current)
        (< (System/nanoTime) deadline) (do (Thread/sleep 50) (recur))
        :else (throw (ex-info "Reduction did not reach expected total" {:batch batch}))))))
"""
        def client=WorkspaceStore.block('code','Run a batch and inspect its total',clj?clientClj:clientGroovy);client.language=publish.language
        [WorkspaceStore.block('markdown','Space-backed map/reduce job','## Map → filter → reduce\nThe job doubles 1, -2 and 3, retains 2 and 6, and folds to 8 per batchId. Publish creates an ordinary AgentCard. Records and leases coordinate the stages; another host of the same copied protocol can compete for work. The filter consumes rejected entries and emits nothing for them. Its accepted record has matching fields under a different type, preventing a feedback loop. Reduction is incremental, and its idle lease expires state. This sample waits for a known total; it does not implement a durable finite-batch completion protocol. Each rerun submits a fresh batch.'),types,publish,client]
    }
}
