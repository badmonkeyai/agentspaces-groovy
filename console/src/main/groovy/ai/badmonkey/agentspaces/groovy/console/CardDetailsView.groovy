/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import ai.badmonkey.agentspaces.api.ad.*
import javax.swing.*
import javax.swing.tree.*
import java.awt.BorderLayout
/** Appendix B property inspector over inert, bounded observation snapshots only. */
class CardDetailsView extends JPanel {
    static final Map TYPES=[agent:AgentCard,model:ModelCard,asset:AssetCard,app:AppCard]
    final ResultObjectTree properties=new ResultObjectTree()
    final JLabel heading=new JLabel('Select a card in Fleet → Cards')
    final JLabel notice=new JLabel(' ')
    final JTabbedPane tabs=new JTabbedPane()
    final JButton load=new JButton('Load full details')
    Closure resolve={}
    CardDetailsView(JTextArea raw){
        super(new BorderLayout(4,4))
        heading.putClientProperty('html.disable',true);notice.putClientProperty('html.disable',true)
        properties.tree.accessibleContext.accessibleName='Card properties'
        properties.details.accessibleContext.accessibleName='Selected card property value'
        def header=new JPanel(new BorderLayout());header.add(heading,BorderLayout.NORTH);header.add(notice,BorderLayout.SOUTH)
        load.toolTipText='Fetch spilled card fields through verified discovery; bounded to the peer fetch limit.'
        load.addActionListener{resolve.call()}
        header.add(load,BorderLayout.EAST);add(header,BorderLayout.NORTH)
        tabs.addTab('Properties',properties);tabs.addTab('Raw card',new JScrollPane(raw));add(tabs,BorderLayout.CENTER)
    }
    static Map fields(Map row){
        Map observed=row.card instanceof Map?row.card:[:]
        Map result=[:]
        TYPES[row.kind]?.recordComponents?.each{field->
            def value=observed[field.name]
            if(value==null&&observed.spill instanceof Map&&field.name in (observed.spill.parts?:[]))value='Stored in spill document: '+observed.spill.root
            result[field.name]=value==null?'Not declared':value
        }
        if(!(row.card instanceof Map))result.snapshotStatus=row.card?:'No card snapshot available'
        observed.each{k,v->if(k!='@type'&&!result.containsKey(k))result[k]=v}
        if(row.observation||row.expiresAt)result.consoleObservation=[status:row.observation,expiresAt:row.expiresAt,admission:'Not asserted by discovery']
        result
    }
    void showCard(Map row){
        Set expanded=[] as Set
        def tree=properties.tree
        def selected=tree.selectionPath?.path?.collect{it instanceof ResultObjectTree.ValueNode?it.name:null}
        tree.model.root.depthFirstEnumeration().each{node->if(tree.isExpanded(new TreePath(node.path)))expanded.add(node.path.collect{it instanceof ResultObjectTree.ValueNode?it.name:null})}
        properties.setSnapshot(fields(row))
        tree.model.root.userObject=row.kind.capitalize()+'Card properties'
        load.enabled=row.card instanceof Map&&row.card.spill!=null
        heading.text=row.kind.capitalize()+'Card · '+row.title
        notice.text=!(row.card instanceof Map)?'Snapshot unavailable or capture limit reached.':row.card.spill?'Spilled fields · Load full details to inspect.':'Expand properties · omitted fields say “Not declared”.'
        notice.toolTipText=notice.text
        def restore
        restore={node->
            def path=node.path.collect{it instanceof ResultObjectTree.ValueNode?it.name:null}
            if(expanded.contains(path)){properties.expand(node);tree.expandPath(new TreePath(node.path))}
            if(path==selected)tree.selectionPath=new TreePath(node.path)
            node.children().toList().each{restore(it)}
        }
        restore(tree.model.root)
    }
}
