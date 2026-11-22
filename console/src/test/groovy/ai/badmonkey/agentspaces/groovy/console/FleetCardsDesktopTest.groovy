/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import javax.swing.tree.*
import static org.assertj.core.api.Assertions.*
@EnabledIfSystemProperty(named='console.desktop',matches='true')
class FleetCardsDesktopTest {
    @Test void primaryCardsExpandFilterAndOpenFullDetails(){
        NotebookWindow window
        try{
            SwingUtilities.invokeAndWait{
                window=new NotebookWindow(WorkspaceStore.empty())
                def page=window.active(),browser=page.cardBrowser
                Map empty=[peer:'reader',observedAt:'now',groups:[[name:'shop',members:[],ads:[],spaces:['data','requests'],cards:[]]]]
                page.renderTree(empty)
                Map asset=[id:'a',issued:'1',group:'shop',kind:'asset',title:'Sales data',issuer:'peer-a',spaces:['data','requests'],browseSpace:'data',browseType:'unregistered.Type',card:[access:[space:'requests'],description:'Queryable sales']]
                Map model=[id:'m',issued:'1',group:'shop',kind:'model',title:'Forecast@1',issuer:'peer-b',spaces:['requests'],browseSpace:'requests',card:[engine:'tribuo']]
                Map current=new LinkedHashMap(empty);current.groups=[empty.groups[0]+[cards:[asset,model]]]
                page.renderTree(current)
                def group=browser.tree.model.root.getChildAt(0)
                assertThat(group.children().toList()*.userObject).containsExactly('AssetCards (1)','ModelCards (1)','AgentCards (0)','AppCards (0)')
                assertThat(browser.tree.isExpanded(new TreePath(group.getChildAt(0).path))).isTrue()
                def node=group.getChildAt(0).getChildAt(0)
                window.showChat()
                browser.tree.selectionPath=new TreePath(node.path)
                assertThat(window.rightViews.selectedIndex).isZero()
                assertThat(page.cardDetails.text).contains('Queryable sales','peer-a','requests')
                assertThat(((JTabbedPane)page.toolsPanel).selectedComponent).isSameAs(page.cardDetailsPanel)
                int before=page.document.blocks.size()
                browser.addToCell.call(asset)
                assertThat(page.document.blocks.size()).isEqualTo(before+1)
                assertThat(page.document.blocks.last().source as String).contains('AssetCard','ad.issuer().value()')
                page.document.layout.language='clojure'
                page.selectedBlock=null
                browser.addToCell.call(model)
                assertThat(page.document.blocks.last().language).isEqualTo('clojure')
                assertThat(page.document.blocks.last().source as String).contains('(aspace-group')
                browser.space.selectedItem='shop/data'
                assertThat(browser.tree.model.root.getChildAt(0).getChildAt(1).childCount).isZero()
                page.browseCard();assertThat(page.browserStatus.text).contains('Register the card wire type locally')
                page.renderTree(empty)
                assertThat(page.cardDetails.text).contains('no longer advertised')
            }
        }finally{if(window)SwingUtilities.invokeAndWait{window.dispose()}}
    }
    @Test void startingABlankPeerPrioritizesDiscoveredRemoteCards(){
        def directory=java.nio.file.Files.createTempDirectory('fleet-card-ui-')
        def owner=new SessionKernel();NotebookWindow window
        try{
            def fixture=new ConsolePeerTest(temp:directory);int port=LocalPorts.one()
            owner.start(fixture.config('owner',port),'shop').get(10,java.util.concurrent.TimeUnit.SECONDS)
            owner.evaluate(WorkspaceStore.block('code','Publish',"console.publishAsset([name:'Remote sales asset',group:'shop',space:'orders',shape:'sales.v1',snapshot:[[quantity:42]]])")+[role:'publish']).get(15,java.util.concurrent.TimeUnit.SECONDS)
            def config=fixture.config('reader',LocalPorts.one(),port)
            SwingUtilities.invokeAndWait{window=new NotebookWindow(WorkspaceStore.empty(),null,config);window.active().startSession()}
            ConsolePeerTest.until{window.active().cardBrowser.total>=2}
            SwingUtilities.invokeAndWait{
                def page=window.active()
                assertThat(window.leftViews.selectedIndex).isEqualTo(1)
                assertThat(page.fleetViews.selectedIndex).isZero()
                def node=page.cardBrowser.tree.model.root.breadthFirstEnumeration().toList().find{it.userObject instanceof FleetCardBrowser.Card&&it.userObject.row.kind=='asset'}
                page.cardBrowser.tree.selectionPath=new TreePath(node.path)
                assertThat(page.cardDetails.text).contains('Remote sales asset','sales.v1','DatasetQuery')
                assertThat(page.kernel.schemas.names()).isEmpty()
                window.frame.validate()
                def target=window.frame.rootPane
                def image=new java.awt.image.BufferedImage(target.width,target.height,java.awt.image.BufferedImage.TYPE_INT_RGB)
                def graphics=image.createGraphics();try{target.printAll(graphics)}finally{graphics.dispose()}
                javax.imageio.ImageIO.write(image,'png',new java.io.File('/tmp/fleet-advertised-cards.png'))
            }
        }finally{if(window)SwingUtilities.invokeAndWait{window.dispose()};owner.close();java.nio.file.Files.walk(directory).withCloseable{it.sorted(Comparator.reverseOrder()).forEach{java.nio.file.Files.deleteIfExists(it)}}}
    }

}
