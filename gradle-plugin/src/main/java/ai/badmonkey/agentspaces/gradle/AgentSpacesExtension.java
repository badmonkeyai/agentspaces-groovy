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
package ai.badmonkey.agentspaces.gradle;

import javax.inject.Inject;
import org.gradle.api.Action;
import org.gradle.api.NamedDomainObjectContainer;
import org.gradle.api.model.ObjectFactory;

/**
 * The {@code agentspaces} block of a build (srad/agentspaces-gradle.md §3.1): the named connections, each of which
 * reaches one group.
 *
 * <pre>{@code
 * agentspaces {
 *     connections {
 *         team {
 *             beacon = 'https://beacon.example.com/.well-known/agentspaces/beacon.json'
 *             join = 'aspace://zB7k...'
 *         }
 *     }
 * }
 * }</pre>
 */
public abstract class AgentSpacesExtension {

    private final NamedDomainObjectContainer<Connection> connections;

    /**
     * Created by Gradle.
     *
     * @param objects Gradle's object factory
     */
    @Inject
    public AgentSpacesExtension(ObjectFactory objects) {
        this.connections = objects.domainObjectContainer(Connection.class);
    }

    /** @return the connections, by name */
    public NamedDomainObjectContainer<Connection> getConnections() {
        return connections;
    }

    /**
     * Configures the connections.
     *
     * @param action what to do with them
     */
    public void connections(Action<? super NamedDomainObjectContainer<Connection>> action) {
        action.execute(connections);
    }
}
