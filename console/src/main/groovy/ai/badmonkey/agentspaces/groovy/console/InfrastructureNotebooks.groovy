/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console
import java.nio.file.*
/** Runnable infrastructure examples with real space contracts and explicit development policies. */
class InfrastructureNotebooks {
 static final Map TITLES=[llm:'LLM task agent',recovery:'Recoverable batch workflow',deployment:'Managed flow deployment',a2ui:'A2UI chart feed',content:'Large artifacts and manifest collections']
 static List<Map> blocks(String kind,String language='groovy'){
  if(!TITLES.containsKey(kind))throw new IllegalArgumentException('Unknown infrastructure example')
  boolean clj=language=='clojure'
  String note=[content:'Publish a 128 KiB artifact to the content swarm, advertise its manifest collection as an AssetCard, and verify the bytes through the normal fetch API. DataQuery carries manifest summaries, not the large bytes. The temporary development peer uses a memory store and one-hour artifact lease; choose durable storage for retention across all-peer loss.',llm:'The default gateway is an explicitly labeled offline mock. The agent exchanges standard ModelRequest/ModelResponse entries. For a real model, remove the mock cell and join a group with a real gateway, permissions, model admission, routing and budgets. No provider key goes in this notebook. Only explicit tasks are answered; no autonomous tool execution.',recovery:'Checkpoints live in tasks and are the atomic results of leased takes. Re-running Resume advances from the latest completed page. A replacement worker can continue with the same immutable source hash and job id. A surviving replica and unexpired leases are required; this is not all-peer-loss disk durability or exactly-once external effects.',deployment:'Register local code, attach the core FlowReconciler, then activate a standard FlowManifest. The explicit authorizer permits directives from this notebook peer only. Other hosts must install/register the same definition; source is never shipped in the manifest. A zero-binding manifest retires the managed instance.',a2ui:'Publish a real A2UI 1.0 chart surface and refresh action into views. Fleet shows an AppCard with its feed and catalogs. The separate ChartRenderApp preview can be opened from Fleet. Attach an existing compatible A2UI host/renderer to display the actual surfaces; the console does not invent a browser URL or bypass host grants. The final cell inspects actual surface envelopes.'][kind]
  List result=[WorkspaceStore.block('markdown','Start here','# '+TITLES[kind]+'\n'+note+'\n\nOpening executes nothing. Run cells in order. Stop the publisher to release its resources.')]
  Closure add={String title,String groovy,String clojure,String role='action'->Map b=WorkspaceStore.block('code',title,clj?clojure:groovy);b.language=language;b.role=role;result<<b}
  switch(kind){
   case 'llm':
    add('Publish offline mock gateway',"mockBinding=group('catalog').bind(ai.badmonkey.agentspaces.groovy.console.NotebookAgents.mockGateway());console.publishAgent([name:'offline-model-gateway',group:'catalog',binding:mockBinding])",'(def mock-binding (.bind (aspace-group "catalog") (ai.badmonkey.agentspaces.groovy.console.NotebookAgents/mockGateway)))\n(.publishAgent console {"name" "offline-model-gateway" "group" "catalog" "binding" mock-binding})','publish')
    add('Publish LLM task agent',"llmBinding=group('catalog').bind(ai.badmonkey.agentspaces.groovy.console.NotebookAgents.llm(group('catalog'),[name:'briefing-agent',space:'tasks']));console.publishAgent([name:'briefing-agent',group:'catalog',binding:llmBinding])",'(def llm-binding (.bind (aspace-group "catalog") (ai.badmonkey.agentspaces.groovy.console.NotebookAgents/llm (aspace-group "catalog") {"name" "briefing-agent" "space" "tasks"})))\n(.publishAgent console {"name" "briefing-agent" "group" "catalog" "binding" llm-binding})','publish')
    add('Ask the agent',"def task=new ai.badmonkey.agentspaces.groovy.console.agents.AgentProtocols.PromptTask(UUID.randomUUID().toString(),'briefing-agent','Summarize readiness: 12 shipments ready, 3 delayed.');group('catalog').space('tasks').write(task,ai.badmonkey.agentspaces.api.space.Lease.of(java.time.Duration.ofMinutes(1)));group('catalog').space('tasks').read(ai.badmonkey.agentspaces.api.space.Template.of(ai.badmonkey.agentspaces.groovy.console.agents.AgentProtocols.PromptAnswer).where('requestId',ai.badmonkey.agentspaces.api.space.Matchers.eq(task.requestId())),java.time.Duration.ofSeconds(5)).orElseThrow()",'(let [task (ai.badmonkey.agentspaces.groovy.console.agents.AgentProtocols$PromptTask. (str (java.util.UUID/randomUUID)) "briefing-agent" "Summarize readiness: 12 shipments ready, 3 delayed.") lane (.space (aspace-group "catalog") "tasks")]\n (.write lane task (ai.badmonkey.agentspaces.api.space.Lease/of (java.time.Duration/ofMinutes 1)))\n (.orElseThrow (.read lane (.where (ai.badmonkey.agentspaces.api.space.Template/of ai.badmonkey.agentspaces.groovy.console.agents.AgentProtocols$PromptAnswer) "requestId" (ai.badmonkey.agentspaces.api.space.Matchers/eq (.requestId task))) (java.time.Duration/ofSeconds 5))))')
    break
   case 'recovery':
    add('Publish batch worker',"streamValues=(1..520).toList();streamHash=ai.badmonkey.agentspaces.groovy.console.RecoverableBatches.fingerprint(streamValues);streamBinding=group('catalog').bind(ai.badmonkey.agentspaces.groovy.console.RecoverableBatches.worker(streamValues));console.publishAgent([name:'batch-worker',group:'catalog',binding:streamBinding])",'(def stream-values (vec (range 1 521)))\n(def stream-hash (ai.badmonkey.agentspaces.groovy.console.RecoverableBatches/fingerprint stream-values))\n(def stream-binding (.bind (aspace-group "catalog") (ai.badmonkey.agentspaces.groovy.console.RecoverableBatches/worker stream-values)))\n(.publishAgent console {"name" "batch-worker" "group" "catalog" "binding" stream-binding})','publish')
    add('Resume one page',"ai.badmonkey.agentspaces.groovy.console.RecoverableBatches.resume(group('catalog'),'tasks','logistics-demo',streamHash,100)",'(ai.badmonkey.agentspaces.groovy.console.RecoverableBatches/resume (aspace-group "catalog") "tasks" "logistics-demo" stream-hash 100)')
    add('Replace worker without losing checkpoints',"streamBinding.close();streamBinding=group('catalog').bind(ai.badmonkey.agentspaces.groovy.console.RecoverableBatches.worker(streamValues));console.publishAgent([name:'batch-worker',group:'catalog',binding:streamBinding])",'(.close stream-binding)\n(def stream-binding (.bind (aspace-group "catalog") (ai.badmonkey.agentspaces.groovy.console.RecoverableBatches/worker stream-values)))\n(.publishAgent console {"name" "batch-worker" "group" "catalog" "binding" stream-binding})','publish')
    add('Finish from the checkpoint',"def checkpoint;6.times{checkpoint=ai.badmonkey.agentspaces.groovy.console.RecoverableBatches.resume(group('catalog'),'tasks','logistics-demo',streamHash,100)};checkpoint",'(last (doall (repeatedly 6 #(ai.badmonkey.agentspaces.groovy.console.RecoverableBatches/resume (aspace-group "catalog") "tasks" "logistics-demo" stream-hash 100))))')
    break
   case 'deployment':
    String source='''import ai.badmonkey.agentspaces.groovy.workflow.*
import ai.badmonkey.agentspaces.groovy.console.agents.AgentProtocols.*
import ai.badmonkey.agentspaces.api.spi.Authorizer
def g=group('catalog')
managedDefinition=Workflows.workflow('managed-double') {
 defaults(space:'tasks',key:'requestId')
 take('scaleValue',FlowInput,returns:FlowOutput){r->new FlowOutput(r.requestId(),r.value()*2)}
}
def policy={issuer,operation,scope->issuer==g.identity().peerId()&&operation==Authorizer.Operation.DIRECTIVE_ISSUER&&scope=='flow-control'} as Authorizer
managedHost=console.manage(new WorkflowDeployment(g,[managedDefinition],policy))
managedManifest=managedHost.manifest('managed-double',1)
managedHost.activate(managedManifest)
managedHost.status()
'''
    // Code installation is explicit Groovy in either variant; Clojure clients use the same managed host.
    Map setup=WorkspaceStore.block('code','Install local definition and activate manifest',source);setup.language='groovy';setup.role='publish';result<<setup
    add('Submit managed work',"def g=group('catalog');def task=new ai.badmonkey.agentspaces.groovy.console.agents.AgentProtocols.FlowInput(UUID.randomUUID().toString(),21);g.space('tasks').write(task,ai.badmonkey.agentspaces.api.space.Lease.of(java.time.Duration.ofMinutes(1)),managedManifest.tags());g.space('tasks').read(ai.badmonkey.agentspaces.api.space.Template.of(ai.badmonkey.agentspaces.groovy.console.agents.AgentProtocols.FlowOutput).where('requestId',ai.badmonkey.agentspaces.api.space.Matchers.eq(task.requestId())),java.time.Duration.ofSeconds(5)).orElseThrow()",'(let [g (aspace-group "catalog") manifest (apply max-key #(.version %) (filter #(= "managed-double" (.flow %)) (.readAll (.space g "flow-control") (ai.badmonkey.agentspaces.api.space.Template/of ai.badmonkey.agentspaces.agent.flow.FlowManifest) 200))) task (ai.badmonkey.agentspaces.groovy.console.agents.AgentProtocols$FlowInput. (str (java.util.UUID/randomUUID)) 21) lane (.space g "tasks")] (.write lane task (ai.badmonkey.agentspaces.api.space.Lease/of (java.time.Duration/ofMinutes 1)) (.tags manifest)) (.orElseThrow (.read lane (.where (ai.badmonkey.agentspaces.api.space.Template/of ai.badmonkey.agentspaces.groovy.console.agents.AgentProtocols$FlowOutput) "requestId" (ai.badmonkey.agentspaces.api.space.Matchers/eq (.requestId task))) (java.time.Duration/ofSeconds 5))))')
    break
   case 'content':
    add('Publish artifact and collection',"artifact=ai.badmonkey.agentspaces.groovy.console.NotebookArtifacts.publish(group('catalog'),new byte[131072],'readiness.bin');console.publishContentCollection([name:'notebook-artifacts',group:'catalog'])",'(def artifact (ai.badmonkey.agentspaces.groovy.console.NotebookArtifacts/publish (aspace-group "catalog") (byte-array 131072) "readiness.bin"))\n(.publishContentCollection console {"name" "notebook-artifacts" "group" "catalog"})','publish')
    add('Fetch the content-addressed artifact',"ai.badmonkey.agentspaces.groovy.console.NotebookArtifacts.verify(group('catalog'),artifact.root())",'(ai.badmonkey.agentspaces.groovy.console.NotebookArtifacts/verify (aspace-group "catalog") (.root artifact))')
    break
   case 'a2ui':
    result.addAll(CatalogRecipes.build('catalog-'+language+'-transform','catalog'))
    add('Publish chart feed and AppCard',"surfaceFeed=ai.badmonkey.agentspaces.groovy.console.NotebookSurfaceCharts.start(group('catalog'),'chart-feed','example-transform');console.publishSurfaceApp([name:'chart-feed',group:'catalog',binding:surfaceFeed.binding])",'(def surface-feed (ai.badmonkey.agentspaces.groovy.console.NotebookSurfaceCharts/start (aspace-group "catalog") "chart-feed" "example-transform"))\n(.publishSurfaceApp console {"name" "chart-feed" "group" "catalog" "binding" (get surface-feed "binding")})','publish')
    Map preview=[type:'chart-app',name:'chart-preview',group:'catalog',sourceAsset:'example-transform',x:'region',y:'amount',title:'Chart data preview']
    add('Publish parallel browser preview','console.publishCatalog('+CatalogRecipes.literal(preview,false)+')','(.publishCatalog console '+CatalogRecipes.literal(preview,true)+')','publish')
    add('Inspect real A2UI envelopes',"group('catalog').space('views').readAll(ai.badmonkey.agentspaces.api.space.Template.of(ai.badmonkey.agentspaces.a2ui.Surface),100)",'(.readAll (.space (aspace-group "catalog") "views") (ai.badmonkey.agentspaces.api.space.Template/of ai.badmonkey.agentspaces.a2ui.Surface) 100)')
    break
  }
  result
 }
 static Map prepare(Path root,String kind,String language='groovy'){
  CatalogWorkbench.files(root)
  Map doc=WorkspaceStore.empty();doc.title=TITLES[kind]+' · '+language;doc.session=[defaultGroup:'catalog',configRef:'catalog.yaml'];doc.layout=[mode:'stack',language:language];doc.blocks=blocks(kind,language)
  WorkspaceStore.validate(doc)
 }
 static void open(NotebookWindow window,String kind,String language='groovy'){
  Path root=Files.createTempDirectory('notebook-'+kind+'-');Map doc=prepare(root,kind,language);Path file=root.resolve(kind+'.agconsole.json');new WorkspaceStore().save(file,doc);window.addNotebook(doc,file,root.resolve('catalog.yaml'))
 }
}
