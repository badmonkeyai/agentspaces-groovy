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

import ai.badmonkey.agentspaces.groovy.support.Fleets
import ai.badmonkey.agentspaces.langchain4j.LangChain4jFleet
import ai.badmonkey.agentspaces.langchain4j.LangChain4jSettings
import ai.badmonkey.agentspaces.langchain4j.memory.SpaceSessionStore
import ai.badmonkey.agentspaces.langchain4j.model.ModelCatalog
import ai.badmonkey.agentspaces.langchain4j.model.WireMapping
import ai.badmonkey.agentspaces.runtime.FleetRuntime
import dev.langchain4j.data.message.AiMessage
import dev.langchain4j.data.message.UserMessage
import dev.langchain4j.model.chat.ChatModel
import dev.langchain4j.model.chat.request.ChatRequest
import dev.langchain4j.model.chat.response.ChatResponse
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout

import java.time.Duration

import static org.assertj.core.api.Assertions.assertThat

/**
 * Message parts from Groovy (srad/agentspaces-springai-agent.md §10.14): Groovy code calls the fleet model and keeps
 * a conversation in the shared session log through the LangChain4j library, and a model's reasoning and its provider
 * signature arrive intact on both paths.
 */
class MessagePartsInteropTest {

    static final String SIGNATURE = WireMapping.PAYLOAD_PREFIX + 'anthropic.signature'

    /** A model that thinks. */
    static class Thinker implements ChatModel {
        @Override
        ChatResponse doChat(ChatRequest request) {
            ChatResponse.builder().aiMessage(AiMessage.builder().text('Take the ICE 578').thinking('weighing rail')
                    .attributes([(SIGNATURE): 'sig-1']).build()).build()
        }
    }

    @Test
    @Timeout(120)
    void groovyCodeGetsReasoningAndItsSignatureFromTheFleetModelAndTheSessionLog() {
        int seed = Fleets.freePort()
        Fleets.start(seed, 0, 'model-requests', 'conversations').withCloseable { FleetRuntime server ->
            Fleets.start(Fleets.freePort(), seed, 'model-requests', 'conversations').withCloseable { FleetRuntime client ->
                LangChain4jFleet.builder(server).modelServer(LangChain4jSettings.ModelServer.on()).build()
                        .modelServer(ModelCatalog.of('thinker', new Thinker()))
                def fleet = LangChain4jFleet.builder(client).modelClient(LangChain4jSettings.ModelClient.of('thinker'))
                        .build()

                ChatResponse answer = fleet.chatModel().chat(ChatRequest.builder()
                        .messages(UserMessage.from('which way?')).build())
                assertThat(answer.aiMessage().thinking()).isEqualTo('weighing rail')
                assertThat(answer.aiMessage().attributes()).containsEntry(SIGNATURE, 'sig-1')

                // The conversation, parts and all, kept in the session log and read back on the other peer.
                def store = new SpaceSessionStore(client.context().group().space('conversations'),
                        Duration.ofHours(1), 0, 'groovy')
                store.updateMessages('trip-G1', [UserMessage.from('which way?'), answer.aiMessage()])
                def reader = new SpaceSessionStore(server.context().group().space('conversations'),
                        Duration.ofHours(1), 0, 'reader')
                assert Fleets.await(Duration.ofSeconds(30)) { reader.getMessages('trip-G1').size() == 2 }
                AiMessage stored = reader.getMessages('trip-G1')[1] as AiMessage
                assertThat(stored.thinking()).isEqualTo('weighing rail')
                assertThat(stored.attributes()).containsEntry(SIGNATURE, 'sig-1')
            }
        }
    }
}
