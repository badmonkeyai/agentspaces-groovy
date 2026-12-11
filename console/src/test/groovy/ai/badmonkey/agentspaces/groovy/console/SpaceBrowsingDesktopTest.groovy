/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import javax.swing.tree.*
import static org.assertj.core.api.Assertions.*

@EnabledIfSystemProperty(named='console.desktop',matches='true')
class SpaceBrowsingDesktopTest {
    @Test @org.junit.jupiter.api.Timeout(60L) void loadActionStartsTheBeaconGroupWithoutRunningCells(){
        NotebookWindow window
        def owner=new IsolatedSession()
        def dir=java.nio.file.Files.createTempDirectory('pws-load-desktop-')
        try{
            def yaml=dir.resolve('pws.yaml');PeerConfiguration.save(yaml,PersonalWorkspaceBrowsingTest.pwsConfiguration())
            owner.start(yaml,'home').get(20,java.util.concurrent.TimeUnit.SECONDS)
            Map beacon=WorkspaceStore.block('code','Beacon',SnippetFactory.beacon());beacon.role='worker'
            String url=PersonalWorkspaceBrowsingTest.run(owner,beacon) as String
            String base=url.substring(0,url.indexOf('/.well-known/'))
            Map found=PwsAddress.defaults([AGENTSPACES_PWS:base],dir)
            SwingUtilities.invokeAndWait{window=new NotebookWindow();PersonalWorkspaces.open(window,{found})}
            ConsolePeerTest.until{window.notebooks.size()==2&&window.active().observations!=null}
            SwingUtilities.invokeAndWait{
                def page=window.active()
                assertThat(page.document.session.defaultGroup).isEqualTo('home')
                assertThat(page.document.blocks.every{it.kind=='markdown'}).isTrue()
                assertThat(page.kernel.runs).isEmpty()
                assertThat(page.kernel.runtime).isNotNull()
                assertThat(page.fleetViews.selectedIndex).isEqualTo(1)
                assertThat(window.notebooks[0].kernel.process).isNull()
            }
        }finally{if(window!=null)SwingUtilities.invokeAndWait{window.dispose()};owner.close();dir.toFile().deleteDir()}
    }

    @Test void advertisedSpacesShowHintsAndGenerateCellsWithoutExecuting(){
        NotebookWindow window
        try{
            SwingUtilities.invokeAndWait {
                Map doc=WorkspaceStore.empty();doc.layout.language='clojure'
                window=new NotebookWindow(doc)
                def page=window.active()
                page.kernel.schemas.update([[name:'demo.Item',fields:[[name:'value',type:'java.lang.String']]]])
                page.renderTree([peer:'test',observedAt:'now',groups:[[name:'home',spaces:['data'],members:[],ads:[],cards:[],spaceCatalog:[
                    [group:'home',space:'data',attached:true,advertised:true,types:['demo.Item']],
                    [group:'home',space:'remote',attached:false,advertised:true,types:['unknown.Remote'],admission:'GROUP',replication:'FULL']
                ]]]])
                def nodes=page.tree.model.root.breadthFirstEnumeration().toList()
                def advertised=nodes.find{it.userObject instanceof WorkspaceWindow.TargetLabel&&it.userObject.space=='remote'&&!it.userObject.type}
                assertThat(advertised.toString()).contains('(advertised)')
                page.tree.selectionPath=new TreePath(advertised.path)
                assertThat(page.browserStatus.text).contains('Advertised space')
                assertThat(page.entries.text).contains('unknown.Remote','GROUP')
                assertThat(page.spaceCellMenu().components.find{it.text=='Read entries'}.enabled).isFalse()
                def typed=nodes.find{it.userObject instanceof WorkspaceWindow.TargetLabel&&it.userObject.type=='demo.Item'}
                page.tree.selectionPath=new TreePath(typed.path)
                def menu=page.spaceCellMenu([batch:"sample'"])
                assertThat(menu.components.find{it.text=='Read entries'}.enabled).isTrue()
                menu.components.find{it.text=='Read entries matching these tags'}.doClick()
                assertThat(page.document.blocks.last().language).isEqualTo('groovy')
                assertThat(page.document.blocks.last().source).contains("group('home')", "space('data')", 'Template.of(demo.Item)', "sample\\'")
                assertThat(page.kernel.process).isNull()
                window.leftViews.selectedIndex=1;page.fleetViews.selectedIndex=1
                def picture=new java.awt.image.BufferedImage(window.frame.width,window.frame.height,java.awt.image.BufferedImage.TYPE_INT_RGB)
                def graphics=picture.createGraphics();window.frame.printAll(graphics);graphics.dispose()
                javax.imageio.ImageIO.write(picture,'png',new File('/tmp/space-browsing-console.png'))
            }
            PersonalWorkspaces.open(window,{[url:'http://127.0.0.1:1',error:'beacon unavailable']})
            ConsolePeerTest.until{window.status.text.contains('beacon unavailable')}
            assertThat(window.notebooks).hasSize(1)
            assertThat(window.active().kernel.process).isNull()
        }finally{if(window!=null)SwingUtilities.invokeAndWait{window.dispose()}}
    }
}
