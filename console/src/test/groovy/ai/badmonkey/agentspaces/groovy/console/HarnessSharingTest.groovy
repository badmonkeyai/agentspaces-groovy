/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import ai.badmonkey.agentspaces.api.space.Lease
import ai.badmonkey.agentspaces.api.space.Matchers
import ai.badmonkey.agentspaces.api.space.Template
import ai.badmonkey.agentspaces.groovy.Fleet
import ai.badmonkey.agentspaces.harness.records.*
import ai.badmonkey.agentspaces.runtime.FleetRuntime
import ai.badmonkey.agentspaces.runtime.PropertiesLoader
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.io.TempDir
import java.nio.file.*
import java.time.Duration
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*

/** The console works in the coding agents' spaces: same record names, purposes of team spaces, tasks both ways. */
class HarnessSharingTest {
    @TempDir Path dir

    @Test void spacesMapToTheirHarnessRecords(){
        assertThat(HarnessTypes.typesFor('harness-tasks')).containsExactly(Task.name,Progress.name,Result.name)
        assertThat(HarnessTypes.typesFor('harness-spaces')).containsExactly(SpaceInfo.name)
        assertThat(HarnessTypes.typesFor('team-demo')).containsExactly(Task.name,Progress.name,Result.name,Note.name)
        assertThat(HarnessTypes.typesFor('team-demo',['notes'])).containsExactly(Note.name)
        assertThat(HarnessTypes.typesFor('team-demo',['artifacts'])).contains(Task.name,Note.name)
        assertThat(HarnessTypes.typesFor('orders')).isEmpty()
        assertThat(HarnessTypes.typesFor('team-')).isEmpty() // not a created space's name
        assertThat(HarnessTypes.localName('aspace:harness/Task@1')).isEqualTo(Task.name)
        assertThat(HarnessTypes.localName('shop.Order#v1')).isEqualTo('shop.Order')
        assertThat(HarnessTypes.localName('aspace:other/Thing@1')).isNull()
        assertThat(HarnessTypes.registry().register(Task)).isEqualTo('aspace:harness/Task@1')
        assertThat(HarnessTypes.registry().register(PwsAddress)).isEqualTo(PwsAddress.name+'#v1') // others as before
        assertThat(PwsAddress.SPACES).contains('files','harness-tasks','harness-notes','harness-spaces')
        assertThat(HarnessRecipes.spaces('team-demo')).isEqualTo([tasks:'team-demo',notes:'team-demo'])
        assertThat(HarnessRecipes.spaces('files')).isEqualTo([tasks:'harness-tasks',notes:'harness-notes'])
        assertThat(RecipeBook.CATEGORIES).contains('Harness')
        assertThat(RecipeBook.CATEGORIES.takeRight(2)).containsExactly('Connect','Charts')
        assertThat(RecipeBook.ENTRIES.findAll{it.category=='Harness'}*.id).containsExactly('harness-task-publish','harness-task-list','harness-inbox','harness-note')
        assertThat(RecipeBook.build('harness-task-publish','home','team-demo',null)[1].source).contains("space('team-demo')","'task.key'")
        assertThatThrownBy{RecipeBook.build('harness-task-publish',null,null,null)}.hasMessageContaining('group')
    }

    Path yaml(String name,int port,int seed,List<String> spaces){
        Path path=dir.resolve(name+'.yaml')
        Files.writeString(path,"""agentspaces:
  bind: 127.0.0.1:$port
  tick-millis: 100
  security:
    profile: dev-local
  groups:
    - name: home
      founding: harness-sharing-test-v1
      ${seed?"seeds: ['127.0.0.1:$seed']":''}
      spaces:
${spaces.collect{"        - name: $it\n          settle-window-millis: 100"}.join('\n')}
""")
        path
    }

    @Test @Timeout(120L) void consoleAndAgentShareTasksNotesAndATeamSpace(){
        int agentPort=LocalPorts.one()
        // The agents' side, naming its records as the resident does (aspace:harness/Name@1).
        FleetRuntime agent=Fleet.builder(PropertiesLoader.yaml(yaml('agent',agentPort,0,
                ['harness-tasks','harness-notes','harness-spaces','team-demo']))).schemaRegistry(new HarnessSchemas()).start()
        def console=new IsolatedSession()
        try{
            def home=agent.context('home').group()
            home.space('harness-spaces').write(new SpaceInfo('team-demo','Review the parser change together',null,['tasks','notes']),
                    Lease.of(Duration.ofMinutes(10)))
            Map config=PeerConfiguration.load(yaml('console',LocalPorts.one(),agentPort,PwsAddress.SPACES))
            Path path=dir.resolve('console-peer.yaml');PeerConfiguration.save(path,config)
            console.start(path,'home').get(20,TimeUnit.SECONDS)
            // Registered up front: a notebook in a harness group needs no Types cell.
            assertThat(console.schemas.names()).contains(Task.name,Result.name,Note.name,SpaceInfo.name)

            // The Fleet catalog: the team space the agent opened, with what it is for and who made it.
            def observation=new RemoteObservation(console)
            Map team
            ConsolePeerTest.until{team=observation.snapshot().groups[0].spaceCatalog.find{it.space=='team-demo'};team?.advertised&&team?.purpose}
            assertThat(team.purpose).isEqualTo('Review the parser change together')
            assertThat(team.createdBy as String).startsWith(agent.identity().peerId().value()+'/')
            assertThat(team.attached).isFalse()
            assertThat(team.types).contains(Task.name,Note.name)
            Map tasksRow=observation.snapshot().groups[0].spaceCatalog.find{it.space=='harness-tasks'}
            assertThat(tasksRow.types).contains(Task.name,Result.name)

            // The console publishes a task; the agent reads it under its harness name, with a claim key.
            String id=console.evaluate(RecipeBook.build('harness-task-publish','home','harness-tasks',null)[1]).get(15,TimeUnit.SECONDS) as String
            def tasks=home.space('harness-tasks')
            ConsolePeerTest.until{tasks.readAllEntries(Template.of(Task),200).any{it.entryId().toString()==id}}
            def published=tasks.readAllEntries(Template.of(Task),200).find{it.entryId().toString()==id}
            assertThat(published.type()).isEqualTo('aspace:harness/Task@1')
            assertThat(published.value().title()).isEqualTo('Title: one line')
            String key=published.tags()[HarnessTypes.TASK_KEY]
            assertThat(key).matches('[0-9a-f]{24}')

            // The agent claims it by its key (a take) and answers with a Result for the publisher.
            def taken=tasks.take(Template.of(Task).whereTag(HarnessTypes.TASK_KEY,Matchers.eq(key)),Lease.of(Duration.ofMinutes(1)),Duration.ofSeconds(10))
            assertThat(taken).isPresent()
            tasks.write(new Result(id,'completed','Parser fixed',[],['abc123'],'12 passed',null),Lease.of(Duration.ofMinutes(10)),
                    [(HarnessTypes.PUBLISHER):published.issuer().toString()])
            tasks.write(new Result('other','completed','Not for this peer',[],[],null,null),Lease.of(Duration.ofMinutes(10)),
                    [(HarnessTypes.PUBLISHER):agent.identity().peerId().value()+'/someone'])
            List inbox
            ConsolePeerTest.until{inbox=console.evaluate(RecipeBook.build('harness-inbox','home','harness-tasks',null)[1]).get(15,TimeUnit.SECONDS) as List;inbox.size()==1}
            assertThat(String.valueOf(inbox[0])).contains('Parser fixed')
            Map listed=console.evaluate(RecipeBook.build('harness-task-list','home','harness-tasks',null)[1]).get(15,TimeUnit.SECONDS) as Map
            assertThat(listed.results).hasSize(2)

            // A note from the console reaches the agents' notes.
            String note=console.evaluate(RecipeBook.build('harness-note','home','harness-tasks',null)[1]).get(15,TimeUnit.SECONDS) as String
            ConsolePeerTest.until{home.space('harness-notes').readAllEntries(Template.of(Note),200).any{it.entryId().toString()==note&&it.value().harness()=='groovy-console'}}
        }finally{console.close();agent.close()}
    }
}
