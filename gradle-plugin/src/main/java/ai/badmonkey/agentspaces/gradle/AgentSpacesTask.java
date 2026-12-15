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

import ai.badmonkey.agentspaces.groovy.files.FileShare;
import ai.badmonkey.agentspaces.runtime.FleetContext;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.gradle.api.DefaultTask;
import org.gradle.api.GradleException;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.provider.Provider;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.OutputFile;

/**
 * What every task of the plugin that works in one space of one connection shares (srad/agentspaces-gradle.md
 * appendix B): the connection's name, the space, the connection's build service, and the receipt (GP-G-02). The
 * plugin declares the task's space and its use of files on its connection at configuration time (GP-J-12, §3.2), and
 * declares the build services the task may use (GP-G-01).
 */
public abstract class AgentSpacesTask extends DefaultTask {

    /** @return the connection's name, an entry of {@code agentspaces.connections} */
    @Input
    public abstract Property<String> getConnection();

    /** @return the space the task works in; the connection opens it for the task (GP-J-12) */
    @Input
    public abstract Property<String> getSpace();

    /** @return the connection's build service, found by the connection's name */
    @Internal
    public abstract Property<AgentSpacesBuildService> getService();

    /** @return the receipt file, {@code build/agentspaces/receipts/<task>.json} by default */
    @OutputFile
    public abstract RegularFileProperty getReceipt();

    /** @return the receipt's {@code type}, such as {@code ShareFiles} */
    protected abstract String receiptType();

    /** @return whether the task needs the content swarm and the persistent trees on its connection's peer */
    protected boolean usesFiles() {
        return true;
    }

    /**
     * Declares this task's space and its use of files on a connection when the task names that connection (GP-J-12,
     * §3.2). The plugin calls this for every connection, so a connection declared after the task is covered too.
     *
     * @param connection a connection of the build
     */
    void declareOn(Connection connection) {
        String name = connection.getName();
        Provider<Boolean> mine = getConnection().map(name::equals).orElse(false);
        connection.getTaskSpaces().addAll(mine.zip(getSpace().orElse(""),
                (m, space) -> m && !space.isEmpty() ? List.of(space) : List.<String>of()));
        connection.taskFiles(mine.map(m -> m && usesFiles()));
    }

    /**
     * The file API over the connection's group, ready for the task's space, or null when an optional connection
     * cannot reach its group; then the task has logged a warning and written its receipt.
     *
     * @param started when the task started
     * @param t0      {@link System#nanoTime()} when it started
     * @return the file API, or null to skip
     */
    protected FileShare filesOrSkip(Instant started, long t0) {
        AgentSpacesBuildService service = getService().get();
        try {
            return service.files(getSpace().get());
        } catch (ConnectionUnavailableException e) {
            if (service.optional()) {
                getLogger().warn("Skipped: {} (the connection is optional)", e.getMessage());
                writeReceipt(started, t0, null, List.of(), null, List.of());
                return null;
            }
            throw e;
        }
    }

    /**
     * Writes this task's receipt (§6.3).
     *
     * @param started when the task started
     * @param t0      {@link System#nanoTime()} when it started
     * @param context the group's context, or null when the task never joined
     * @param items   the items
     * @param keep    the keep outcome, or null
     * @param refused the refusals
     */
    protected void writeReceipt(Instant started, long t0, FleetContext context, List<Map<String, Object>> items,
                                Map<String, Object> keep, List<Map<String, Object>> refused) {
        String group = context == null ? null
                : ai.badmonkey.agentspaces.common.id.GroupId.URI_PREFIX + context.group().id().value();
        String peer = context == null ? null : context.peerId().value();
        Receipts.write(getReceipt().get().getAsFile().toPath(), new Receipts.Receipt(getPath(), receiptType(),
                getConnection().get(), group, peer, getSpace().get(), started, (System.nanoTime() - t0) / 1_000_000,
                items, keep, refused));
    }

    /**
     * A failure that names the connection, the space and the task, ends with the guide anchor, and keeps the cause.
     *
     * @param what   what went wrong and what to do next
     * @param anchor the guide anchor
     * @param cause  the cause, or null
     * @return the exception to throw
     */
    protected GradleException failure(String what, String anchor, Throwable cause) {
        return new GradleException("Task " + getPath() + " (connection '" + getConnection().get() + "', space '"
                + getSpace().get() + "'): " + what + Messages.see(anchor), cause);
    }
}
