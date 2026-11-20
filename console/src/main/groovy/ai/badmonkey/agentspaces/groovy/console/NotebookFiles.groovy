/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import java.nio.file.*

/** One source-only open/create policy for the launcher, chooser, and project tree. */
class NotebookFiles {
    static boolean notebook(Path path){String name=path.fileName.toString().toLowerCase(Locale.ROOT);name.endsWith('.groovy')||name.endsWith('.agconsole.json')}
    static Map open(Path path){
        if(Files.isDirectory(path))throw new IllegalArgumentException('Choose a notebook file, or use --project for a directory')
        if(!Files.exists(path)){
            if(!notebook(path))throw new IllegalArgumentException('New notebooks use .agconsole.json or .groovy')
            Map doc=path.toString().endsWith('.groovy')?NotebookTemplates.simple(''):WorkspaceStore.empty()
            doc.title=path.fileName.toString();return doc
        }
        if(path.toString().endsWith('.groovy')){
            if(Files.size(path)>262144)throw new IllegalArgumentException('Script exceeds 256 KiB')
            Map doc=NotebookTemplates.simple(Files.readString(path));doc.title=path.fileName.toString();return doc
        }
        new WorkspaceStore().load(path)
    }
}
