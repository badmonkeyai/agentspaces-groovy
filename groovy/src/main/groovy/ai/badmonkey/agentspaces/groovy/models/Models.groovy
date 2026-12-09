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

import ai.badmonkey.agentspaces.api.space.Lease
import ai.badmonkey.agentspaces.api.space.Space
import ai.badmonkey.agentspaces.api.space.SpaceEvent
import ai.badmonkey.agentspaces.api.space.SpaceListener
import ai.badmonkey.agentspaces.api.space.Subscription
import ai.badmonkey.agentspaces.api.space.TakenEntry
import ai.badmonkey.agentspaces.api.space.Template
import ai.badmonkey.agentspaces.api.spi.Authorizer
import ai.badmonkey.agentspaces.common.id.AgentId
import ai.badmonkey.agentspaces.groovy.Coercions
import ai.badmonkey.agentspaces.runtime.FleetRuntime
import ai.badmonkey.agentspaces.springai.model.wire.ModelCancel
import ai.badmonkey.agentspaces.springai.model.wire.ModelChunk
import ai.badmonkey.agentspaces.springai.model.wire.ModelRequest
import ai.badmonkey.agentspaces.springai.model.wire.ModelResponse
import ai.badmonkey.agentspaces.springai.model.wire.WireMessage
import ai.badmonkey.agentspaces.springai.model.wire.WireOptions
import groovy.transform.CompileStatic

import java.time.Duration
import java.time.Instant
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

import static ai.badmonkey.agentspaces.api.space.Matchers.eq

/**
 * The fleet model service from Groovy, with no model framework: a call writes a {@code ModelRequest} into the model
 * space and takes the {@code ModelResponse} a model server writes, the same records and protocol as the Spring AI and
 * LangChain4j clients, so any of their model servers answers it.
 *
 * <pre>
 * def models = Models.over(fleet, model: 'thinker')
 * Reply reply = models.chat { user 'Which way to Basel?' }
 * println reply.thinking            // the model's reasoning, when it reasons
 * Reply next = models.chat {
 *     user 'Which way to Basel?'
 *     assistant reply               // the reasoning, signature and all, goes back
 *     user 'And after that?'
 * }
 * </pre>
 *
 * <p>Only an answer from a peer the fleet's {@link Authorizer} permits to serve the model ({@code MODEL_SERVE}) is
 * taken. The caller runs the tools a reply asks for and answers with {@code result}; a server never runs them.
 */
@CompileStatic
final class Models {

    /** The space the model service uses unless told otherwise, as in the Spring and LangChain4j clients. */
    static final String SPACE = 'model-requests'

    private static final Duration POLL = Duration.ofMillis(200)

    private final Space space
    private final Authorizer authorizer
    private final String requester
    private final String model
    private final Duration timeout

    private Models(Space space, Authorizer authorizer, String requester, String model, Duration timeout) {
        this.space = Objects.requireNonNull(space, 'space')
        this.authorizer = Objects.requireNonNull(authorizer, 'authorizer')
        this.requester = Objects.requireNonNull(requester, 'requester')
        this.model = model ?: ''
        this.timeout = Objects.requireNonNull(timeout, 'timeout')
    }

    /**
     * The model service of a fleet's first group. Options: {@code space} (default {@code model-requests}),
     * {@code model} (the default model), {@code timeout} (a duration or text such as {@code '90s'}, default 60 s).
     */
    static Models over(Map<String, ?> options = [:], FleetRuntime fleet) {
        Space space = fleet.context().group().space((options.space ?: SPACE) as String)
        over(options, space, fleet.authorizer(), fleet.identity().peerId().value())
    }

    /** The model service over a space, trusting the servers {@code authorizer} permits. */
    static Models over(Map<String, ?> options = [:], Space space, Authorizer authorizer, String requester) {
        Object wait = options.timeout
        Duration timeout = wait == null ? Duration.ofSeconds(60)
                : wait instanceof Duration ? (Duration) wait : Coercions.duration(wait.toString())
        new Models(space, authorizer, requester, options.model as String, timeout)
    }

    /** A call whose messages the closure writes ({@link Conversation}); option {@code model} overrides the default. */
    Reply chat(Map<String, ?> options = [:],
               @DelegatesTo(value = Conversation, strategy = Closure.DELEGATE_FIRST) Closure<?> dsl) {
        Conversation conversation = new Conversation()
        Closure<?> body = (Closure<?>) dsl.clone()
        body.delegate = conversation
        body.resolveStrategy = Closure.DELEGATE_FIRST
        body.call()
        call((options.model ?: model) as String, conversation)
    }

    /** A call over messages as given: {@link WireMessage}s, {@link Reply}s, maps or text (a user line). */
    Reply chat(Map<String, ?> options = [:], List<?> messages) {
        Conversation conversation = new Conversation()
        conversation.messages(messages)
        call((options.model ?: model) as String, conversation)
    }

    /**
     * A streamed call: the text and thinking deltas go to {@code onText} and {@code onThinking} (closures in the options)
     * as the server writes them, and the whole {@link Reply} comes back at the end. When the server that streamed dies
     * and another takes the request, the stream starts over and {@code onRestart} hears of it ({@code (from, to)}
     * attempts). At the timeout the call writes a {@code ModelCancel} and fails.
     *
     * <pre>
     * Reply r = models.stream(onText: { print it }) { user 'Tell me about Basel' }
     * </pre>
     */
    Reply stream(Map<String, ?> options = [:],
                 @DelegatesTo(value = Conversation, strategy = Closure.DELEGATE_FIRST) Closure<?> dsl) {
        Conversation conversation = new Conversation()
        Closure<?> body = (Closure<?>) dsl.clone()
        body.delegate = conversation
        body.resolveStrategy = Closure.DELEGATE_FIRST
        body.call()
        String model = (options.model ?: this.model) as String
        WireOptions wireOptions = new WireOptions(model, conversation.temperature, conversation.maxTokens, null, null, null,
                null, null)
        ModelRequest request = new ModelRequest(UUID.randomUUID().toString(), model, List.copyOf(conversation.messages),
                wireOptions, List.copyOf(conversation.tools), true, requester)
        StreamAssembly assembly = new StreamAssembly(request.requestId(), options.onText as Closure<?>,
                options.onThinking as Closure<?>, options.onRestart as Closure<?>)
        Template<ModelChunk> chunks = Template.of(ModelChunk).where('requestId', eq(request.requestId()))
        SpaceListener<ModelChunk> listener = { SpaceEvent<ModelChunk> event ->
            if (event.kind() == SpaceEvent.Kind.WRITTEN && trusted(event.issuer(), model)) {
                assembly.accept(event.entry())
            }
        } as SpaceListener<ModelChunk>
        Subscription subscription = space.notify(chunks, listener, Lease.of(timeout.plusMinutes(1)))
        try {
            space.write(request, Lease.of(timeout.plusSeconds(30)))
            Instant deadline = Instant.now().plus(timeout)
            while (!assembly.finished && Instant.now().isBefore(deadline)) {
                if (!assembly.done.await(250, TimeUnit.MILLISECONDS)) {
                    // the notification may have raced the subscription: read what is there
                    space.readAllIssued(chunks, 1000).findAll { trusted(it.issuer(), model) }.each { assembly.accept(it.entry()) }
                }
            }
            if (!assembly.finished) {
                space.write(new ModelCancel(request.requestId(), requester), Lease.of(Duration.ofMinutes(1)))
                throw new IllegalStateException("model stream ${request.requestId()} (model '${model}') did not finish within ${timeout}")
            }
            if (assembly.error != null) {
                throw new IllegalStateException("model stream ${request.requestId()} failed: ${assembly.error}")
            }
            retire(Template.of(ModelResponse).where('requestId', eq(request.requestId())))
            assembly.reply(model)
        } finally {
            subscription.close()
        }
    }

    private Reply call(String model, Conversation conversation) {
        WireOptions options = new WireOptions(model, conversation.temperature, conversation.maxTokens, null, null, null,
                null, null)
        ModelRequest request = new ModelRequest(UUID.randomUUID().toString(), model, List.copyOf(conversation.messages),
                options, List.copyOf(conversation.tools), false, requester)
        Template<ModelResponse> answers = Template.of(ModelResponse).where('requestId', eq(request.requestId()))
        CompletableFuture<ModelResponse> answer = new CompletableFuture<>()
        SpaceListener<ModelResponse> listener = { SpaceEvent<ModelResponse> event ->
            if (event.kind() == SpaceEvent.Kind.WRITTEN && trusted(event.issuer(), model)) {
                answer.complete(event.entry())
            }
        } as SpaceListener<ModelResponse>
        Subscription subscription = space.notify(answers, listener, Lease.of(timeout.plusMinutes(1)))
        try {
            space.write(request, Lease.of(timeout.plusSeconds(30)))
            ModelResponse response = awaitAnswer(answer, answers, model, Instant.now().plus(timeout))
            if (response == null) {
                throw new IllegalStateException("no trusted model server answered request ${request.requestId()} "
                        + "(model '${model}') within ${timeout}; a model server serves only the models it names")
            }
            retire(answers)
            if (response.error() != null) {
                throw new IllegalStateException("model server ${response.servedBy()} failed: ${response.error()}")
            }
            Reply.of(response)
        } finally {
            subscription.close()
        }
    }

    private ModelResponse awaitAnswer(CompletableFuture<ModelResponse> answer, Template<ModelResponse> answers, String model,
                                Instant deadline) {
        while (Instant.now().isBefore(deadline)) {
            try {
                return answer.get(POLL.toMillis(), TimeUnit.MILLISECONDS)
            } catch (TimeoutException ignored) {
                // the notification may have raced the subscription: read what is there
                def found = space.readAllIssued(answers, 16).find { trusted(it.issuer(), model) }
                if (found != null) {
                    return found.entry()
                }
            } catch (ExecutionException e) {
                throw new IllegalStateException("model request failed: ${e.cause}", e)
            }
        }
        null
    }

    private boolean trusted(AgentId issuer, String model) {
        issuer != null && authorizer.permits(issuer, Authorizer.Operation.MODEL_SERVE, model ?: '')
    }

    /** Takes the answer out of the space once read; its own lease collects it otherwise. */
    private void retire(Template<ModelResponse> answers) {
        try {
            Optional<TakenEntry<ModelResponse>> taken = space.take(answers, Lease.of(Duration.ofSeconds(30)),
                    Duration.ZERO)
            taken.ifPresent { space.complete(it) }
        } catch (RuntimeException ignored) {
            // best effort
        }
    }
}
