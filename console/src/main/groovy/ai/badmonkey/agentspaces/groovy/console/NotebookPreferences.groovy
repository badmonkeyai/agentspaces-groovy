/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import javax.swing.*
import java.awt.*
/** Process-scoped choices; switching editors never discards a live document. */
class NotebookPreferences {
    static void show(NotebookWindow window){
        def editor=new JComboBox(['Groovy Console','RSyntaxTextArea (trial)'] as String[])
        editor.selectedIndex=ConsoleAdapter.backend()=='rsyntax'?1:0
        def compact=new JCheckBox('Compact controls',NotebookTheme.compact())
        def panel=new JPanel(new BorderLayout(8,12));def form=new JPanel(new GridLayout(0,2,8,8))
        form.add(new JLabel('New cell editor'));form.add(editor);form.add(new JLabel('Density'));form.add(compact);panel.add(form,BorderLayout.NORTH)
        def note=new JTextArea('Editor changes apply to new cells and notebooks in this application process. Existing editors keep their documents and undo history. Runtime peers keep running.',3,44)
        note.editable=false;note.lineWrap=true;note.wrapStyleWord=true;note.opaque=false;panel.add(note,BorderLayout.CENTER)
        if(JOptionPane.showConfirmDialog(window.frame,panel,'Console preferences',JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return
        System.setProperty('agentspaces.console.editor',editor.selectedIndex==1?'rsyntax':'groovy')
        System.setProperty('agentspaces.console.compact',compact.selected.toString())
        NotebookTheme.applyDensity()
        Window.windows.findAll{it.displayable}.each{SwingUtilities.updateComponentTreeUI(it);NotebookTheme.refreshDensity(it);it.validate();it.repaint()}
        window.notebooks.each{it.queueLayout()}
        window.status.text='New editors: '+editor.selectedItem+' · '+(compact.selected?'compact':'comfortable')+' controls'
    }
}
