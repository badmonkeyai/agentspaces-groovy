/*
 * Copyright 2026 Bad Monkey, Inc.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may obtain a copy at https://www.apache.org/licenses/LICENSE-2.0
 */
package ai.badmonkey.agentspaces.groovy.console


import com.fasterxml.jackson.databind.ObjectMapper
import java.nio.file.*

/** Local documents contain source and references, never live session data. */
class WorkspaceStore {
    static final ObjectMapper JSON = new ObjectMapper()
            .enable(com.fasterxml.jackson.core.JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
    static final int MAX_BYTES = 10 * 1024 * 1024

    static Map block(String kind = 'code', String title = 'Script', String source = '') {
        def b = [id: UUID.randomUUID().toString(), kind: kind, title: title, enabled: true]
        if (kind == 'inspector') b.query = [group: '', space: '', type: '', limit: 200]
        else b.source = source
        if (kind == 'code') b.role = 'action'
        b
    }

    static Map empty() {
        [formatVersion: 1, id: UUID.randomUUID().toString(), title: 'Untitled workspace',
         session: [configRef: '', defaultGroup: ''], blocks: [block()],
         layout: [mode: 'stack', explorerVisible: true, workbenchVisible: true]]
    }

    static Map validate(Map doc) {
        if (doc.formatVersion != 1) throw new IllegalArgumentException('formatVersion: expected 1')
        uuid(doc.id, 'id')
        if (!(doc.title instanceof String) || !(doc.session instanceof Map) || !(doc.layout instanceof Map))
            throw new IllegalArgumentException('title/session/layout: invalid workspace')
        if (!(doc.session.configRef instanceof String) || !(doc.session.defaultGroup instanceof String))
            throw new IllegalArgumentException('session.configRef/defaultGroup: expected text')
        if (!(doc.blocks instanceof List) || doc.blocks.size() > 200)
            throw new IllegalArgumentException('blocks: maximum 200')
        if (!(doc.layout.mode in ['stack','simple'])) throw new IllegalArgumentException('layout.mode: expected stack or simple')
        if (doc.layout.mode=='simple' && (doc.blocks.size()!=1 || doc.blocks[0].kind!='code')) throw new IllegalArgumentException('Simple notebooks contain exactly one code block')
        Set ids = [] as Set
        doc.blocks.eachWithIndex { b, i ->
            if (!(b instanceof Map)) throw new IllegalArgumentException("blocks[$i]: expected an object")
            uuid(b.id, "blocks[$i].id")
            if (!ids.add(b.id)) throw new IllegalArgumentException("blocks[$i].id: duplicate")
            if (!(b.kind in ['code', 'note', 'markdown', 'inspector'])) throw new IllegalArgumentException("blocks[$i].kind: unsupported")
            if (!(b.title instanceof String) || !(b.enabled instanceof Boolean)) throw new IllegalArgumentException("blocks[$i]: title/enabled required")
            if (b.kind == 'inspector') {
                if (!(b.query instanceof Map) || !['group','space','type'].every { b.query[it] instanceof String } ||
                    !(b.query.limit instanceof Number) || b.query.limit < 1 || b.query.limit > 200)
                    throw new IllegalArgumentException("blocks[$i].query: explicit group/space/type and limit 1..200 required")
            } else if (!(b.source instanceof String) || b.source.getBytes('UTF-8').length > 262144) {
                throw new IllegalArgumentException("blocks[$i].source: maximum 256 KiB")
            }
            if(b.language!=null&&!(b.language in ['groovy','clojure']))throw new IllegalArgumentException('Unsupported cell language')
            if (b.kind == 'code' && !(b.role in ['setup','action','worker','publish'])) throw new IllegalArgumentException("blocks[$i].role: invalid")
        }
        // Whitelist session fields. Credentials must stay in a separately chosen runtime file.
        if (doc.session.keySet().any { !(it in ['configRef','defaultGroup']) })
            throw new IllegalArgumentException('session: only configRef and defaultGroup may be stored')
        doc
    }

    private static void uuid(Object v, String field) {
        try { UUID.fromString(v as String) } catch (Exception e) { throw new IllegalArgumentException("$field: UUID required", e) }
    }

    Map load(Path file) {
        if (Files.size(file) > MAX_BYTES) throw new IllegalArgumentException('workspace exceeds 10 MiB')
        byte[] bytes
        Files.newInputStream(file).withCloseable { input -> bytes = input.readNBytes(MAX_BYTES + 1) }
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException('workspace exceeds 10 MiB')
        validate(JSON.readValue(bytes, Map))
    }

    void save(Path file, Map doc) {
        validate(doc)
        byte[] bytes = JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(doc)
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException('workspace exceeds 10 MiB')
        writeAtomic(file,bytes)
    }

    void saveText(Path file,String source){
        byte[] bytes=source.getBytes('UTF-8')
        if(bytes.length>262144)throw new IllegalArgumentException('Script exceeds 256 KiB')
        writeAtomic(file,bytes)
    }

    private void writeAtomic(Path file,byte[] bytes){
        Path absolute = file.toAbsolutePath()
        Files.createDirectories(absolute.parent)
        Path tmp = Files.createTempFile(absolute.parent, '.agconsole-', '.tmp')
        try {
            Files.write(tmp, bytes)
            try { Files.move(tmp, absolute, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING) }
            catch (AtomicMoveNotSupportedException ignored) {
                if (Files.exists(absolute)) Files.copy(absolute, absolute.resolveSibling(absolute.fileName.toString()+'.bak'), StandardCopyOption.REPLACE_EXISTING)
                Files.move(tmp, absolute, StandardCopyOption.REPLACE_EXISTING)
            }
        } finally { Files.deleteIfExists(tmp) }
    }

    static Path recovery(Path file) { file.resolveSibling(file.fileName.toString()+'.recovery') }

    /** Imported references cannot escape their document directory without a file chooser. */
    static Path configPath(Path workspace, String reference) {
        if (!reference) throw new IllegalArgumentException('session.configRef: choose a runtime YAML file')
        Path ref = Path.of(reference)
        Path parent = workspace.toAbsolutePath().parent.toRealPath()
        Path target = (ref.absolute ? ref : parent.resolve(ref)).normalize().toRealPath()
        if (!target.startsWith(parent)) throw new IllegalArgumentException('session.configRef: outside workspace; choose the YAML file explicitly')
        target
    }
}
