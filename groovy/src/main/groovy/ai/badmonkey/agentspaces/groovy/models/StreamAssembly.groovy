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
package ai.badmonkey.agentspaces.groovy.models

import ai.badmonkey.agentspaces.springai.model.wire.ModelChunk
import ai.badmonkey.agentspaces.springai.model.wire.WireGeneration
import ai.badmonkey.agentspaces.springai.model.wire.WireMessage
import ai.badmonkey.agentspaces.springai.model.wire.WirePart
import ai.badmonkey.agentspaces.springai.model.wire.WireToolCall
import ai.badmonkey.agentspaces.springai.model.wire.WireUsage
import groovy.transform.CompileStatic
import groovy.transform.PackageScope

import java.util.concurrent.CountDownLatch

/**
 * One streamed call's chunks put in order, as the Java clients' {@code ModelStreamAssembler} does: by {@code seq}
 * within an attempt, starting over when a higher attempt appears (the server that streamed died and another took the
 * request), done at the chunk marked {@code last}. Text and thinking deltas go to the caller's closures as they come.
 */
@CompileStatic
@PackageScope
final class StreamAssembly {

    private final String requestId
    private final Closure<?> onText
    private final Closure<?> onThinking
    private final Closure<?> onRestart
    private final TreeMap<Integer, ModelChunk> pending = new TreeMap<>()
    private final StringBuilder text = new StringBuilder()
    private final StringBuilder thinking = new StringBuilder()
    private final List<WireToolCall> calls = []
    private final List<WirePart> whole = []
    final CountDownLatch done = new CountDownLatch(1)
    private int attempt
    private int nextSeq
    private String finish
    private WireUsage usage
    private String model
    private String servedBy
    private String error

    StreamAssembly(String requestId, Closure<?> onText, Closure<?> onThinking, Closure<?> onRestart) {
        this.requestId = requestId
        this.onText = onText
        this.onThinking = onThinking
        this.onRestart = onRestart
    }

    synchronized void accept(ModelChunk chunk) {
        if (done.count == 0 || chunk.requestId() != requestId || chunk.attempt() < attempt) {
            return
        }
        if (chunk.attempt() > attempt) {
            if (attempt != 0 && nextSeq > 0) {
                onRestart?.call(attempt, chunk.attempt())
            }
            attempt = chunk.attempt()
            nextSeq = 0
            pending.clear()
            text.setLength(0)
            thinking.setLength(0)
            calls.clear()
            whole.clear()
        }
        if (chunk.seq() < nextSeq) {
            return
        }
        pending.putIfAbsent(chunk.seq(), chunk)
        while (done.count > 0 && pending.containsKey(nextSeq)) {
            ModelChunk next = pending.remove(nextSeq++)
            servedBy = next.servedBy()
            for (WireGeneration delta : next.deltas()) {
                if (delta.finishReason() != null) {
                    finish = delta.finishReason()
                }
                WireMessage out = delta.output()
                if (out == null) {
                    continue
                }
                if (out.text()) {
                    text.append(out.text())
                    onText?.call(out.text())
                }
                calls.addAll(out.toolCalls())
                for (WirePart part : out.parts()) {
                    if (part.kind() != WirePart.REASONING) {
                        continue
                    }
                    if (part.attributes()['partial'] == 'true') {
                        if (part.text()) {
                            thinking.append(part.text())
                            onThinking?.call(part.text())
                        }
                    } else {
                        whole << part
                    }
                }
            }
            if (next.last()) {
                usage = next.usage()
                error = next.error()
                done.countDown()
            }
        }
    }

    synchronized boolean isFinished() {
        done.count == 0
    }

    /** The stream's error, when its last chunk carried one. */
    synchronized String getError() {
        error
    }

    /** The whole answer: the text, the calls, and the reasoning, whole parts with the deltas' text where they carry none. */
    synchronized Reply reply(String model) {
        List<WirePart> reasoning = []
        if (whole.isEmpty() && thinking.length() > 0) {
            reasoning << new WirePart(WirePart.REASONING, thinking.toString(), '', null, null, null, null, [:], '', '')
        }
        for (WirePart part : whole) {
            reasoning << (part.text() || thinking.length() == 0 ? part
                    : new WirePart(part.kind(), thinking.toString(), part.summary(), null, null, null, part.payload(), part.attributes(),
                    part.origin(), part.originKind()))
        }
        new Reply(new WireMessage('assistant', text.toString(), List.copyOf(calls), [], [], [:], reasoning), finish ?: 'STOP', model,
                servedBy, usage)
    }
}
