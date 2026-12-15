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

import ai.badmonkey.agentspaces.groovy.files.FetchOptions;
import ai.badmonkey.agentspaces.groovy.files.Fetched;
import ai.badmonkey.agentspaces.groovy.files.FileShare;
import ai.badmonkey.agentspaces.groovy.files.FileShareLimits;
import ai.badmonkey.agentspaces.groovy.files.Listed;
import ai.badmonkey.agentspaces.groovy.files.Refusal;
import ai.badmonkey.agentspaces.groovy.files.SafePaths;
import ai.badmonkey.agentspaces.runtime.FleetContext;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.specs.Specs;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.TaskAction;
import org.gradle.work.DisableCachingByDefault;

/**
 * Fetches shared files from a space into a directory (srad/agentspaces-gradle.md GP-F-05 to GP-F-07, GP-F-09,
 * sequence S3), by the Groovy library's file API:
 *
 * <pre>
 * tasks.register('fetchFixtures', FetchFiles) {
 *     connection = 'team'
 *     space = 'builds'
 *     include 'fixtures/**'
 *     destination = layout.buildDirectory.dir('fixtures')
 * }
 * </pre>
 *
 * <p>Patterns are paths inside the space. Each blob's tree comes from its holders with every node checked against its
 * CID, and each file lands through a temporary file and an atomic move. A file already in place with the shared
 * content keeps its bytes and its timestamp, so the destination, the task's declared output, stays up to date for the
 * tasks that read it (GP-G-03). The task runs on every build, since the group can change at any time.
 *
 * <p>A key that names a path outside the destination ({@code ..}, a leading {@code /}, a {@code \}, a NUL, a drive
 * letter, an empty segment) is refused and listed in the receipt with the PeerId of its notice's writer; a symbolic
 * link entry is skipped. Both are warnings (scenario 7). A size past 64 MiB, a size that differs from the entry's, the
 * {@code maxBytes} cap and a blob no holder delivers fail the task after it writes its receipt. With {@code sync}, the
 * task deletes the files its previous receipt says it wrote whose keys are gone from the map, and no other file.
 */
@DisableCachingByDefault(because = "it reads the live group; the outputs are already local")
public abstract class FetchFiles extends AgentSpacesTask {

    private static final ObjectMapper JSON = new ObjectMapper();

    /** Sets the defaults: a 1 GiB cap, modes kept on POSIX, no sync, and a run on every build. */
    @SuppressWarnings("this-escape") // Gradle's managed properties exist before the constructor runs
    public FetchFiles() {
        getMaxBytes().convention(FileShareLimits.DEFAULT_MAX_TOTAL_BYTES);
        getPreserveMode().convention(FileSystems.getDefault().supportedFileAttributeViews().contains("posix"));
        getSync().convention(false);
        getOutputs().upToDateWhen(Specs.satisfyNone());
    }

    /** @return the paths or patterns to fetch, inside the space; every key when empty */
    @Input
    public abstract ListProperty<String> getInclude();

    /** @return the paths or patterns to leave out */
    @Input
    public abstract ListProperty<String> getExclude();

    /** @return the directory the files land in */
    @OutputDirectory
    public abstract DirectoryProperty getDestination();

    /** @return the most bytes one run writes (1 GiB by default); the fetch stops before passing it */
    @Input
    public abstract Property<Long> getMaxBytes();

    /** @return whether a {@code 100755} entry gets the executable bit (true on POSIX) */
    @Input
    public abstract Property<Boolean> getPreserveMode();

    /** @return whether to delete the files the previous run wrote whose keys are gone from the map */
    @Input
    public abstract Property<Boolean> getSync();

    @Override
    protected String receiptType() {
        return "FetchFiles";
    }

    /**
     * Adds paths or patterns to fetch.
     *
     * @param patterns paths inside the space; {@code *}, {@code ?}, {@code **} and a trailing {@code /} match
     */
    public void include(String... patterns) {
        getInclude().addAll(Arrays.asList(patterns));
    }

    /**
     * Adds paths or patterns to leave out.
     *
     * @param patterns paths inside the space
     */
    public void exclude(String... patterns) {
        getExclude().addAll(Arrays.asList(patterns));
    }

    /** Fetches the files, applies {@code sync}, and writes the receipt. */
    @TaskAction
    public void fetch() {
        Instant started = Instant.now();
        long t0 = System.nanoTime();
        Path destination = getDestination().get().getAsFile().toPath().toAbsolutePath().normalize();
        List<Previous> previous = previous();
        FileShare files = filesOrSkip(started, t0);
        if (files == null) {
            return;
        }
        FleetContext context = files.context();
        String space = getSpace().get();
        List<String> include = getInclude().get().isEmpty() ? List.of("**") : getInclude().get();
        FetchOptions options = FetchOptions.defaults()
                .withExclude(getExclude().get())
                .withMaxTotalBytes(getMaxBytes().get())
                .withPreserveMode(getPreserveMode().get());
        Fetched fetched;
        try {
            fetched = files.fetch(space, include, destination, options);
        } catch (IllegalArgumentException e) {
            throw failure(e.getMessage() + ". Fix the include and exclude patterns.", Messages.FETCH_FILES, e);
        }
        Map<String, Listed> map = new HashMap<>();
        for (Listed listed : files.list(space, null, Integer.MAX_VALUE)) {
            map.put(listed.key(), listed);
        }
        getLogger().info("The file-share map holds {} key(s) under {}/", map.size(), space);

        List<Map<String, Object>> items = new ArrayList<>();
        Set<String> inPlace = new HashSet<>();
        for (Fetched.Item item : fetched.written()) {
            items.add(item(item.key(), item.root(), item.size(), item.file(), true, map.get(item.key())));
            inPlace.add(item.key());
            getLogger().info("  wrote {} ({} bytes, {})", item.key(), item.size(), item.root());
        }
        for (Fetched.Item item : fetched.unchanged()) {
            items.add(item(item.key(), item.root(), item.size(), item.file(), false, map.get(item.key())));
            inPlace.add(item.key());
        }

        // GP-F-09: delete only what the previous receipt says this task wrote, once its key is gone from the map
        int deleted = 0;
        for (Previous p : previous) {
            if (inPlace.contains(p.key) || !p.file.startsWith(destination) || p.file.equals(destination)) {
                continue;
            }
            if (map.containsKey(p.key)) {
                if (Files.isRegularFile(p.file, LinkOption.NOFOLLOW_LINKS)) {
                    // still shared, but not fetched this run: this task wrote it, so a later sync may delete it
                    items.add(item(p.key, p.root, p.size, p.file, false, map.get(p.key)));
                    inPlace.add(p.key);
                }
                continue;
            }
            if (getSync().get() && delete(p, destination)) {
                deleted++;
                getLogger().info("  deleted {} ({} is gone from the map)", p.file, p.key);
            }
        }

        List<Map<String, Object>> refused = new ArrayList<>();
        List<String> failures = new ArrayList<>();
        String spacePrefix = space + "/";
        for (Refusal r : fetched.refused()) {
            refused.add(refusal(r));
            String path = r.key().startsWith(spacePrefix) ? r.key().substring(spacePrefix.length()) : r.key();
            if (SafePaths.refusal(path).isPresent()) {
                getLogger().warn("Refused the key {}: {} (written by {})", Messages.quote(r.key()), r.reason(),
                        r.writer() == null ? "an unknown member" : r.writer());
            } else {
                failures.add(Messages.quote(r.key()) + ": " + r.reason()
                        + (r.writer() == null ? "" : " (written by " + r.writer() + ")"));
            }
        }
        for (Refusal r : fetched.skipped()) {
            refused.add(refusal(r));
            getLogger().warn("Skipped the key {}: {} (written by {})", Messages.quote(r.key()), r.reason(),
                    r.writer() == null ? "an unknown member" : r.writer());
        }
        writeReceipt(started, t0, context, items, null, refused);

        StringBuilder line = new StringBuilder("fetched ").append(inPlace.size()).append(inPlace.size() == 1 ? " file" : " files")
                .append(" (").append(fetched.written().size()).append(" written) from ").append(spacePrefix)
                .append(String.join(", ", include)).append(" into ").append(destination);
        if (!refused.isEmpty()) {
            line.append(", ").append(refused.size()).append(" refused");
        }
        if (deleted > 0) {
            line.append(", ").append(deleted).append(" deleted by sync");
        }
        getLogger().lifecycle(line.toString());
        if (!failures.isEmpty()) {
            throw failure(failures.size() + " file(s) could not be fetched: " + String.join("; ", failures)
                    + ". A size past a cap or unlike its entry comes from the member that shared it; a blob no holder"
                    + " delivered needs a member that holds it. Raise maxBytes, narrow include, or ask the writer to"
                    + " share the file again.", Messages.FETCH_FILES, null);
        }
    }

    private static Map<String, Object> item(String key, String root, long size, Path file, boolean changed, Listed listed) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("key", key);
        row.put("root", root);
        row.put("size", size);
        row.put("mediaType", listed == null ? null : listed.mediaType());
        row.put("changed", changed);
        row.put("entry", listed == null || listed.notice() == null ? null : listed.notice().entryId());
        row.put("file", file.toString());
        return row;
    }

    private static Map<String, Object> refusal(Refusal r) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("key", r.key());
        row.put("reason", r.reason());
        row.put("writer", r.writer());
        return row;
    }

    /** A file the previous run had in place, from its receipt. */
    private record Previous(String key, String root, long size, Path file) {
    }

    /** The files of the previous receipt, or none when there is no readable receipt. */
    private List<Previous> previous() {
        Path receipt = getReceipt().get().getAsFile().toPath();
        if (!Files.isRegularFile(receipt)) {
            return List.of();
        }
        List<Previous> out = new ArrayList<>();
        try {
            JsonNode root = JSON.readTree(receipt.toFile());
            for (JsonNode item : root.path("items")) {
                if (item.hasNonNull("key") && item.hasNonNull("file")) {
                    out.add(new Previous(item.get("key").asText(), item.path("root").asText(null),
                            item.path("size").asLong(-1), Path.of(item.get("file").asText()).toAbsolutePath().normalize()));
                }
            }
        } catch (IOException | RuntimeException e) {
            getLogger().warn("Could not read the previous receipt {}: {}; sync deletes nothing this run.", receipt,
                    e.getMessage());
            return List.of();
        }
        return out;
    }

    /** Deletes a file the previous run wrote, if it is still a regular file of the size it wrote, and empty parents. */
    private boolean delete(Previous p, Path destination) {
        try {
            if (!Files.isRegularFile(p.file, LinkOption.NOFOLLOW_LINKS) || Files.size(p.file) != p.size) {
                return false;
            }
            Files.delete(p.file);
            for (Path dir = p.file.getParent(); dir != null && dir.startsWith(destination) && !dir.equals(destination);
                 dir = dir.getParent()) {
                try (var entries = Files.list(dir)) {
                    if (entries.findAny().isPresent()) {
                        break;
                    }
                }
                Files.delete(dir);
            }
            return true;
        } catch (IOException e) {
            getLogger().warn("sync could not delete {}: {}", p.file, e.getMessage());
            return false;
        }
    }
}
