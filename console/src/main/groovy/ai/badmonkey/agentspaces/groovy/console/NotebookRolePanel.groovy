/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import javax.swing.*
import java.awt.*
/** Authoring intent is persisted independently of live publication state. */
class NotebookRolePanel extends JPanel {
    static final Map<String,String> LABELS=[asset:'AssetCard',model:'ModelCard',agent:'AgentCard',app:'AppCard']
    static final Map<String,String> GUIDANCE=[
        asset:'Prepare and validate data, then publish a snapshot or query service. Recommended for data engineering.',
        model:'Prepare features, train and evaluate a model, then publish inference. Recommended for ML workflows.',
        agent:'Advanced: implement task handlers, actions and lifecycle code, then publish their bound agent.',
        app:'Advanced: build the application/report and its serving code. The starter publishes static HTML.'
    ]
    final WorkspaceWindow page
    final JButton role
    final JTextArea guidance=new JTextArea(2,40)
    final JPanel choices=new JPanel(new FlowLayout(FlowLayout.LEFT,5,0))
    NotebookRolePanel(WorkspaceWindow page){
        super(new BorderLayout(8,3));this.page=page
        border=BorderFactory.createEmptyBorder(4,10,6,10);background=NotebookTheme.PAPER
        role=WorkspaceWindow.button('Choose card path'){}
        role.addActionListener{menu().show(role,0,role.height)}
        guidance.editable=false;guidance.lineWrap=true;guidance.wrapStyleWord=true;guidance.opaque=false;guidance.font=UIManager.getFont('Label.font');guidance.foreground=NotebookTheme.MUTED
        add(role,BorderLayout.WEST);add(guidance,BorderLayout.CENTER)
        choices.opaque=false
        ['asset','model'].each{kind->choices.add(WorkspaceWindow.button(LABELS[kind]){choose(kind)})}
        def more=WorkspaceWindow.button('Advanced paths…'){};more.addActionListener{advanced().show(more,0,more.height)};choices.add(more)
        add(choices,BorderLayout.SOUTH);refresh()
    }
    JPopupMenu menu(){
        def menu=new JPopupMenu()
        ['asset','model'].each{kind->def item=new JMenuItem(LABELS[kind]+' · recommended');item.addActionListener{choose(kind)};menu.add(item)}
        def more=new JMenu('Advanced paths')
        ['agent','app'].each{kind->def item=new JMenuItem(LABELS[kind]);item.addActionListener{choose(kind)};more.add(item)};menu.add(more)
        def draft=new JMenuItem('Unassigned / explore');draft.addActionListener{choose(null)};menu.addSeparator();menu.add(draft);menu
    }
    JPopupMenu advanced(){def menu=new JPopupMenu();['agent','app'].each{kind->def item=new JMenuItem(LABELS[kind]+' · more service code');item.addActionListener{choose(kind)};menu.add(item)};menu}
    void choose(String kind){
        if(kind!=null&&!LABELS.containsKey(kind))throw new IllegalArgumentException('Unknown notebook card role')
        if(page.document.publication?.role==kind)return
        Map next=new LinkedHashMap(page.document.publication?:[:])
        if(kind==null)next.remove('role');else next.role=kind
        page.document.publication=next;page.dirty();refresh()
    }
    void refresh(){
        String kind=page.document.publication?.role
        role.text=LABELS[kind]?:'Choose card path'
        role.toolTipText='Notebook authoring role · selecting a role does not publish a card'
        role.accessibleContext.accessibleName='Notebook card role'
        guidance.text=GUIDANCE[kind]?:'Choose a notebook path. AssetCard and ModelCard are the main workflows; AgentCard and AppCard support more custom service code.'
        choices.visible=!LABELS.containsKey(kind)
        visible=page.document.layout.mode!='simple'
    }
    static String badge(Map document){LABELS[document.publication?.role]?: (document.layout.mode=='simple'?'Script':'Choose card')}
}
