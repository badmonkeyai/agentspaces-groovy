/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import javax.swing.*
import java.awt.*
import java.nio.file.Path
import java.util.List
import java.util.concurrent.TimeUnit
/** The file-share keys of the notebook peer's groups, with Download… and Remove from space (GP-L-06). */
class SharedFilesPanel extends JPanel {
    final JTable files=new JTable()
    final JLabel status=new JLabel('Start a notebook peer, then refresh shared files.')
    final WorkspaceWindow page
    volatile List<Map> rows=[]
    /** Picks the download folder; tests replace it. */
    Closure<Path> chooseFolder={->
        def chooser=FileDialogs.chooser();chooser.fileSelectionMode=JFileChooser.DIRECTORIES_ONLY;chooser.dialogTitle='Download shared files to'
        chooser.showDialog(page.dialogParent,'Download')==JFileChooser.APPROVE_OPTION?chooser.selectedFile.toPath():null
    }
    /** Confirms a removal; tests replace it. */
    Closure<Boolean> confirmRemove={String text->JOptionPane.showConfirmDialog(page.dialogParent,text,'Remove from space',JOptionPane.OK_CANCEL_OPTION)==JOptionPane.OK_OPTION}
    SharedFilesPanel(WorkspaceWindow page,JPanel content){
        super(new BorderLayout())
        this.page=page
        def tabs=new JTabbedPane();def list=new JPanel(new BorderLayout());list.add(status,BorderLayout.NORTH);list.add(new JScrollPane(files),BorderLayout.CENTER)
        def actions=new JPanel(new FlowLayout(FlowLayout.LEFT,4,2))
        actions.add(WorkspaceWindow.button('Refresh shared files'){refresh()})
        actions.add(WorkspaceWindow.button('Download…'){download()})
        actions.add(WorkspaceWindow.button('Remove from space'){remove()})
        list.add(actions,BorderLayout.SOUTH)
        tabs.addTab('Files',list);tabs.addTab('Content details',content);add(tabs,BorderLayout.CENTER)
    }
    void refresh(){
        page.background{
            if(page.kernel.runtime==null)throw new IllegalStateException('Start the notebook peer first')
            def found=page.kernel instanceof IsolatedSession?page.kernel.request('sharedFiles').get():FileShareService.list(page.kernel)
            WorkspaceWindow.later{show(found as List<Map>)}
        }
    }
    void show(List<Map> found){
        rows=found
        files.model=new javax.swing.table.DefaultTableModel(found.collect{[it.group,it.space,it.key,it.size,it.mediaType,it.root] as Object[]} as Object[][],['Group','Space','File','Bytes','Media type','Content root'] as Object[]){@Override boolean isCellEditable(int r,int c){false}}
        status.text=found.size()+' shared file(s) observed · file-share'
    }
    /** The selected rows when they belong to one group and space, or null with the reason in the status line. */
    Map selection(){
        List<Map> chosen=files.selectedRows.collect{int i->rows[files.convertRowIndexToModel(i)]}.findAll{it!=null}
        if(chosen.empty){status.text='Select one or more shared files first';return null}
        if(chosen.collect{[it.group,it.space]}.unique().size()>1){status.text='Select files from one group and space';return null}
        [group:chosen[0].group,space:chosen[0].space,keys:chosen*.key]
    }
    void download(){
        Map chosen=selection();if(chosen==null)return
        Path folder=chooseFolder.call();if(folder==null)return
        page.background{
            Map result=run('downloadFiles',chosen+[folder:folder.toString()]){FileShareService.download(page.kernel,chosen.group as String,chosen.space as String,chosen.keys as List<String>,folder)}
            WorkspaceWindow.later{status.text=downloaded(result)}
        }
    }
    void remove(){
        Map chosen=selection();if(chosen==null)return
        int n=(chosen.keys as List).size()
        if(!confirmRemove.call("Remove $n file(s) from ${chosen.group}/${chosen.space}? The file-share map stops listing them; members who downloaded them keep their copies.".toString()))return
        page.background{
            Map result=run('removeFiles',chosen){FileShareService.remove(page.kernel,chosen.group as String,chosen.space as String,chosen.keys as List<String>)}
            def found=page.kernel instanceof IsolatedSession?page.kernel.request('sharedFiles').get():FileShareService.list(page.kernel)
            WorkspaceWindow.later{show(found as List<Map>);status.text='Removed '+(result.removed as List).size()+' file(s) from '+result.group+'/'+result.space+' · file-share'}
        }
    }
    private Map run(String command,Map args,Closure local){
        if(page.kernel.runtime==null)throw new IllegalStateException('Start the notebook peer first')
        def request=page.kernel instanceof IsolatedSession?page.kernel.request(command,args+[generation:page.kernel.workerGeneration]):page.kernel.operation(local)
        request.get(10,TimeUnit.MINUTES) as Map
    }
    static String downloaded(Map result){
        List refused=result.refused as List
        String text='Downloaded '+(result.written as List).size()+' file(s) to '+result.folder
        if(result.unchanged)text+=' · '+(result.unchanged as List).size()+' already current'
        if(refused)text+=' · '+refused.size()+' not written: '+refused.take(3).collect{it.key+' ('+it.reason+')'}.join('; ')
        text
    }
}
