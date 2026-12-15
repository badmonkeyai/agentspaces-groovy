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

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.gradle.api.InvalidUserDataException;
import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.Task;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.TaskProvider;

/**
 * What {@link AgentSpacesPlugin} applies once the JVM check passed: the {@code agentspaces} extension, one shared
 * build service per connection (GP-J-10), and the status tasks (GP-J-13). Nothing here opens a socket or starts a
 * peer; a peer starts when a task first asks its connection's service for the group (GP-B-08).
 */
public class AgentSpacesPluginSupport implements Plugin<Project> {

    /** The extension's name. */
    public static final String EXTENSION = "agentspaces";

    /** The task that prints every connection's status. */
    public static final String STATUS_TASK = "agentspacesStatus";

    /** The task group of every task the plugin registers. */
    public static final String TASK_GROUP = "agentspaces";

    /** How long a connection waits for a member by default (GP-J-08). */
    public static final Duration DEFAULT_JOIN_TIMEOUT = Duration.ofSeconds(60);

    @Override
    public void apply(Project project) {
        AgentSpacesExtension extension = project.getExtensions().create(EXTENSION, AgentSpacesExtension.class);
        TaskProvider<Task> all = project.getTasks().register(STATUS_TASK, task -> {
            task.setGroup(TASK_GROUP);
            task.setDescription("Joins each connection's group and prints what the build peer sees.");
        });
        boolean offline = project.getGradle().getStartParameter().isOffline();
        Map<String, Provider<AgentSpacesBuildService>> services = new HashMap<>();
        project.getTasks().withType(AgentSpacesTask.class).configureEach(task -> {
            task.getReceipt().convention(project.getLayout().getBuildDirectory()
                    .file(Receipts.DIRECTORY + "/" + task.getName() + ".json"));
            task.getService().convention(task.getConnection().flatMap(name -> service(extension, services, task, name)));
            if (task instanceof ShareFiles share) {
                share.getProjectDirectory().convention(project.getLayout().getProjectDirectory());
            }
        });
        extension.getConnections().all(connection -> {
            connection.getGroup().convention(connection.getName());
            connection.getPws().convention(false);
            // GP-J-11, GP-Q-SEC-10: the starter's default profile, mtls; dev-local for the loopback PWS.
            connection.getProfile().convention(connection.getPws().map(pws -> pws ? "dev-local" : "mtls"));
            connection.getAllowPrivate().convention(connection.getPws());
            connection.getAllowKeystoreInProject().convention(false);
            connection.getOptional().convention(false);
            connection.getJoinTimeout().convention(DEFAULT_JOIN_TIMEOUT);
            Provider<AgentSpacesBuildService> service = register(project, connection, offline);
            services.put(connection.getName(), service);
            // GP-G-01, GP-J-12, §3.2: every task of the plugin's types may use any connection's service, which
            // starts nothing until a task asks it; each task declares its space and files on its own connection.
            project.getTasks().withType(AgentSpacesTask.class).configureEach(task -> {
                task.usesService(service);
                task.declareOn(connection);
            });
            TaskProvider<StatusTask> one = project.getTasks().register(STATUS_TASK + capitalized(connection.getName()),
                    StatusTask.class, task -> {
                        task.setGroup(TASK_GROUP);
                        task.setDescription("Joins the group of connection '" + connection.getName()
                                + "' and prints what the build peer sees.");
                        task.getConnectionName().set(connection.getName());
                        task.getService().set(service);
                        task.usesService(service);
                        task.getReceipt().convention(project.getLayout().getBuildDirectory()
                                .file(Receipts.DIRECTORY + "/" + task.getName() + ".json"));
                    });
            all.configure(task -> task.dependsOn(one));
        });
    }

    /** One service per connection and build; the name keeps it shared by every project of the build. */
    static Provider<AgentSpacesBuildService> register(Project project, Connection connection, boolean offline) {
        return project.getGradle().getSharedServices().registerIfAbsent(
                AgentSpacesBuildService.serviceName(connection.getName()), AgentSpacesBuildService.class, spec -> {
                    AgentSpacesBuildService.Params p = spec.getParameters();
                    p.getConnectionName().set(connection.getName());
                    p.getGroup().set(connection.getGroup());
                    p.getBeacon().set(connection.getBeacon());
                    p.getJoin().set(connection.getJoin());
                    p.getFounding().set(connection.getFounding());
                    p.getSeeds().set(connection.getSeeds());
                    p.getSpaces().set(spaces(connection));
                    p.getProfile().set(connection.getProfile());
                    p.getAllowPrivate().set(connection.getAllowPrivate());
                    p.getPws().set(connection.getPws());
                    // Names and a path only: the build service reads the values when the peer starts (GP-J-05).
                    p.getInviteEnv().set(connection.getInviteEnv());
                    p.getInviteProperty().set(connection.getInviteProperty());
                    p.getKeystore().set(connection.getKeystore());
                    p.getAllowKeystoreInProject().set(connection.getAllowKeystoreInProject());
                    p.getProjectDirectory().set(project.getRootDir().getAbsolutePath());
                    p.getListen().set(connection.getListen());
                    p.getOptional().set(connection.getOptional());
                    p.getJoinTimeoutMillis().set(connection.getJoinTimeout().map(Duration::toMillis));
                    p.getOffline().set(offline);
                    p.getFiles().set(connection.getTaskFiles().map(uses -> uses.contains(Boolean.TRUE)));
                    p.getWorkDirectory().set(project.getLayout().getBuildDirectory()
                            .dir("tmp/agentspaces/" + connection.getName())
                            .map(d -> d.getAsFile().getAbsolutePath()));
                });
    }

    /** A connection's spaces: its own, then the ones its tasks name, each once (GP-J-12). */
    static Provider<List<String>> spaces(Connection connection) {
        return connection.getSpaces().zip(connection.getTaskSpaces(), (own, tasks) -> {
            Set<String> all = new LinkedHashSet<>(own);
            all.addAll(tasks);
            return List.copyOf(all);
        });
    }

    /** The build service of the connection a task names, or a failure that lists the connections there are. */
    private static Provider<AgentSpacesBuildService> service(AgentSpacesExtension extension,
                                                             Map<String, Provider<AgentSpacesBuildService>> services,
                                                             Task task, String name) {
        Provider<AgentSpacesBuildService> service = services.get(name);
        if (service == null) {
            throw new InvalidUserDataException("Task " + task.getPath() + " names the connection '" + name + "', which "
                    + EXTENSION + ".connections does not declare; its connections are "
                    + extension.getConnections().getNames() + "." + Messages.see(Messages.CONNECTIONS));
        }
        return service;
    }

    static String capitalized(String name) {
        return name.isEmpty() ? name : name.substring(0, 1).toUpperCase(Locale.ROOT) + name.substring(1);
    }
}
