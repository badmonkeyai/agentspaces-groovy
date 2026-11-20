/*
 * Copyright 2026 Bad Monkey, Inc.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may obtain a copy at https://www.apache.org/licenses/LICENSE-2.0
 */
package ai.badmonkey.agentspaces.groovy.console


import java.util.concurrent.ConcurrentHashMap

/** Explicit local classes only; remote type strings never trigger class loading. */
class SchemaCatalog {
    private final Map<String, Class> types = new ConcurrentHashMap<>()
    void register(Class type) {
        if (!type.isRecord()) throw new IllegalArgumentException('Composer types must be local JVM records')
        types[type.name] = type
    }
    void clear() { types.clear() }
    List<String> names() { types.keySet().toList().sort() }
    Class resolve(String name) {
        Class type = types[name]
        if (type == null) throw new IllegalArgumentException("Unknown local type: $name. Run its types block or console.register(Type).")
        type
    }
    Object decode(String name, String json) {
        if (json.getBytes('UTF-8').length > 65536) throw new IllegalArgumentException('Payload exceeds 64 KiB')
        Class type = resolve(name)
        Map fields = WorkspaceStore.JSON.readValue(json, Map)
        def components = type.recordComponents
        Set expected = components.collect { it.name } as Set
        if (fields.keySet() != expected) throw new IllegalArgumentException("Expected fields: $expected")
        Object[] args = components.collect { c ->
            if (!(c.type in [String, Integer.TYPE, Long.TYPE, Double.TYPE, Boolean.TYPE, Integer, Long, Double, Boolean]))
                throw new IllegalArgumentException("Unsupported composer field ${c.name}: ${c.type.name}; use a script block")
            def v = fields[c.name]
            if (v == null && c.type.primitive) throw new IllegalArgumentException("${c.name}: required")
            if (v != null && c.type == String && !(v instanceof String)) throw new IllegalArgumentException("${c.name}: expected text")
            if (v != null && c.type in [Boolean, Boolean.TYPE] && !(v instanceof Boolean)) throw new IllegalArgumentException("${c.name}: expected boolean")
            WorkspaceStore.JSON.convertValue(v, c.type)
        } as Object[]
        type.getDeclaredConstructor(components.collect { it.type } as Class[]).newInstance(args)
    }
}
