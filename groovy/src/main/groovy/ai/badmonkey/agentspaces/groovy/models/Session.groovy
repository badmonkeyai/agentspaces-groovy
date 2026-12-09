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
import ai.badmonkey.agentspaces.api.space.TakenEntry
import ai.badmonkey.agentspaces.api.space.Template
import ai.badmonkey.agentspaces.springai.model.wire.SessionEventRecord
import ai.badmonkey.agentspaces.springai.model.wire.SessionLock
import ai.badmonkey.agentspaces.springai.model.wire.SessionRecord
import ai.badmonkey.agentspaces.springai.model.wire.WireMessage
import groovy.transform.CompileStatic

import java.time.Duration
import java.time.Instant

import static ai.badmonkey.agentspaces.api.space.Matchers.eq

/**
 * One conversation in the session log. Appends take the session's lock, so a Groovy script, a Spring worker and a
 * LangChain4j worker appending to one session never interleave or reuse a sequence number. Reading answers the active
 * view: the messages after the newest compaction boundary, with the ones it keeps, as the Java stores read it.
 */
@CompileStatic
final class Session {

    private static final int READ_LIMIT = 100_000
    private static final Duration GRACE = Duration.ofMinutes(1)
    private static final Lease LOCK_LEASE = Lease.of(Duration.ofSeconds(30))
    private static final Lease RETIRE_LEASE = Lease.of(Duration.ofSeconds(30))
    private static final Duration LOCK_WAIT = Duration.ofSeconds(10)

    final String id
    private final Space space
    private final Duration ttl
    private final String agent

    Session(Space space, String id, Duration ttl, String agent) {
        this.space = space
        this.id = id
        this.ttl = ttl
        this.agent = agent
    }

    /** Appends one message: text (a user line), a {@link Reply}, a {@link WireMessage}, or a map. */
    Session leftShift(Object message) {
        append([message])
    }

    /** Appends messages in order, under the session's lock, creating the session on its first append. */
    Session append(Collection<?> messages) {
        List<WireMessage> fresh = messages.collect { Messages.of(it, 'user') }
        if (fresh.isEmpty()) {
            return this
        }
        if (record() == null) {
            create()
        }
        TakenEntry<SessionLock> lock = space.take(Template.of(SessionLock).where('sessionId', eq(id)), LOCK_LEASE,
                LOCK_WAIT).orElseThrow {
            new IllegalStateException("session ${id} is busy: its lock was not free within ${LOCK_WAIT}")
        }
        SessionLock head = lock.entry()
        Lease lease = lease()
        try {
            long seq = head.seq()
            long version = head.version() + 1
            for (WireMessage message : fresh) {
                space.write(new SessionEventRecord(UUID.randomUUID().toString(), id, ++seq, version, Instant.now(),
                        'MESSAGE', Messages.type(message.role()), message.text(), message, [:], [:], false), lease)
            }
            head = new SessionLock(id, seq, version)
        } finally {
            space.complete(lock, head, lease)
        }
        this
    }

    /**
     * Sends the session's messages to a model, and appends the reply. The other forms add a closure's messages
     * ({@link Conversation}), sent after the history and appended before the reply.
     */
    Reply chat(Models models) {
        chat([:], models, {})
    }

    /** As {@link #chat(Map, Models, Closure)} with no options. */
    Reply chat(Models models, @DelegatesTo(value = Conversation, strategy = Closure.DELEGATE_FIRST) Closure<?> dsl) {
        chat([:], models, dsl)
    }

    /** As {@link #chat(Map, Models, Closure)}: option {@code model} overrides the service's default model. */
    Reply chat(Map<String, ?> options, Models models,
               @DelegatesTo(value = Conversation, strategy = Closure.DELEGATE_FIRST) Closure<?> dsl) {
        Conversation added = new Conversation()
        Closure<?> body = (Closure<?>) dsl.clone()
        body.delegate = added
        body.resolveStrategy = Closure.DELEGATE_FIRST
        body.call()
        List<WireMessage> history = getMessages()
        Reply reply = models.chat(options, history + added.messages)
        append(added.messages + [reply.message])
        reply
    }

    /** The active view's messages, in log order. */
    List<WireMessage> getMessages() {
        activeView(events).collect { it.message() }
    }

    /** Every event of the session, in log order. */
    List<SessionEventRecord> getEvents() {
        space.readAll(Template.of(SessionEventRecord).where('sessionId', eq(id)), READ_LIMIT).sort(false) { it.seq() }
    }

    /** Whether the session has been written. */
    boolean exists() {
        record() != null
    }

    /** Removes the session and its log. */
    void delete() {
        if (record() == null) {
            return
        }
        TakenEntry<SessionLock> lock = space.take(Template.of(SessionLock).where('sessionId', eq(id)), LOCK_LEASE,
                LOCK_WAIT).orElse(null)
        retire(Template.of(SessionEventRecord).where('sessionId', eq(id)))
        retire(Template.of(SessionRecord).where('sessionId', eq(id)))
        if (lock != null) {
            space.complete(lock)
        }
    }

    // ---------------------------------------------------------------- the view

    /** After the newest compaction boundary, with the events it keeps; messages only. */
    static List<SessionEventRecord> activeView(List<SessionEventRecord> log) {
        int boundary = log.findLastIndexOf { it.type() == 'COMPACTION' }
        List<SessionEventRecord> view = []
        if (boundary < 0) {
            view.addAll(log)
        } else {
            Map<String, SessionEventRecord> byId = [:]
            log.each { byId.putIfAbsent(it.eventId(), it) }
            Set<String> placed = [] as Set
            Map<String, String> payload = log[boundary].payload()
            for (String key : ['pinnedEventIds', 'summaryEventIds', 'preservedEventIds']) {
                for (String eventId : ids(payload[key])) {
                    SessionEventRecord event = byId[eventId]
                    if (event != null && placed.add(eventId)) {
                        view << event
                    }
                }
            }
            for (int i = boundary + 1; i < log.size(); i++) {
                if (placed.add(log[i].eventId())) {
                    view << log[i]
                }
            }
        }
        view.findAll { it.type() == 'MESSAGE' && it.message() != null }
    }

    /** The event ids of a boundary's JSON array of strings. */
    static List<String> ids(String json) {
        if (!json?.trim()) {
            return []
        }
        (json =~ /"((?:[^"\\]|\\.)*)"/).collect { Object match -> ((List) match)[1] as String }
    }

    // ---------------------------------------------------------------- internals

    private SessionRecord record() {
        space.readAll(Template.of(SessionRecord).where('sessionId', eq(id)), READ_LIMIT).min { it.createdAt() }
    }

    private void create() {
        Instant now = Instant.now()
        Map<String, String> metadata = agent ? [agentName: quoted(agent)] : [:]
        SessionRecord record = new SessionRecord(id, now, now.plus(ttl), metadata)
        Lease lease = Lease.of(ttl.plus(GRACE))
        space.write(record, lease)
        space.write(new SessionLock(id, 0, 0), lease)
    }

    private Lease lease() {
        SessionRecord record = record()
        if (record?.expiresAt() == null) {
            return Lease.of(ttl)
        }
        Duration left = Duration.between(Instant.now(), record.expiresAt())
        Lease.of((left.isNegative() ? Duration.ZERO : left).plus(GRACE))
    }

    private void retire(Template<?> template) {
        while (true) {
            Optional<? extends TakenEntry<?>> taken = space.take(template, RETIRE_LEASE, Duration.ZERO)
            if (!taken.isPresent()) {
                return
            }
            space.complete(taken.get())
        }
    }

    /** Text as a JSON string, as the Java stores write metadata values. */
    private static String quoted(String text) {
        '"' + text.replace('\\', '\\\\').replace('"', '\\"') + '"'
    }

    @Override
    String toString() {
        "Session(${id})"
    }
}
