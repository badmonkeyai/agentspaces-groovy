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
    final JPanel fleetDetails=new JPanel(new BorderLayout())
    final ProjectExplorer projectExplorer
    final JTabbedPane rightViews=new JTabbedPane()
    final JPanel spaceDetails=new JPanel(new BorderLayout())
    final CollaborationPanel collaboration
    JButton closeTabButton
    final List<WorkspaceWindow> notebooks=[]
    boolean closingAll=false

    NotebookWindow(Map doc=NotebookTemplates.tutorial(),Path file=null,Path config=null,Path project=null){
        frame.name='notebook-window-'+windowId
        projectExplorer=new ProjectExplorer(this,project?:ProjectDirectories.defaultDirectory(file))
        leftViews.addTab('Project',projectExplorer.panel);leftViews.addTab('Fleet / Recipes',fleetDetails)
        collaboration=new CollaborationPanel(this)
        rightViews.addTab('Space Details',spaceDetails);rightViews.addTab('Chat',collaboration.panel)
        def menu=new JPanel(new FlowLayout(FlowLayout.LEFT))
        menu.add(WorkspaceWindow.button('New window'){newWindow()})
        menu.add(WorkspaceWindow.button('New notebook'){addNotebook(WorkspaceStore.empty())})
        menu.add(WorkspaceWindow.button('Simple Groovy'){addNotebook(NotebookTemplates.simple())})
        menu.add(WorkspaceWindow.button('Getting started'){addNotebook(NotebookTemplates.tutorial())})
        menu.add(WorkspaceWindow.button('Readiness notebooks'){ReadinessNotebooks.openAll(this)})
        menu.add(WorkspaceWindow.button('Open notebook / script…'){open()})
        closeTabButton=WorkspaceWindow.button('Close tab'){active()?.requestClose()};menu.add(closeTabButton)
        left.minimumSize=new Dimension(210,150);editors.minimumSize=new Dimension(440,150);right.minimumSize=new Dimension(350,150)
        left.preferredSize=new Dimension(240,500);right.preferredSize=new Dimension(440,500);bottom.preferredSize=new Dimension(100,160)
        def center=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,left,editors);center.resizeWeight=0.15
        def main=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,center,right);main.resizeWeight=0.75
        def body=new JSplitPane(JSplitPane.VERTICAL_SPLIT,main,bottom);body.resizeWeight=0.82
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
        frame.addWindowListener(new WindowAdapter(){@Override void windowClosing(WindowEvent e){closingAll=true;closeNext()}})
        addNotebook(doc,file,config);frame.visible=true
        WorkspaceWindow.later{center.dividerLocation=240;main.dividerLocation=Math.max(720,frame.width-450);body.dividerLocation=Math.max(450,frame.height-210)}
    }
    NotebookWindow newWindow(){new NotebookWindow(NotebookTemplates.tutorial(),null,null,projectExplorer.directory)}
    WorkspaceWindow active(){int i=editors.selectedIndex;i>=0&&i<notebooks.size()?notebooks[i]:null}
    WorkspaceWindow addNotebook(Map doc,Path file=null,Path config=null){
        // Opening the same file again focuses it rather than creating a second identity owner.
        def existing=file==null?null:notebooks.find{it.file?.toAbsolutePath()?.normalize()==file.toAbsolutePath().normalize()}
        if(existing!=null){editors.selectedIndex=notebooks.indexOf(existing);return existing}
        def page=new WorkspaceWindow(doc,file,config,true,new IsolatedSession())
        page.notebookPanel.minimumSize=new Dimension(440,200)
        page.dialogParent=frame
        page.openNotebook={Map next,Path path->addNotebook(next,path)}
        page.notebookChanged={refreshTitles();collaboration.notebookChanged(page)}
        page.onClosed={removeNotebook(page)}
        page.footer.addPropertyChangeListener('text',{event->
            if(SwingUtilities.isEventDispatchThread()){if(active()?.is(page))status.text=page.footer.text;if(page.footer.text.startsWith('Saved '))projectExplorer.refresh()}
            else WorkspaceWindow.later{if(active()?.is(page))status.text=page.footer.text}
        } as java.beans.PropertyChangeListener)
        notebooks.add(page);editors.addTab(doc.title as String,page.notebookPanel)
        int i=notebooks.indexOf(page)
        def label=new JPanel(new FlowLayout(FlowLayout.LEFT,4,0));label.opaque=false
        def title=new JLabel(doc.title as String);label.add(title)
        def close=WorkspaceWindow.button('×'){page.requestClose()};close.margin=new Insets(0,5,0,5);close.accessibleContext.accessibleName='Close '+doc.title
        label.add(close);editors.setTabComponentAt(i,label)
        editors.selectedIndex=i;activate();page
    }
    void refreshTitles(){
        notebooks.eachWithIndex{page,i->
            if(i<editors.tabCount){String title=(page.sharedLink!=null?'Shared · ':'')+(page.kernel.evaluatingBlock?'● ':'')+page.document.title+(page.revision!=page.savedRevision?' *':'')
                editors.setTitleAt(i,title)
                def component=editors.getTabComponentAt(i)
                if(component instanceof JPanel)((JLabel)component.getComponent(0)).text=title
            }
        }
    }
    void activate(){
        WorkspaceWindow page=active()
        ((CardLayout)workspaceDeck.layout).show(workspaceDeck,page==null&&collaboration.session==null?'welcome':'workspace')
        closeTabButton.enabled=page!=null
        if(page==null){status.text='No notebooks open · create or open a notebook above';frame.title='AgentSpaces Groovy Notebooks'}
        [left,right,bottom].each{it.removeAll()}
        left.add(leftViews,BorderLayout.CENTER);right.add(rightViews,BorderLayout.CENTER)
        if(page==null){fleetDetails.removeAll();spaceDetails.removeAll();spaceDetails.add(new JLabel('Open a local notebook to inspect its application spaces.'),BorderLayout.NORTH)}
        if(page!=null){
            fleetDetails.removeAll();fleetDetails.add(page.explorerPanel,BorderLayout.CENTER)
            left.add(leftViews,BorderLayout.CENTER)
            spaceDetails.removeAll();spaceDetails.add(page.toolsPanel,BorderLayout.CENTER)
            right.add(rightViews,BorderLayout.CENTER)
            bottom.add(page.outputPanel,BorderLayout.CENTER)
            // Bind the visible status strip to this notebook without changing its script context.
            status.text='Selected notebook: '+page.document.title+' · each tab owns its own peer session'
            frame.title=page.document.title+' - AgentSpaces Groovy Notebooks'
        }
        [left,right,bottom].each{it.revalidate();it.repaint()}
    }
    void removeNotebook(WorkspaceWindow page){
        collaboration.editorClosed(page)
        int i=notebooks.indexOf(page)
        if(i>=0){notebooks.remove(i);editors.removeTabAt(i)}
        activate()
        if(closingAll)closeNext()
    }
    void showChat(){if(active()==null&&collaboration.session!=null)activate();rightViews.selectedIndex=1}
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
        notebooks.toList().each{page->page.timer.stop();page.recoveryTimer.stop();page.browseTimer.stop();page.objectForm?.dialog?.dispose();page.chartDialogs.toList().each{it.dispose()};page.observations?.close();page.kernel.close();OutputRouter.detach(page.sessionSink);page.frame.dispose();page.io.shutdownNow();page.persistence.shutdownNow()}
        notebooks.clear();projectExplorer.close();collaboration.close();frame.dispose()
    }
}
