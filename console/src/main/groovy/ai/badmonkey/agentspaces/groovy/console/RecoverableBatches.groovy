/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console
import ai.badmonkey.agentspaces.groovy.Agents
import ai.badmonkey.agentspaces.api.space.*
import ai.badmonkey.agentspaces.groovy.console.agents.AgentProtocols.*
import java.time.Duration
/** Space-held checkpoints resume after worker loss while a replica and the leases survive. */
class RecoverableBatches {
 static String fingerprint(List source){java.security.MessageDigest.getInstance('SHA-256').digest(WorkspaceStore.JSON.writeValueAsBytes(source.collect{it.doubleValue()})).encodeHex().toString()}
 static def worker(List<Number> source,String lane='tasks'){
  if(source.size()>100000||source.any{!Double.isFinite(it.doubleValue())})throw new IllegalArgumentException('Source must be at most 100000 finite numbers')
  List<Double> values=source.collect{it.doubleValue()}.asImmutable()
  Agents.agent([description:'Recoverable paged sum; checkpoint is the atomic take result',goals:['Process finite batches with space-held checkpoints']],'recoverable-batches'){
   take(Batch,space:lane,returns:Checkpoint,lease:'10s',resultLease:'1h'){batch->
    if(batch.sourceHash()!=fingerprint(values))throw new IllegalArgumentException('Source changed; use a new job id')
    if(batch.offset()<0||batch.offset()>values.size()||batch.pageSize()<1||batch.pageSize()>200||!Double.isFinite(batch.total()))throw new IllegalArgumentException('Invalid batch cursor')
    int end=Math.min(batch.offset()+batch.pageSize(),values.size())
    double total=batch.total();for(int i=batch.offset();i<end;i++)total+=values[i]
    if(!Double.isFinite(total))throw new IllegalArgumentException('Batch total overflow')
    new Checkpoint(batch.requestId(),batch.job(),batch.sourceHash(),batch.offset(),end==values.size()?-1:end,end,total)
   }
  }
 }
 static Optional<Checkpoint> latest(def g,String lane,String job){
  def rows=g.space(lane).readAll(Template.of(Checkpoint).where('job',Matchers.eq(job)),1000)
  Optional.ofNullable(rows.max{it.count()})
 }
 static Object resume(def g,String lane,String job,String sourceHash,int pageSize=100){
  if(!job||job.length()>128||pageSize<1||pageSize>200)throw new IllegalArgumentException('Choose a bounded job id and page size')
  def checkpoint=latest(g,lane,job).orElse(null)
  if(checkpoint!=null&&checkpoint.sourceHash()!=sourceHash)throw new IllegalArgumentException('Checkpoint belongs to a different source')
  if(checkpoint?.nextOffset()==-1)return checkpoint
  int offset=checkpoint?.nextOffset()?:0
  def request=new Batch(job+':'+offset,job,sourceHash,offset,pageSize,checkpoint?.total()?:0d)
  // Deterministic request identities support at-least-once resubmission, not exactly-once external effects.
  g.space(lane).write(request,Lease.of(Duration.ofMinutes(10)))
  g.space(lane).read(Template.of(Checkpoint).where('requestId',Matchers.eq(request.requestId())),Duration.ofSeconds(5)).orElseThrow{new IllegalStateException('Worker unavailable; keep the job id and resume later')}
 }
}
