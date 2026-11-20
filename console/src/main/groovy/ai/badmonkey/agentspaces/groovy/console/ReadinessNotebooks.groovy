/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import java.nio.file.*

class ReadinessNotebooks {
    static Map document(String name) {
        InputStream resource = ReadinessNotebooks.getResourceAsStream('/readiness/' + name + '.agconsole.json')
        if (resource == null) { throw new IllegalArgumentException('Unknown readiness notebook: ' + name) }
        return resource.withCloseable { InputStream stream ->
            Map doc = WorkspaceStore.JSON.readValue(stream, Map.class)
            return WorkspaceStore.validate(doc)
        }
    }
    static Map configurations(Path directory) {
        List sockets = (0..<3).collect { new ServerSocket(0) }
        List ports = sockets.collect { it.localPort }
        sockets.each { it.close() }
        Map configs = [:]
        List names = ['operations', 'data', 'ml']
        names.eachWithIndex { String name, int index ->
            InputStream stream = ReadinessNotebooks.getResourceAsStream('/readiness/' + name + '.yaml')
            Map source = stream.withCloseable { PeerConfiguration.YAML.readValue(it, Map.class) }
            source.agentspaces.bind = '127.0.0.1:' + ports[index]
            source.agentspaces.groups[0].seeds = index == 0 ? [] : ['127.0.0.1:' + ports[0]]
            Path config = directory.resolve(name + '.yaml')
            PeerConfiguration.save(config, source)
            configs[name] = config
        }
        return configs
    }
    static void openAll(NotebookWindow window) {
        Path directory = Files.createTempDirectory('readiness-suite-')
        directory.toFile().deleteOnExit()
        Map configs = configurations(directory)
        List names = ['operations', 'data', 'ml']
        names.each { String name ->
            Path config = configs[name] as Path
            config.toFile().deleteOnExit()
            Map notebook = document(name)
            window.addNotebook(notebook, null, config)
        }
        window.editors.selectedIndex = window.notebooks.size() - 3
    }
}
