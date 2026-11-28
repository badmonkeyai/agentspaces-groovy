package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.nio.file.*
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*
class RecoveryRestartTest {
 @Test @Timeout(70L) void anotherReplicaPreservesCheckpointAcrossPeerReplacement(){
  Path root=Files.createTempDirectory('recovery-peers-');def owner=new SessionKernel(),keeper=new SessionKernel(),replacement=new SessionKernel()
  try{
   def fixture=new ConsolePeerTest(temp:root);int ownerPort=LocalPorts.one(),keeperPort=LocalPorts.one()
   owner.start(fixture.config('owner',ownerPort),'shop').get(15,TimeUnit.SECONDS)
   keeper.start(fixture.config('keeper',keeperPort,ownerPort),'shop').get(15,TimeUnit.SECONDS)
   List values=(1..520).toList();String hash=RecoverableBatches.fingerprint(values)
   def first=owner.runtime.context('shop').group(),replica=keeper.runtime.context('shop').group()
   first.bind(RecoverableBatches.worker(values,'orders'))
   assertThat(RecoverableBatches.resume(first,'orders','job',hash,100).count()).isEqualTo(100)
   ConsolePeerTest.until{RecoverableBatches.latest(replica,'orders','job').present}
   owner.close()
   replacement.start(fixture.config('replacement',LocalPorts.one(),keeperPort),'shop').get(15,TimeUnit.SECONDS)
   def group=replacement.runtime.context('shop').group();group.bind(RecoverableBatches.worker(values,'orders'))
   ConsolePeerTest.until{RecoverableBatches.latest(group,'orders','job').present}
   def checkpoint
   6.times{checkpoint=RecoverableBatches.resume(group,'orders','job',hash,100)}
   assertThat(checkpoint.total()).isEqualTo(135460d)
   assertThat(checkpoint.count()).isEqualTo(520)
   assertThatThrownBy{RecoverableBatches.resume(group,'orders','job','changed-source',100)}.hasMessageContaining('different source')
  }finally{replacement.close();keeper.close();owner.close();root.toFile().deleteDir()}
 }
}
