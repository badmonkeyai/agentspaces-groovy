package ai.badmonkey.agentspaces.groovy.console
import ai.badmonkey.agentspaces.groovy.workflow.*
import ai.badmonkey.agentspaces.groovy.console.agents.AgentProtocols.*
import ai.badmonkey.agentspaces.api.spi.Authorizer
import ai.badmonkey.agentspaces.api.space.*
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.time.Duration
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*
class WorkflowDeploymentTest {
 @Test @Timeout(50L) void localCatalogueReconcilesOnlyAuthorizedManifestsAndCanRetire(){
  def root=Files.createTempDirectory('flow-deploy-');def session=new SessionKernel();WorkflowDeployment host
  try{
   CatalogWorkbench.files(root);session.start(root.resolve('catalog.yaml'),'catalog').get(15,TimeUnit.SECONDS);def g=session.runtime.context('catalog').group()
   def definition=Workflows.workflow('test-flow'){
    defaults(space:'tasks',key:'requestId')
    take('scaleValue',FlowInput,returns:FlowOutput){input->new FlowOutput(input.requestId(),input.value()*2)}
   }
   assertThatThrownBy{new WorkflowDeployment(g,[definition],null)}.hasMessageContaining('Authorizer')
   Authorizer policy={peer,op,scope->peer==g.identity().peerId()&&op==Authorizer.Operation.DIRECTIVE_ISSUER} as Authorizer
   host=new WorkflowDeployment(g,[definition],policy);def manifest=host.manifest('test-flow',1);host.activate(manifest)
   ConsolePeerTest.until{host.status().bound.contains('test-flow')}
   def cue=new FlowInput(UUID.randomUUID().toString(),21);g.space('tasks').write(cue,Lease.of(Duration.ofMinutes(1)),manifest.tags())
   assertThat(g.space('tasks').read(Template.of(FlowOutput).where('requestId',Matchers.eq(cue.requestId())),Duration.ofSeconds(5)).orElseThrow().value()).isEqualTo(42)
   assertThatThrownBy{host.manifest('test-flow',2)}.hasMessageContaining('matching definition')
   host.retire('test-flow',2);ConsolePeerTest.until{host.status().bound.isEmpty()}
  }finally{host?.close();session.close();root.toFile().deleteDir()}
 }
}
