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
import ai.badmonkey.agentspaces.groovy.support.Fleets
import ai.badmonkey.agentspaces.runtime.FleetRuntime
import ai.badmonkey.agentspaces.springai.model.wire.ModelCancel
import ai.badmonkey.agentspaces.springai.model.wire.ModelChunk
import ai.badmonkey.agentspaces.springai.model.wire.ModelRequest
import ai.badmonkey.agentspaces.springai.model.wire.WireGeneration
import ai.badmonkey.agentspaces.springai.model.wire.WireMessage
import ai.badmonkey.agentspaces.springai.model.wire.WirePart
import ai.badmonkey.agentspaces.springai.model.wire.WirePayload
import ai.badmonkey.agentspaces.springai.model.wire.WireUsage
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout

import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList

import static ai.badmonkey.agentspaces.api.space.Matchers.eq

/**
 * Streaming through {@link Models} (srad/agentspaces-springai-agent.md §10.16): chunks in order within an attempt, a
 * restart when another server takes the request, thinking deltas and the whole signed reasoning, and a cancel at the
 * timeout. The server is a script over the records a Spring AI or LangChain4j model server writes.
 */
class ModelStreamTest {

    private static ModelChunk chunk(String id, int attempt, int seq, String text, List<WirePart> parts, boolean last) {
        new ModelChunk(id, attempt, seq, [new WireGeneration(new WireMessage('assistant', text, [], [], [], [:], parts), last ? 'STOP' : null)],
                last, last ? new WireUsage(4, 6, 10) : null, null, "server-a${attempt}")
    }

    @Test
    @Timeout(60)
    void chunksArriveInOrderAndAHigherAttemptStartsTheStreamOver() {
        Fleets.start(Fleets.freePort(), 0, 'model-requests').withCloseable { FleetRuntime fleet ->
            Space space = fleet.context().group().space('model-requests')
            Thread server = Thread.start('scripted-streamer') {
                def taken = space.take(Template.of(ModelRequest).where('model', eq('thinker')), Lease.of(Duration.ofSeconds(30)), Duration.ofSeconds(20))
                ModelRequest r = taken.get().entry()
                assert r.stream()
                // attempt 1 streams a little, then its server "dies"; attempt 2 streams the whole answer, out of order
                space.write(chunk(r.requestId(), 1, 0, 'Take th', [], false), Lease.of(Duration.ofMinutes(1)))
                Thread.sleep(300)
                def partial = new WirePart(WirePart.REASONING, 'weighing rail', '', null, null, null, null, [partial: 'true'], '', '')
                def signed = new WirePart(WirePart.REASONING, '', '', null, null, null, new WirePayload('anthropic', 'signature', 'sig-S1'), [:], '', '')
                space.write(chunk(r.requestId(), 2, 1, 'ICE 578', [signed], true), Lease.of(Duration.ofMinutes(1)))
                space.write(chunk(r.requestId(), 2, 0, 'Take the ', [partial], false), Lease.of(Duration.ofMinutes(1)))
                space.complete(taken.get())
            }
            List<String> texts = new CopyOnWriteArrayList<>()
            List<String> thoughts = new CopyOnWriteArrayList<>()
            List<List<Integer>> restarts = new CopyOnWriteArrayList<>()
            Reply reply = Models.over(fleet, model: 'thinker', timeout: '20s').stream(
                    onText: { String t -> texts << t }, onThinking: { String t -> thoughts << t },
                    onRestart: { int from, int to -> restarts << [from, to] }) { user 'Which way?' }
            server.join(5_000)

            assert reply.text == 'Take the ICE 578'
            assert restarts == [[1, 2]]
            assert texts == ['Take th', 'Take the ', 'ICE 578']
            assert thoughts == ['weighing rail']
            assert reply.reasoning.size() == 1
            assert reply.thinking == 'weighing rail'
            assert reply.reasoning[0].payload().data() == 'sig-S1'
            assert reply.usage.totalTokens() == 10
            assert reply.servedBy == 'server-a2'
        }
    }

    @Test
    @Timeout(60)
    void aStreamThatDoesNotFinishIsCancelledAtTheTimeout() {
        Fleets.start(Fleets.freePort(), 0, 'model-requests').withCloseable { FleetRuntime fleet ->
            Space space = fleet.context().group().space('model-requests')
            Thread server = Thread.start('stalled-streamer') {
                def taken = space.take(Template.of(ModelRequest).where('model', eq('slow')), Lease.of(Duration.ofSeconds(30)), Duration.ofSeconds(20))
                space.write(chunk(taken.get().entry().requestId(), 1, 0, 'hm', [], false), Lease.of(Duration.ofMinutes(1)))
            }
            String failure = null
            try {
                Models.over(fleet, model: 'slow', timeout: '2s').stream { user 'Which way?' }
            } catch (IllegalStateException e) {
                failure = e.message
            }
            server.join(5_000)
            assert failure?.contains('did not finish within')
            assert Fleets.await(Duration.ofSeconds(10)) { !space.readAll(Template.of(ModelCancel), 10).isEmpty() }
            assert space.readAll(Template.of(ModelCancel), 10)[0].requester() == fleet.identity().peerId().value()
        }
    }
}
