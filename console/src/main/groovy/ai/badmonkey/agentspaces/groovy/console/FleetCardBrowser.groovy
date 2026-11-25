/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import javax.swing.*
import javax.swing.tree.*
import java.awt.*
import java.util.List
/** Group discovery first; space filters describe bindings, not card storage. */
class FleetCardBrowser extends JPanel {
    static final Map<String,String> KINDS=[asset:'AssetCards',model:'ModelCards',agent:'AgentCards',app:'AppCards']
    final JTree tree=new JTree(new DefaultMutableTreeNode('Start a peer to discover group cards'))
    final JComboBox<String> space=new JComboBox<>(['All spaces'] as String[])
    final JLabel count=new JLabel('Advertised cards · offline')
    final Closure selected
    Closure addToCell={}
    Closure openApp={}
    Map snapshot=[:]
    Object fingerprint=null
    boolean updating=false
    int total
    FleetCardBrowser(Closure selected){
        super(new BorderLayout(4,4));this.selected=selected
        def heading=new JPanel(new BorderLayout(3,3));heading.add(count,BorderLayout.NORTH);heading.add(space,BorderLayout.CENTER)
        heading.toolTipText='Cards belong to groups; filter by declared request/read space bindings.'
        space.accessibleContext.accessibleName='Filter advertised cards by space'
        tree.accessibleContext.accessibleName='Advertised group cards'
        add(heading,BorderLayout.NORTH);add(new JScrollPane(tree),BorderLayout.CENTER)
        tree.cellRenderer=new DefaultTreeCellRenderer(){@Override Component getTreeCellRendererComponent(JTree source,Object value,boolean chosen,boolean expanded,boolean leaf,int row,boolean focus){
            def label=super.getTreeCellRendererComponent(source,value,chosen,expanded,leaf,row,focus);label.putClientProperty('html.disable',true)
            def item=(value as DefaultMutableTreeNode).userObject
            if(item instanceof Card){label.toolTipText=item.row.kind+' · '+item.row.issuer+' · '+item.row.spaces.join(', ')+' · expires '+(item.row.expiresAt?:'unknown')};label
        }}
        tree.addMouseListener(new java.awt.event.MouseAdapter(){
            void mousePressed(java.awt.event.MouseEvent e){popup(e)}
            void mouseReleased(java.awt.event.MouseEvent e){popup(e)}
        })
        ToolTipManager.sharedInstance().registerComponent(tree)
        space.addActionListener{if(!updating)render(true)}
        tree.addTreeSelectionListener{if(!updating){def value=tree.lastSelectedPathComponent?.userObject;if(value instanceof Card)selected.call(value.row,true)}}
    }
    void popup(java.awt.event.MouseEvent event){
        if(!event.popupTrigger)return
        def path=tree.getPathForLocation(event.x,event.y)
        if(!(path?.lastPathComponent?.userObject instanceof Card))return
        tree.selectionPath=path
        Map row=path.lastPathComponent.userObject.row
        Map advertised=row.card instanceof Map?row.card:[:]
        def menu=new JPopupMenu()
        def add=new JMenuItem('Add to cell')
        add.addActionListener{addToCell.call(row)};menu.add(add)
        if(row.kind=='asset'){
            def operations=new JMenu('Add operation to cell')
            ai.badmonkey.agentspaces.cards.AssetCalls.operations(advertised.access?:[:]).each{op->def item=new JMenuItem(op);item.addActionListener{addToCell.call(row+[selectedOperation:op])};operations.add(item)}
            operations.enabled=operations.itemCount>0;menu.add(operations)
        }
        if(row.kind=='agent'){
            def actions=new JMenu('Add action to cell')
            (advertised.actions?:[]).findAll{it.kind in ['take','notify','ordered-take','embabel-action']}.each{action->
                def item=new JMenuItem(action.name.toString());item.addActionListener{addToCell.call(row+[selectedAction:action.name])};actions.add(item)
            }
            actions.enabled=actions.itemCount>0;menu.add(actions)
            def threads=new JMenu('Add chat thread to cell')
            (advertised.threads?:[]).each{thread->def item=new JMenuItem(thread.space+' / '+(thread.key?:'all'));item.addActionListener{addToCell.call(row+[selectedThread:thread])};threads.add(item)}
            threads.enabled=threads.itemCount>0;menu.add(threads)
        }
        if(row.kind=='app'){
            def open=new JMenuItem('Open app');open.enabled=advertised.host?.status!='stopped'&&(advertised.host?.url?:advertised.url)
            open.addActionListener{openApp.call(row)};menu.add(open)
        }
        menu.show(tree,event.x,event.y)
    }
    void update(Map next){
        snapshot=next
        def key=next.groups?.collect{[name:it.name,cards:it.cards?.collect{[id:it.id,issuer:it.issuer,issued:it.issued]},omitted:it.cardsOmitted]}
        if(key==fingerprint)return;fingerprint=key
        updating=true
        try{
            String prior=space.selectedItem
            List bindings=(next.groups?:[]).collectMany{g->(g.cards?:[]).collectMany{row->row.spaces.collect{g.name+'/'+it}}}.unique().sort()
            space.removeAllItems();space.addItem('All spaces');bindings.each{space.addItem(it)};space.selectedItem=prior in bindings?prior:'All spaces'
        }finally{updating=false}
        render(false)
    }
    static String key(TreePath path){path.path.collect{it.userObject.toString().replaceAll(/ \(\d+\)$/,'')}.join('|')}
    void render(boolean filterChanged){
        Set expanded=[] as Set
        Set populated=[] as Set
        def oldRoot=tree.model.root
        oldRoot.depthFirstEnumeration().each{node->def path=new TreePath(node.path);if(tree.isExpanded(path))expanded.add(key(path));if(node.childCount>0)populated.add(key(path))}
        def prior=(tree.lastSelectedPathComponent?.userObject instanceof Card)?tree.lastSelectedPathComponent.userObject.row:null
        List<Map> all=(snapshot.groups?:[]).collectMany{it.cards?:[]};total=all.size()
        String target=space.selectedItem?:'All spaces'
        List<Map> visible=all.findAll{row->target=='All spaces'||row.spaces.any{row.group+'/'+it==target}}
        int omitted=(snapshot.groups?:[]).sum{it.cardsOmitted?:0}?:0
        count.text='Advertised cards · '+visible.size()+(target=='All spaces'?'':' / '+total)+(omitted?' · '+omitted+' omitted':'')
        def root=new DefaultMutableTreeNode('Group cards')
        (snapshot.groups?:[]).each{g->
            def group=new DefaultMutableTreeNode(g.name)
            KINDS.each{kind,title->
                List rows=visible.findAll{it.group==g.name&&it.kind==kind}.sort{it.title+it.issuer}
                def branch=new DefaultMutableTreeNode(title+' ('+rows.size()+')')
                rows.each{branch.add(new DefaultMutableTreeNode(new Card(it)))};group.add(branch)
            };root.add(group)
        }
        if(all.empty)root.add(new DefaultMutableTreeNode('No cards observed yet · run a publisher or join peers'))
        updating=true
        try{
            boolean initial=oldRoot.childCount==0||oldRoot.userObject!='Group cards'
            tree.model=new DefaultTreeModel(root);tree.expandPath(new TreePath(root.path))
            root.depthFirstEnumeration().each{node->
                TreePath path=new TreePath(node.path)
                boolean primary=node.userObject.toString().startsWith('AssetCards')||node.userObject.toString().startsWith('ModelCards')
                if(expanded.contains(key(path))||(initial&&(path.pathCount==2||primary))||(!populated.contains(key(path))&&(primary||path.pathCount==2)))tree.expandPath(path)
                if(prior!=null&&node.userObject instanceof Card&&node.userObject.row.id==prior.id){tree.selectionPath=path;selected.call(node.userObject.row,false)}
            }
        }finally{updating=false}
        if(prior!=null&&!visible.any{it.id==prior.id})selected.call(prior+[browseSpace:null,card:[status:'Not in the current view: filtered or no longer advertised']],false)
    }
    static class Card {
        final Map row
        Card(Map row){this.row=row}
        String toString(){row.title+(row.spaces?' → '+row.spaces.join(', '):'')}
    }
}
