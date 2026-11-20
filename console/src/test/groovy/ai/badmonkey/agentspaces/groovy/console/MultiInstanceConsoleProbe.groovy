/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import javax.swing.*
import java.awt.event.WindowEvent
import java.util.concurrent.TimeUnit

/** Test-only JSON driver. Each invocation owns a real desktop in a separate JVM. */
class MultiInstanceConsoleProbe {
    static void main(String[] args){
        def protocol=System.out
        NotebookWindow window
        SwingUtilities.invokeAndWait{window=new NotebookWindow(WorkspaceStore.empty())}
        def input=new BufferedReader(new InputStreamReader(System.in))
        try{
            String line
            while((line=input.readLine())!=null){
                Map command=WorkspaceStore.JSON.readValue(line,Map);Map reply=[:]
                try{
                    switch(command.action){
                        case 'host':
                        case 'join':
                            def future
                            SwingUtilities.invokeAndWait{window.collaboration.showShare();future=window.collaboration.connect(command.action=='host',command.nickname as String,command.url?:'','127.0.0.1')}
                            future.get(15,TimeUnit.SECONDS);break
                        case 'reopen':
                            SwingUtilities.invokeAndWait{
                                def dialog=window.collaboration.shareDialog
                                dialog.dispatchEvent(new WindowEvent(dialog,WindowEvent.WINDOW_CLOSING))
                                window.collaboration.showShare()
                                assert window.collaboration.shareDialog.showing
                                assert window.collaboration.shareDialog.owner.is(window.frame)
                                // Hiding programmatically is also recoverable.
                                window.collaboration.shareDialog.visible=false;window.collaboration.showShare()
                                assert window.collaboration.shareDialog.showing
                            };break
                        case 'blank':SwingUtilities.invokeAndWait{window.active()?.requestClose()};break
                        case 'publish':SwingUtilities.invokeAndWait{window.collaboration.publishedPage=window.active();window.collaboration.tick()};break
                        case 'editShared':SwingUtilities.invokeAndWait{window.collaboration.editNotebook()};break
                        case 'modify':SwingUtilities.invokeAndWait{
                            def page=window.active()
                            if(command.add==true)page.addBlock('code')
                            def cell=command.add==true?page.document.blocks.last():page.document.blocks[0]
                            page.cards[cell.id].editor.textEditor.text=command.source as String
                        };break
                        case 'send':window.collaboration.session.send(command.text as String);break
                        case 'leave':SwingUtilities.invokeAndWait{window.collaboration.leave()};break
                        case 'info':break
                        case 'close':SwingUtilities.invokeAndWait{window.dispose()};protocol.println('CONSOLE_PROBE '+WorkspaceStore.JSON.writeValueAsString([closed:true]));return
                        default:throw new IllegalArgumentException('Unknown test action')
                    }
                    def session=window.collaboration.session
                    reply=[pid:ProcessHandle.current().pid(),window:window.windowId,beacon:session?.beaconUrl,bind:session?.runtime?.properties()?.bind,group:session?.group,peer:session?.runtime?.identity()?.peerId()?.value(),chat:session?session.poll().chat:[]]
                    SwingUtilities.invokeAndWait{reply.dialog=window.collaboration.shareDialog?.name;reply.showing=window.collaboration.shareDialog?.showing;reply.owner=window.collaboration.shareDialog?.owner?.is(window.frame);reply.notebookCount=window.notebooks.size();reply.uiSources=window.collaboration.sources.size();reply.chatVisible=window.collaboration.panel.showing;reply.applicationProcesses=window.notebooks.count{it.kernel.process!=null};reply.documents=window.notebooks.collect{CollaborationSession.sourceOnly(it.copyDocument())}}
                }catch(Throwable e){reply=[error:e.toString()]}
                protocol.println('CONSOLE_PROBE '+WorkspaceStore.JSON.writeValueAsString(reply));protocol.flush()
            }
        }finally{SwingUtilities.invokeAndWait{window?.dispose()}}
    }
}
