/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import javax.swing.*
import java.awt.*
import java.awt.event.*
/** Window-wide bounded failures retain their notebook/cell navigation target. */
class NotebookErrors extends JPanel {
    final NotebookWindow window
    final java.util.List<Map> rows=[]
    final javax.swing.table.DefaultTableModel model=new javax.swing.table.DefaultTableModel(['Time','Notebook','Cell','Error'] as Object[],0){@Override boolean isCellEditable(int r,int c){false}}
    final JTable table=new JTable(model)
    final JTextArea detail=new JTextArea()
    NotebookErrors(NotebookWindow window){
        super(new BorderLayout());this.window=window;detail.editable=false
        def split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,new JScrollPane(table),new JScrollPane(detail));split.resizeWeight=0.6d;add(split,BorderLayout.CENTER)
        def actions=new JPanel(new FlowLayout(FlowLayout.LEFT));actions.add(WorkspaceWindow.button('Go to cell'){navigate()});actions.add(WorkspaceWindow.button('Clear errors'){rows.clear();model.rowCount=0;detail.text='';window.bottomViews.setTitleAt(1,'Errors')});add(actions,BorderLayout.NORTH)
        table.selectionModel.addListSelectionListener{if(table.selectedRow>=0)detail.text=rows[table.selectedRow].trace}
        table.addMouseListener(new MouseAdapter(){@Override void mouseClicked(MouseEvent e){if(e.clickCount==2)navigate()}})
    }
    void record(WorkspaceWindow page,Map event){
        if(!SwingUtilities.isEventDispatchThread()){WorkspaceWindow.later{record(page,event)};return}
        Throwable error=event.error instanceof Throwable?event.error:new IllegalStateException(event.message?:'Notebook failed')
        if(event.id==null&&rows.any{it.page.is(page)&&it.cell==event.block&&it.message==error.message})return
        String key=page.document.id+':'+event.block+':'+event.id+':'+error.message
        if(rows.any{it.key==key})return
        def out=new StringWriter();error.printStackTrace(new PrintWriter(out))
        Map cell=page.document.blocks.find{it.id==event.block}
        rows.add([page:page,cell:event.block,key:key,message:error.message,trace:out.toString()]);model.addRow([java.time.LocalTime.now().toString(),page.document.title,cell?.title?:'Notebook',error.message?:error.toString()] as Object[])
        if(rows.size()>500){rows.remove(0);model.removeRow(0)}
        window.setPaneVisible('bottom',true)
        window.bottomViews.selectedIndex=1
        window.bottomViews.setTitleAt(1,'Errors ('+rows.size()+')')
    }
    void navigate(){
        if(table.selectedRow<0)return
        Map row=rows[table.selectedRow];int index=window.notebooks.indexOf(row.page)
        if(index<0){detail.append('\nNotebook has been closed.');return}
        window.editors.selectedIndex=index
        def view=row.page.cards[row.cell]
        if(view){if(view.collapse.selected)view.collapse.doClick();row.page.selectedBlock=row.cell;view.card.scrollRectToVisible(new Rectangle(0,0,view.card.width,Math.min(120,view.card.height)));view.editor?.textEditor?.requestFocusInWindow()}
    }
}
