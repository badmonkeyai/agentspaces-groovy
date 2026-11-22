/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import javax.swing.*
import java.awt.*
class SharedFilesPanel extends JPanel {
    final JTable files=new JTable()
    final JLabel status=new JLabel('Start a notebook peer, then refresh shared files.')
    SharedFilesPanel(WorkspaceWindow page,JPanel content){
        super(new BorderLayout())
        def tabs=new JTabbedPane();def list=new JPanel(new BorderLayout());list.add(status,BorderLayout.NORTH);list.add(new JScrollPane(files),BorderLayout.CENTER)
        list.add(WorkspaceWindow.button('Refresh shared files'){
            page.background{
                if(page.kernel.runtime==null)throw new IllegalStateException('Start the notebook peer first')
                def rows=page.kernel instanceof IsolatedSession?page.kernel.request('sharedFiles').get():FileShareService.list(page.kernel)
                WorkspaceWindow.later{
                    files.model=new javax.swing.table.DefaultTableModel(rows.collect{[it.group,it.space,it.key,it.size,it.mediaType,it.root] as Object[]} as Object[][],['Group','Space','File','Bytes','Media type','Content root'] as Object[]){@Override boolean isCellEditable(int r,int c){false}}
                    status.text=rows.size()+' shared file(s) observed · file-share'
                }
            }
        },BorderLayout.SOUTH)
        tabs.addTab('Files',list);tabs.addTab('Content details',content);add(tabs,BorderLayout.CENTER)
    }
}
