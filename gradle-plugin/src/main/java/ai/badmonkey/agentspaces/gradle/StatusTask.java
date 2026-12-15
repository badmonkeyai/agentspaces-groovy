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

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.gradle.api.DefaultTask;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.OutputFile;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;

/**
 * Joins one connection's group and prints what the build peer sees (GP-J-13): the group id, where it dialed and the
 * locator evidence, the build peer's PeerId, whether it listens, the members in view, each
 * declared space with its entry count, and whether content and persistent trees run. It prints no secret, and writes
 * its receipt (type {@code Status}, one item per member) to {@code build/agentspaces/receipts/<task>.json} (GP-G-02).
 */
@UntrackedTask(because = "it reads the live group")
public abstract class StatusTask extends DefaultTask {

    /** @return the connection's name */
    @Input
    public abstract Property<String> getConnectionName();

    /** @return the connection's build service */
    @Internal
    public abstract Property<AgentSpacesBuildService> getService();

    /** @return the receipt file */
    @OutputFile
    public abstract RegularFileProperty getReceipt();

    /** Prints the status, or skips with a warning when an optional connection cannot reach its group. */
    @TaskAction
    public void print() {
        Instant started = Instant.now();
        long t0 = System.nanoTime();
        AgentSpacesBuildService service = getService().get();
        AgentSpacesBuildService.Status s;
        try {
            s = service.status();
        } catch (ConnectionUnavailableException e) {
            if (service.optional()) {
                getLogger().warn("Skipped: {} (the connection is optional)", e.getMessage());
                write(started, t0, null, null, List.of());
                return;
            }
            throw e;
        }
        getLogger().lifecycle("Connection '{}': joined group '{}' ({})", s.connection(), s.group(), s.groupId());
        getLogger().lifecycle("  dialed {}; profile {}", s.dialed(), s.profile());
        for (String line : s.locator()) {
            getLogger().lifecycle("  locator {}", line);
        }
        getLogger().lifecycle("  build peer {}, {}", s.peer(), s.listening().isEmpty() ? "dial-only"
                : "listening on " + String.join(", ", s.listening()));
        getLogger().lifecycle("  {} member(s) in view: {}", s.members().size(), String.join(", ", s.members()));
        getLogger().lifecycle("  spaces: {}", String.join(", ", s.spaces().stream().map(AgentSpacesBuildService.SpaceState::name).toList()));
        for (AgentSpacesBuildService.SpaceState space : s.spaces()) {
            getLogger().lifecycle("    {}: {} entries", space.name(),
                    space.entries() < 0 ? "?" : Integer.toString(space.entries()));
        }
        getLogger().lifecycle("  content {}, persistent trees {}", s.content() ? "on" : "off", s.pdt() ? "on" : "off");
        List<Map<String, Object>> items = new ArrayList<>();
        for (String member : s.members()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("peer", member);
            items.add(item);
        }
        write(started, t0, s.groupId(), s.peer(), items);
    }

    private void write(Instant started, long t0, String group, String peer, List<Map<String, Object>> items) {
        Receipts.write(getReceipt().get().getAsFile().toPath(), new Receipts.Receipt(getPath(), "Status",
                getConnectionName().get(), group, peer, null, started,
                (System.nanoTime() - t0) / 1_000_000, items, null, List.of()));
    }
}
