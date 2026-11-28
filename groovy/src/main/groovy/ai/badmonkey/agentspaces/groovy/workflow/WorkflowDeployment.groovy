/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.workflow
import ai.badmonkey.agentspaces.agent.flow.*
import ai.badmonkey.agentspaces.api.space.Lease
import java.time.Duration
import java.security.MessageDigest
/** Only locally registered definitions can be rebound; manifests never carry closures or source. */
class WorkflowDeployment implements AutoCloseable {
 final def group
 final Map<String,WorkflowDefinition> definitions
 final FlowReconciler reconciler
 WorkflowDeployment(def group,List<WorkflowDefinition> definitions,def authorizer){
  if(authorizer==null)throw new IllegalArgumentException('Supply an explicit directive Authorizer; no implicit allow-all')
  this.group=group
  if(definitions*.name.unique().size()!=definitions.size())throw new IllegalArgumentException('Definition names must be unique')
  this.definitions=definitions.collectEntries{[(it.name):it]}.asImmutable()
  Catalogue catalog={String name->def d=this.definitions[name];d==null?Optional.empty():Optional.of(d.agent(new WorkflowContext(group,d.dependencies),[:],d.name))} as Catalogue
  reconciler=FlowReconciler.attach(group.space('flow-control'),group.identity().peerId().value(),[:],group.binder(),catalog,null,authorizer,'flow-control',group.clock(),null)
 }
 FlowManifest manifest(String name,long version,List<String> peers=[FlowManifest.ALL_PEERS]){
  def d=definitions[name];if(d==null||version<1)throw new IllegalArgumentException('Choose a registered definition and positive deployment version')
  if(version!=Long.parseLong(d.version))throw new IllegalArgumentException('Install the matching definition version before activation')
  if(!d.dependencies.isEmpty())throw new IllegalArgumentException('Register standalone provider dependencies through their deployment first; asset references are not exported implicitly')
  String description=name+'|'+d.version+'|'+d.stages.collect{[it.name,it.verb,it.cue?.name,it.options.returns?.name,it.options.space?:d.defaults.space]}+'|'+peers
  String hash=MessageDigest.getInstance('SHA-256').digest(description.getBytes('UTF-8')).encodeHex().toString()
  new FlowManifest(FlowManifest.VERSION,name,version,hash,group.id().value(),[],[new FlowManifest.Binding(name,'local-notebook',name,peers,'',[:],[:])],[],FlowManifest.FLUSH,'notebook','')
 }
 void activate(FlowManifest manifest){
  if(manifest.group()!=group.id().value())throw new IllegalArgumentException('Manifest belongs to a different group')
  if(manifest.bindings().any{!definitions.containsKey(it.agent())||Long.parseLong(definitions[it.agent()].version)!=manifest.version()})throw new IllegalArgumentException('Manifest requires a locally installed matching definition version')
  group.space('flow-control').write(manifest,Lease.of(Duration.ofHours(1)),manifest.tags());reconciler.reconcile()}
 void retire(String name,long version){if(!definitions.containsKey(name))throw new IllegalArgumentException('Unknown local definition');activate(new FlowManifest(1,name,version,'retired-'+version,group.id().value(),[],[],[name],FlowManifest.FLUSH,'notebook',''))}
 Map status(){def c=reconciler.reconcile();[versions:c.versions(),bound:c.bound(),failures:c.failures()]}
 void close(){reconciler.close()}
}
