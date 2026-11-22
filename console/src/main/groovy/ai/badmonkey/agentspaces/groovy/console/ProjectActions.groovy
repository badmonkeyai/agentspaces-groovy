/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import javax.swing.*
import java.nio.file.*

/** UI snapshots are taken on the EDT; file/archive and peer work stays off it. */
class ProjectActions {
    final NotebookWindow window
    ProjectActions(NotebookWindow window){this.window=window}
    void work(String message,Closure task){
        window.status.text=message
        Thread.ofVirtual().name('console-project-action').start{
            try{String result=task.call();WorkspaceWindow.later{window.status.text=result}}
            catch(Exception e){ConsoleLog.error('Project action failed',e);WorkspaceWindow.later{window.status.text=e.message;JOptionPane.showMessageDialog(window.frame,e.message,'Project',JOptionPane.ERROR_MESSAGE)}}
        }
    }
    Map capture(){
        Path root=window.projectExplorer.directory
        List entries=window.notebooks.collect{page->
            Path config=page.explicitConfig
            if(config==null&&page.file!=null&&page.document.session.configRef)config=WorkspaceStore.configPath(page.file,page.document.session.configRef as String)
            [document:page.copyDocument(),path:page.file?.toAbsolutePath()?.normalize()?.startsWith(root)?root.relativize(page.file.toAbsolutePath().normalize()).toString():null,configPath:config]
        }
        [projectVersion:1,title:root.fileName.toString(),workspaceLocation:'.',notebooks:entries,activeNotebook:window.editors.selectedIndex,
         layout:[left:window.leftVisible,right:window.rightVisible,bottom:window.bottomVisible],
         collaboration:[nickname:window.collaboration.nickname.text,color:window.collaboration.editorColor.selectedItem,
                        beaconUrl:window.collaboration.beaconUrl.text,joinUrl:window.collaboration.joinUrl.text,
                        address:window.collaboration.address.text,chat:window.collaboration.transcript.text,
                        reconnectAutomatically:false]]
    }
    static Map complete(Map draft,Path root){
        draft.notebooks.each{entry->Path path=entry.remove('configPath') as Path;if(path!=null)entry.configuration=PeerConfiguration.load(path)}
        draft.files=ConsoleProject.inventory(root);draft.scripts=draft.files.findAll{it.endsWith('.groovy')||it.endsWith('.clj')};draft
    }
    void save(){
        Path root=window.projectExplorer.directory,target=root.resolve('project.json')
        if(!replace(target))return
        Map draft=capture()
        work('Saving project…'){ConsoleProject.write(target,complete(draft,root));'Saved project: '+target}
    }
    boolean replace(Path target){!Files.exists(target)||JOptionPane.showConfirmDialog(window.frame,'Replace '+target.fileName+'?','Replace export',JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION}
    void exportZip(){
        Path root=window.projectExplorer.directory
        def chooser=new JFileChooser(root.toFile());chooser.selectedFile=new File('agentspaces-project.zip')
        if(chooser.showSaveDialog(window.frame)!=JFileChooser.APPROVE_OPTION)return
        Path target=chooser.selectedFile.toPath();if(!target.toString().endsWith('.zip'))target=Path.of(target.toString()+'.zip')
        if(!replace(target))return
        Map draft=capture();Path destination=target
        work('Exporting project ZIP…'){ConsoleProject.zip(destination,complete(draft,root),root);'Exported project: '+destination}
    }
    void chooseOpen(){
        def chooser=new JFileChooser(window.projectExplorer.directory.toFile());chooser.dialogTitle='Open project.json'
        if(chooser.showOpenDialog(window.frame)==JFileChooser.APPROVE_OPTION)open(chooser.selectedFile.toPath())
    }
    void importZip(){
        def chooser=new JFileChooser(window.projectExplorer.directory.toFile());chooser.dialogTitle='Import project ZIP'
        if(chooser.showOpenDialog(window.frame)!=JFileChooser.APPROVE_OPTION)return
        Path archive=chooser.selectedFile.toPath()
        def folder=new JFileChooser(window.projectExplorer.directory.toFile());folder.dialogTitle='Import into a new folder';folder.fileSelectionMode=JFileChooser.DIRECTORIES_ONLY
        if(folder.showSaveDialog(window.frame)!=JFileChooser.APPROVE_OPTION)return
        Path destination=folder.selectedFile.toPath().toAbsolutePath()
        work('Importing project…'){Path manifest=ConsoleProject.unzip(archive,destination);open(manifest);'Imported project: '+destination}
    }
    static void localPorts(Map project){
        Map replacements=[:];List sockets=[]
        try{
            project.notebooks.each{entry->
                Map config=entry.configuration?.agentspaces
                if(config?.security?.profile=='dev-local'&&config.bind instanceof String){
                    String old=config.bind
                    URI uri=URI.create(old.contains('://')?old:'tcp://'+old)
                    if(uri.host in ['127.0.0.1','localhost']){
                        def socket=new ServerSocket(0,1,java.net.InetAddress.getLoopbackAddress());sockets.add(socket)
                        String address=uri.host+':'+socket.localPort
                        config.bind=old.contains('://')?uri.scheme+'://'+address:address
                        replacements[old]=config.bind
                        replacements[uri.host+':'+uri.port]=address
                        replacements[uri.scheme+'://'+uri.host+':'+uri.port]=uri.scheme+'://'+address
                    }
                }
            }
            project.notebooks.each{entry->entry.configuration?.agentspaces?.groups?.each{group->
                if(group.seeds instanceof List)group.seeds=group.seeds.collect{replacements[it]?:it}
            }}
        }finally{sockets.each{it.close()}}
    }
    static Map prepare(Path manifest){
        Map loaded=ConsoleProject.read(manifest);Path root=loaded.root
        localPorts(loaded.manifest as Map)
        loaded.entries=loaded.manifest.notebooks.collect{entry->
            Path config=null
            if(entry.configuration){config=root.resolve('.console/peers/'+UUID.randomUUID()+'.yaml');PeerConfiguration.save(config,entry.configuration as Map)}
            [document:entry.document,file:entry.path?ConsoleProject.resolve(root,entry.path as String):null,config:config]
        }
        loaded
    }
    static NotebookWindow restore(Map loaded){
        Map project=loaded.manifest;List entries=loaded.entries;Path root=loaded.root
        Map first=entries?entries[0]:[document:WorkspaceStore.empty()]
        def next=new NotebookWindow(first.document as Map,first.file as Path,first.config as Path,root)
        entries.drop(1).each{entry->next.addNotebook(entry.document as Map,entry.file as Path,entry.config as Path)}
        if(project.activeNotebook instanceof Number&&project.activeNotebook>=0&&project.activeNotebook<next.notebooks.size())next.editors.selectedIndex=project.activeNotebook as int
        Map collaboration=project.collaboration?:[:]
        next.collaboration.nickname.text=collaboration.nickname?:next.collaboration.nickname.text
        if(collaboration.color)next.collaboration.editorColor.selectedItem=collaboration.color
        next.collaboration.joinUrl.text=collaboration.joinUrl?:collaboration.beaconUrl?:''
        next.collaboration.address.text=collaboration.address?:'127.0.0.1'
        next.collaboration.transcript.text=collaboration.chat?:''
        (project.layout?:[:]).each{name,visible->if(name in ['left','right','bottom'])next.setPaneVisible(name as String,visible as boolean)}
        next.status.text='Opened project · source restored; run notebooks and join sharing when ready'
        next
    }
    void open(Path manifest){
        work('Opening project…'){
            Map loaded=prepare(manifest)
            WorkspaceWindow.later{restore(loaded)}
            'Opened project: '+manifest
        }
    }
    void exportHtml(){
        if(window.notebooks.empty){window.status.text='Open a notebook before exporting';return}
        def chooser=new JFileChooser(window.projectExplorer.directory.toFile());chooser.selectedFile=new File('project-presentation.html')
        chooser.dialogTitle='Export all notebooks as one HTML presentation'
        if(chooser.showSaveDialog(window.frame)!=JFileChooser.APPROVE_OPTION)return
        Path destination=chooser.selectedFile.toPath();if(!destination.toString().endsWith('.html'))destination=Path.of(destination.toString()+'.html')
        if(!replace(destination))return
        List captures=window.notebooks.collect{page->[page:page,document:page.copyDocument(),display:page.displayForExport()]}
        Path target=destination
        work('Capturing all notebooks…'){
            List snapshots=captures.collect{entry->
                try{
                    if(entry.page.kernel.process!=null)return entry.page.captureHtmlState(entry.document as Map,entry.display as Map)
                    [markdownBase:entry.page.markdownBase().toString(),document:entry.document,display:entry.display,capturedAt:java.time.Instant.now().toString(),generation:0,spaces:[],bindings:[:],events:[]]
                }catch(Exception e){[markdownBase:entry.page.markdownBase().toString(),document:entry.document,display:entry.display,capturedAt:java.time.Instant.now().toString(),spaces:[],bindings:[:],events:[],observation:'State unavailable: '+e.message]}
            }
            String html=new NotebookHtmlExporter().exportAll(snapshots,window.projectExplorer.directory.fileName.toString())
            Path temp=Files.createTempFile(target.toAbsolutePath().parent,'.project-html-','.tmp')
            try{Files.writeString(temp,html);Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING)}finally{Files.deleteIfExists(temp)}
            'Exported '+captures.size()+' notebook chapters: '+target
        }
    }
}
