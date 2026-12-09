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

import ai.badmonkey.agentspaces.springai.model.wire.WireMessage
import ai.badmonkey.agentspaces.springai.model.wire.WirePart
import ai.badmonkey.agentspaces.springai.model.wire.WireToolDefinition
import ai.badmonkey.agentspaces.springai.model.wire.WireToolResponse
import groovy.transform.CompileStatic

/**
 * The messages of one model call, as a closure writes them:
 *
 * <pre>
 * models.chat(model: 'thinker') {
 *     system 'You answer in one line.'
 *     user 'Which way to Basel?'
 *     assistant earlier            // a Reply: its reasoning and signature go back to the model
 *     result id: 'c1', name: 'trains', text: '[]', error: true
 *     function name: 'trains', description: 'Departures', schema: '{"type":"object"}'
 *     maxTokens 400
 * }
 * </pre>
 */
@CompileStatic
final class Conversation {

    final List<WireMessage> messages = []
    final List<WireToolDefinition> tools = []
    Double temperature
    Integer maxTokens

    /** A system message. */
    void system(String text) {
        messages << new WireMessage('system', text, [], [], [], [:])
    }

    /** A user message. */
    void user(String text) {
        messages << new WireMessage('user', text, [], [], [], [:])
    }

    /** An assistant message: text, or an earlier {@link Reply} with its reasoning and tool calls. */
    void assistant(Object said) {
        messages << Messages.of(said, 'assistant')
    }

    /** A message as given: a {@link WireMessage}, a {@link Reply}, or a map with {@code role} and {@code text}. */
    void message(Object any) {
        messages << Messages.of(any, 'user')
    }

    /** Several messages, an earlier conversation for instance. */
    void messages(Collection<?> many) {
        many.each { message(it) }
    }

    /**
     * A tool's result: {@code id} and {@code name} of the call, {@code text}, and {@code error: true} when the tool
     * failed, which the model sees as a failed call rather than an answer.
     */
    void result(Map<String, ?> result) {
        String id = result.id as String
        String name = result.name as String
        String text = result.text as String ?: ''
        boolean error = result.error as boolean
        List<WirePart> content = [new WirePart(WirePart.TEXT, text, '', null, null, null, null, [:], '', '')]
        messages << new WireMessage('tool', null, [], [new WireToolResponse(id, name, text, error, content)], [],
                [:])
    }

    /** A tool the model may call: {@code name}, {@code description}, {@code schema} (JSON Schema text). */
    void function(Map<String, ?> tool) {
        tools << new WireToolDefinition(tool.name as String, tool.description as String ?: '',
                tool.schema as String ?: '{"type":"object"}')
    }

    void temperature(Number value) {
        temperature = value?.doubleValue()
    }

    void maxTokens(int value) {
        maxTokens = value
    }
}
