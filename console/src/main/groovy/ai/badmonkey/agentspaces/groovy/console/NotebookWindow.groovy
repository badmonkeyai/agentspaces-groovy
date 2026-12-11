/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import javax.swing.*
import java.awt.*
import java.awt.event.*
import java.nio.file.*
import java.util.List

/** Editor tabs own independent sessions. Side panels always belong to the selected notebook. */
class NotebookWindow {
    static { NotebookTheme.install() }
    final String windowId=UUID.randomUUID().toString()
    final JFrame frame=new JFrame('AgentSpaces Groovy Notebooks')
    final JTabbedPane editors=new JTabbedPane()
    final JPanel left=new JPanel(new BorderLayout())
    final JPanel right=new JPanel(new BorderLayout())
    final JPanel bottom=new JPanel(new BorderLayout())
    final JLabel status=new JLabel(' ')
    final JPanel header=new JPanel(new BorderLayout())
    final JPanel workspaceDeck=new JPanel(new CardLayout())
    final JTabbedPane leftViews=new JTabbedPane()
    final JPanel recipesDetails=new JPanel(new BorderLayout())
    final JPanel sharedFilesDetails=new JPanel(new BorderLayout())
    final JTabbedPane bottomViews=new JTabbedPane()
    final JPanel notebookOutput=new JPanel(new BorderLayout())
    final NotebookErrors errors=new NotebookErrors(this)
    final JPanel fleetDetails=new JPanel(new BorderLayout())
    final ProjectExplorer projectExplorer
    final JTabbedPane rightViews=new JTabbedPane()
    final JPanel spaceDetails=new JPanel(new BorderLayout())
    final CollaborationPanel collaboration
    final ProjectActions projects=new ProjectActions(this)
    JButton runAllButton
    NotebookRunAll runAll
    final Map<WorkspaceWindow,Map> tabFlashes=[:]
    JButton closeTabButton
    final List<WorkspaceWindow> notebooks=[]
    boolean closingAll=false
    JSplitPane leftSplit,rightSplit,outputSplit
    boolean leftVisible=true,rightVisible=true,bottomVisible=true
    int leftWidth=240,rightWidth=440,bottomHeight=160
    Map focusRestore=[:]
    final Map<String,JToggleButton> paneButtons=[:]
    JToggleButton focusButton

    NotebookWindow(Map doc=NotebookTemplates.tutorial(),Path file=null,Path config=null,Path project=null){
        frame.name='notebook-window-'+windowId
        projectExplorer=new ProjectExplorer(this,project?:ProjectDirectories.defaultDirectory(file))
        leftViews.addTab('Project',projectExplorer.panel);leftViews.addTab('Fleet',fleetDetails);leftViews.addTab('Recipes',recipesDetails)
        collaboration=new CollaborationPanel(this)
        rightViews.addTab('Space Details',spaceDetails);rightViews.addTab('Shared Files',sharedFilesDetails);rightViews.addTab('Chat',collaboration.panel)
        bottomViews.addTab('Execution',notebookOutput);bottomViews.addTab('Errors',errors)
        def menu=new JPanel(new FlowLayout(FlowLayout.LEFT))
        def create=WorkspaceWindow.button('New'){}
        create.addActionListener{popup(create,['New window':{newWindow()},'New notebook':{addNotebook(WorkspaceStore.empty())},'New card service…':{CatalogWorkbench.choose(this)},'New LLM task agent':{InfrastructureNotebooks.open(this,'llm')},'New recoverable workflow':{InfrastructureNotebooks.open(this,'recovery')},'New managed flow':{InfrastructureNotebooks.open(this,'deployment')},'New A2UI chart feed':{InfrastructureNotebooks.open(this,'a2ui')},'New artifact collection':{InfrastructureNotebooks.open(this,'content')},'Workflow designer…':{WorkflowDesigner.open(this)},'New Groovy File':{addNotebook(NotebookTemplates.simple())},'New Clojure notebook':{Map cljDoc=NotebookFiles.clojure('(+ 20 22)');cljDoc.layout.mode='stack';addNotebook(cljDoc)},'New Clojure File':{addNotebook(NotebookFiles.clojure(';; Clojure notebook\n(+ 20 22)'))}])};menu.add(create)
        def load=WorkspaceWindow.button('Load'){}
        load.addActionListener{
            Map examples=['Personal Workspaces':{PersonalWorkspaces.open(this)},'Getting started':{addNotebook(NotebookTemplates.tutorial())},
                'Readiness Notebooks':{ReadinessNotebooks.openAll(this)},
                'Clojure market analysis':{MarketNotebooks.openAll(this)},
                'Card catalog':['Groovy':{CatalogNotebooks.open(this,'groovy')},'Clojure':{CatalogNotebooks.open(this,'clojure')}],
                'More card examples':['Groovy':{CatalogWorkbench.open(this,'groovy')},'Clojure':{CatalogWorkbench.open(this,'clojure')}]]
            InfrastructureNotebooks.TITLES.each{kind,title->
                String exampleKind=kind
                examples[title]=['Groovy':{InfrastructureNotebooks.open(this,exampleKind,'groovy')},'Clojure':{InfrastructureNotebooks.open(this,exampleKind,'clojure')}]
            }
            popup(load,examples)
        };menu.add(load)
        menu.add(WorkspaceWindow.button('Open notebook / script…'){open()})
        runAllButton=WorkspaceWindow.button('Run all notebooks'){runAll.start()}
        runAllButton.icon=new NotebookIcons('play');runAllButton.text='';runAllButton.toolTipText='Run all notebooks left to right; wait for completion, then pause 2 seconds before the next tab'
        runAllButton.accessibleContext.accessibleName='Run all notebooks';menu.add(runAllButton)
        runAll=new NotebookRunAll({new ArrayList(notebooks)},{WorkspaceWindow page->
            editors.selectedIndex=notebooks.indexOf(page);page.runNotebookAsync()
        },{WorkspaceWindow page->flashTab(page)},{String text,boolean running->status.text=text;runAllButton.enabled=!running&&!notebooks.empty})
        def print=WorkspaceWindow.button('Export all notebooks as HTML'){projects.exportHtml()};print.icon=new NotebookIcons('print');print.text='';print.toolTipText='Export all notebooks as one HTML presentation';menu.add(print)
        def projectButton=WorkspaceWindow.button('Project…'){};projectButton.icon=new NotebookIcons('project');projectButton.text='';projectButton.toolTipText='Project · save, open, import, export'
        projectButton.addActionListener{
            def popup=new JPopupMenu()
            ['Save project':{projects.save()},'Open project…':{projects.chooseOpen()},'Export project ZIP…':{projects.exportZip()},'Import project ZIP…':{projects.importZip()}].each{label,action->def item=new JMenuItem(label);item.addActionListener{action.call()};popup.add(item)}
            popup.show(projectButton,0,projectButton.height)
        };menu.add(projectButton)
        def preferences=WorkspaceWindow.button('Preferences…'){NotebookPreferences.show(this)};preferences.icon=new NotebookIcons('settings');preferences.text='';preferences.accessibleContext.accessibleName='Console preferences';preferences.toolTipText='Console preferences · editor trial and density';menu.add(preferences)
        closeTabButton=WorkspaceWindow.button('Close tab'){active()?.requestClose()};menu.add(closeTabButton)
        left.minimumSize=new Dimension(210,150);editors.minimumSize=new Dimension(440,150);right.minimumSize=new Dimension(350,150)
        left.preferredSize=new Dimension(240,500);right.preferredSize=new Dimension(440,500);bottom.preferredSize=new Dimension(100,160)
        def main=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,editors,right);rightSplit=main;main.resizeWeight=0.75
        def content=new JSplitPane(JSplitPane.VERTICAL_SPLIT,main,bottom);outputSplit=content;content.resizeWeight=0.82
        def body=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,left,content);leftSplit=body;body.resizeWeight=0.15
        def welcome=new JPanel(new GridBagLayout())
        def start=new JPanel();start.layout=new BoxLayout(start,BoxLayout.Y_AXIS)
        def title=new JLabel('Start a notebook');title.font=title.font.deriveFont(Font.BOLD,24f);start.add(title)
        start.add(Box.createVerticalStrut(12))
        start.add(new JLabel('Create a notebook, try an example, or open an existing notebook or Groovy script.'))
        start.add(Box.createVerticalStrut(16))
        def shortcuts=new JPanel(new FlowLayout(FlowLayout.LEFT,6,0))
        shortcuts.add(WorkspaceWindow.button('New notebook'){addNotebook(WorkspaceStore.empty())})
        shortcuts.add(WorkspaceWindow.button('Simple Groovy'){addNotebook(NotebookTemplates.simple())})
        shortcuts.add(WorkspaceWindow.button('Getting started'){addNotebook(NotebookTemplates.tutorial())})
        shortcuts.add(WorkspaceWindow.button('Open notebook / script…'){open()})
        shortcuts.add(WorkspaceWindow.button('Join share…'){collaboration.joinShare()})
        start.add(shortcuts);welcome.add(start)
        welcome.accessibleContext.accessibleName='No notebooks open'
        workspaceDeck.add(body,'workspace');workspaceDeck.add(welcome,'welcome')
        def brand=NotebookTheme.caption('BAD MONKEY  /  AGENTSPACES NOTEBOOKS');brand.foreground=NotebookTheme.GREEN
        header.add(brand,BorderLayout.NORTH);header.add(menu,BorderLayout.CENTER)
        def sharing=new JPanel(new FlowLayout(FlowLayout.RIGHT,6,4))
        [left:'paneLeft',right:'paneRight',bottom:'paneBottom'].each{name,icon->
            def toggle=new JToggleButton(new NotebookIcons(icon),true);NotebookTheme.button(toggle)
            toggle.margin=new Insets(3,5,3,5);toggle.preferredSize=new Dimension(30,28)
            toggle.accessibleContext.accessibleName='Toggle '+name+' pane';toggle.toolTipText='Hide / show '+name+' pane'
            toggle.addActionListener{setPaneVisible(name,toggle.selected)};paneButtons[name]=toggle;sharing.add(toggle)
        }
        focusButton=new JToggleButton(new NotebookIcons('focus'));NotebookTheme.button(focusButton)
        focusButton.margin=new Insets(3,5,3,5);focusButton.preferredSize=new Dimension(30,28)
        focusButton.accessibleContext.accessibleName='Focus notebook';focusButton.toolTipText='Focus notebook / restore panes'
        focusButton.addActionListener{toggleFocus()};sharing.add(focusButton)
        sharing.add(WorkspaceWindow.button('Chat'){showChat();if(active()==null)collaboration.popChat()})
        sharing.add(WorkspaceWindow.button('Share notebook'){collaboration.publishActive()})
        sharing.add(WorkspaceWindow.button('Share…'){collaboration.showShare()})
        header.add(sharing,BorderLayout.EAST)
        header.border=BorderFactory.createMatteBorder(0,0,1,0,NotebookTheme.LINE)
        frame.layout=new BorderLayout();frame.add(header,BorderLayout.NORTH);frame.add(workspaceDeck,BorderLayout.CENTER);frame.add(status,BorderLayout.SOUTH)
        editors.accessibleContext.accessibleName='Notebook editors'
        editors.addChangeListener{activate()}
        frame.setSize(1580,1000);frame.minimumSize=new Dimension(1120,700);frame.setLocationByPlatform(true)
        frame.defaultCloseOperation=WindowConstants.DO_NOTHING_ON_CLOSE
        frame.addWindowListener(new WindowAdapter(){@Override void windowClosing(WindowEvent e){closingAll=true;runAll.close();closeNext()}})
        addNotebook(doc,file,config);frame.visible=true
        WorkspaceWindow.later{body.dividerLocation=240;main.dividerLocation=Math.max(440,frame.width-690);content.dividerLocation=Math.max(250,(int)content.height-bottomHeight-5)}
    }
    static void popup(JButton button,Map actions){
        def menu=new JPopupMenu();populateMenu(menu,actions);menu.show(button,0,button.height)
    }
    static void populateMenu(def menu,Map actions){
        actions.each{label,action->
            if(action instanceof Map){def child=new JMenu(label.toString());populateMenu(child,action);menu.add(child)}
            else{def item=new JMenuItem(label.toString());item.addActionListener{action.call()};menu.add(item)}
        }
    }
    void setPaneVisible(String name,boolean visible){
        switch(name){
            case 'left':
                if(leftVisible==visible)return
                if(!visible){leftWidth=Math.max(210,(int)left.width);leftSplit.leftComponent=null;leftSplit.dividerSize=0}
                else{leftSplit.leftComponent=left;leftSplit.dividerSize=5}
                leftVisible=visible;break
            case 'right':
                if(rightVisible==visible)return
                if(!visible){rightWidth=Math.max(350,(int)right.width);rightSplit.rightComponent=null;rightSplit.dividerSize=0}
                else{rightSplit.rightComponent=right;rightSplit.dividerSize=5}
                rightVisible=visible;break
            case 'bottom':
                if(bottomVisible==visible)return
                if(!visible){bottomHeight=Math.max(100,(int)bottom.height);outputSplit.bottomComponent=null;outputSplit.dividerSize=0}
                else{outputSplit.bottomComponent=bottom;outputSplit.dividerSize=5}
                bottomVisible=visible;break
            default:throw new IllegalArgumentException('Unknown pane: '+name)
        }
        paneButtons[name].selected=visible;focusButton.selected=!leftVisible&&!rightVisible&&!bottomVisible
        frame.validate()
        if(visible){
            if(name=='left')leftSplit.dividerLocation=leftWidth
            if(name=='right')rightSplit.dividerLocation=Math.max(440,(int)rightSplit.width-rightWidth-5)
            if(name=='bottom')outputSplit.dividerLocation=Math.max(250,(int)outputSplit.height-bottomHeight-5)
        }
        active()?.queueLayout()
    }
    void toggleFocus(){
        if(leftVisible||rightVisible||bottomVisible){
            focusRestore=[left:leftVisible,right:rightVisible,bottom:bottomVisible]
            ['left','right','bottom'].each{setPaneVisible(it,false)}
        }else ['left','right','bottom'].each{setPaneVisible(it,focusRestore.containsKey(it)?focusRestore[it] as boolean:true)}
    }
    NotebookWindow newWindow(){new NotebookWindow(NotebookTemplates.tutorial(),null,null,projectExplorer.directory)}
    WorkspaceWindow active(){int i=editors.selectedIndex;i>=0&&i<notebooks.size()?notebooks[i]:null}
    WorkspaceWindow addNotebook(Map doc,Path file=null,Path config=null){
        // Opening the same file again focuses it rather than creating a second identity owner.
        def existing=file==null?null:notebooks.find{it.file?.toAbsolutePath()?.normalize()==file.toAbsolutePath().normalize()}
        if(existing!=null){editors.selectedIndex=notebooks.indexOf(existing);return existing}
        def page=new WorkspaceWindow(doc,file,config,true,new IsolatedSession(),projectExplorer.directory)
        page.imageRoot={projectExplorer.directory}
        page.notebookPanel.minimumSize=new Dimension(440,200)
        page.dialogParent=frame
        page.onReady={if(active()?.is(page)&&leftViews.selectedIndex==0)leftViews.selectedIndex=1}
        page.onCardInspection={setPaneVisible('right',true);rightViews.selectedIndex=0}
        page.onDiscovery={int count->if(active()?.is(page))leftViews.setTitleAt(1,count?'Fleet ('+count+')':'Fleet')}
        page.onFailure={Map event->errors.record(page,event)}
        page.openNotebook={Map next,Path path->addNotebook(next,path)}
        page.notebookChanged={refreshTitles();collaboration.notebookChanged(page)}
        page.onClosed={removeNotebook(page)}
        page.footer.addPropertyChangeListener('text',{event->
            if(SwingUtilities.isEventDispatchThread()){if(active()?.is(page)&&!runAll.running)status.text=page.footer.text;if(page.footer.text.startsWith('Saved '))projectExplorer.refresh()}
            else WorkspaceWindow.later{if(active()?.is(page)&&!runAll.running)status.text=page.footer.text}
        } as java.beans.PropertyChangeListener)
        notebooks.add(page);editors.addTab(doc.title as String,page.notebookPanel)
        int i=notebooks.indexOf(page)
        def label=new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));label.opaque=false
        def title=new JLabel(doc.title as String);label.add(title)
        def roleBadge=new JLabel(NotebookRolePanel.badge(doc));roleBadge.font=roleBadge.font.deriveFont(10f);roleBadge.foreground=NotebookTheme.GREEN;roleBadge.toolTipText='Authoring role; see Publications for live service state';label.add(roleBadge);label.putClientProperty('notebookRole',roleBadge)
        def close=WorkspaceWindow.button('×'){page.requestClose()};close.margin=new Insets(0,5,0,5);close.accessibleContext.accessibleName='Close '+doc.title
        label.add(close);editors.setTabComponentAt(i,label)
        editors.selectedIndex=i;activate();page
    }
    void refreshTitles(){
        projectExplorer.refreshWorking()
        notebooks.eachWithIndex{page,i->
            if(i<editors.tabCount){String title=(page.sharedLink!=null?'Shared · ':'')+(page.kernel.evaluatingBlock?'● ':'')+page.document.title+(page.revision!=page.savedRevision?' *':'')
                editors.setTitleAt(i,title)
                def component=editors.getTabComponentAt(i)
                if(component instanceof JPanel){((JLabel)component.getComponent(0)).text=title;def badge=component.getClientProperty('notebookRole');if(badge)badge.text=NotebookRolePanel.badge(page.document)}
            }
        }
    }
    void activate(){
        projectExplorer.refreshWorking()
        WorkspaceWindow page=active()
        leftViews.setTitleAt(1,page?.cardBrowser?.total?'Fleet ('+page.cardBrowser.total+')':'Fleet')
        notebooks.each{it.setViewActive(it.is(page))}
        ((CardLayout)workspaceDeck.layout).show(workspaceDeck,page==null&&collaboration.session==null?'welcome':'workspace')
        closeTabButton.enabled=page!=null
        runAllButton.enabled=!runAll.running&&!notebooks.empty
        if(page==null){status.text='No notebooks open · create or open a notebook above';frame.title='AgentSpaces Groovy Notebooks'}
        [left,right,bottom].each{it.removeAll()}
        left.add(leftViews,BorderLayout.CENTER);right.add(rightViews,BorderLayout.CENTER);bottom.add(bottomViews,BorderLayout.CENTER)
        if(page==null){fleetDetails.removeAll();spaceDetails.removeAll();spaceDetails.add(new JLabel('Open a local notebook to inspect its application spaces.'),BorderLayout.NORTH)}
        if(page!=null){
            fleetDetails.removeAll();fleetDetails.add(page.explorerPanel,BorderLayout.CENTER)
            recipesDetails.removeAll();recipesDetails.add(page.workflowPalette,BorderLayout.CENTER)
            sharedFilesDetails.removeAll();sharedFilesDetails.add(page.sharedFilesPanel,BorderLayout.CENTER)
            left.add(leftViews,BorderLayout.CENTER)
            spaceDetails.removeAll();spaceDetails.add(page.toolsPanel,BorderLayout.CENTER)
            right.add(rightViews,BorderLayout.CENTER)
            notebookOutput.removeAll();notebookOutput.add(page.outputPanel,BorderLayout.CENTER)
            // Bind the visible status strip to this notebook without changing its script context.
            if(!runAll.running)status.text='Selected notebook: '+page.document.title+' · each tab owns its own peer session'
            frame.title=page.document.title+' - AgentSpaces Groovy Notebooks'
        }
        [left,right,bottom].each{it.revalidate();it.repaint()}
    }
    void flashTab(WorkspaceWindow page){
        int index=notebooks.indexOf(page);if(index<0)return
        def component=editors.getTabComponentAt(index)
        if(!(component instanceof JPanel))return
        Map prior=tabFlashes[page]
        prior?.timer?.stop()
        Map original=prior?:[component:component,color:component.background,opaque:component.opaque]
        component.opaque=true;component.background=NotebookTheme.MINT;component.repaint()
        def timer=new javax.swing.Timer(1200,{event->clearTabFlash(page)} as ActionListener);timer.repeats=false
        tabFlashes[page]=original+[timer:timer];timer.start()
    }
    void clearTabFlash(WorkspaceWindow page){
        Map flash=tabFlashes.remove(page);if(flash==null)return
        flash.timer.stop();flash.component.background=flash.color;flash.component.opaque=flash.opaque;flash.component.repaint()
    }
    void removeNotebook(WorkspaceWindow page){
        clearTabFlash(page)
        collaboration.editorClosed(page)
        int i=notebooks.indexOf(page)
        if(i>=0){notebooks.remove(i);editors.removeTabAt(i)}
        activate()
        if(closingAll)closeNext()
    }
    void showChat(){setPaneVisible('right',true);if(active()==null&&collaboration.session!=null)activate();rightViews.selectedIndex=2}
    void closeNext(){
        if(notebooks.empty){projectExplorer.close();collaboration.close();frame.dispose();return}
        if(!notebooks[0].requestClose())closingAll=false
    }
    void open(){
        def chooser=new JFileChooser(projectExplorer.directory.toFile())
        if(chooser.showOpenDialog(frame)!=JFileChooser.APPROVE_OPTION)return
        openPath(chooser.selectedFile.toPath())
    }
    void openPath(Path chosen){
        Path file=chosen.toAbsolutePath().normalize()
        if(file.fileName.toString()=='project.json'){projects.open(file);return}
        if(!NotebookFiles.notebook(file)){projectExplorer.views.open(file);return}
        Thread.ofVirtual().start{
            try{
                Map doc=NotebookFiles.open(file)
                Path recovery=WorkspaceStore.recovery(file)
                WorkspaceWindow.later{
                    if(Files.exists(recovery)&&JOptionPane.showConfirmDialog(frame,'Restore the recovery copy?','Recover notebook',JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION){
                        try{doc=new WorkspaceStore().load(recovery)}catch(Exception e){ConsoleLog.error('Notebook recovery failed',e);JOptionPane.showMessageDialog(frame,e.message);return}
                    }
                    addNotebook(doc,file)
                }
            }catch(Exception e){ConsoleLog.error('Notebook open failed',e);WorkspaceWindow.later{JOptionPane.showMessageDialog(frame,e.message)}}
        }
    }
    /** Noninteractive disposal for desktop fixtures; normal users close with recovery prompts. */
    void dispose(){
        runAll.close();new ArrayList(tabFlashes.keySet()).each{clearTabFlash(it)}
        notebooks.toList().each{page->page.timer.stop();page.layoutTimer.stop();page.recoveryTimer.stop();page.browseTimer.stop();page.objectForm?.dialog?.dispose();page.chartDialogs.toList().each{it.dispose()};page.observations?.close();page.kernel.close();OutputRouter.detach(page.sessionSink);page.frame.dispose();page.io.shutdownNow();page.persistence.shutdownNow()}
        notebooks.clear();projectExplorer.close();collaboration.close();frame.dispose()
    }
}
