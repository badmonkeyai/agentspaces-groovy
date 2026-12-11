/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

/** Templates use only explicitly selected local types and escaped literals. */
class SpaceSnippets {
    static Map cell(String operation,String group,String space,String type,Map tags=[:]) {
        SnippetFactory.read(group,space,type) // validate the type token; never load a remote class
        String prefix='import ai.badmonkey.agentspaces.api.space.*\nimport java.time.Duration\n\n'+
            '// Local, live, decodable entries; results may be incomplete.\n'+
            "def lane = group(${SnippetFactory.literal(group)}).space(${SnippetFactory.literal(space)})\n"+
            "def query = Template.of(${type})\n"
        if(operation=='filter')tags.each { key,value ->
            if(value instanceof String)prefix+="query = query.whereTag(${SnippetFactory.literal(key.toString())}, Matchers.eq(${SnippetFactory.literal(value)}))\n"
        }
        String body
        switch(operation) {
            case 'read': case 'filter': body='lane.readAll(query, 200).each { println it }\n';break
            case 'metadata': body='lane.readAllEntries(query, 200).each { println it }\n';break
            case 'summary': body='def rows = lane.readAll(query, 200)\nprintln([sampleCount: rows.size(), limit: 200])\n// Add collect, findAll, groupBy or inject over rows here.\n';break
            case 'watch': body='console.manage(lane.notify(query, { event -> println event } as SpaceListener, Lease.of(Duration.ofMinutes(2))))\n';break
            default: throw new IllegalArgumentException('Unknown space operation: '+operation)
        }
        Map block=WorkspaceStore.block('code',operation.capitalize()+' · '+space,prefix+body)
        block.language='groovy'
        if(operation=='watch')block.role='worker'
        block
    }

    static Map notebook(String group,String space,List<String> types,List<Map> setup=[]) {
        Map doc=WorkspaceStore.empty();doc.title='Browse · '+space
        doc.session.defaultGroup=group
        doc.layout.browser=[group:group,space:space,type:types?types[0]:'']
        doc.blocks=[WorkspaceStore.block('markdown','Space overview',
            '# Browse space\nGroup: '+group+'\n\nSpace: '+space+'\n\nRun local Types/setup cells before the read cells. Reads are bounded to 200 local entries per type and do not consume objects. Copied setup cells are disabled; review them before enabling. Missing types require the application’s compatible record definitions or dependency; advertised names alone do not define a schema.')]
        setup.take(50).each { original ->
            Map copy=new LinkedHashMap(original);copy.id=UUID.randomUUID().toString();copy.enabled=false;doc.blocks.add(copy)
        }
        types.take(30).each { name -> doc.blocks.add(cell('read',group,space,name)) }
        if(!types)doc.blocks.add(WorkspaceStore.block('markdown','Types needed','No matching local record type is registered. Add the application’s Types cell or dependency and call `console.register(YourRecord)` before browsing.'))
        WorkspaceStore.validate(doc)
    }
}
