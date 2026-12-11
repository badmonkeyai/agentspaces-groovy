/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

/**
 * Work beside the coding agents in their spaces (agentspaces-harness.md D13, §14.4): publish a Task they can claim,
 * list the open tasks and the results, read the results of this peer's tasks (its inbox), and write a Note. The
 * records and tags are the resident's: a Task carries a random {@code task.key} (a claim is a take on it), a Result
 * the {@code task.publisher} that published its task. A selected {@code team-*} space is used instead of the default
 * {@code harness-tasks} and {@code harness-notes}.
 */
class HarnessRecipes {
    static final String CATEGORY='Harness'
    static final List<Map> ENTRIES=[
        [id:'harness-task-publish',title:'Harness / publish a task',summary:'Publish a Task the coding agents in this group can claim and finish; its Result comes back to this peer.'],
        [id:'harness-task-list',title:'Harness / open tasks and results',summary:'List the open tasks, newest first, and the results of finished ones.'],
        [id:'harness-inbox',title:'Harness / my results',summary:'Read the Results of the tasks this peer published (tagged task.publisher).'],
        [id:'harness-note',title:'Harness / write a note',summary:'Write a Note the agents find when they search the group\'s notes.']
    ].collect{it+[category:CATEGORY]}.asImmutable()

    /** The task and note spaces a recipe uses: a selected team space, else the defaults. */
    static Map spaces(String selected){
        HarnessTypes.team(selected) ? [tasks:selected,notes:selected] : [tasks:HarnessTypes.TASKS,notes:HarnessTypes.NOTES]
    }

    static List<Map> build(String id,String group,String selected){
        if(!group)throw new IllegalArgumentException('Choose a configured group first.')
        Map entry=ENTRIES.find{it.id==id};if(entry==null)throw new IllegalArgumentException('Unknown harness recipe')
        Map s=spaces(selected)
        String g="group(${SnippetFactory.literal(group)})"
        String imports='import ai.badmonkey.agentspaces.harness.records.*\nimport ai.badmonkey.agentspaces.api.space.Lease\nimport ai.badmonkey.agentspaces.api.space.Template\nimport java.time.Duration\n'
        String tasks="def tasks = ${g}.space(${SnippetFactory.literal(s.tasks)})\n"
        String source
        switch(id){
            case 'harness-task-publish':source=imports+tasks+"""// Write it so someone without this notebook can finish it: what, why, where, and how to know it is done.
def task = new Task(
    'Title: one line',                  // title (required)
    'What to do and why, with the files or links that matter.',  // brief
    [],                                 // requires: skills or tools
    null,                               // harness: leave null for any agent
    null,                               // repo, e.g. 'github.com/you/repo'
    null,                               // ref: a branch or commit
    'How the result is checked.',       // acceptance
    [],                                 // inputs: artifact roots or paths
    null)                               // parent task id
// task.key: the random key an agent's claim takes the task by (as the resident writes it).
def key = new BigInteger(96, new java.security.SecureRandom()).toString(16).padLeft(24, '0')
def id = tasks.write(task, Lease.of(Duration.ofDays(7)), [(${SnippetFactory.literal(HarnessTypes.TASK_KEY)}): key]).entryId().toString()
println "Published task \$id in ${s.tasks}; agents see it in task_list and claim it with task_claim."
id
""";break
            case 'harness-task-list':source=imports+tasks+"""def open = tasks.readAllEntries(Template.of(Task), 200).sort { a, b -> b.issued() <=> a.issued() }
println "Open tasks (\${open.size()}):"
open.each { e -> println "  \${e.entryId()}  \${e.value().title()}  from \${e.issuer()}" }
def done = tasks.readAllEntries(Template.of(Result), 200).sort { a, b -> b.issued() <=> a.issued() }
println "Results (\${done.size()}):"
done.each { e -> println "  \${e.value().task()}  \${e.value().status()}: \${e.value().summary()}  by \${e.issuer()}" }
[open: open*.value(), results: done*.value()]
""";break
            case 'harness-inbox':source=imports+tasks+"""// A Result carries the agent that published its task in task.publisher: this peer's agents start with its PeerID.
def me = fleet.identity().peerId().value() + '/'
def mine = tasks.readAllEntries(Template.of(Result), 200)
    .findAll { e -> (e.tags()?.get(${SnippetFactory.literal(HarnessTypes.PUBLISHER)}) as String)?.startsWith(me) }
    .sort { a, b -> b.issued() <=> a.issued() }
mine.each { e -> def r = e.value(); println "\${r.task()}  \${r.status()}: \${r.summary()}  artifacts=\${r.artifacts()} commits=\${r.commits()} tests=\${r.tests()}" }
println "\${mine.size()} result(s) for this peer's tasks. Check the evidence before relying on one."
mine*.value()
""";break
            case 'harness-note':source=imports+"""def notes = ${g}.space(${SnippetFactory.literal(s.notes)})
def note = new Note(
    null,                               // key: an optional stable key for the note
    'Title: one line',                  // title (required)
    'The decision, discovery or gotcha, and why it matters.',  // text
    ['decision'],                       // tags
    [],                                 // refs: links, paths, task ids
    null,                               // repo
    null,                               // path
    null,                               // session
    'groovy-console')                   // harness: where it was written
def id = notes.write(note, Lease.of(Duration.ofDays(30)), [harness: 'groovy-console']).entryId().toString()
println "Wrote note \$id in ${s.notes}."
id
""";break
        }
        String where=HarnessTypes.team(selected)?'the team space **'+selected+'** (open it with a browsing notebook first)':'**'+s.tasks+'** and **'+s.notes+'**'
        String notes='## '+entry.title+'\n'+entry.summary+'\n\nTarget group: **'+group+'**, in '+where+'. Select a team-… space first to use it instead. Code runs only when explicitly executed. Agents show their user the brief of a task from this notebook before acting on it.'
        [WorkspaceStore.block('markdown',entry.title,notes),DataRecipes.cell(entry.title,source)]
    }
}
