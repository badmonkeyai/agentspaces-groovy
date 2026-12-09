/*
 * Copyright 2026 Bad Monkey, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package ai.badmonkey.agentspaces.groovy

import ai.badmonkey.agentspaces.api.space.Lease
import ai.badmonkey.agentspaces.api.space.Space
import ai.badmonkey.agentspaces.api.space.Template
import ai.badmonkey.agentspaces.groovy.models.Models
import ai.badmonkey.agentspaces.groovy.models.Reply
import ai.badmonkey.agentspaces.groovy.models.Session
import ai.badmonkey.agentspaces.groovy.models.Sessions
import ai.badmonkey.agentspaces.groovy.support.Fleets
import ai.badmonkey.agentspaces.runtime.FleetRuntime
import ai.badmonkey.agentspaces.springai.model.wire.ModelRequest
import ai.badmonkey.agentspaces.springai.model.wire.ModelResponse
import ai.badmonkey.agentspaces.springai.model.wire.WireGeneration
import ai.badmonkey.agentspaces.springai.model.wire.WireMessage
import ai.badmonkey.agentspaces.springai.model.wire.WirePart
import ai.badmonkey.agentspaces.springai.model.wire.WirePayload
import ai.badmonkey.agentspaces.springai.model.wire.WireUsage
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout

import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

import static ai.badmonkey.agentspaces.api.space.Matchers.eq

/**
 * Message parts from Groovy with no model framework (srad/agentspaces-springai-agent.md §10.15): {@link Models} calls
 * the fleet model service and {@link Sessions} keeps the conversation in the shared session log, and a model's
 * reasoning with its provider signature arrives intact both ways: from the model, back to the model on the next turn,
 * and through the log to another peer.
 *
 * <p>The model server here is a script over the same records a Spring AI or LangChain4j model server writes; the
 * cross-framework test in agentspaces-springai runs the wrappers against Spring's own server.
 */
class MessagePartsInteropTest {

    /** A thinking model on the server peer: answers with reasoning signed {@code sig-1}, and records what it was sent. */
    static class ScriptedThinker implements AutoCloseable {
        final List<ModelRequest> received = new CopyOnWriteArrayList<>()
        final AtomicBoolean running = new AtomicBoolean(true)
        final Thread thread

        ScriptedThinker(Space space) {
            thread = Thread.start('scripted-thinker') {
                def template = Template.of(ModelRequest).where('model', eq('thinker'))
                while (running.get()) {
                    def taken = space.take(template, Lease.of(Duration.ofSeconds(30)), Duration.ofMillis(200))
                    if (!taken.present) {
                        continue
                    }
                    ModelRequest request = taken.get().entry()
                    received << request
                    def reasoning = new WirePart(WirePart.REASONING, "weighing rail, turn ${received.size()}", '', null,
                            null, null, new WirePayload('anthropic', 'signature', 'sig-1'), [:], '', '')
                    def answer = new WireMessage('assistant', 'Take the ICE 578', [], [], [], [:], [reasoning])
                    space.complete(taken.get(), new ModelResponse(request.requestId(), 'thinker',
                            [new WireGeneration(answer, 'STOP')], new WireUsage(12, 30, 42), null, 'scripted', 1),
                            Lease.of(Duration.ofMinutes(2)))
                }
            }
        }

        @Override
        void close() {
            running.set(false)
            thread.join(2_000)
        }
    }

    @Test
    @Timeout(120)
    void groovyCodeCarriesReasoningAndItsSignatureThroughTheModelServiceAndTheSessionLog() {
        int seed = Fleets.freePort()
        Fleets.start(seed, 0, 'model-requests', 'conversations').withCloseable { FleetRuntime server ->
            Fleets.start(Fleets.freePort(), seed, 'model-requests', 'conversations').withCloseable { FleetRuntime client ->
                new ScriptedThinker(server.context().group().space('model-requests')).withCloseable { thinker ->
                    def models = Models.over(client, model: 'thinker', timeout: '30s')

                    // From the model: the reasoning and its signature.
                    Reply first = models.chat { user 'which way?' }
                    assert first.text == 'Take the ICE 578'
                    assert first.thinking == 'weighing rail, turn 1'
                    assert first.reasoning[0].payload().data() == 'sig-1'
                    assert first.usage.totalTokens() == 42

                    // Back to the model: the earlier reply's reasoning, signature and all, rides the next request.
                    Reply second = models.chat {
                        user 'which way?'
                        assistant first
                        user 'and after Basel?'
                    }
                    assert second.thinking == 'weighing rail, turn 2'
                    WireMessage replayed = thinker.received[1].messages()[1]
                    assert replayed.role() == 'assistant'
                    assert replayed.parts()[0].kind() == WirePart.REASONING
                    assert replayed.parts()[0].payload().data() == 'sig-1'

                    // Through the session log: the conversation on another peer, parts intact.
                    Session trip = Sessions.over(client, agent: 'groovy')['trip-G1']
                    trip << 'which way?' << first
                    Session read = Sessions.over(server)['trip-G1']
                    assert Fleets.await(Duration.ofSeconds(30)) { read.messages.size() == 2 }
                    assert read.messages[1].parts()[0].payload().data() == 'sig-1'

                    // A turn through the session: the history goes to the model, the turn and the answer are appended.
                    Reply third = trip.chat(models) { user 'and after Basel?' }
                    assert third.thinking == 'weighing rail, turn 3'
                    assert thinker.received[2].messages()*.role() == ['user', 'assistant', 'user']
                    assert thinker.received[2].messages()[1].parts()[0].payload().data() == 'sig-1'
                    assert trip.events*.seq() == [1L, 2L, 3L, 4L]
                    assert trip.events*.version() == [1L, 2L, 3L, 3L]   // each append is a version; the turn is one
                    assert trip.messages*.role() == ['user', 'assistant', 'user', 'assistant']

                    trip.delete()
                    assert !trip.exists()
                    assert trip.messages.empty
                }
            }
        }
    }

    @Test
    void aBoundaryKeepsOnlyTheEventsItNamesAndWhatFollowsIt() {
        def event = { String eventId, long seq, String type, String text ->
            new ai.badmonkey.agentspaces.springai.model.wire.SessionEventRecord(eventId, 's', seq, 1L,
                    java.time.Instant.EPOCH, type, 'USER', text,
                    type == 'MESSAGE' ? new WireMessage('user', text, [], [], [], [:]) : null,
                    type == 'COMPACTION' ? [pinnedEventIds: '["e1"]', summaryEventIds: '[]', preservedEventIds: '[]']
                            : [:], [:], false)
        }
        def log = [event('e1', 1, 'MESSAGE', 'pinned'), event('e2', 2, 'MESSAGE', 'dropped'),
                   event('b', 3, 'COMPACTION', ''), event('e4', 4, 'MESSAGE', 'after')]
        assert Session.activeView(log)*.text() == ['pinned', 'after']
        assert Session.ids('["a","b"]') == ['a', 'b']
        assert Session.ids('[]').empty
        assert Session.ids(null).empty
    }
}
