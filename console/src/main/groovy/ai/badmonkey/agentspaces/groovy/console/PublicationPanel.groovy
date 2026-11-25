/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import javax.swing.*
import java.awt.*
import java.util.List
class PublicationPanel extends JPanel {
    final WorkspaceWindow page
    final JTable table=new JTable()
    final JTextArea detail=new JTextArea()
    List<Map> rows=[]
    String previous='',sourceHash=''
    long revision=-1
    PublicationPanel(WorkspaceWindow page){
        super(new BorderLayout());this.page=page;detail.editable=false
        table.toolTipText="Local service state is separate from observed discovery, invocation success, and governed admission. Select a row for advertisement expiry."
        def body=new JSplitPane(JSplitPane.VERTICAL_SPLIT,new JScrollPane(table),new JScrollPane(detail));body.resizeWeight=0.45d;add(body,BorderLayout.CENTER)
        table.selectionModel.addListSelectionListener{if(table.selectedRow>=0&&table.selectedRow<rows.size())detail.text=WorkspaceWindow.pretty(rows[table.selectedRow])}
        def actions=new JPanel(new FlowLayout(FlowLayout.LEFT));actions.add(WorkspaceWindow.button('Go to Publish cell'){
            if(table.selectedRow>=0){String id=rows[table.selectedRow].cell;def view=page.cards[id];if(view){if(view.collapse.selected)view.collapse.doClick();view.card.scrollRectToVisible(new Rectangle(0,0,view.card.width,Math.min(120,view.card.height)));view.editor?.textEditor?.requestFocusInWindow()}}
        });actions.add(WorkspaceWindow.button('Stop Publish cell'){
            if(table.selectedRow>=0)page.future(page.kernel.stopBlock(rows[table.selectedRow].cell as String))
        });add(actions,BorderLayout.NORTH)
    }
    void refresh(){
        List next=page.kernel instanceof IsolatedSession?(page.kernel.metadata.publications?:[]):page.kernel.publications.snapshots()
        if(revision!=page.revision){revision=page.revision;sourceHash=NotebookPublications.context(page.copyDocument()).sourceHash}
        String key=WorkspaceStore.JSON.writeValueAsString([rows:next,hash:sourceHash]);if(key==previous)return;previous=key
        String selected=table.selectedRow>=0&&table.selectedRow<rows.size()?rows[table.selectedRow].revision:null
        rows=next.collect{Map row->Map copy=new LinkedHashMap(row);if(copy.state=='active'&&copy.notebook?.sourceHash&&copy.notebook.sourceHash!=sourceHash)copy.state='active · changes pending';copy}
        table.model=new javax.swing.table.DefaultTableModel(rows.collect{[it.kind,it.name,it.version,it.state] as Object[]} as Object[][],['Kind','Name','Version','Local service state'] as Object[]){@Override boolean isCellEditable(int r,int c){false}}
        int index=rows.findIndexOf{it.revision==selected};if(index<0&&!rows.empty)index=0
        if(index>=0)table.setRowSelectionInterval(index,index)
    }
}
