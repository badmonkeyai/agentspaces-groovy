/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import ai.badmonkey.agentspaces.runtime.PropertiesLoader
import java.nio.file.Path

/** Preserve bootstrap settings for the runtime's shared locator chain and recovery lifecycle. */
class NotebookBootstrap {
    /** Keep the notebook's existing URL-list shorthand while the shared settings use delimited text. */
    static Map coreTree(Map root) {
        Map copy = new LinkedHashMap(root)
        if (root.bootstrap instanceof Map) copy.bootstrap = settings(root.bootstrap as Map)
        if (root.groups instanceof List) {
            copy.groups = root.groups.collect { Map group ->
                Map entry = new LinkedHashMap(group)
                if (group.bootstrap instanceof Map) entry.bootstrap = settings(group.bootstrap as Map)
                entry
            }
        }
        copy
    }

    private static Map settings(Map source) {
        Map copy = new LinkedHashMap(source)
        if (source.url instanceof List) {
            if (source.url.size() > 16) throw new IllegalArgumentException('bootstrap.url: at most 16 URLs')
            copy.url = source.url.join(',')
        }
        copy
    }

    static def properties(Path yaml) {
        PropertiesLoader.map(coreTree(PropertiesLoader.agentspacesSubtree(PropertiesLoader.tree(yaml))))
    }
}
