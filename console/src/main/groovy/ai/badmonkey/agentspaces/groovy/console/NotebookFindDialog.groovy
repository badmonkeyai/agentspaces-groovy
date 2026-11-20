/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console


import javax.swing.*
import java.awt.*

class NotebookFindDialog {
    final JDialog dialog
    final WorkspaceWindow notebook
    final JTextField find=new JTextField(),replacement=new JTextField()
    final JCheckBox matchCase=new JCheckBox('Match case')
    final DefaultListModel<String> model=new DefaultListModel<>()
    final JList<String> results=new JList<>(model)
    final JLabel status=new JLabel('Search code, Markdown, and notes. Changes never run code.')
    java.util.List<Map> matches=[]
    NotebookFindDialog(WorkspaceWindow notebook){
        this.notebook=notebook;dialog=new JDialog(notebook.dialogParent,'Find and replace in notebook',Dialog.ModalityType.MODELESS)
        def fields=new JPanel(new GridLayout(0,2,8,8));fields.add(new JLabel('Find'));fields.add(find);fields.add(new JLabel('Replace with'));fields.add(replacement)
        find.accessibleContext.accessibleName='Find text';replacement.accessibleContext.accessibleName='Replacement text'
        def actions=new JPanel(new FlowLayout(FlowLayout.LEFT));actions.add(matchCase)
        actions.add(WorkspaceWindow.button('Find all'){search()});actions.add(WorkspaceWindow.button('Next'){next()})
        actions.add(WorkspaceWindow.button('Replace selected'){replaceSelected()});actions.add(WorkspaceWindow.button('Replace all'){replaceAll()})
        def bottom=new JPanel(new BorderLayout());bottom.add(status,BorderLayout.NORTH);bottom.add(actions,BorderLayout.SOUTH)
        def body=new JPanel(new BorderLayout(8,8));body.border=BorderFactory.createEmptyBorder(14,14,14,14)
        body.add(fields,BorderLayout.NORTH);body.add(new JScrollPane(results),BorderLayout.CENTER);body.add(bottom,BorderLayout.SOUTH)
        find.addActionListener{search();next()};results.addListSelectionListener{e->if(!e.valueIsAdjusting&&results.selectedIndex>=0)notebook.selectMatch(matches[results.selectedIndex])}
        dialog.contentPane=body;dialog.setSize(760,400);dialog.setLocationRelativeTo(notebook.dialogParent);dialog.visible=true;find.requestFocusInWindow()
    }
    void search(){try{matches=NotebookEdits.matches(notebook.document,find.text,matchCase.selected);model.clear();matches.each{model.addElement(it.title+' · line '+it.line)};status.text=matches.size()+' matches'}catch(Exception e){status.text=e.message}}
    void next(){if(matches.empty)search();if(!matches.empty){results.selectedIndex=(results.selectedIndex+1)%matches.size();results.ensureIndexIsVisible(results.selectedIndex)}}
    void replaceAll(){try{int count=NotebookEdits.replace(notebook.document,find.text,replacement.text,matchCase.selected);if(count){notebook.dirty();notebook.rebuild()};search();status.text='Replaced '+count+' matches'}catch(Exception e){status.text=e.message}}
    void replaceSelected(){
        if(results.selectedIndex<0)return
        Map hit=matches[results.selectedIndex];Map block=notebook.document.blocks.find{it.id==hit.block}
        if((hit.start as int)<0||(hit.end as int)>block.source.length()||block.source.substring(hit.start as int,hit.end as int)!=hit.original){status.text='Source changed; search again';return}
        String source=block.source.substring(0,hit.start as int)+replacement.text+block.source.substring(hit.end as int)
        if(source.getBytes('UTF-8').length>262144){status.text='Replacement exceeds the 256 KiB cell limit';return}
        block.source=source;notebook.dirty();notebook.rebuild();search()
    }
}
