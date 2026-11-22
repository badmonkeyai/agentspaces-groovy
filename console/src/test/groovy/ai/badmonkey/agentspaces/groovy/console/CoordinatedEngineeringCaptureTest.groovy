/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import javax.imageio.ImageIO
import java.awt.*
import java.awt.image.BufferedImage
import java.nio.file.*
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*

/** Opt-in editorial capture: real widgets, real isolated peers, no mocked results. */
@EnabledIfSystemProperty(named='console.article',matches='true')
class CoordinatedEngineeringCaptureTest {
    Path output=Path.of(System.getProperty('console.article.directory','../../blogs/coordinated-data-engineering')).toAbsolutePath().normalize()
    void edt(Closure work){SwingUtilities.invokeAndWait(work as Runnable)}
    void shot(Window window,String name){edt{window.validate();Component target=(window as RootPaneContainer).rootPane;def image=new BufferedImage(target.width,target.height,BufferedImage.TYPE_INT_RGB);def g=image.createGraphics();try{target.printAll(g)}finally{g.dispose()};ImageIO.write(image,'png',output.resolve('assets/'+name+'.png').toFile())}}
    void focus(NotebookWindow window,WorkspaceWindow page,int cell){
        edt{window.editors.selectedIndex=window.notebooks.indexOf(page);page.document.layout.collapsed=[];page.rebuild();window.frame.validate()}
        Thread.sleep(450)
        edt{
            def view=page.cards[page.document.blocks[cell].id]
            def viewport=SwingUtilities.getAncestorOfClass(JViewport,view.card) as JViewport
            int y=view.card.y
            if(view.resultTabs?.indexOfTab('Chart')>=0)y=SwingUtilities.convertPoint(view.resultTabs,0,0,page.stack).y-65
            viewport.viewPosition=new Point(0,(int)Math.max(0,Math.min(y,viewport.viewSize.height-viewport.extentSize.height)))
        }
        Thread.sleep(350)
    }
    @Test @Timeout(180L) void captureRunningReadinessAndLocalCollaboration(){
        NotebookWindow window,friend
        Path configsDir=Files.createTempDirectory('readiness-article-')
        try{
            Files.createDirectories(output.resolve('assets'))
            def configs=ReadinessNotebooks.configurations(configsDir)
            Map operationsConfig=PeerConfiguration.load(configs.operations)
            operationsConfig.agentspaces.content=[enabled:true,store:[backends:['memory']]]
            operationsConfig.agentspaces.pdt=[enabled:true,store:[kind:'memory']]
            PeerConfiguration.save(configs.operations,operationsConfig)
            Path csv=output.resolve('shipments-sample.csv')
            Files.writeString(csv,'shipment_id,utilization,distance_km,slack_hours,late\n'+ReadinessExamples.sample().collect{[it.id(),it.utilization(),it.distanceKm(),it.slackHours(),it.late()].join(',')}.join('\n')+'\n')
            edt{window=new NotebookWindow(ReadinessNotebooks.document('operations'),null,configs.operations,output);window.addNotebook(ReadinessNotebooks.document('data'),null,configs.data);window.addNotebook(ReadinessNotebooks.document('ml'),null,configs.ml);window.frame.setSize(1640,1040);window.frame.setLocation(10,10)}
            def ops=window.notebooks[0],data=window.notebooks[1],ml=window.notebooks[2]
            edt{window.editors.selectedIndex=0;ops.runNotebook()};ConsolePeerTest.until{ops.notebookState.text=='✓ Notebook complete'}
            edt{data.startSession()};ConsolePeerTest.until{data.kernel.runtime!=null&&!data.peerStarting}
            ConsolePeerTest.until{data.kernel.evaluate(WorkspaceStore.block('code','Await shipments','group("readiness").space("shipments").all(ai.badmonkey.agentspaces.groovy.console.readiness.ReadinessProtocol.Shipment,limit:200).size()')).get(5,TimeUnit.SECONDS)==32}
            edt{window.editors.selectedIndex=1;data.runNotebook()};ConsolePeerTest.until{data.notebookState.text=='✓ Notebook complete'}
            edt{window.editors.selectedIndex=2;ml.runNotebook()};ConsolePeerTest.until{ml.notebookState.text=='✓ Notebook complete'}
            def client=ops.document.blocks[7]
            edt{ops.run(client,ops.cards[client.id].editor,false)};ConsolePeerTest.until{ops.kernel.runs[client.id]?.state=='succeeded'}
            def prediction=ops.kernel.lastResult
            def metrics=ml.kernel.evaluate(WorkspaceStore.block('code','Read metrics','readinessMetrics')).get(5,TimeUnit.SECONDS)
            edt{window.editors.selectedIndex=0;ops.group.selectedItem='readiness';ops.space.selectedItem='shipments';ops.type.selectedItem='ai.badmonkey.agentspaces.groovy.console.readiness.ReadinessProtocol$Shipment';window.leftViews.selectedIndex=1;ops.browse()}
            ConsolePeerTest.until{ops.objectRows.size()==32}
            focus(window,ops,2);shot(window.frame,'01-operations')
            focus(window,data,4);shot(window.frame,'02-data-query')
            focus(window,ml,5);shot(window.frame,'03-model-chart')
            focus(window,ops,7);shot(window.frame,'04-model-client')
            window.collaboration.connect(true,'Alex','','127.0.0.1').get(15,TimeUnit.SECONDS)
            edt{window.collaboration.nickname.text='Alex';window.collaboration.editorColor.selectedItem='#2563eb';window.collaboration.publishedPage=ops;window.collaboration.tick();window.collaboration.showShare()}
            shot(window.collaboration.shareDialog,'05-invite')
            edt{window.collaboration.shareDialog.visible=false;friend=new NotebookWindow(WorkspaceStore.empty(),null,null,output);friend.frame.setSize(1640,1040)}
            friend.collaboration.connect(false,'Priya',window.collaboration.session.beaconUrl,'127.0.0.1').get(15,TimeUnit.SECONDS)
            ConsolePeerTest.until{!friend.collaboration.sources.empty}
            WorkspaceWindow shared
            edt{friend.collaboration.editorColor.selectedItem='#9333ea';shared=friend.collaboration.editNotebook()}
            ConsolePeerTest.until{shared.sharedLink.runtimeReady==true}
            window.collaboration.session.send('The 32 shipment facts and Data asset are ready. Can you review the model output?')
            friend.collaboration.session.send('Model is ready. I am adding a readiness report cell to our shared notebook.')
            String added
            edt{shared.addBlock('code');added=shared.document.blocks.last().id;shared.cards[added].editor.textEditor.text="// Shared draft: review before running\ndef highRisk = group('readiness').space('shipments')\n    .all(ai.badmonkey.agentspaces.groovy.console.readiness.ReadinessProtocol.Shipment, limit: 200)\n    .findAll { it.slackHours() < 19d }\nprintln \"Shipments needing attention: \${highRisk.size()}\"";shared.selectedBlock=added;shared.cards[added].editor.textEditor.caretPosition=28}
            ConsolePeerTest.until{ops.document.blocks.any{it.id==added}}
            ConsolePeerTest.until{ops.cards[added]?.remotePresenceLabel?.text?.contains('Priya')}
            focus(window,ops,ops.document.blocks.size()-1)
            edt{window.showChat()};ConsolePeerTest.until{window.collaboration.transcript.text.contains('Model is ready')}
            shot(window.frame,'06-collaboration')
            edt{friend.frame.visible=false;window.rightViews.selectedIndex=0;window.leftViews.selectedIndex=0;window.projectExplorer.refresh()}
            def fileResult=ops.kernel.request('shareFile',[project:output.toString(),file:csv.toString(),group:'readiness',space:'shipments',generation:ops.kernel.workerGeneration]).get(15,TimeUnit.SECONDS)
            edt{ops.type.selectedItem=fileResult.type;ops.space.selectedItem='shipments';ops.browse()}
            ConsolePeerTest.until{ops.objectRows.any{it.value.get('key')?.endsWith('shipments-sample.csv')}}
            shot(window.frame,'07-file-share')
            edt{window.projectExplorer.views.open(csv)}
            ConsolePeerTest.until{window.projectExplorer.views.dialogs[csv]?.showing==true}
            shot(window.projectExplorer.views.dialogs[csv],'08-csv-preview')
            edt{window.projectExplorer.views.dialogs[csv].dispose();window.leftViews.selectedIndex=1}
            focus(window,data,6);shot(window.frame,'09-data-chart-recipes')
            WorkspaceStore.JSON.writerWithDefaultPrettyPrinter().writeValue(output.resolve('capture.json').toFile(),[capturedAt:java.time.Instant.now().toString(),method:'Swing printAll of running desktop widgets; three isolated readiness workers plus two local collaboration peers',shipments:32,metrics:metrics,prediction:prediction,sharedFile:fileResult,localDemo:true,screenshots:Files.list(output.resolve('assets')).withCloseable{it.filter{p->p.toString().endsWith('.png')}.map{it.fileName.toString()}.sorted().toList()}])
            assertThat(prediction.model).isEqualTo('readiness-cart')
        }finally{edt{friend?.dispose();window?.dispose()};configsDir.toFile().deleteDir()}
    }
}
