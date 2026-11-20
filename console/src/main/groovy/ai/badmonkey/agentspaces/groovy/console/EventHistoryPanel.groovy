/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console


import javax.swing.*
import javax.swing.table.DefaultTableModel
import javax.swing.text.DefaultCaret
import java.awt.*
import java.util.List

/** Stable event browsing. Follow is explicit; updates never move a paused reader. */
class EventHistoryPanel extends JPanel {
    final JTable table=new JTable()
    final JTextArea details=new JTextArea()
    final JTextField filter=new JTextField()
    final JCheckBox follow=new JCheckBox('Follow latest',false)
    final JLabel count=new JLabel('No observed events yet')
    final JScrollPane scroll=new JScrollPane(table)
    List<Map> rows=[]
    private Map history=[events:[],dropped:0]
    private String signature=''
    EventHistoryPanel(){
        super(new BorderLayout(8,8))
        border=BorderFactory.createEmptyBorder(10,10,10,10)
        filter.accessibleContext.accessibleName='Filter observed events';filter.toolTipText='Filter by event, group, space, type, or entry id'
        def top=new JPanel(new BorderLayout(6,6));top.add(new JLabel('Filter events'),BorderLayout.WEST);top.add(filter,BorderLayout.CENTER)
        def options=new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));options.add(follow);options.add(count)
        def header=new JPanel(new GridLayout(0,1,2,6));header.add(top);header.add(options)
        add(header,BorderLayout.NORTH)
        table.accessibleContext.accessibleName='Application event history'
        table.rowHeight=26;table.selectionMode=ListSelectionModel.SINGLE_SELECTION
        table.autoResizeMode=JTable.AUTO_RESIZE_ALL_COLUMNS;table.fillsViewportHeight=true
        details.editable=false;details.lineWrap=true;details.wrapStyleWord=true
        details.font=new Font(Font.MONOSPACED,Font.PLAIN,12);details.margin=new Insets(10,10,10,10)
        details.accessibleContext.accessibleName='Selected event details'
        ((DefaultCaret)details.caret).updatePolicy=DefaultCaret.NEVER_UPDATE
        def split=new JSplitPane(JSplitPane.VERTICAL_SPLIT,scroll,new JScrollPane(details));split.resizeWeight=0.7;split.dividerLocation=320
        add(split,BorderLayout.CENTER)
        table.selectionModel.addListSelectionListener{e->if(!e.valueIsAdjusting)showDetails()}
        WorkspaceWindow.changed(filter.document){signature='';update(history)}
        follow.addActionListener{if(follow.selected)lastRow()}
        update(history)
    }
    void update(Map next){
        history=[events:new ArrayList(next.events?:[]),dropped:next.dropped?:0]
        String query=filter.text.toLowerCase(Locale.ROOT)
        String key="${history.events?history.events[-1].sequence:0}:${history.events.size()}:${history.dropped}:$query"
        if(key==signature)return
        signature=key
        Point position=scroll.viewport.viewPosition
        Object selected=table.selectedRow>=0&&table.selectedRow<rows.size()?rows[table.selectedRow].sequence:null
        rows=history.events.findAll{row->!query||row.values().collect{String.valueOf(it)}.join(' ').toLowerCase(Locale.ROOT).contains(query)}
        def model=new DefaultTableModel(['Time (UTC)','Event','Space'] as Object[],0){@Override boolean isCellEditable(int row,int col){false}}
        rows.each{row->model.addRow([(row.observedAt?:'').toString().replaceFirst('^.*T','').replaceFirst('Z$',''),row.kind?:'',row.space?:''] as Object[])}
        table.model=model
        [100,160,100].eachWithIndex{width,i->table.columnModel.getColumn(i).preferredWidth=width}
        int selectedIndex=rows.findIndexOf{it.sequence==selected}
        if(selectedIndex>=0)table.setRowSelectionInterval(selectedIndex,selectedIndex)
        else if(rows.empty)details.text='No matching events. Run a notebook or create an object to observe activity.'
        count.text="${rows.size()} shown · ${history.dropped} older events dropped"
        if(follow.selected)lastRow()
        else scroll.viewport.viewPosition=new Point((int)Math.min(position.x,Math.max(0,table.preferredSize.width-scroll.viewport.extentSize.width)),(int)Math.min(position.y,Math.max(0,table.preferredSize.height-scroll.viewport.extentSize.height)))
    }
    private void showDetails(){
        if(table.selectedRow<0||table.selectedRow>=rows.size())return
        String text=WorkspaceStore.JSON.writerWithDefaultPrettyPrinter().writeValueAsString(rows[table.selectedRow])
        if(details.text!=text){details.text=text;details.caretPosition=0}
    }
    private void lastRow(){if(table.rowCount>0){int row=table.rowCount-1;table.setRowSelectionInterval(row,row);table.scrollRectToVisible(table.getCellRect(row,0,true))}}
}
