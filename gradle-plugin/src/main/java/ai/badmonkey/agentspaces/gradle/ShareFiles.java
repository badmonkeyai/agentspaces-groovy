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
import ai.badmonkey.agentspaces.groovy.files.ShareOptions;
import ai.badmonkey.agentspaces.groovy.files.Shared;
import ai.badmonkey.agentspaces.groovy.files.Source;
import ai.badmonkey.agentspaces.pdt.swarm.PdtSwarm;
import ai.badmonkey.agentspaces.runtime.FleetContext;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.gradle.api.Action;
import org.gradle.api.file.ConfigurableFileCollection;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.InputFiles;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.Nested;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;

/**
 * Shares files into a space through the group's {@code file-share} map (srad/agentspaces-gradle.md GP-F-01 to
 * GP-F-04, sequence S2), by the Groovy library's file API:
 *
 * <pre>
 * tasks.register('shareReports', ShareFiles) {
 *     connection = 'team'
 *     space = 'builds'
 *     from(layout.buildDirectory.dir('reports/tests/test'))
 *     prefix = "reports/${project.name}/${version}"
 *     keep { holders(1) }
 * }
 * </pre>
 *
 * <p>The key is {@code <space>/<path relative to the project>}, or {@code <space>/<prefix>/<path relative to the
 * collection's root>} with a prefix (GP-F-02). {@code FileShare.inspect} refuses a symbolic link, a non-regular file,
 * a file outside the project and a file above 64 MiB, naming it (GP-F-03). The run swaps the map once, and a run with
 * nothing changed does no swap (GP-F-04). The keep policy then waits inside the task (GP-K-01, GP-K-02). The task is
 * untracked, since its effect lives in the group (GP-G-01).
 */
@UntrackedTask(because = "its effect lives in the group; a run with nothing changed does no swap (GP-F-04)")
public abstract class ShareFiles extends AgentSpacesTask {

    /** @return the files to share: a file, a directory or any file collection */
    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    public abstract ConfigurableFileCollection getSources();

    /** @return the leading path inside the space; without it, keys use the path relative to the project */
    @org.gradle.api.tasks.Input
    @Optional
    public abstract Property<String> getPrefix();

    /** @return the project directory, which every shared file stays inside */
    @Internal
    public abstract DirectoryProperty getProjectDirectory();

    /** @return the keep policy; {@code none()} by default */
    @Nested
    public abstract KeepPolicy getKeep();

    @Override
    protected String receiptType() {
        return "ShareFiles";
    }

    /**
     * Adds files to share.
     *
     * @param paths files, directories or file collections, as {@code Project.files} reads them
     */
    public void from(Object... paths) {
        getSources().from(paths);
    }

    /**
     * Configures the keep policy.
     *
     * @param action the configuration
     */
    public void keep(Action<? super KeepPolicy> action) {
        action.execute(getKeep());
    }

    /** Shares the files, then waits as the keep policy says, and writes the receipt. */
    @TaskAction
    public void share() {
        Instant started = Instant.now();
        long t0 = System.nanoTime();
        List<Source> sources;
        try {
            sources = sources();
        } catch (IllegalArgumentException e) {
            throw failure(e.getMessage() + ". Fix the prefix.", Messages.SHARE_FILES, e);
        }
        FileShare files = filesOrSkip(started, t0);
        if (files == null) {
            return;
        }
        FleetContext context = files.context();
        String space = getSpace().get();
        Shared shared;
        try {
            shared = files.share(space, sources, ShareOptions.defaults());
        } catch (IllegalArgumentException | UncheckedIOException e) {
            throw failure(e.getMessage() + ". Leave the file out of the collection, or share it from inside the"
                    + " project directory.", Messages.SHARE_FILES, e);
        }
        // FileShare.share holds each root through Content.holdTree, which does not pin it in the node store, so the
        // node collector would sweep the blobs on its next cycle; PdtSwarm.hold pins them and keeps the holding.
        PdtSwarm swarm = context.requiredPdt().swarm();
        for (Shared.Item item : shared.items()) {
            swarm.hold(item.root());
        }
        List<Map<String, Object>> items = new ArrayList<>();
        Set<String> roots = new LinkedHashSet<>();
        for (Shared.Item item : shared.items()) {
            roots.add(item.root());
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("key", item.key());
            row.put("root", item.root());
            row.put("size", item.size());
            row.put("mediaType", item.mediaType());
            row.put("changed", item.change() != Shared.Change.UNCHANGED);
            row.put("entry", item.noticeId());
            items.add(row);
            getLogger().info("  {} {} ({} bytes, {})", item.change().name().toLowerCase(java.util.Locale.ROOT),
                    item.key(), item.size(), item.root());
        }

        KeepPolicy keep = getKeep();
        String policy = keep.getPolicy().get();
        Map<String, Object> kept = new LinkedHashMap<>();
        kept.put("policy", policy);
        String keptBy;
        if (KeepPolicy.HOLDERS.equals(policy)) {
            int wanted = keep.getCopies().get();
            Duration timeout = keep.getTimeout().get();
            Holders.Outcome outcome;
            try {
                outcome = Holders.await(context, roots, wanted, timeout);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw failure("interrupted while waiting for keep { holders(" + wanted + ") }.", Messages.KEEP, e);
            }
            kept.put("wanted", wanted);
            kept.put("held", outcome.by().size());
            kept.put("by", outcome.by().stream().map(p -> Map.<String, Object>of("peer", p)).toList());
            if (!outcome.seen().isEmpty()) {
                kept.put("seen", outcome.seen());
            }
            if (!outcome.met()) {
                writeReceipt(started, t0, context, items, kept, List.of());
                throw failure(unmet(wanted, timeout, roots, outcome), Messages.KEEP, null);
            }
            keptBy = ", kept by " + outcome.by().size() + (outcome.by().size() == 1 ? " holder" : " holders");
        } else {
            getService().get().sharedUnkept(roots);
            kept.put("wanted", 0);
            kept.put("held", 0);
            kept.put("by", List.of());
            keptBy = ", keep none";
        }
        writeReceipt(started, t0, context, items, kept, List.of());
        String where = getPrefix().isPresent() && !getPrefix().get().isBlank()
                ? space + "/" + trimSlashes(getPrefix().get()) : space;
        long count = shared.items().size();
        getLogger().lifecycle("shared {} {} ({} new) to {}{}", count, count == 1 ? "file" : "files", shared.changed(),
                where, keptBy);
    }

    /** The failure of an unmet {@code holders(n)} (GP-K-01): the roots, the holders seen, the other policies. */
    private static String unmet(int wanted, Duration timeout, Set<String> roots, Holders.Outcome outcome) {
        StringBuilder b = new StringBuilder("keep { holders(").append(wanted).append(") } was not met within ")
                .append(timeout.toSeconds()).append(" s: ").append(outcome.by().size()).append(" of ").append(wanted)
                .append(" member(s) other than the build peer proved they hold all ").append(roots.size())
                .append(" root(s) ").append(roots).append(". Holders seen: ");
        if (outcome.seen().isEmpty()) {
            b.append("none");
        } else {
            List<String> rows = new ArrayList<>();
            outcome.seen().forEach((peer, state) -> rows.add(peer + " (" + state + ")"));
            b.append(String.join(", ", rows));
        }
        b.append(". The files stay shared in the map. Start a member that fetches them, raise keep.timeout, or use"
                + " keep { none() } to wait for no one (keep { store(n) } pins them at content store peers from"
                + " phase 4).");
        return b.toString();
    }

    /** The task's files as sources: each with its path relative to the project, or under the prefix (GP-F-02). */
    private List<Source> sources() {
        Path project = getProjectDirectory().get().getAsFile().toPath();
        String prefix = getPrefix().isPresent() && !getPrefix().get().isBlank() ? getPrefix().get() : null;
        List<Source> out = new ArrayList<>();
        getSources().getAsFileTree().visit(details -> {
            if (details.isDirectory()) {
                return;
            }
            Path file = details.getFile().toPath();
            if (prefix == null) {
                out.add(Source.of(project, file));
            } else {
                // the root of the collection element this file came from
                Path base = file;
                for (int i = 0; i < details.getRelativePath().getSegments().length; i++) {
                    base = base.getParent();
                }
                out.add(Source.of(project, file, base, prefix));
            }
        });
        out.sort(java.util.Comparator.comparing(source -> source.file().toString()));
        return out;
    }

    private static String trimSlashes(String value) {
        String out = value;
        while (out.startsWith("/")) {
            out = out.substring(1);
        }
        while (out.endsWith("/")) {
            out = out.substring(0, out.length() - 1);
        }
        return out;
    }
}
