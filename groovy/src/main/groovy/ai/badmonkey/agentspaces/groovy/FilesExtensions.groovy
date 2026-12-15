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
package ai.badmonkey.agentspaces.groovy

import ai.badmonkey.agentspaces.groovy.files.FetchOptions
import ai.badmonkey.agentspaces.groovy.files.Fetched
import ai.badmonkey.agentspaces.groovy.files.FileShare
import ai.badmonkey.agentspaces.groovy.files.Listed
import ai.badmonkey.agentspaces.groovy.files.Removed
import ai.badmonkey.agentspaces.groovy.files.ShareOptions
import ai.badmonkey.agentspaces.groovy.files.Shared
import ai.badmonkey.agentspaces.groovy.files.Source
import ai.badmonkey.agentspaces.runtime.FleetContext
import groovy.transform.CompileStatic

import java.nio.file.Path

/**
 * The file API in Groovy (srad/agentspaces-gradle.md §3.8, GP-L-04): {@code fleet.context('shop').files} is the
 * group's {@link FileShare}, and share, list, fetch and remove take named arguments.
 *
 * <pre>
 * def files = fleet.context('shop').files
 * files.share('builds', projectDir, prefix: 'reports/1.4.0', reportsDir)   // a file, a directory, or a list
 * files.share('builds', reportsDir, project: projectDir)                    // paths relative to the project
 * files.list('builds', 'reports/').each { println "${it.key} ${it.size}" }
 * files.fetch('builds', 'fixtures/**', into: fixturesDir)
 * files.remove('builds', 'reports/1.3.0/**')
 * </pre>
 */
@CompileStatic
final class FilesExtensions {

    /** The rows {@code list} returns when it names no limit. */
    static final int DEFAULT_LIST_LIMIT = 1000

    private FilesExtensions() {
    }

    /** The group's file API; the group needs {@code content { enabled }} and {@code pdt { enabled }}. */
    static FileShare getFiles(FleetContext self) {
        FileShare.over(self)
    }

    /**
     * Shares files, directories or a list of them into a space with one map swap. {@code prefix:} puts the paths
     * under a prefix, relative to each directory given (or a file's parent); without it the paths are relative
     * to the project. {@code maxBytes:} caps the batch (default 1 GiB).
     */
    static Shared share(FileShare self, Map<String, ?> options, String space, Object project, Object sources) {
        Path root = path(project)
        String prefix = options.containsKey('prefix') ? options.prefix?.toString() : null
        List<Source> files = []
        for (Object source : flatten(sources)) {
            files.addAll(Source.walk(root, path(source), prefix))
        }
        ShareOptions opts = ShareOptions.defaults()
        if (options.containsKey('maxBytes')) {
            opts = opts.withMaxTotalBytes(bytes(options.maxBytes))
        }
        self.share(space, files, opts)
    }

    /** {@code files.share('builds', reportsDir, project: projectDir, prefix: 'reports')}. */
    static Shared share(FileShare self, Map<String, ?> options, String space, Object sources) {
        if (!options.containsKey('project')) {
            throw new IllegalArgumentException("name the project: files.share(space, projectDir, source) or files.share(space, source, project: projectDir)")
        }
        share(self, options, space, options.project, sources)
    }

    /** {@code files.share('builds', projectDir, source)} with paths relative to the project. */
    static Shared share(FileShare self, String space, Object project, Object sources) {
        share(self, [:], space, project, sources)
    }

    /** Every key under the space, joined with its live notice. */
    static List<Listed> list(FileShare self, String space) {
        self.list(space, '', DEFAULT_LIST_LIMIT)
    }

    /** The keys under a path prefix of the space. */
    static List<Listed> list(FileShare self, String space, String prefix) {
        self.list(space, prefix, DEFAULT_LIST_LIMIT)
    }

    /** {@code files.list('builds', prefix: 'reports/', limit: 50)}. */
    static List<Listed> list(FileShare self, Map<String, ?> options, String space) {
        int limit = options.containsKey('limit') ? ((Number) options.limit).intValue() : DEFAULT_LIST_LIMIT
        self.list(space, options.prefix?.toString() ?: '', limit)
    }

    /**
     * Fetches paths or patterns into {@code into:}. Options: {@code exclude:} (a pattern or a list),
     * {@code timeout:} (per blob, default 2m), {@code maxBytes:} (default 1 GiB), {@code preserveMode:},
     * {@code overwrite:}.
     */
    static Fetched fetch(FileShare self, Map<String, ?> options, String space, Object patterns) {
        if (!options.containsKey('into')) {
            throw new IllegalArgumentException("name the destination: files.fetch(space, pattern, into: dir)")
        }
        FetchOptions opts = FetchOptions.defaults()
        if (options.containsKey('exclude')) {
            opts = opts.withExclude(strings(options.exclude))
        }
        if (options.containsKey('timeout')) {
            opts = opts.withTimeout(Coercions.duration(options.timeout))
        }
        if (options.containsKey('maxBytes')) {
            opts = opts.withMaxTotalBytes(bytes(options.maxBytes))
        }
        if (options.containsKey('preserveMode')) {
            opts = opts.withPreserveMode(Boolean.parseBoolean(options.preserveMode.toString()))
        }
        if (options.containsKey('overwrite')) {
            opts = opts.withOverwrite(Boolean.parseBoolean(options.overwrite.toString()))
        }
        self.fetch(space, strings(patterns), path(options.into), opts)
    }

    /** Removes the keys a path or pattern selects under the space. */
    static Removed remove(FileShare self, String space, Object patterns) {
        self.remove(space, strings(patterns))
    }

    private static List<Object> flatten(Object value) {
        value instanceof Collection ? ((Collection<?>) value).collectMany { flatten(it) } as List<Object> : [value]
    }

    private static List<String> strings(Object value) {
        flatten(value).collect { it.toString() }
    }

    private static Path path(Object value) {
        switch (value) {
            case Path: return (Path) value
            case File: return ((File) value).toPath()
            case CharSequence: return Path.of(value.toString())
            default: throw new IllegalArgumentException("expected a File, a Path, or a path string, not ${value?.getClass()?.name}")
        }
    }

    private static long bytes(Object value) {
        if (value instanceof Number) {
            return ((Number) value).longValue()
        }
        String text = value.toString().trim().toLowerCase(Locale.ROOT)
        long unit = text.endsWith('g') ? 1L << 30 : text.endsWith('m') ? 1L << 20 : text.endsWith('k') ? 1L << 10 : 1L
        Long.parseLong(unit == 1L ? text : text[0..-2].trim()) * unit
    }
}
