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
import ai.badmonkey.agentspaces.groovy.files.Removed;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.gradle.api.provider.ListProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.Input;
import org.gradle.api.tasks.Optional;
import org.gradle.api.tasks.TaskAction;
import org.gradle.api.tasks.UntrackedTask;

/**
 * Removes shared files from a space (srad/agentspaces-gradle.md GP-F-08), by the Groovy library's file API:
 *
 * <pre>
 * tasks.register('removeOldReports', RemoveFiles) {
 *     connection = 'team'
 *     space = 'builds'
 *     prefix = 'reports/app/1.3.0'
 *     include '**'
 * }
 * </pre>
 *
 * <p>The keys a pattern selects under the prefix leave the map in one swap, and the notices this process wrote for
 * them are cancelled; notices an earlier process wrote lapse with their 30-minute lease, and the receipt counts them.
 * The group's warrants, when it has them, decide whether the build peer may write the swap; the plugin adds no rule of
 * its own.
 */
@UntrackedTask(because = "its effect lives in the group")
public abstract class RemoveFiles extends AgentSpacesTask {

    /** @return the path inside the space the patterns start from; the whole space when absent */
    @Input
    @Optional
    public abstract Property<String> getPrefix();

    /** @return the paths or patterns under the prefix; every key under it when empty */
    @Input
    public abstract ListProperty<String> getInclude();

    @Override
    protected String receiptType() {
        return "RemoveFiles";
    }

    /**
     * Adds paths or patterns under the prefix.
     *
     * @param patterns paths; {@code *}, {@code ?}, {@code **} and a trailing {@code /} match
     */
    public void include(String... patterns) {
        getInclude().addAll(Arrays.asList(patterns));
    }

    /** Removes the keys and writes the receipt. */
    @TaskAction
    public void remove() {
        Instant started = Instant.now();
        long t0 = System.nanoTime();
        FileShare files = filesOrSkip(started, t0);
        if (files == null) {
            return;
        }
        String prefix = prefix();
        List<String> include = getInclude().get().isEmpty() ? List.of("**") : getInclude().get();
        List<String> patterns = new ArrayList<>();
        for (String pattern : include) {
            // the prefix is a path, so a * or ? in it matches only itself
            patterns.add(prefix == null ? pattern : FileShare.literal(prefix) + "/" + pattern);
        }
        String space = getSpace().get();
        Removed removed;
        try {
            removed = files.remove(space, patterns);
        } catch (IllegalArgumentException e) {
            throw failure(e.getMessage() + ". Fix the prefix or the include patterns.", Messages.REMOVE_FILES, e);
        }
        List<Map<String, Object>> items = new ArrayList<>();
        for (String key : removed.keys()) {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("key", key);
            row.put("changed", true);
            items.add(row);
            getLogger().info("  removed {}", Messages.quote(key));
        }
        writeReceipt(started, t0, files.context(), items, null, List.of());
        int n = removed.keys().size();
        getLogger().lifecycle("removed {} {} from {} ({} notice(s) cancelled, {} left to lapse with their lease)", n,
                n == 1 ? "file" : "files", prefix == null ? space : space + "/" + prefix, removed.noticesCancelled(),
                removed.noticesLeft());
    }

    private String prefix() {
        if (!getPrefix().isPresent()) {
            return null;
        }
        String value = getPrefix().get();
        int start = 0;
        int end = value.length();
        while (start < end && value.charAt(start) == '/') {
            start++;
        }
        while (end > start && value.charAt(end - 1) == '/') {
            end--;
        }
        return start == end ? null : value.substring(start, end);
    }
}
