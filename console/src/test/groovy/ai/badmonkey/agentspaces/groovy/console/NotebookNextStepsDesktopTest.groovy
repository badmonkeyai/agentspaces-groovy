/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import java.nio.file.*
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*

@EnabledIfSystemProperty(named='console.desktop',matches='true')
class NotebookNextStepsDesktopTest {
    @Test void peerFormEditsPreserveAdvancedYamlAndPersistentIdentitySurvivesWorkerRestart(){
        JFrame owner;PeerConfigDialog form
        Path temp=Files.createTempDirectory('peer-form-');Path yaml=temp.resolve('peer.yaml')
        Map source=PeerConfiguration.defaults();source.agentspaces.bind='127.0.0.1:'+ConsolePeerTest.port();source.agentspaces.security.profile='dev-local'
        source.agentspaces.groups[0].spaces[0].'settle-window-millis'=123;source.other=[preserve:true]
        PeerConfiguration.save(yaml,source)
        List saved=[];def session=new IsolatedSession()
        try{
            SwingUtilities.invokeAndWait{
                owner=new JFrame();owner.setSize(500,400);owner.visible=true
                form=new PeerConfigDialog(owner,yaml,null,{Path p->FileDialogs.chooser(p)},{Path p,String g,boolean restart->saved.add([path:p,group:g,restart:restart])})
                form.keystore.text='identity';form.spaces.text='orders, catalogue';form.fileSharing.doClick();form.save(false)
            }
            assertThat(saved).hasSize(1)
            Map result=PeerConfiguration.load(yaml)
            assertThat(result.other.preserve).isTrue()
            assertThat(result.agentspaces.content.enabled).isEqualTo(true)
            assertThat(result.agentspaces.pdt.enabled).isEqualTo(true)
            assertThat(result.agentspaces.groups[0].spaces[0].'settle-window-millis').isEqualTo(123)
            session.start(yaml,'shop').get(15,TimeUnit.SECONDS)
            String identity=session.runtime.identity().peerId().value()
            session.stopPeer().get(6,TimeUnit.SECONDS)
            session.start(yaml,'shop').get(15,TimeUnit.SECONDS)
            assertThat(session.runtime.identity().peerId().value()).isEqualTo(identity)
        }finally{session.close();SwingUtilities.invokeAndWait{form?.dialog?.dispose();owner?.dispose()};temp.toFile().deleteDir()}
    }
    @Test void beaconJoinSettingsSaveWithoutFetchingOrStartingAPeer(){
        JFrame owner;PeerConfigDialog form
        Path temp=Files.createTempDirectory('beacon-form-');Path yaml=temp.resolve('peer.yaml');List saved=[]
        try{
            SwingUtilities.invokeAndWait{
                owner=new JFrame();owner.visible=true
                form=new PeerConfigDialog(owner,null,null,{Path p->FileDialogs.chooser(p)},{Path p,String g,boolean restart->saved.add(p)})
                form.path.text=yaml.toString();form.profile.selectedItem='dev-local'
                form.beaconUrl.text='http://127.0.0.1:12345/.well-known/agentspaces/beacon.json';form.localBeacon.selected=true
                form.save(false)
            }
            assertThat(saved).containsExactly(yaml)
            Map settings=PeerConfiguration.load(yaml).agentspaces.groups[0].bootstrap
            assertThat(settings.url).contains(':12345/')
            assertThat(settings['url-allow-plain']).isTrue()
            assertThat(settings['url-allow-private']).isTrue()
        }finally{SwingUtilities.invokeAndWait{form?.dialog?.dispose();owner?.dispose()};temp.toFile().deleteDir()}
    }
    @Test void deletionCanBeUndoneAndFindReplaceDoesNotExecuteSource(){
        WorkspaceWindow page
        Map doc=WorkspaceStore.empty();doc.blocks=[WorkspaceStore.block('code','one',"println 'kite'"),WorkspaceStore.block('markdown','two','a kite')]
        String removed=doc.blocks[0].id
        try{
            SwingUtilities.invokeAndWait{page=new WorkspaceWindow(doc);page.deleteBlock(removed)}
            ConsolePeerTest.until{page.document.blocks.size()==1}
            SwingUtilities.invokeAndWait{page.undoDelete()}
            assertThat(page.document.blocks[0].id).isEqualTo(removed)
            SwingUtilities.invokeAndWait{
                page.findDialog=new NotebookFindDialog(page);page.findDialog.find.text='kite';page.findDialog.replacement.text='tent';page.findDialog.replaceAll()
            }
            assertThat(page.document.blocks*.source.join(' ')).contains('tent').doesNotContain('kite')
            assertThat(page.kernel.runs).isEmpty()
        }finally{if(page!=null)SwingUtilities.invokeAndWait{page.findDialog?.dialog?.dispose();page.kernel.close();page.timer.stop();page.recoveryTimer.stop();page.browseTimer.stop();page.frame.dispose();page.io.shutdownNow();page.persistence.shutdownNow();OutputRouter.detach(page.sessionSink)}}
    }
    @Test void stoppingAStuckTabPreservesItsSourceAndOtherTabsKeepRunning(){
        NotebookWindow window
        try{
            SwingUtilities.invokeAndWait{window=new NotebookWindow(NotebookTemplates.simple('answer=1'));window.active().runNotebookButton.doClick()}
            def first=window.active();ConsolePeerTest.until{first.notebookState.text=='✓ Notebook complete'}
            WorkspaceWindow other
            SwingUtilities.invokeAndWait{other=window.addNotebook(NotebookTemplates.simple('while(true){Thread.onSpinWait()}'));other.runNotebookButton.doClick()}
            ConsolePeerTest.until{other.kernel.evaluatingBlock!=null}
            String source=other.document.blocks[0].source
            SwingUtilities.invokeAndWait{other.forceStopWorker()}
            ConsolePeerTest.until{other.notebookState.text.startsWith('Worker stopped')}
            assertThat(other.document.blocks[0].source).isEqualTo(source)
            assertThat(first.kernel.process.alive).isTrue()
            SwingUtilities.invokeAndWait{other.cards[other.document.blocks[0].id].editor.textEditor.text='21*2';other.runNotebookButton.doClick()}
            ConsolePeerTest.until{other.notebookState.text=='✓ Notebook complete'}
            assertThat(other.kernel.lastResult).isEqualTo(42)
        }finally{if(window!=null)SwingUtilities.invokeAndWait{window.dispose()}}
    }
}
