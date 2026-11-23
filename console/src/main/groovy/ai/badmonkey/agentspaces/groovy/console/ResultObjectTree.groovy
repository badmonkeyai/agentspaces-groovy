/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import javax.swing.*
import javax.swing.tree.*
import javax.swing.event.*
import java.awt.*
import java.util.List

/** Lazy navigation over bounded result snapshots; never calls arbitrary bean getters. */
class ResultObjectTree extends JPanel {
    final JTree tree=new JTree(new DefaultMutableTreeNode('Run this cell to inspect its result.'))
    final JTextArea details=new JTextArea(3,20)
    ResultObjectTree(){
        super(new BorderLayout(4,4))
        tree.accessibleContext.accessibleName='Result objects';details.accessibleContext.accessibleName='Selected result value'
        details.editable=false;details.lineWrap=true;details.wrapStyleWord=true
        tree.cellRenderer=new DefaultTreeCellRenderer(){@Override Component getTreeCellRendererComponent(JTree t,Object v,boolean s,boolean e,boolean l,int r,boolean f){putClientProperty('html.disable',true);super.getTreeCellRendererComponent(t,v,s,e,l,r,f)}}
        tree.addTreeWillExpandListener(new TreeWillExpandListener(){void treeWillCollapse(TreeExpansionEvent event){};void treeWillExpand(TreeExpansionEvent event){expand(event.path.lastPathComponent)}})
        tree.addTreeSelectionListener{def node=tree.lastSelectedPathComponent;if(node instanceof ValueNode)details.text=summary(node.value,32768);details.caretPosition=0}
        add(new JScrollPane(tree),BorderLayout.CENTER);add(new JScrollPane(details),BorderLayout.SOUTH)
    }
    void setSnapshot(Object value){
        def root=new ValueNode('Result',value,0);tree.model=new DefaultTreeModel(root);expand(root);tree.expandRow(0);details.text=summary(value,32768)
    }
    void expand(Object value){
        if(!(value instanceof ValueNode)||value.loaded)return
        ValueNode node=value;node.loaded=true;node.removeAllChildren()
        if(node.depth>=8){node.add(new DefaultMutableTreeNode('Depth limit'));return}
        if(node.value instanceof Map){int count=0;node.value.each{k,v->if(count++<200)node.add(new ValueNode(String.valueOf(k),v,node.depth+1))};if(count>200)node.add(new DefaultMutableTreeNode('Remaining fields omitted'))}
        else if(node.value instanceof List){node.value.take(200).eachWithIndex{v,i->node.add(new ValueNode('['+i+']',v,node.depth+1))};if(node.value.size()>200)node.add(new DefaultMutableTreeNode('Remaining values omitted'))}
        (tree.model as DefaultTreeModel).nodeStructureChanged(node)
    }
    static String summary(Object value,int limit=90){
        if(value instanceof Map)return (value['@type']?:'Map').toString()+' · '+value.size()+' fields'
        if(value instanceof List)return 'List · '+value.size()+' items'
        value==null?'null':String.valueOf(value).take(limit)
    }
    static class ValueNode extends DefaultMutableTreeNode {
        final String name
        final Object value
        final int depth
        boolean loaded=false
        ValueNode(String name,Object value,int depth){
            super(name+' = '+summary(value));this.name=name;this.value=value;this.depth=depth
            if((value instanceof Map&&!value.isEmpty())||(value instanceof List&&!value.isEmpty()))add(new DefaultMutableTreeNode('Expand to inspect…'))
        }
    }
}
