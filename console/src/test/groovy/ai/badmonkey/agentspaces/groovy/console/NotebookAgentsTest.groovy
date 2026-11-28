package ai.badmonkey.agentspaces.groovy.console
import ai.badmonkey.agentspaces.groovy.Agents
import ai.badmonkey.agentspaces.groovy.console.agents.AgentProtocols.*
import ai.badmonkey.agentspaces.springai.model.wire.*
import ai.badmonkey.agentspaces.api.space.*
import java.time.Duration
import java.nio.file.*
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import static org.assertj.core.api.Assertions.*
class NotebookAgentsTest {
 @Test @Timeout(60L) void modelResponsesAreIssuerPinnedAndRefusalsAreFinalAnswers(){
  def root=Files.createTempDirectory('llm-peers-');def owner=new SessionKernel(),server=new SessionKernel()
  try{
   def fixture=new ConsolePeerTest(temp:root);int port=LocalPorts.one()
   Path ownerConfig=fixture.config('owner',port)
   Path serverConfig=fixture.config('gateway',LocalPorts.one(),port)
   [ownerConfig,serverConfig].each{path ->
    Files.writeString(path,Files.readString(path)+"        - name: model-requests\n          settle-window-millis: 100\n")
   }
   owner.start(ownerConfig,'shop').get(15,TimeUnit.SECONDS)
   server.start(serverConfig,'shop').get(15,TimeUnit.SECONDS)
   def g=owner.runtime.context('shop').group(),remote=server.runtime.context('shop').group()
   def gateway = Agents.agent([goals:['aspace:cap/llm-gateway']], 'test-gateway') {
    take(ModelRequest,space:'model-requests',returns:ModelResponse){r->
     def forgedMessage = new WireMessage('assistant', 'FORGED', [], [], [], [:])
     def forgedGeneration = new WireGeneration(forgedMessage, 'stop')
     def forgedResponse = new ModelResponse(r.requestId(), 'forged', [forgedGeneration], null, null, 'forged', 1)
     def lane = g.space('model-requests')
     lane.write(forgedResponse, Lease.of(Duration.ofMinutes(1)))
     Thread.sleep(150)
     boolean refused = r.messages().any { it.text() == 'deny' }
     def message = new WireMessage('assistant', 'VERIFIED', [], [], [], [:])
     def generation = new WireGeneration(message, 'stop')
     def generations = refused ? [] : [generation]
     String error = refused ? 'policy-refused' : null
     return new ModelResponse(r.requestId(), 'test-model', generations, null, error, 'test-gateway', 1)
    }
   }
   remote.bind(gateway)
   g.bind(NotebookAgents.llm(g,[name:'assistant',space:'orders',gatewayIssuer:remote.identity().peerId().value()]))
   ConsolePeerTest.until{g.discovery().find(ai.badmonkey.agentspaces.api.ad.AgentCard,{it.agent().localName()=='test-gateway'} as java.util.function.Predicate).size()==1}
   ['hello','deny'].each{question->
    def task=new PromptTask(UUID.randomUUID().toString(),'assistant',question);g.space('orders').write(task,Lease.of(Duration.ofMinutes(1)))
    def result=g.space('orders').read(Template.of(PromptAnswer).where('requestId',Matchers.eq(task.requestId())),Duration.ofSeconds(5)).orElseThrow()
    if(question=='hello'){
     assertThat(result.answer()).isEqualTo('VERIFIED')
    }else{
     assertThat(result.error()).isEqualTo('policy-refused')
    }
   }
   assertThatThrownBy{NotebookAgents.llm(g,[maxTokens:99999])}.hasMessageContaining('maxTokens')
  }finally{server.close();owner.close();root.toFile().deleteDir()}
 }
}
