/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import javax.swing.*
import javax.swing.tree.*
import java.awt.*
import java.awt.event.*

/** A source-only recipe book with explicit insertion and editable data output target. */
class WorkflowPalette extends JPanel {
    final JTree recipes
    final JTextArea description=WorkspaceWindow.textArea('Recipe description')
    final JTextField outputSpace=new JTextField()
    final JPanel outputTarget=new JPanel(new BorderLayout(4,2))
    final JButton insert
    WorkflowPalette(Closure onInsert){
        super(new BorderLayout(4,4))
        add(NotebookTheme.caption('RECIPE BOOK'),BorderLayout.NORTH)
        def root=new DefaultMutableTreeNode('Recipe Book')
        RecipeBook.CATEGORIES.each{category->
            def branch=new DefaultMutableTreeNode(category)
            RecipeBook.ENTRIES.findAll{it.category==category}.each{entry->branch.add(new DefaultMutableTreeNode(new RecipeLabel(entry)))}
            root.add(branch)
        }
        recipes=new JTree(root);recipes.rootVisible=false;recipes.showsRootHandles=true
        recipes.selectionModel.selectionMode=TreeSelectionModel.SINGLE_TREE_SELECTION
        recipes.accessibleContext.accessibleName='Recipe Book: AgentSpaces Features, Data Recipes, Groovy Recipes, Clojure recipes, Connect, Charts'
        add(new JScrollPane(recipes),BorderLayout.CENTER)
        description.editable=false;description.lineWrap=true;description.wrapStyleWord=true;description.font=UIManager.getFont('Label.font');description.rows=3;description.background=NotebookTheme.PAPER
        insert=WorkspaceWindow.button('Insert recipe'){Map entry=selectedRecipe();if(entry!=null)onInsert.call(entry.id)}
        outputSpace.accessibleContext.accessibleName='Data recipe output space';outputSpace.toolTipText='Existing space in the selected group; blank chooses another known space, or the input space.'
        outputTarget.add(new JLabel('Output space'),BorderLayout.WEST);outputTarget.add(outputSpace,BorderLayout.CENTER)
        def footer=new JPanel(new BorderLayout(4,4));footer.add(description,BorderLayout.CENTER)
        def actions=new JPanel(new BorderLayout(4,4));actions.add(outputTarget,BorderLayout.NORTH);actions.add(insert,BorderLayout.SOUTH);footer.add(actions,BorderLayout.SOUTH);add(footer,BorderLayout.SOUTH)
        recipes.addTreeSelectionListener{
            Map entry=selectedRecipe();insert.enabled=entry!=null
            description.text=entry?.summary?:'Expand a category and select an example. Inserting does not execute code.'
            outputTarget.visible=entry?.category in ['Data Recipes','Clojure Data'];revalidate()
        }
        recipes.addMouseListener(new MouseAdapter(){@Override void mouseClicked(MouseEvent e){if(e.clickCount==2&&recipes.getPathForLocation(e.x,e.y)!=null&&selectedRecipe()!=null)insert.doClick()}})
        recipes.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke('ENTER'),'insertRecipe')
        recipes.actionMap.put('insertRecipe',new AbstractAction(){@Override void actionPerformed(ActionEvent e){if(insert.enabled)insert.doClick()}})
        recipes.addTreeExpansionListener(new javax.swing.event.TreeExpansionListener(){
            @Override void treeExpanded(javax.swing.event.TreeExpansionEvent event){
                if(event.path.parentPath?.lastPathComponent?.is(root))root.children().toList().each{branch->
                    if(!branch.is(event.path.lastPathComponent))recipes.collapsePath(new TreePath(branch.path))
                }
            }
            @Override void treeCollapsed(javax.swing.event.TreeExpansionEvent event){}
        })
        recipes.selectionPath=new TreePath(root.getChildAt(0).path);preferredSize=new Dimension(230,330);minimumSize=new Dimension(160,210)
    }
    Map selectedRecipe(){def value=(recipes.lastSelectedPathComponent as DefaultMutableTreeNode)?.userObject;value instanceof RecipeLabel?value.entry:null}
    void selectRecipe(String id){
        def node=(recipes.model.root as DefaultMutableTreeNode).breadthFirstEnumeration().toList().find{it.userObject instanceof RecipeLabel&&it.userObject.entry.id==id}
        if(node!=null){def path=new TreePath(node.path);recipes.expandPath(path.parentPath);recipes.selectionPath=path;recipes.scrollPathToVisible(path)}
    }
    static class RecipeLabel {
        final Map entry
        RecipeLabel(Map entry){this.entry=entry}
        @Override String toString(){entry.title}
    }
}
