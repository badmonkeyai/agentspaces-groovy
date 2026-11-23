/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console

/** Copyable protocols, managed AgentCards, and explicit sample submission. */
class ManagedWorkflowRecipes {
    static final List<Map> ENTRIES=(MapReduceRecipes.ENTRIES+['groovy','clojure'].collect{language->[id:'workflow-'+language,title:(language=='groovy'?'Groovy':'Clojure')+' · Publish workflow AgentCard',category:'Workflows',summary:'Publish an LLM-optional two-stage agent, then submit correlated work.']}).asImmutable()
    static List<Map> build(String id,String group,String space){
        if(id.startsWith('workflow-mapreduce-'))return MapReduceRecipes.build(id,group,space)
        if(!group||!space)throw new IllegalArgumentException('Choose a group and space before inserting a workflow')
        boolean clj=id=='workflow-clojure'
        if(!(id in ENTRIES*.id))throw new IllegalArgumentException('Unknown workflow recipe')
        String token=UUID.randomUUID().toString().replace('-',''),pkg='workflows.w'+token,name='workflow-'+token
        String qg=SnippetFactory.literal(group),qs=SnippetFactory.literal(space)
        def types=WorkspaceStore.block('code','Workflow protocol',"package ${pkg}\nrecord Request(String runId, int value) {}\nrecord Prepared(String runId, int value) {}\nrecord Report(String runId, String text) {}\n")
        String groovy="""import ${pkg}.*
import ai.badmonkey.agentspaces.groovy.workflow.Workflows
workflowDefinition = Workflows.workflow('${name}', version: 1) {
    defaults(space: ${qs}, key: 'runId', lease: '2m', resultLease: '10m')
    take('prepare', Request, returns: Prepared) { input ->
        new Prepared(input.runId(), input.value() * 2)
    }
    take('report', Prepared, returns: Report) { input ->
        new Report(input.runId(), 'Processed value: ' + input.value())
    }
}
workflowPublication = console.publishWorkflow([group: ${qg}], workflowDefinition)
workflowPublication
"""
        Closure quote={String value->WorkspaceStore.JSON.writeValueAsString(value)}
        String clojure="""(require '[agentspaces.workflow :as wf])
(import '(${pkg} Request Prepared Report))
(def workflow-definition
  (wf/workflow {:id "${name}" :version 1
    :defaults {:space ${quote(space)} :key "runId" :lease "2m" :resultLease "10m"}
    :stages
    [(wf/take :prepare Request {:returns Prepared}
       (fn [input ctx] (Prepared. (.runId input) (* 2 (.value input)))))
     (wf/take :report Prepared {:returns Report}
       (fn [input ctx] (Report. (.runId input) (str "Processed value: " (.value input)))))]}))
(def workflow-publication (wf/publish! console ${quote(group)} workflow-definition))
workflow-publication
"""
        def publish=WorkspaceStore.block('code','Publish workflow AgentCard',clj?clojure:groovy)
        publish.role='publish';publish.publication=[kind:'agent'];publish.language=clj?'clojure':'groovy'
        String client=clj?"""(let [request (Request. (str (java.util.UUID/randomUUID)) 7)
      submission (.submitWorkflow console (get workflow-publication "revision") request)
      result (wf/await! submission Report {:timeout "10s"})]
  (if (.isPresent result) (.get result) {:status "waiting"}))
""":"""import ${pkg}.*
def submission = console.submitWorkflow(workflowPublication.revision,
    new Request(UUID.randomUUID().toString(), 7))
submission.await(Report, timeout: '10s')
"""
        def submit=WorkspaceStore.block('code','Submit a workflow run',client);submit.language=publish.language
        [WorkspaceStore.block('markdown','Managed workflow AgentCard','## A workflow is a peer agent\nRun the protocol cell, then Publish, then submit a run. The two stages exchange typed entries in the selected space. No LLM is required. Fleet shows the real AgentCard. Stop Publish to unbind the stages. Copy the protocol namespace when sharing this workflow with another peer; independently inserting this recipe creates a new protocol. The protocol-definition cell is Groovy in both variants; the Clojure worker consumes those interoperable JVM records.'),types,publish,submit]
    }
}
