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

import ai.badmonkey.agentspaces.springai.model.wire.ModelResponse
import ai.badmonkey.agentspaces.springai.model.wire.WireMessage
import ai.badmonkey.agentspaces.springai.model.wire.WirePart
import ai.badmonkey.agentspaces.springai.model.wire.WireToolCall
import ai.badmonkey.agentspaces.springai.model.wire.WireUsage
import groovy.transform.CompileStatic

/**
 * A model's answer through the fleet model service: its text, its reasoning parts (each with the provider's payload,
 * such as a signature, that the model needs back on the next turn), the tool calls it asked for, and the usage.
 *
 * <p>Hand the reply back to the next call ({@code assistant reply}) or append it to a session ({@code session << reply})
 * and its reasoning goes with it, so a model that signs its thinking can continue.
 */
@CompileStatic
final class Reply {

    /** The assistant message as the wire carries it, parts included. */
    final WireMessage message
    /** Why the model stopped, as the server reported it, or null. */
    final String finishReason
    /** The model that answered. */
    final String model
    /** The peer that served the request. */
    final String servedBy
    /** The tokens the server reported, or null. */
    final WireUsage usage

    Reply(WireMessage message, String finishReason, String model, String servedBy, WireUsage usage) {
        this.message = message
        this.finishReason = finishReason
        this.model = model
        this.servedBy = servedBy
        this.usage = usage
    }

    static Reply of(ModelResponse response) {
        def generation = response.generations().find { it?.output() != null }
        WireMessage output = generation?.output() ?: new WireMessage('assistant', '', [], [], [], [:])
        new Reply(output, generation?.finishReason(), response.model(), response.servedBy(), response.usage())
    }

    /** The answer's text, empty when the model only called tools. */
    String getText() {
        message.text() ?: ''
    }

    /** The reasoning parts, in order; empty for a model that does not reason. */
    List<WirePart> getReasoning() {
        message.parts().findAll { it.kind() == WirePart.REASONING }
    }

    /** The reasoning's text, the parts joined by blank lines; empty when there is none. */
    String getThinking() {
        reasoning.collect { it.text() }.findAll().join('\n\n')
    }

    /** The tool calls the model asked for; the caller runs them and answers with {@code result}. */
    List<WireToolCall> getToolCalls() {
        message.toolCalls()
    }

    @Override
    String toString() {
        text
    }
}
