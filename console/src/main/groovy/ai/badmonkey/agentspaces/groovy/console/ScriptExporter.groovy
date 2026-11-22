/*
 * Copyright 2026 Bad Monkey, Inc.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may obtain a copy at https://www.apache.org/licenses/LICENSE-2.0
 */
package ai.badmonkey.agentspaces.groovy.console


import java.nio.file.*

/** Export explicit ordered source with normal FleetShell bindings and CLI lifecycle. */
class ScriptExporter {
    Map export(Map workspace, boolean worker = false) {
        WorkspaceStore.validate(workspace)
        List blocks = workspace.blocks.findAll { it.kind == 'code' && it.enabled }
        if(blocks.any{it.language=='clojure'})throw new IllegalArgumentException('Save Clojure source as .clj; Groovy script export requires Groovy cells')
        Set packages = [] as Set
        Set imports = [] as LinkedHashSet
        List sources = []
        blocks.each { b ->
            if (b.source =~ /\bconsole\s*\./) throw new IllegalArgumentException("Block ${b.id}: replace console helpers with ordinary lifecycle code before export")
            String body = b.source.replaceAll(/(?m)^\s*package\s+([\w.]+)\s*;?\s*$/) { whole,name -> packages.add(name); '' }
            body = body.replaceAll(/(?m)^\s*import\s+([^\r\n]+)\s*$/) { whole,name -> imports.add('import '+name.trim()); '' }
            sources.add("// Block ${b.id}: ${b.title.replaceAll('[\\r\\n]', ' ')}\n"+body)
        }
        if (packages.size() > 1) throw new IllegalArgumentException("Conflicting block packages: $packages")
        String pkg = packages ? 'package '+packages.first()+'\n\n' : ''
        String source = pkg + '''import ai.badmonkey.agentspaces.groovy.Fleet
import ai.badmonkey.agentspaces.groovy.FleetShell
import ai.badmonkey.agentspaces.api.space.Template
import static ai.badmonkey.agentspaces.groovy.Where.*
import java.time.Duration
''' + imports.join('\n') + '''
if (!args) throw new IllegalArgumentException('Usage: groovy application.groovy agentspaces.yaml')
fleet = Fleet.start(java.nio.file.Path.of(args[0]))
FleetShell.bindings(fleet).each { key, value -> binding.setVariable(key, value) }
Runtime.runtime.addShutdownHook(new Thread({ fleet.close() }))
try {
''' + sources.join('\n\n') + (worker ? '\n    new java.util.concurrent.CountDownLatch(1).await()\n' : '') + '''
} finally {
    fleet.close()
}
'''
        // Types must be top-level, outside the lifecycle try block. Extract through the Groovy AST.
        def unit = new org.codehaus.groovy.control.CompilationUnit()
        // Parse each original source to find complete top-level class/record ranges.
        List typeSources = []
        blocks.each { b ->
            def ast = new org.codehaus.groovy.ast.builder.AstBuilder().buildFromString(org.codehaus.groovy.control.CompilePhase.CONVERSION, false, b.source)
            List<String> lines = b.source.readLines()
            ast.findAll { it instanceof org.codehaus.groovy.ast.ClassNode && !it.script }.each { node ->
                int begin = node.lineNumber
                int end = node.lastLineNumber
                if (begin > 0 && end >= begin) {
                    String declaration = lines.subList(begin-1,end).join('\n')
                    typeSources.add(declaration)
                    source = source.replace(declaration, '')
                }
            }
        }
        source = pkg + typeSources.join('\n\n') + '\n\n' + source.substring(pkg.length())
        [source:source, recipe:"Run with Groovy 6 and the AgentSpaces runtime classpath.\n"+
            "groovy -cp <runtime-classpath> application.groovy agentspaces.yaml\n"+
            "Copy the reviewed runtime configuration separately. Worker mode: $worker.\n"]
    }
}
