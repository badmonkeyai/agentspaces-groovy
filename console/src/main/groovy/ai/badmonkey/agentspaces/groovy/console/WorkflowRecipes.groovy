/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

/** Source-only patterns adapted from AgenticWorkflow and the Groovy agent DSL tests. */
class WorkflowRecipes {
    static final List<Map> ENTRIES=[
        [id:'beacon',title:'Beacon / share a fleet',summary:'Publish a signed join URL from the current peer. Stop the cell to close its HTTP server.'],
        [id:'queue',title:'Work queue / competing workers',summary:'A leased take transforms one task into one result. Add peers to share work; external effects still need idempotency.'],
        [id:'pubsub',title:'Publish / subscribe',summary:'Notify reacts without consuming the input. Independent subscribers can observe the same entry.'],
        [id:'pipeline',title:'Two-stage pipeline',summary:'Two typed stages communicate through space entries instead of calling each other.'],
        [id:'route',title:'Filter / route',summary:'Two take clauses select high and low priorities with explicit field predicates.'],
        [id:'forkjoin',title:'Fork / correlated join',summary:'Publish two typed branches, then join matching correlation ids with a leased join.'],
        [id:'reduce',title:'Running reduction',summary:'Consume tagged contributions and keep a leased accumulator per correlation key.'],
        [id:'reply',title:'Request / correlated reply',summary:'Send a request with a unique id and wait a bounded time for its matching reply.'],
        [id:'semantic',title:'Semantic discovery',summary:'Query group providers by meaning. Requires semantic-discovery enabled in the peer configuration.']
    ].collect{Collections.unmodifiableMap(it)}.asImmutable()

    static List<Map> build(String id,String group,String space){
        Map entry=ENTRIES.find{it.id==id}
        if(entry==null)throw new IllegalArgumentException('Unknown workflow recipe: '+id)
        if(id=='beacon')return [WorkspaceStore.block('markdown',entry.title,'## Beacon / share a fleet\n'+entry.summary+'\n\nStart the notebook peer first. The code binds loopback HTTP on a free port and prints the URL and join settings. For another machine, configure reachable peer and HTTP addresses. Inserting this recipe starts nothing.'),cell('Publish a join beacon',SnippetFactory.beacon(),'worker')]
        if(!group||!space)throw new IllegalArgumentException('Choose a group and space, or configure the notebook peer before inserting this recipe.')
        if(id=='semantic')return [WorkspaceStore.block('markdown',entry.title,'## Semantic discovery\n'+entry.summary+'\n\nSet `agentspaces.capabilities.semantic-discovery: true`, restart the peer, then run the query. It uses group provider routing, not a pinned issuer. Edit the query text before running.'),cell('Query semantic providers',SnippetFactory.capability(group,'aspace:cap/semantic-discovery','shipping'))]
        String namespace='recipes.r'+UUID.randomUUID().toString().replace('-','')
        String lane="group(${SnippetFactory.literal(group)}).space(${SnippetFactory.literal(space)})"
        String workerName='recipe-'+id+'-'+namespace.tokenize('.').last()
        String types='record Input(String id, int value) {}\nrecord Result(String id, String value) {}\n'
        String clauses,send,result='Result'
        switch(id){
            case 'queue':case 'reply':
                clauses="""take(Input, space: ${SnippetFactory.literal(space)}, lease: '10s', pollTimeout: '200ms', returns: Result) { Input task ->
        new Result(task.id(), 'processed:' + task.value())
    }"""
                send="lane.write(new Input(runId, 7), lease)";break
            case 'pubsub':
                clauses="""notify(Input, space: ${SnippetFactory.literal(space)}, returns: Result) { Input event ->
        new Result(event.id(), 'observed:' + event.value())
    }"""
                send="lane.write(new Input(runId, 7), lease)";break
            case 'pipeline':
                types+='record Intermediate(String id, int value) {}\n'
                clauses="""take(Input, space: ${SnippetFactory.literal(space)}, pollTimeout: '200ms', returns: Intermediate) { Input task ->
        new Intermediate(task.id(), task.value() * 2)
    }
    take(Intermediate, space: ${SnippetFactory.literal(space)}, pollTimeout: '200ms', returns: Result) { Intermediate task ->
        new Result(task.id(), 'stage-two:' + task.value())
    }"""
                send="lane.write(new Input(runId, 7), lease)";break
            case 'route':
                clauses="""take(Input, name: 'high', space: ${SnippetFactory.literal(space)}, where: ['value>=5'], pollTimeout: '200ms', returns: Result) { Input task ->
        new Result(task.id(), 'high')
    }
    take(Input, name: 'low', space: ${SnippetFactory.literal(space)}, where: ['value<5'], pollTimeout: '200ms', returns: Result) { Input task ->
        new Result(task.id(), 'low')
    }"""
                send="lane.write(new Input(runId, 7), lease)\nlane.write(new Input(runId + '-low', 2), lease)";break
            case 'forkjoin':
                types+='record Left(String id, int value) {}\nrecord Right(String id, int value) {}\n'
                clauses="""notify(Input, space: ${SnippetFactory.literal(space)}, produces: [Left, Right]) { Input task ->
        [new Left(task.id(), task.value()), new Right(task.id(), task.value() * 2)]
    }
    join(space: ${SnippetFactory.literal(space)}, key: 'id', mode: 'leased', takeLease: '5s', pollTimeout: '200ms', resultSpace: ${SnippetFactory.literal(space)}, returns: Result,
        parts: [[value: Left], [value: Right]]) { joined ->
        new Result(joined.key(), 'joined:' + (joined.get(Left).value() + joined.get(Right).value()))
    }"""
                send="lane.write(new Input(runId, 7), lease)";break
            case 'reduce':
                types='record Input(String id, int value) {}\nrecord Total(String id, int value) {}\n';result='Total'
                clauses="""reduce(Total, Input, name: 'sum', space: ${SnippetFactory.literal(space)}, keyTag: 'batch', lease: '5s', accumulatorLease: '2m', pollTimeout: '200ms') { Total acc, Input item ->
        new Total(item.id(), (acc == null ? 0 : acc.value()) + item.value())
    }"""
                send="lane.write(new Input(runId, 3), lease, [batch: runId])\nlane.write(new Input(runId, 4), lease, [batch: runId])";break
        }
        String worker="""import ${namespace}.*
// This handle belongs to this cell: stop/replacement closes the worker.
console.manage(group(${SnippetFactory.literal(group)}).bind(agent(${SnippetFactory.literal(workerName)}) {
    ${clauses}
}))
"""
        String wait=id=='reduce'?"""def deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(10)
def result
while (System.nanoTime() < deadline) {
    result = ai.badmonkey.agentspaces.agent.reduce.Reductions.current(lane, Total, ${SnippetFactory.literal(workerName+'.sum')}, runId)
    if (result.present && result.get().value().value() == 7) break
    Thread.sleep(50)
}
assert result?.present && result.get().value().value() == 7 : 'Accumulator did not reach 7 within 10 seconds'
println result.get().value()
""":"""def result = lane.read(${result}, timeout: '10s', where: [id: runId])
assert result.present : 'No matching result within 10 seconds'
println result.get()
"""
        if(id=='route')wait+="assert lane.read(Result, timeout: '10s', where: [id: runId + '-low']).get().value() == 'low'\n"
        String source="""import ${namespace}.*
import ai.badmonkey.agentspaces.api.space.Lease
import java.time.Duration
// A fresh correlation id keeps this run separate from earlier sample inputs.
def runId = UUID.randomUUID().toString()
def lane = ${lane}
def lease = Lease.of(Duration.ofMinutes(2))
${send}
${wait}
"""
        String notes="## ${entry.title}\n${entry.summary}\n\nTarget: **${group} / ${space}**. Start the configured peer, then run Types, Worker, and Sample in order (or Run notebook). The recipe uses unique record names and the selected existing space; it does not change peer configuration. Stop the Worker cell to release its handles. Sample inputs and results have leases. Rerunning Sample sends fresh work; stopping a cell does not roll back entries. Reset Context is required after editing record definitions.\n\nLeased takes can be retried after failures; they do not make external side effects exactly once. A reply timeout is an observation limit, not cancellation of work."
        if(id=='reduce')notes+='\n\nThe accumulator expires after two idle minutes; later input starts a new total. The sample reads the current accumulator through Reductions.current.'
        if(id=='forkjoin')notes+='\n\nBoth branches carry the same id. Leased join consumes matching branch entries; duplicate effects still need application idempotency.'
        [WorkspaceStore.block('markdown',entry.title,notes),cell(entry.title+' · Types','package '+namespace+'\n'+types,'setup'),cell(entry.title+' · Worker',worker,'worker'),cell(entry.title+' · Sample',source)]
    }
    private static Map cell(String title,String source,String role='action'){Map b=WorkspaceStore.block('code',title,source);b.role=role;b}
}
