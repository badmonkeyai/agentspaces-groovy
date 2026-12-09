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

import ai.badmonkey.agentspaces.api.space.Space
import ai.badmonkey.agentspaces.groovy.Coercions
import ai.badmonkey.agentspaces.runtime.FleetRuntime
import groovy.transform.CompileStatic

import java.time.Duration

/**
 * The fleet's session log from Groovy: the {@code SessionRecord}, {@code SessionEventRecord} and {@code SessionLock}
 * records Spring AI's {@code SpaceSessionRepository} and LangChain4j's {@code SpaceSessionStore} keep, under the same
 * lock, so a conversation moves between a Groovy script and a Spring or LangChain4j worker.
 *
 * <pre>
 * def sessions = Sessions.over(fleet)
 * def trip = sessions['trip-42']
 * trip << 'Which way to Basel?'                // a user line
 * Reply reply = trip.chat(models)              // the history goes to the model; the answer is appended
 * trip.messages.each { println "${it.role()}: ${it.text()}" }
 * </pre>
 */
@CompileStatic
final class Sessions {

    /** The space the session log uses unless told otherwise, as in the Spring and LangChain4j memory. */
    static final String SPACE = 'conversations'

    private final Space space
    private final Duration ttl
    private final String agent

    private Sessions(Space space, Duration ttl, String agent) {
        this.space = Objects.requireNonNull(space, 'space')
        this.ttl = Objects.requireNonNull(ttl, 'ttl')
        this.agent = agent
    }

    /**
     * The session log of a fleet's first group. Options: {@code space} (default {@code conversations}), {@code ttl}
     * (a new session's time to live, default 24 h), {@code agent} (the name a new session is labelled with).
     */
    static Sessions over(Map<String, ?> options = [:], FleetRuntime fleet) {
        over(options, fleet.context().group().space((options.space ?: SPACE) as String))
    }

    /** The session log over a space. */
    static Sessions over(Map<String, ?> options = [:], Space space) {
        Object ttl = options.ttl
        new Sessions(space, ttl == null ? Duration.ofHours(24)
                : ttl instanceof Duration ? (Duration) ttl : Coercions.duration(ttl.toString()),
                options.agent as String)
    }

    /** One session by id; nothing is written until the first append. */
    Session session(String id) {
        new Session(space, Objects.requireNonNull(id, 'id'), ttl, agent)
    }

    /** {@code sessions['trip-42']}. */
    Session getAt(String id) {
        session(id)
    }
}
