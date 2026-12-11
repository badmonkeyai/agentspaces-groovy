/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import java.nio.file.*

/** Explicit PWS loading creates a separate peer; notebook source remains inert. */
class PersonalWorkspaces {
    static Map prepare(Map found, Path directory) {
        if(found==null)throw new IllegalStateException('No personal workspace found. Start PWS or set AGENTSPACES_PWS to its URL (and remove AGENTSPACES_PWS=off).')
        if(found.error)throw new IllegalStateException('Personal workspace at '+found.url+': '+found.error)
        Map configuration=found.configuration
        PeerConfiguration.validate(configuration)
        Map group=configuration.agentspaces.groups[0]
        Files.createDirectories(directory)
        Path config=directory.resolve('peer.yaml'), file=directory.resolve('workspace.agconsole.json')
        PeerConfiguration.save(config,configuration)
        Map doc=WorkspaceStore.empty()
        doc.title='Personal workspace · '+group.name
        doc.session=[defaultGroup:group.name,configRef:'peer.yaml']
        doc.blocks=[WorkspaceStore.block('markdown','Browse your personal workspace',
            '# Personal workspace\nJoined through the verified PWS beacon. Expand **Fleet → '+group.name+' → Spaces** to discover advertised spaces. Right-click a space to create a browsing notebook, or a known type to generate a cell.\n\n## Working with your coding agents\nThis notebook joins **harness-tasks**, **harness-notes** and **harness-spaces**, the spaces your Claude Code and Codex sessions share through the AgentSpaces harness. Their records (Task, Result, Note, SpaceInfo) are registered already. A **team-…** space an agent created shows what it is for; right-click it to create a browsing notebook. The **Harness** recipes publish a task the agents can claim, list tasks, read the results of your tasks, and write a note. Agents treat a task from this notebook as from another peer: they show you its brief before acting on it.\n\nThe browser shows local observations, not a complete global inventory. Other spaces may require local type definitions before their objects can be decoded. Generated cells run only when you execute them.')]
        new WorkspaceStore().save(file,doc)
        [document:doc,file:file,config:config]
    }

    static void open(NotebookWindow window, Closure discover={PwsAddress.defaults()}) {
        window.status.text='Reading personal workspace beacon…'
        Thread.ofVirtual().name('load-personal-workspace').start {
            try {
                Map found=discover.call() as Map
                if(found==null)throw new IllegalStateException('No personal workspace found. Start PWS or set AGENTSPACES_PWS to its URL (and remove AGENTSPACES_PWS=off).')
                if(found.error)throw new IllegalStateException('Personal workspace at '+found.url+': '+found.error)
                Path directory=Files.createTempDirectory('personal-workspace-')
                Map prepared=prepare(found,directory)
                WorkspaceWindow.later {
                    if(!window.frame.displayable)return
                    def page=window.addNotebook(prepared.document,prepared.file,prepared.config)
                    page.startSession({page.fleetViews.selectedIndex=1;page.footer.text='Joined personal workspace. Expand Fleet → Spaces to browse.'},{Throwable error->window.status.text='Could not join personal workspace: '+error.message})
                }
            } catch(Exception error) { WorkspaceWindow.later {window.status.text=WorkspaceWindow.rootCause(error).message} }
        }
    }
}
