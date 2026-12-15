/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import ai.badmonkey.agentspaces.groovy.files.FileShare
import javax.swing.*
import javax.swing.tree.*
import javax.swing.event.*
import java.awt.*
import java.awt.event.*
import java.nio.file.*
import java.util.concurrent.*
import java.util.List

/** Lazy directory browser. Opening files and publishing files remain separate actions. */
class ProjectExplorer implements AutoCloseable {
    final NotebookWindow window
    final ProjectFileViews views
    final JPanel panel=new JPanel(new BorderLayout(4,4))
    final JTree tree=new JTree(new DefaultMutableTreeNode('Loading project…'))
    final JLabel path=new JLabel()
    final ExecutorService io=Executors.newSingleThreadExecutor(Thread.ofVirtual().name('console-project').factory())
    final DefaultListModel<Map> workingModel=new DefaultListModel<>()
    final JList<Map> working=new JList<>(workingModel)
    Path directory
    long version
    boolean closed
    ProjectExplorer(NotebookWindow window,Path directory){
        this.window=window;this.views=new ProjectFileViews(window);this.directory=directory.toAbsolutePath().normalize()
        def top=new JPanel(new BorderLayout());top.add(NotebookTheme.caption('PROJECT EXPLORER'),BorderLayout.NORTH);top.add(path,BorderLayout.CENTER)
        def actions=new JPanel(new FlowLayout(FlowLayout.LEFT,3,2))
        actions.add(WorkspaceWindow.button('Open folder…'){
            def chooser=new JFileChooser(this.directory.toFile());chooser.fileSelectionMode=JFileChooser.DIRECTORIES_ONLY
            if(chooser.showOpenDialog(window.frame)==JFileChooser.APPROVE_OPTION){this.directory=chooser.selectedFile.toPath().toAbsolutePath().normalize();refresh();Path selected=this.directory;io.submit{try{ProjectDirectories.remember(selected)}catch(Exception e){ConsoleLog.error('Remember project folder failed',e)}}}
        })
        actions.add(WorkspaceWindow.button('New file…'){newFileMenu(directory).show(actions,0,actions.height)})
        actions.add(WorkspaceWindow.button('Refresh objects'){refresh()});top.add(actions,BorderLayout.SOUTH)
        panel.add(top,BorderLayout.NORTH)
        def openFiles=new JPanel(new BorderLayout());openFiles.add(NotebookTheme.caption('WORKING FILES'),BorderLayout.NORTH);openFiles.add(new JScrollPane(working),BorderLayout.CENTER)
        working.cellRenderer=new DefaultListCellRenderer(){@Override Component getListCellRendererComponent(JList list,Object value,int index,boolean selected,boolean focus){def label=super.getListCellRendererComponent(list,value, index,selected,focus);label.putClientProperty('html.disable',true);if(value instanceof Map){label.text=value.title;label.toolTipText=value.path?:'Unsaved notebook'};label}}
        working.addMouseListener(new MouseAdapter(){@Override void mouseClicked(MouseEvent event){if(event.clickCount==2&&working.selectedValue){Map row=working.selectedValue;if(row.page){int i=window.notebooks.indexOf(row.page);if(i>=0)window.editors.selectedIndex=i}else if(row.file)window.openPath(row.file)}}})
        working.addMouseListener(new MouseAdapter(){
            void popup(MouseEvent event){
                if(!event.popupTrigger)return
                int index=working.locationToIndex(event.point);if(index<0)return
                working.selectedIndex=index;Map row=working.selectedValue
                Path file=row.file?:row.page?.file
                if(file!=null)menu(file).show(working,event.x,event.y)
                else if(row.page){def menu=new JPopupMenu();def save=new JMenuItem('Save as…');save.addActionListener{row.page.save(true)};menu.add(save);menu.show(working,event.x,event.y)}
            }
            @Override void mousePressed(MouseEvent event){popup(event)}
            @Override void mouseReleased(MouseEvent event){popup(event)}
        })
        def split=new JSplitPane(JSplitPane.VERTICAL_SPLIT,openFiles,new JScrollPane(tree));split.resizeWeight=0.3d;split.dividerLocation=190;panel.add(split,BorderLayout.CENTER)
        tree.accessibleContext.accessibleName='Project files and notebooks'
        tree.cellRenderer=new DefaultTreeCellRenderer(){@Override Component getTreeCellRendererComponent(JTree source,Object value,boolean selected,boolean expanded,boolean leaf,int row,boolean focus){
            def label=super.getTreeCellRendererComponent(source,value,selected,expanded,leaf,row,focus);label.putClientProperty('html.disable',true);label.font=source.font
            def node=(value as DefaultMutableTreeNode).userObject
            if(node instanceof FileNode&&NotebookFiles.notebook(node.path)){label.font=label.font.deriveFont(Font.BOLD);label.icon=UIManager.getIcon('FileView.fileIcon')};label
        }}
        tree.addTreeWillExpandListener(new TreeWillExpandListener(){void treeWillCollapse(TreeExpansionEvent e){};void treeWillExpand(TreeExpansionEvent e){load(e.path.lastPathComponent as DefaultMutableTreeNode)}})
        tree.addMouseListener(new MouseAdapter(){
            @Override void mousePressed(MouseEvent e){popup(e)}
            @Override void mouseReleased(MouseEvent e){popup(e)}
            @Override void mouseClicked(MouseEvent e){if(e.clickCount==2&&SwingUtilities.isLeftMouseButton(e)){def value=tree.lastSelectedPathComponent?.userObject;if(value instanceof FileNode&&!value.directory)window.openPath(value.path)}}
        })
        refresh()
    }
    void refreshWorking(){
        List<Map> rows=window.notebooks.collect{page->[title:page.document.title+(page.revision!=page.savedRevision?' *':''),path:page.file?.toString(),page:page]}
        views.dialogs.findAll{path,dialog->dialog.displayable}.each{path,dialog->rows.add([title:path.fileName.toString(),path:path.toString(),file:path])}
        if((0..<workingModel.size()).collect{workingModel.get(it)}==rows)return
        Map selected=working.selectedValue
        workingModel.clear();rows.each{workingModel.addElement(it)}
        if(selected!=null)working.setSelectedValue(rows.find{it.page?it.page.is(selected.page):it.file==selected.file},true)
    }
    void refresh(){
        if(closed)return
        version++;path.text=directory.fileName?.toString()?:directory.toString();path.toolTipText=directory.toString()
        def root=node(directory);tree.model=new DefaultTreeModel(root);load(root)
    }
    static DefaultMutableTreeNode node(Path file){boolean dir=Files.isDirectory(file,LinkOption.NOFOLLOW_LINKS);def result=new DefaultMutableTreeNode(new FileNode(path:file,directory:dir));if(dir)result.add(new DefaultMutableTreeNode('Loading…'));result}
    void load(DefaultMutableTreeNode node){
        def item=node.userObject
        if(!(item instanceof FileNode)||!item.directory||item.loaded||item.loading||closed)return
        item.loading=true;long request=version
        io.submit{
            try{
                List<Path> children
                Files.list(item.path).withCloseable{stream->children=stream.limit(2001).toList()}
                boolean truncated=children.size()>2000;children=children.take(2000).sort{a,b->boolean ad=Files.isDirectory(a,LinkOption.NOFOLLOW_LINKS),bd=Files.isDirectory(b,LinkOption.NOFOLLOW_LINKS);ad==bd?a.fileName.toString().compareToIgnoreCase(b.fileName.toString()):(ad?-1:1)}
                def nodes=children.collect{ProjectExplorer.node(it)}
                WorkspaceWindow.later{if(!closed&&version==request){node.removeAllChildren();nodes.each{node.add(it)};if(truncated)node.add(new DefaultMutableTreeNode('Showing the first 2000 entries'));item.loaded=true;item.loading=false;(tree.model as DefaultTreeModel).nodeStructureChanged(node);if(node.is(tree.model.root))tree.expandPath(new TreePath(node.path))}}
            }catch(Throwable e){ConsoleLog.error('Project directory read failed',e);WorkspaceWindow.later{if(!closed&&version==request){node.removeAllChildren();node.add(new DefaultMutableTreeNode('Cannot read: '+e.message));item.loading=false;(tree.model as DefaultTreeModel).nodeStructureChanged(node)}}}
        }
    }
    void popup(MouseEvent event){
        if(!event.popupTrigger)return
        def selected=tree.getPathForLocation(event.x,event.y);if(selected==null)return
        tree.selectionPath=selected;def value=selected.lastPathComponent.userObject
        if(!(value instanceof FileNode))return
        if(value.directory){newFileMenu(value.path).show(tree,event.x,event.y);return}
        menu(value.path).show(tree,event.x,event.y)
    }
    JPopupMenu menu(Path file){
        def menu=new JPopupMenu()
        def open=new JMenuItem(NotebookFiles.notebook(file)?'Open notebook':ProjectFileViews.kind(file)=='system'?'Open in system app':'Preview file');open.addActionListener{window.openPath(file)};menu.add(open)
        if(ProjectFileViews.kind(file)!='system'){def external=new JMenuItem('Open in system app');external.addActionListener{views.openSystem(file)};menu.add(external)}
        def rename=new JMenuItem('Rename…');rename.addActionListener{renameFile(file)};menu.add(rename)
        def share=new JMenuItem('Add to space…');share.addActionListener{addToSpace(file)};menu.add(share);menu
    }
    JPopupMenu newFileMenu(Path folder){
        def menu=new JPopupMenu()
        ['Notebook':'.agconsole.json','Groovy script':'.groovy','Clojure script':'.clj','Markdown':'.md'].each{label,extension->
            def item=new JMenuItem('New '+label+'…');item.addActionListener{createFile(folder,extension as String)};menu.add(item)
        };menu
    }
    void fileAction(Closure task,Closure done){
        io.submit{try{Path result=task.call();WorkspaceWindow.later{if(!closed){done.call(result);refresh();refreshWorking()}}}
            catch(Exception error){ConsoleLog.error('Project file action failed',error);WorkspaceWindow.later{JOptionPane.showMessageDialog(window.frame,error.message,'Project files',JOptionPane.ERROR_MESSAGE)}}}
    }
    void createFile(Path folder,String extension){
        String name=JOptionPane.showInputDialog(window.frame,'File name ('+extension+')','New file',JOptionPane.PLAIN_MESSAGE)
        if(name==null)return
        fileAction({ProjectFileActions.create(directory,folder,name,extension)},{Path path->window.openPath(path)})
    }
    void renameFile(Path source){
        String name=JOptionPane.showInputDialog(window.frame,'New file name',source.fileName.toString())
        if(name==null)return
        fileAction({ProjectFileActions.rename(directory,source,name)},{Path target->renamed(source,target)})
    }
    void renamed(Path source,Path target){
        window.notebooks.findAll{it.file?.toAbsolutePath()?.normalize()==source.toAbsolutePath().normalize()}.each{page->
            page.file=target
            if(page.document.title==source.fileName.toString())page.document.title=target.fileName.toString()
        }
        def preview=views.dialogs.remove(source.toAbsolutePath().normalize())
        if(preview){preview.dispose();views.open(target)}
        window.refreshTitles();refreshWorking();window.status.text='Renamed '+source.fileName+' → '+target.fileName
    }
    void addToSpace(Path file){
        def page=window.active()
        if(page?.kernel?.runtime==null){JOptionPane.showMessageDialog(window.frame,'Start the selected notebook’s peer, then choose its group and space in Space Details.');return}
        Path project=directory;long generation=page.kernel.generation
        io.submit{
            try{
                def source=FileShare.inspect(project,file)
                WorkspaceWindow.later{
                    if(closed)return
                    def group=new JTextField(WorkspaceWindow.target(page.group)),space=new JTextField(WorkspaceWindow.target(page.space))
                    def form=new JPanel(new GridLayout(0,2,6,6))
                    ['Group':group,'Space':space,'Location':new JLabel('file-share'),'Project path':new JLabel(source.path()),'Bytes':new JLabel(source.size().toString())].each{k,v->form.add(new JLabel(k));form.add(v)}
                    if(JOptionPane.showConfirmDialog(window.frame,form,'Add file to space',JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return
                    if(!window.notebooks.contains(page)||page.kernel.generation!=generation){window.status.text='Peer changed; reopen Add to space before publishing';return}
                    def request=page.kernel instanceof IsolatedSession?page.kernel.request('shareFile',[project:project.toString(),file:file.toAbsolutePath().toString(),group:group.text.trim(),space:space.text.trim(),generation:page.kernel.workerGeneration]):page.kernel.operation{FileShareService.publish(page.kernel,project,file,group.text.trim(),space.text.trim())}
                    page.future(request.thenApply{Map result->WorkspaceWindow.later{
                        if(closed||!window.notebooks.contains(page))return
                        window.status.text='Shared '+source.path()+' → '+result.group+'/'+result.space+' · file-share['+result.key+']'
                        page.group.selectedItem=result.group;page.space.selectedItem=result.space;page.type.selectedItem=result.type;page.browse();window.rightViews.selectedIndex=0
                    };result})
                }
            }catch(Throwable e){ConsoleLog.error('Add to space failed',e);WorkspaceWindow.later{if(!closed)window.status.text='Add to space failed: '+e.message}}
        }
    }
    @Override void close(){closed=true;views.close();io.shutdownNow()}
    static class FileNode {Path path;boolean directory,loaded,loading;@Override String toString(){path.fileName?.toString()?:path.toString()}}
}
