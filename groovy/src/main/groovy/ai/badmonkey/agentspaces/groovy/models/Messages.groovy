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
import groovy.transform.CompileStatic
import groovy.transform.PackageScope

/** What a closure or a session hands as a message, made a {@link WireMessage}. */
@CompileStatic
@PackageScope
final class Messages {

    private Messages() {
    }

    /**
     * A message from a {@link WireMessage}, a {@link Reply}, a map ({@code role}, {@code text}), or text, whose role
     * is {@code textRole}.
     */
    static WireMessage of(Object any, String textRole) {
        switch (any) {
            case WireMessage:
                return (WireMessage) any
            case Reply:
                return ((Reply) any).message
            case Map:
                Map map = (Map) any
                return new WireMessage((map.role ?: textRole) as String, map.text as String, [], [], [], [:])
            case null:
                throw new IllegalArgumentException('a message must not be null')
            default:
                return new WireMessage(textRole, any.toString(), [], [], [], [:])
        }
    }

    /** The session log's name for a role. */
    static String type(String role) {
        switch (role) {
            case 'assistant': return 'ASSISTANT'
            case 'system': return 'SYSTEM'
            case 'tool': return 'TOOL'
            default: return 'USER'
        }
    }
}
