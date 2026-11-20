/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

class FeatureRecipes {
    static final List<Map> ENTRIES=[
        [id:'feature-spaces',title:'Typed spaces / reads and writes',summary:'Write a tagged record with a lease and inspect its stored entry metadata.'],
        [id:'feature-watch',title:'Subscriptions / observe changes',summary:'Keep a managed notification subscription active while other cells write entries.'],
        [id:'feature-discovery',title:'Discovery / advertised services',summary:'Read agent and capability advertisements from the selected group.'],
        [id:'feature-content',title:'Content / publish and fetch',summary:'Publish bytes to the content swarm and fetch them locally. Requires content.enabled.'],
        [id:'feature-vote',title:'Voting / propose and decide',summary:'Open a proposal, cast a local ballot, and await a decision. Requires a configured votes space.'],
        [id:'feature-aggregate',title:'Aggregation / fleet estimate',summary:'Contribute a local value to push-sum and read a bounded estimate. Needs other peers to converge.'],
        [id:'feature-async',title:'Async / bounded space read',summary:'Write a record and await a CompletableFuture read with a finite timeout.']
    ].asImmutable()
    static List<Map> build(String id,String group,String space){
        if(!group||!space)throw new IllegalArgumentException('Choose a configured group and space first.')
        Map entry=ENTRIES.find{it.id==id};if(entry==null)throw new IllegalArgumentException('Unknown feature recipe')
        String g="group(${SnippetFactory.literal(group)})",s=g+".space(${SnippetFactory.literal(space)})"
        String ns='features.r'+UUID.randomUUID().toString().replace('-','')
        String imports='import java.time.Duration\nimport ai.badmonkey.agentspaces.api.space.Lease\n'
        String source
        switch(id){
            case 'feature-discovery':source="""import ai.badmonkey.agentspaces.api.ad.AgentCard
import ai.badmonkey.agentspaces.api.ad.CapabilityAdvertisement
println ${g}.discovery().find(AgentCard) { true }.take(200)
println ${g}.discovery().find(CapabilityAdvertisement) { true }.take(200)
""";break
            case 'feature-content':source="""// Enable agentspaces.content.enabled: true, then restart the peer.
def content = ${g}.content
def manifest = content.publish('Hello from a notebook'.getBytes('UTF-8'), name:'hello.txt', mediaType:'text/plain')
def bytes = content.fetch(manifest.root(), timeout:'5s') { it.bytes }
assert new String(bytes, 'UTF-8') == 'Hello from a notebook'
println manifest
""";break
            case 'feature-vote':source=imports+"""import ai.badmonkey.agentspaces.agent.capability.VoteClient
// Configure a space named votes before starting the peer. This is a one-voter demo.
def votes = ${g}.capability(VoteClient)
def id = 'notebook-' + UUID.randomUUID()
def lease = Lease.of(Duration.ofMinutes(2))
votes.propose(id, 'Approve the sample?', ['yes','no'], 1, lease)
votes.castBallot(id, 'yes', lease)
def deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5)
while (!votes.decision(id).present && System.nanoTime() < deadline) Thread.sleep(50)
assert votes.decision(id).present : 'Decision not observed within five seconds'
println votes.decision(id).get()
""";break
            case 'feature-aggregate':source=imports+"""import ai.badmonkey.agentspaces.agent.capability.AggregateClient
// Use a shared epoch id across participating peers; change it for a new round.
def aggregate = ${g}.capability(AggregateClient)
aggregate.start('notebook-load', 7d)
def estimate = aggregate.awaitEstimate('notebook-load', Duration.ofSeconds(1))
println estimate.present ? estimate.asDouble : 'No fleet estimate yet; add another participating peer.'
""";break
        }
        String notes='## '+entry.title+'\n'+entry.summary+'\n\nTarget group: **'+group+'**. Code runs only when explicitly executed. Configuration prerequisites are shown in source; this recipe does not change YAML.'
        if(source)return [WorkspaceStore.block('markdown',entry.title,notes),DataRecipes.cell(entry.title,source)]
        String prefix="import ${ns}.*\n"+imports+"def lane = ${s}\n"
        String write="lane.write(new Example(UUID.randomUUID().toString(), 'hello'), Lease.of(Duration.ofMinutes(2)), [origin:'notebook'])\n"
        List<Map> blocks=[WorkspaceStore.block('markdown',entry.title,notes),DataRecipes.cell(entry.title+' · Types','package '+ns+'\nrecord Example(String id, String message) {}\n','setup')]
        if(id=='feature-watch'){
            blocks<<DataRecipes.cell('Observe typed changes',prefix+"console.manage(lane.notify(ai.badmonkey.agentspaces.api.space.Template.of(Example), { event -> println event }, Lease.of(Duration.ofMinutes(2))))\n",'worker')
            blocks<<DataRecipes.cell('Write an observed object',prefix+write)
        }else{
            source=prefix+write
            source+=id=='feature-async'?"println lane.readAsync(Example, timeout:'2s').get(3, java.util.concurrent.TimeUnit.SECONDS)\n":"println lane.readAllEntries(ai.badmonkey.agentspaces.api.space.Template.of(Example), 200)\n"
            blocks<<DataRecipes.cell(entry.title,source)
        }
        blocks
    }
}
