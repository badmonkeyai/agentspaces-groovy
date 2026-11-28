/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console
import ai.badmonkey.agentspaces.groovy.Agents
import ai.badmonkey.agentspaces.api.ad.AgentCard
import ai.badmonkey.agentspaces.api.ad.CapabilityAdvertisement
import ai.badmonkey.agentspaces.api.space.*
import ai.badmonkey.agentspaces.springai.model.wire.*
import ai.badmonkey.agentspaces.groovy.console.agents.AgentProtocols.*
import java.time.Duration
import java.security.MessageDigest
/** LLM work uses the existing group model gateway; no provider credentials or arbitrary tools here. */
class NotebookAgents {
 static def llm(def g,Map config){
  config=NotebookPublications.options(config)
  if(config.keySet()-['name','space','modelSpace','timeout','system','gatewayIssuer','model','maxTokens'])throw new IllegalArgumentException('Unknown LLM agent options')
  String name=config.name?:'notebook-assistant',lane=config.space?:'tasks'
  String models=config.modelSpace?:'model-requests'
  Duration timeout=Duration.parse((config.timeout?:'PT5S').toString())
  if(timeout.zero||timeout.negative||timeout>Duration.ofMinutes(1))throw new IllegalArgumentException('Model timeout must be 0..60 seconds')
  int maxTokens=(config.maxTokens?:256) as int
  if(maxTokens<1||maxTokens>4096)throw new IllegalArgumentException('maxTokens must be 1..4096')
  Map pending=new java.util.concurrent.ConcurrentHashMap()
  String system=(config.system?:'Summarize the supplied information concisely.').toString()
  if(system.getBytes('UTF-8').length>8192)throw new IllegalArgumentException('System prompt exceeds 8192 UTF-8 bytes')
  Agents.agent([description:'Notebook LLM agent '+name,goals:['Answer explicit tasks through the group model gateway']],name){
   take(PromptTask,space:lane,where:['agent='+name],returns:PromptAnswer,lease:'2m',resultLease:'1h'){task->
    if(!task.question()||task.question().getBytes('UTF-8').length>8192)return new PromptAnswer(task.requestId(),name,'','','Question must be 1..8192 UTF-8 bytes')
    Set gatewayPeers=g.discovery().find(CapabilityAdvertisement,{it.capabilityType()=='aspace:cap/llm-gateway'} as java.util.function.Predicate).collect{it.issuer()} as Set
    gatewayPeers.addAll(g.discovery().find(AgentCard,{card->card.goals().contains('aspace:cap/llm-gateway')} as java.util.function.Predicate).collect{it.issuer()})
    Set gateways=gatewayPeers.findAll{!config.gatewayIssuer||it.value()==config.gatewayIssuer} as Set
    if(gateways.size()!=1)throw new IllegalStateException('Choose one live model gateway or pin gatewayIssuer')
    def gateway=gateways.first();def modelSpace=g.space(models)
    String id='notebook-'+MessageDigest.getInstance('SHA-256').digest((name+'\u0000'+task.requestId()+'\u0000'+system+'\u0000'+task.question()+'\u0000'+(config.model?:'')).getBytes('UTF-8')).encodeHex()
    def template=Template.of(ModelResponse).where('requestId',Matchers.eq(id))
    def prior=modelSpace.readAllIssued(template,200).find{it.issuer().peer()==gateway}
    long now=System.nanoTime()
    pending.entrySet().removeIf{entry->now-(entry.value as long)>=Duration.ofMinutes(2).toNanos()}
    Map tags=[:];if(config.model)tags.model=config.model.toString()
    if(!prior&&!pending.containsKey(id)&&pending.size()>=512)throw new IllegalStateException('Pending model-request budget exhausted')
    if(!prior&&pending.putIfAbsent(id,now)==null){try{modelSpace.write(new ModelRequest(id,(config.model?:'').toString(),[new WireMessage('system',system,[],[],[],[:]),new WireMessage('user',task.question(),[],[],[],[:])],new WireOptions(null,0d,maxTokens,null,null,null,null,[]),[],false,g.identity().peerId().value()),Lease.of(Duration.ofMinutes(2)),tags)}catch(Throwable e){pending.remove(id);throw e}}
    long deadline=System.nanoTime()+timeout.toNanos()
    while(!prior&&System.nanoTime()<deadline){Thread.sleep(20);prior=modelSpace.readAllIssued(template,200).find{it.issuer().peer()==gateway}}
    if(!prior)throw new IllegalStateException('Model gateway timed out; task remains retryable under its lease')
    pending.remove(id)
    ModelResponse answer=prior.entry()
    if(answer.error())return new PromptAnswer(task.requestId(),name,'',answer.model(),answer.error())
    if(answer.generations().any{!it.output().toolCalls().empty})return new PromptAnswer(task.requestId(),name,'',answer.model(),'Model-selected tools are not enabled')
    new PromptAnswer(task.requestId(),name,answer.generations().collect{it.output().text()?:''}.join('\n'),answer.model(),null)
   }
  }
 }
 static def mockGateway(String lane='model-requests'){
  Agents.agent([description:'Explicit offline demonstration gateway; not a real model',goals:['aspace:cap/llm-gateway','Demonstrate model-wire interoperability without credentials']],'notebook-mock-gateway'){
   take(ModelRequest,space:lane,returns:ModelResponse,resultLease:'1h'){r->
    String text='[OFFLINE MOCK] '+(r.messages().findAll{it.role()=='user'}.last()?.text()?:'')
    new ModelResponse(r.requestId(),'offline-mock',[new WireGeneration(new WireMessage('assistant',text,[],[],[],[:]),'stop')],null,null,'offline-mock',1)
   }
  }
 }
}
