/*
 * Copyright 2026 Bad Monkey, Inc.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may obtain a copy at https://www.apache.org/licenses/LICENSE-2.0
 */
package ai.badmonkey.agentspaces.groovy.console


import javax.swing.*
import javax.swing.event.*
import javax.swing.tree.*
import java.awt.*
import java.util.List
import java.awt.event.*
import java.nio.file.*
import java.util.concurrent.*
import java.util.function.Consumer

/** Swing is a view: runtime calls, compilation and persistence stay off the EDT. */
class WorkspaceWindow {
    static { NotebookTheme.install() }
    Path imageDirectory
    Closure imageRoot={imageDirectory}
    Path markdownBase(){file?.toAbsolutePath()?.parent?:(imageRoot.call() as Path)?:Path.of(System.getProperty('user.dir'))}
    final JFrame frame = new JFrame('AgentSpaces Groovy Console')
    final Object kernel
    final WorkspaceStore store = new WorkspaceStore()
    final ExecutorService io = Executors.newVirtualThreadPerTaskExecutor()
    final ExecutorService persistence = Executors.newSingleThreadExecutor(Thread.ofVirtual().name('console-persistence').factory())
    final Semaphore jobs = new Semaphore(8)
    final Map<String, Map> cards = [:]
    final Map<String, String> statuses = new ConcurrentHashMap<>()
    final Map<String, StringBuilder> output = new ConcurrentHashMap<>()
    final Set<String> dirtyOutput = ConcurrentHashMap.newKeySet()
    final Map<String, String> executedSources = new ConcurrentHashMap<>()
    final Set<String> clearedResults=ConcurrentHashMap.newKeySet()
    final Map<String,Long> resultEpochs=new ConcurrentHashMap<>()
    final Map<String,List<JDialog>> resultWindows=[:]
    String outputObjectsCell
    final ResultObjectTree outputObjects=new ResultObjectTree()
    final JPanel stack = new JPanel()
    final Set<String> dirtyLayout=new LinkedHashSet<>()
    final javax.swing.Timer layoutTimer=new javax.swing.Timer(60,{flushLayout()} as ActionListener)
    boolean allLayoutDirty=true, reconciling=false, viewActive=true
    long layoutMeasurements=0

    final JPanel notebookPanel = new JPanel(new BorderLayout())
    Closure onFailure={}
    JTabbedPane fleetViews
    FleetCardBrowser cardBrowser
    final JTextArea cardDetails=new JTextArea()
    CardDetailsView cardProperties
    JComponent cardDetailsPanel
    Map selectedCard
    Closure onDiscovery={}
    Closure onCardInspection={}
    NotebookRolePanel rolePanel
    PublicationPanel publicationPanel
    JPanel sharedFilesPanel
    WorkflowPalette workflowPalette
    JComponent explorerPanel
    JComponent toolsPanel
    JComponent outputPanel
    Window dialogParent
    Map sharedLink
    Closure openNotebook
    Closure notebookChanged
    Closure onReady
    final String dragToken=UUID.randomUUID().toString()
    final Deque<Map> deletedCells=new ArrayDeque<>()
    final JLabel runningCell=new JLabel('Idle')
    final JButton undoDeleteButton=button('Undo delete'){undoDelete()}
    final List<JDialog> chartDialogs=[]
    NotebookFindDialog findDialog
    PeerConfigDialog peerDialog
    String selectedBlock
    boolean notebookRunning=false
    boolean peerStarting=false
    final JButton runNotebookButton=button('▶ Run notebook') { runNotebook() }
    final JLabel notebookState=new JLabel('Ready')
    final JTextArea sendFeedback=new JTextArea(3,30)
    final JTextArea sendTarget=new JTextArea(2,30)
    JButton sendEntryButton
    String generatedPayload='',generatedType=''
    boolean sendBusy=false
    final JTable objects=new JTable()
    final JLabel browserStatus=new JLabel('Run the notebook, then select a space to see its objects.')
    final JTabbedPane browserTabs=new JTabbedPane()
    final javax.swing.Timer browseTimer
    List<Map> objectRows=[]
    Map lastReadTarget=[:]
    List<Map> discoveredSpaces=[]
    ObjectForm objectForm
    final JLabel banner = new JLabel('Offline. Open a workspace, choose configuration, then Start Session.')
    final JLabel footer = new JLabel('Scripts run with full local JVM permissions. Opening a file executes nothing.')
    JTextArea executionOutput
    final JTextArea diagnostics = textArea('Session diagnostics')
    final JTree tree = new JTree(new DefaultMutableTreeNode('Offline'))
    final JComboBox<String> group = new JComboBox<>()
    final JComboBox<String> space = new JComboBox<>()
    final JComboBox<String> type = new JComboBox<>()
    final JTextArea payload = textArea('Message JSON')
    final JTextField lease = new JTextField('60s', 8)
    final JTextField tags = new JTextField('{}')
    final JTextArea entries = textArea('Local entries and metadata')
    final JTextArea events = textArea('Observed application events')
    final EventHistoryPanel eventHistory=new EventHistoryPanel()
    Closure<JFileChooser> chooserFactory={Path directory->FileDialogs.chooser(directory)}
    final JTextField filter = new JTextField()
    final JCheckBox pause = new JCheckBox('Pause views')
    final Consumer<String> sessionSink = { String text -> append('__session__', text) } as Consumer<String>
    final javax.swing.Timer timer
    final javax.swing.Timer recoveryTimer
    Map document
    Path file
    Path explicitConfig
    volatile Object observations
    volatile boolean snapshotBusy = false
    volatile boolean browserBusy = false
    volatile boolean closing = false
    volatile long snapshotStarted = 0
    long lastBrowseRefresh = 0
    long lastRefresh = 0
    long lastRenew = 0
    long nextSnapshotAt = 0
    long snapshotBackoff = 1000
    long revision = 0
    long savedRevision = 0
    long recoveredRevision = -1
    long dirtySince = 0
    String treeFingerprint = ''
    List<String> knownTypes = []
    Closure onClosed

    WorkspaceWindow(Map doc = WorkspaceStore.empty(), Path file = null, Path config = null, boolean embedded = false, Object session = null, Path projectDirectory = null) {
        this.imageDirectory=projectDirectory
        this.kernel=session?:new SessionKernel()
        this.document = doc; this.file = file; this.explicitConfig = config
        dialogParent=frame
        OutputRouter.attach(sessionSink)
        [group,space,type].each { it.editable = true }
        group.accessibleContext.accessibleName='Target group'; space.accessibleContext.accessibleName='Target space'
        type.accessibleContext.accessibleName='Registered record type'
        lease.accessibleContext.accessibleName='Write lease'; tags.accessibleContext.accessibleName='String tags JSON'
        filter.accessibleContext.accessibleName='Event filter'
        layoutTimer.repeats=false
        stack.layout = new BoxLayout(stack,BoxLayout.Y_AXIS)
        stack.addComponentListener(new ComponentAdapter(){@Override void componentResized(ComponentEvent e){queueLayout()}})
        payload.text = ''
        entries.editable=false; events.editable=false; diagnostics.editable=false
        tree.accessibleContext.accessibleName='Fleet groups, peers, advertisements and spaces'
        tree.addTreeSelectionListener {
            def node = tree.lastSelectedPathComponent
            if (node instanceof DefaultMutableTreeNode && node.userObject instanceof Map) {
                Map target = node.userObject
                group.selectedItem = target.group
                if (target.space) space.selectedItem = target.space
                chooseBrowserType(target.group as String,target.space as String)
                if(target.type in kernel.schemas.names())type.selectedItem=target.type
                Map row=spaceDescription(target.group as String,target.space as String)
                entries.text=pretty(row)
                if(row.attached!=false){if(observations!=null && this.target(type) in kernel.schemas.names())browse();else browserStatus.text='Select or register a matching local record type to browse. Advertised hints are shown in Details / metadata.'}
                else browserStatus.text='Advertised space · right-click Create browsing notebook to attach a separate peer.'
            }
        }
        tree.addMouseListener(new MouseAdapter(){
            @Override void mousePressed(MouseEvent e){spacePopup(e)}
            @Override void mouseReleased(MouseEvent e){spacePopup(e)}
        })
        group.addActionListener { updateSpaces();updateSendTarget() }
        [space,type].each { combo -> combo.addActionListener { updateSendTarget();if(observations!=null)browseTimer?.restart() } }
        JPanel north = new JPanel(new BorderLayout())
        north.add(toolbar(),BorderLayout.NORTH); north.add(banner,BorderLayout.SOUTH)
        def left = new JScrollPane(tree); left.preferredSize=new Dimension(230,500)
        def explorer=new JPanel(new BorderLayout());explorer.add(left,BorderLayout.CENTER)
        workflowPalette=new WorkflowPalette({String id->insertWorkflow(id)})
        cardBrowser=new FleetCardBrowser({Map row,boolean reveal->showCard(row,reveal)})
        cardBrowser.addToCell={Map row->insertCard(row)}
        cardBrowser.openApp={Map row->openApplication(row)}
        fleetViews=new JTabbedPane();fleetViews.addTab('Cards',cardBrowser);fleetViews.addTab('Topology',left)
        explorer.removeAll();explorer.add(fleetViews,BorderLayout.CENTER)
        explorerPanel=explorer
        def center = new JScrollPane(stack); center.verticalScrollBar.unitIncrement=24
        notebookPanel.add(north,BorderLayout.NORTH);notebookPanel.add(center,BorderLayout.CENTER)
        def workspace = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,explorer,notebookPanel); workspace.resizeWeight=0.18
        def right = tools(); right.preferredSize=new Dimension(420,500);toolsPanel=right
        def main = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,workspace,right); main.resizeWeight=0.75
        def outputTabs=new JTabbedPane()
        def execution=textArea('Notebook execution output');execution.editable=false
        outputTabs.addTab('Execution output',new JScrollPane(execution));outputTabs.addTab('Session diagnostics',new JScrollPane(diagnostics));outputTabs.addTab('Objects',outputObjects)
        executionOutput=execution
        def diagnosticScroll=outputTabs; diagnosticScroll.preferredSize=new Dimension(100,160);outputPanel=diagnosticScroll
        def body = new JSplitPane(JSplitPane.VERTICAL_SPLIT,main,diagnosticScroll); body.resizeWeight=0.88
        frame.layout=new BorderLayout(); frame.add(body,BorderLayout.CENTER); frame.add(footer,BorderLayout.SOUTH)
        frame.setSize(1500,950); frame.minimumSize=new Dimension(1080,700); frame.setLocationByPlatform(true)
        frame.defaultCloseOperation=WindowConstants.DO_NOTHING_ON_CLOSE
        frame.addWindowListener(new WindowAdapter() { @Override void windowClosing(WindowEvent e) { requestClose() } })
        kernel.listeners.add({ Map event -> handleEvent(event) } as Consumer<Map>)
        rebuild()
        browseTimer=new javax.swing.Timer(350,{ if(observations!=null&&!pause.selected)browse() });browseTimer.repeats=false
        timer=new javax.swing.Timer(250,{ tick() }); timer.start()
        recoveryTimer=new javax.swing.Timer(1000,{ recoverIfNeeded() }); recoveryTimer.start()
        frame.visible=!embedded
    }

    static JTextArea textArea(String label) {
        def t = new JTextArea(); t.font=new Font(Font.MONOSPACED,Font.PLAIN,13)
        t.accessibleContext.accessibleName=label
        t
    }
    static JButton button(String label, Closure action) {
        def b = new JButton(label);NotebookTheme.button(b,label.startsWith('▶')); b.accessibleContext.accessibleName=(label=='↑'?'Move block up':label=='↓'?'Move block down':label); b.addActionListener { action.call() }; NotebookIcons.decorate(b,label); b
    }
    JPanel toolbar() {
        def rows = new JPanel(new GridLayout(0,1))
        def runs=new JPanel(new FlowLayout(FlowLayout.LEFT))
        runNotebookButton.font=runNotebookButton.font.deriveFont(Font.BOLD,14f)
        runNotebookButton.toolTipText='Start the configured peer and run every enabled code cell, including workers, in order'
        runs.add(runNotebookButton);runs.add(button('■ Interrupt'){kernel.interrupt()});
        def files=runs
        files.add(button('Save'){save(false)});files.add(button('Save as…'){save(true)})
        files.add(button('Configure peer…'){chooseConfig()});def exports=button('Export…'){}
        exports.addActionListener{def menu=new JPopupMenu();['HTML presentation':{exportHtml()},'Groovy script':{exportScript()}].each{label,action->def item=new JMenuItem(label);item.addActionListener{action.call()};menu.add(item)};menu.show(exports,0,exports.height)};files.add(exports)
        def publish=button('Publish…'){};publish.addActionListener{def menu=new JPopupMenu();def custom=new JMenu('Advanced paths');PublicationRecipes.ENTRIES.each{entry->def item=new JMenuItem(entry.title);item.addActionListener{insertWorkflow(entry.id)};if(entry.id in ['publish-agent','publish-app'])custom.add(item);else menu.add(item)};menu.addSeparator();menu.add(custom);menu.show(publish,0,publish.height)};files.add(publish)
        def advanced=new JPanel(new FlowLayout(FlowLayout.LEFT))
        advanced.add(button('Find / replace…'){findDialog=new NotebookFindDialog(this)});advanced.add(undoDeleteButton)
        def lifecycle=button('Worker tools…'){}
        lifecycle.addActionListener{def menu=new JPopupMenu();['Force stop worker':{forceStopWorker()},'Restart Peer':{restartPeer()},'Reset Context':{resetContext()}].each{label,action->def item=new JMenuItem(label);item.addActionListener{action.call()};menu.add(item)};menu.show(lifecycle,0,lifecycle.height)};advanced.add(lifecycle)
        if(document.layout.mode!='simple'){
            advanced.add(button('+ Code'){addBlock('code')});advanced.add(button('+ Markdown'){addBlock('markdown')})
        }
        advanced.add(notebookState);advanced.add(runningCell)
        rows.add(runs);rows.add(advanced)
        rolePanel=new NotebookRolePanel(this)
        def toolbar=new JPanel(new BorderLayout());toolbar.add(rolePanel,BorderLayout.NORTH);toolbar.add(rows,BorderLayout.CENTER);toolbar
    }
    JTabbedPane tools() {
        def tabs = new JTabbedPane()
        def target = new JPanel(new GridLayout(0,2,4,4))
        target.add(new JLabel('Group')); target.add(group); target.add(new JLabel('Space')); target.add(space)
        target.add(new JLabel('Local type')); target.add(type)
        def browserPanel = new JPanel(new BorderLayout(4,4))
        def browserTop=new JPanel(new BorderLayout(4,4))
        browserTop.add(target,BorderLayout.CENTER)
        def browserActions=new JPanel(new FlowLayout(FlowLayout.LEFT))
        browserActions.add(button('Refresh objects'){this.browse()});browserActions.add(button('Generate cell…'){spaceCellMenu().show(browserPanel,10,50)});browserActions.add(button('+ New object…'){newObject()})
        browserTop.add(browserActions,BorderLayout.SOUTH)
        browserPanel.add(browserTop,BorderLayout.NORTH)
        objects.accessibleContext.accessibleName='Objects in selected space'
        objects.autoResizeMode=JTable.AUTO_RESIZE_ALL_COLUMNS;objects.font=new Font(Font.SANS_SERIF,Font.PLAIN,13);objects.rowHeight=24;objects.intercellSpacing=new Dimension(10,4);objects.showVerticalLines=true;objects.gridColor=new Color(224,229,235);objects.selectionMode=ListSelectionModel.SINGLE_SELECTION
        objects.selectionModel.addListSelectionListener { e ->
            if(!e.valueIsAdjusting && objects.selectedRow>=0 && objects.selectedRow<objectRows.size())entries.text=pretty(objectRows[objects.convertRowIndexToModel(objects.selectedRow)])
        }
        objects.addMouseListener(new MouseAdapter(){
            @Override void mousePressed(MouseEvent e){objectPopup(e)}
            @Override void mouseReleased(MouseEvent e){objectPopup(e)}
        })
        browserTabs.addTab('Objects',new JScrollPane(objects));browserTabs.addTab('Details / metadata',new JScrollPane(entries))
        def browserBody=new JPanel(new BorderLayout());browserBody.add(browserStatus,BorderLayout.NORTH);browserBody.add(browserTabs,BorderLayout.CENTER)
        browserPanel.add(browserBody,BorderLayout.CENTER)
        def actions=new JPanel(new FlowLayout(FlowLayout.LEFT))
        actions.add(pause)
        browserPanel.add(actions,BorderLayout.SOUTH)
        tabs.addTab('Spaces',browserPanel)
        def compose=new JPanel(new BorderLayout(4,4))
        sendTarget.editable=false;sendTarget.lineWrap=true;sendTarget.wrapStyleWord=true;sendTarget.opaque=false
        sendTarget.accessibleContext.accessibleName='Send entry target'
        sendFeedback.editable=false;sendFeedback.lineWrap=true;sendFeedback.wrapStyleWord=true;sendFeedback.opaque=false
        sendFeedback.accessibleContext.accessibleName='Send entry status'
        compose.add(sendTarget,BorderLayout.NORTH)
        compose.add(new JScrollPane(payload),BorderLayout.CENTER)
        def sendOptions=new JPanel(new GridLayout(0,2,4,4))
        sendOptions.add(new JLabel('Write lease'));sendOptions.add(lease)
        sendOptions.add(new JLabel('Tags JSON'));sendOptions.add(tags)
        sendEntryButton=button('Preview / Send…') { send() };sendOptions.add(sendEntryButton)
        sendOptions.add(button('Use type fields') { useTypeFields() })
        sendOptions.add(button('Replay as draft') { lease.requestFocusInWindow(); footer.text='Draft retained. Send creates a new operation id; nothing resends automatically.' })
        def sendLower=new JPanel(new BorderLayout(4,4));sendLower.add(sendFeedback,BorderLayout.NORTH);sendLower.add(sendOptions,BorderLayout.CENTER)
        compose.add(sendLower,BorderLayout.SOUTH);tabs.addTab('Send entry',compose)
        updateSendTarget()
        publicationPanel=new PublicationPanel(this);tabs.addTab('Publications',publicationPanel)
        tabs.addTab('Events',eventHistory)
        def traffic = textArea('Transport counters');traffic.editable=false
        def trafficPanel=new JPanel(new BorderLayout());trafficPanel.add(new JScrollPane(traffic),BorderLayout.CENTER)
        trafficPanel.add(button('Refresh counters') { background { requireObservations(); def result=pretty(observations.traffic()); later { traffic.text=result } } },BorderLayout.SOUTH)
        tabs.addTab('Traffic',trafficPanel)
        def content=textArea('Content swarm diagnostics');content.editable=false
        def contentPanel=new JPanel(new BorderLayout());contentPanel.add(new JScrollPane(content),BorderLayout.CENTER)
        contentPanel.add(button('Refresh manifests / holders / quota') { background { requireObservations(); def result=pretty(observations.content());later { content.text=result } } },BorderLayout.SOUTH)
        sharedFilesPanel=new SharedFilesPanel(this,contentPanel)
        cardDetails.editable=false;cardDetails.font=new Font(Font.MONOSPACED,Font.PLAIN,12)
        cardDetailsPanel=new JPanel(new BorderLayout(4,4));cardProperties=new CardDetailsView(cardDetails);cardProperties.resolve={loadCardDetails()};cardDetailsPanel.add(cardProperties,BorderLayout.CENTER)
        def cardActions=new JPanel(new java.awt.GridLayout(1,2,4,0))
        cardActions.add(button('Browse bound space'){browseCard()})
        cardActions.add(button('Open application'){openApplication(selectedCard)})
        cardDetailsPanel.add(cardActions,BorderLayout.SOUTH)
        tabs.addTab('Card details',cardDetailsPanel)
        tabs
    }
    void rebuild() {
        Map<String,Map> previous=new LinkedHashMap<>(cards)
        boolean structural=previous.keySet().toList()!=document.blocks*.id||document.blocks.any{b->previous[b.id]?.kind!=b.kind||previous[b.id]?.mode!=document.layout.mode||(previous[b.id]?.language?:'groovy')!=(b.language?:'groovy')}
        if(!structural){document.blocks.each{syncCell(previous[it.id],it)};queueLayout();frame.title=document.title+' - AgentSpaces Groovy Console';return}
        Component focused=KeyboardFocusManager.currentKeyboardFocusManager.focusOwner
        boolean restore=focused!=null&&SwingUtilities.isDescendingFrom(focused,stack)
        cards.clear();stack.removeAll()
        if(document.layout.mode!='simple')stack.add(insertionBar(0))
        document.blocks.eachWithIndex { b, blockIndex ->
            Map retained=previous[b.id]
            if(retained?.block?.is(b)&&retained.kind==b.kind&&retained.mode==document.layout.mode&&(retained.language?:'groovy')==(b.language?:'groovy')){
                syncCell(retained,b);installDrop(retained.card,blockIndex);stack.add(retained.card);cards[b.id]=retained
                if(document.layout.mode!='simple')stack.add(insertionBar(blockIndex+1))
                return
            }
            def card=new JPanel(new BorderLayout(4,4)); card.background=NotebookTheme.CARD;card.border=BorderFactory.createCompoundBorder(BorderFactory.createEmptyBorder(8,12,8,12),BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(NotebookTheme.LINE),BorderFactory.createEmptyBorder(10,12,10,12)))
            def title = new JTextField(b.title,8);title.background=NotebookTheme.CARD;title.border=BorderFactory.createEmptyBorder(3,2,3,2);title.font=new Font(Font.SANS_SERIF,Font.BOLD,13);title.accessibleContext.accessibleName='Block title'
            changed(title.document) { b.title=title.text; dirty() }
            def enabled=new JCheckBox('Enabled',b.enabled);enabled.addActionListener { b.enabled=enabled.selected;dirty() }
            def state=new JLabel(statuses[b.id] ?: 'idle');state.font=new Font(Font.SANS_SERIF,Font.PLAIN,11);state.foreground=NotebookTheme.GREEN
            def heading=new JPanel(new BorderLayout());heading.background=NotebookTheme.CARD; def bar=new JPanel(new BorderLayout(6,0));bar.background=NotebookTheme.CARD
            def identityBar=new JPanel(new FlowLayout(FlowLayout.LEFT,4,2));identityBar.background=NotebookTheme.CARD
            def cellActions=new JPanel(new FlowLayout(FlowLayout.RIGHT,4,2));cellActions.background=NotebookTheme.CARD
            def ordinal=NotebookTheme.caption(String.format('%02d',blockIndex+1)+'  /  '+(b.kind=='code'?(b.language=='clojure'?'CLOJURE':'GROOVY'):b.kind.toUpperCase(Locale.ROOT)));identityBar.add(ordinal);if(document.layout.mode!='simple'){def drag=new JLabel('↕');drag.accessibleContext.accessibleName='Drag to reorder cell';drag.toolTipText='Drag this cell to an insertion bar';installDrag(drag,b.id as String);identityBar.add(drag)};bar.add(identityBar,BorderLayout.WEST);bar.add(title,BorderLayout.CENTER);bar.add(cellActions,BorderLayout.EAST)
            if (b.kind=='code') {
                def role=new JComboBox(['setup','action','worker','publish'] as String[]);role.selectedItem=b.role
                role.accessibleContext.accessibleName='Block role';role.addActionListener { b.role=role.selectedItem;dirty() };role.visible=false
            }
            def collapse=new JCheckBox('Collapse',document.layout.collapsed?.contains(b.id) ?: false)
            collapse.background=NotebookTheme.CARD;collapse.font=new Font(Font.SANS_SERIF,Font.PLAIN,11)
            heading.add(bar,BorderLayout.CENTER)
            def controls=new JPanel(new FlowLayout(FlowLayout.LEFT))
            controls.add(button('↑') { move(b,-1) });controls.add(button('↓') { move(b,1) })
            controls.add(button('Duplicate') { def copy=WorkspaceStore.JSON.readValue(WorkspaceStore.JSON.writeValueAsBytes(b),Map);copy.id=UUID.randomUUID().toString();document.blocks.add(document.blocks.indexOf(b)+1,copy);dirty();rebuild() })
            controls.add(button('Delete') {deleteBlock(b.id as String)})
            if(document.layout.mode!='simple'){
                def more=button('⋯'){}
                more.accessibleContext.accessibleName='Cell actions'
                more.addActionListener{
                    def popup=new JPopupMenu()
                    controls.components.findAll{it instanceof JButton}.each{original->
                        def item=new JMenuItem(original.accessibleContext.accessibleName)
                        item.addActionListener{original.doClick()};popup.add(item)
                    }
                    def enabledItem=new JCheckBoxMenuItem('Include when running notebook',b.enabled)
                    enabledItem.addActionListener{b.enabled=enabledItem.selected;enabled.selected=enabledItem.selected;dirty()};popup.addSeparator();popup.add(enabledItem)
                    if(b.kind=='code'){
                        def languages=new JMenu('Language')
                        ['groovy','clojure'].each{language->def item=new JRadioButtonMenuItem(language,(b.language?:'groovy')==language);item.addActionListener{b.language=language;dirty();rebuild()};languages.add(item)};popup.add(languages)
                        def roles=new JMenu('Cell role')
                        ['setup','action','worker','publish'].each{roleName->def item=new JRadioButtonMenuItem(roleName,b.role==roleName);item.addActionListener{b.role=roleName;dirty()};roles.add(item)}
                        popup.add(roles)
                    }
                    popup.show(more,0,more.height)
                }
                cellActions.add(more)
            }
            heading.addMouseListener(new MouseAdapter(){@Override void mousePressed(MouseEvent e){selectedBlock=b.id}})
            card.add(heading,BorderLayout.NORTH)
            def inner=new JPanel(new BorderLayout());inner.background=NotebookTheme.CARD
            Map view=[block:b, kind:b.kind, mode:document.layout.mode, language:b.language, card:card, state:state, title:title, enabled:enabled, collapse:collapse, inner:inner, heading:heading, sourceRevision:0, resultRevision:0]
            dirtyOutput.add(b.id)
            if (b.kind=='inspector') {
                def query=new JPanel(new GridLayout(0,2))
                view.inspectorFields=[:]
                ['group','space','type'].each { key ->
                    def field=new JTextField(b.query[key]);view.inspectorFields[key]=field;field.accessibleContext.accessibleName="Inspector $key"
                    field.addFocusListener(new FocusAdapter(){@Override void focusGained(FocusEvent e){selectedBlock=b.id}})
                    changed(field.document) { b.query[key]=field.text;dirty() };query.add(new JLabel(key));query.add(field)
                }
                def result=textArea('Saved inspector result');result.editable=false
                inner.add(query,BorderLayout.NORTH);inner.add(new JScrollPane(result),BorderLayout.CENTER)
                view.inspector=result;view.busy=false
            } else if (b.kind=='markdown') {
                def markdown=new JPanel(new CardLayout())
                def preview=MarkdownView.render(b.source,markdownBase())
                def edit=textArea('Markdown source');edit.text=b.source
                edit.addFocusListener(new FocusAdapter(){@Override void focusGained(FocusEvent e){selectedBlock=b.id}})
                preview.addMouseListener(new MouseAdapter(){@Override void mousePressed(MouseEvent e){selectedBlock=b.id}})
                changed(edit.document){if(!reconciling){b.source=edit.text;view.sourceRevision=(view.sourceRevision?:0)+1;dirty();queueLayout(b.id as String)}}
                markdown.add(new JScrollPane(preview),'preview');markdown.add(new JScrollPane(edit),'edit')
                def markdownTools=new JPanel(new FlowLayout(FlowLayout.LEFT))
                markdownTools.add(button('Edit Markdown'){((CardLayout)markdown.layout).show(markdown,'edit');edit.requestFocusInWindow()})
                markdownTools.add(button('Preview'){preview.text=MarkdownView.html(b.source,markdownBase());preview.caretPosition=0;view.measureKey=null;((CardLayout)markdown.layout).show(markdown,'preview');fitMarkdownCells()})
                markdownTools.components.toList().each{cellActions.add(it)};inner.add(markdown,BorderLayout.CENTER)
                view.markdown=preview;view.markdownEditor=edit;view.markdownDeck=markdown
            } else if (b.kind=='note') {
                def note=textArea('Workspace note');note.text=b.source
                note.addFocusListener(new FocusAdapter(){@Override void focusGained(FocusEvent e){selectedBlock=b.id}})
                changed(note.document) { if(!reconciling){b.source=note.text;view.sourceRevision=(view.sourceRevision?:0)+1;dirty();queueLayout(b.id as String)} };view.noteEditor=note;inner.add(new JScrollPane(note),BorderLayout.CENTER)
            } else {
                def editor=ConsoleAdapter.editor(b.source,b.language?:'groovy')
                changed(editor.textEditor.document) { if(!reconciling&&b.source!=ConsoleAdapter.text(editor)){b.source=ConsoleAdapter.text(editor);view.sourceRevision=(view.sourceRevision?:0)+1;dirty();queueLayout(b.id as String)} }
                def runBar=new JPanel(new FlowLayout(FlowLayout.LEFT,6,4));runBar.background=NotebookTheme.CARD
                runBar.add(button('▶ Run') { run(b,editor,false) })
                runBar.add(button('Selection') { run(b,editor,true) })
                runBar.add(button('Stop') { future(kernel.stopBlock(b.id)) })
                def toolsButton=button('Output…'){}
                toolsButton.addActionListener{
                    def popup=new JPopupMenu()
                    def inspect=new JMenuItem('Inspect last result');inspect.addActionListener{ConsoleAdapter.inspect(displayRun(b.id as String)?.result)};popup.add(inspect)
                    def clear=new JMenuItem('Clear this cell output');clear.addActionListener{clearCellOutput(b.id as String)};popup.add(clear)
                    popup.show(toolsButton,0,toolsButton.height)
                };runBar.add(toolsButton)
                if(document.layout.mode=='simple')inner.add(runBar,BorderLayout.NORTH)
                else runBar.components.toList().each{cellActions.add(it)}
                def out=new JTextPane();out.editable=false;out.font=new Font(Font.MONOSPACED,Font.PLAIN,13)
                out.accessibleContext.accessibleName='Cell result';out.background=NotebookTheme.CARD
                out.border=BorderFactory.createEmptyBorder(8,12,8,12)
                def results=new JTabbedPane();results.addTab('Result',new JScrollPane(out));view.resultTabs=results
                view.objects=new ResultObjectTree();results.addTab('Objects',view.objects)
                results.addChangeListener{view.resultRevision=(view.resultRevision?:0)+1;queueLayout(b.id as String)}
                if(displayRun(b.id as String)?.containsKey('result'))view.objects.setSnapshot(SnapshotValues.freeze(displayRun(b.id as String).result))
                installResultPopup(results,b.id as String)
                def content=new JPanel();content.layout=new BoxLayout(content,BoxLayout.Y_AXIS);content.background=NotebookTheme.CARD
                content.add(editor);content.add(results)
                inner.add(document.layout.mode=='simple'?editor:content,BorderLayout.CENTER)
                view.out=out;view.editor=editor;view.content=content
                if(editor instanceof ConsoleAdapter.SyntaxEditor)editor.textEditor.foldManager.addPropertyChangeListener{queueLayout(b.id as String)}
                ['control F','meta F'].each{key->editor.textEditor.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key),'findNotebook')}
                editor.textEditor.actionMap.put('findNotebook',new AbstractAction(){@Override void actionPerformed(ActionEvent e){findDialog=new NotebookFindDialog(WorkspaceWindow.this)}})
                editor.textEditor.addFocusListener(new FocusAdapter(){@Override void focusGained(FocusEvent e){selectedBlock=b.id}})
                ['shift ENTER'].each { key ->editor.textEditor.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key),'runNext')}
                editor.textEditor.actionMap.put('runNext',new AbstractAction(){@Override void actionPerformed(ActionEvent e){run(b,editor,false);focusNext(b)}})
                ['control ENTER','meta ENTER'].each { key ->
                    editor.textEditor.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key),'runBlock')
                }
                editor.textEditor.actionMap.put('runBlock',new AbstractAction() { @Override void actionPerformed(ActionEvent e) { run(b,editor,false) } })
            }
            cellActions.add(state);cellActions.add(collapse)
            collapse.addActionListener {
                inner.visible=!collapse.selected
                def ids=new LinkedHashSet(document.layout.collapsed ?: [])
                if(collapse.selected)ids.add(b.id);else ids.remove(b.id)
                document.layout.collapsed=ids.toList();dirty();queueLayout(b.id as String)
            }
            inner.visible=!collapse.selected
            card.add(inner,BorderLayout.CENTER);card.preferredSize=new Dimension(650,b.kind in ['note','markdown']?330:Math.max(240,Math.min(430,(b.source?:'').readLines().size()*19+160)));card.alignmentX=Component.LEFT_ALIGNMENT
            card.maximumSize=new Dimension(Integer.MAX_VALUE,b.kind in ['note','markdown']?520:480)
            if(document.layout.mode=='simple'){heading.visible=false;card.maximumSize=new Dimension(Integer.MAX_VALUE,Integer.MAX_VALUE);card.preferredSize=new Dimension(650,620)}
            NotebookScrolling.install(card)
            installDrop(card,blockIndex);stack.add(card);cards[b.id]=view
            if(NotebookCharts.isChart(displayRun(b.id as String)?.result))renderChart(b.id as String,displayRun(b.id as String).result as Map)
            if(document.layout.mode!='simple')stack.add(insertionBar(blockIndex+1))
        }
        stack.revalidate();stack.repaint();queueLayout();frame.title=document.title+' - AgentSpaces Groovy Console'
        if(restore&&SwingUtilities.isDescendingFrom(focused,stack))later{focused.requestFocusInWindow()}
        if(!reconciling)notebookChanged?.call()
    }
    void syncCell(Map view,Map b){
        view.block=b
        if(view.title.text!=b.title)view.title.text=b.title
        view.enabled.selected=b.enabled
        boolean collapsed=document.layout.collapsed?.contains(b.id)==true
        view.collapse.selected=collapsed;view.inner.visible=!collapsed
        def area=view.editor?.textEditor?:view.markdownEditor?:view.noteEditor
        if(area!=null&&area.text!=(b.source?:'')){
            ConsoleAdapter.patchText(area,b.source?:'');view.sourceRevision=(view.sourceRevision?:0)+1
            if(view.markdown!=null)view.markdown.text=MarkdownView.html(b.source?:'',markdownBase())
            queueLayout(b.id as String)
        }
        if(view.inspectorFields!=null)b.query.each{k,v->if(view.inspectorFields[k].text!=v)view.inspectorFields[k].text=v}
    }
    void reconcileDocument(Map next){
        Map old=document.blocks.collectEntries{[(it.id):it]}
        reconciling=true
        try{
            next.blocks=next.blocks.collect{incoming->
                Map retained=old[incoming.id]
                if(retained!=null&&retained.kind==incoming.kind){retained.clear();retained.putAll(incoming);return retained}
                incoming
            }
            document=next;rebuild()
        }finally{reconciling=false}
        dirty()
    }
    void queueLayout(String id=null){
        if(id==null)allLayoutDirty=true;else dirtyLayout.add(id)
        if(viewActive&&!layoutTimer.running)layoutTimer.start()
    }
    void fitMarkdownCells(){allLayoutDirty=true;flushLayout()}
    void fitCodeCells(){allLayoutDirty=true;flushLayout()}
    static boolean sizeView(JComponent component,int width,int height){
        if(component.preferredSize.width==width&&component.preferredSize.height==height)return false
        component.preferredSize=new Dimension(width,height);component.maximumSize=new Dimension(Integer.MAX_VALUE,height);true
    }
    void flushLayout(){
        if(document.layout.mode=='simple'||stack.width<200)return
        Set<String> ids=allLayoutDirty?new LinkedHashSet<>(cards.keySet()):new LinkedHashSet<>(dirtyLayout)
        allLayoutDirty=false;dirtyLayout.clear();boolean resized=false
        ids.each{id->
            Map v=cards[id];if(v==null)return
            int width=Math.max(240,stack.width-90)
            boolean collapsed=document.layout.collapsed?.contains(id)==true
            int hidden=v.editor instanceof ConsoleAdapter.SyntaxEditor?v.editor.textEditor.foldManager.hiddenLineCount:0
            List key=[width,v.sourceRevision?:0,v.resultRevision?:0,collapsed,hidden,v.editor?.textEditor?.font,v.resultTabs?.selectedIndex?:0]
            if(v.measureKey==key)return
            v.measureKey=key;layoutMeasurements++
            if(collapsed){resized=sizeView(v.card,650,(int)v.heading.preferredSize.height+38)||resized;return}
            int height
            if(v.editor!=null){
                def source=v.editor.textEditor
                int lines=Math.max(1,source.document.defaultRootElement.elementCount-hidden)
                int sourceHeight=Math.max(140,Math.min(1000,lines*source.getFontMetrics(source.font).height+40))
                sizeView(v.editor,width,sourceHeight)
                v.out.setSize(width,Short.MAX_VALUE)
                String selectedResult=v.resultTabs.getTitleAt(v.resultTabs.selectedIndex)
                int resultHeight=selectedResult=='Chart'?510:selectedResult=='Objects'?360:Math.max(90,Math.min(650,v.out.preferredSize.height+40))
                sizeView(v.resultTabs,width,resultHeight);height=sourceHeight+resultHeight+85
            }else if(v.markdown!=null){
                v.markdown.setSize(width,Short.MAX_VALUE);height=Math.max(250,Math.min(900,v.markdown.preferredSize.height+130))
            }else height=v.card.preferredSize.height
            resized=sizeView(v.card,650,height)||resized
        }
        if(resized)stack.revalidate()
    }
    void setViewActive(boolean active){
        if(viewActive==active)return
        viewActive=active;timer?.delay=active?250:1000
        if(active)queueLayout();else layoutTimer.stop()
    }
    void renewObservations(){
        if(observations==null||System.currentTimeMillis()-lastRenew<30000)return
        lastRenew=System.currentTimeMillis();def current=observations
        background{if(observations?.is(current))current.renew()}
    }
    void run(Map b, Object editor, boolean selected) {
        if(sharedLink!=null&&!sharedLink.runtimeReady){message('The notebook data spaces are still connecting. See the connection status below the editor.');return}
        String selection=selected?ConsoleAdapter.selection(editor):null
        if(selected && !selection){message('Select some source first');return}
        if(peerStarting){footer.text='Peer is starting; run this cell when it is ready.';return}
        Map snapshot=new LinkedHashMap(b);snapshot.notebookIdentity=NotebookPublications.context(copyDocument())
        int firstLine=selected?ConsoleAdapter.selectionLine(editor):1
        Closure execute={
            executedSources[snapshot.id]=snapshot.source
            future(kernel.evaluate(snapshot,selection,firstLine),{},snapshot.id as String)
        }
        if(kernel.runtime==null&&(explicitConfig!=null||document.session.configRef||document.layout.template=='orders'))startSession(execute)
        else execute.call()
    }
    JPanel insertionBar(int index) {
        def bar=new JPanel(new FlowLayout(FlowLayout.CENTER,6,2));bar.alignmentX=Component.LEFT_ALIGNMENT;bar.maximumSize=new Dimension(Integer.MAX_VALUE,34)
        installDrop(bar,index)
        bar.add(button('+ Code'){addBlock('code',index)});bar.add(button('+ Markdown'){addBlock('markdown',index)})
        bar
    }
    void focusNext(Map block){
        int next=document.blocks.indexOf(block)+1
        if(next>=document.blocks.size()&&document.layout.mode!='simple')addBlock('code',next)
        if(next<document.blocks.size()){
            Map targetBlock=document.blocks[next];selectedBlock=targetBlock.id
            def view=cards[targetBlock.id];view.card.scrollRectToVisible(new Rectangle(0,0,view.card.width,view.card.height))
            view.editor?.textEditor?.requestFocusInWindow()
        }
    }
    void addBlock(String kind, int index = -1) {
        if(document.layout.mode=='simple'){message('Simple Groovy uses one editor. Open a notebook for multiple cells.');return}
        if(document.blocks.size()>=200){message('Maximum 200 blocks');return}
        Map b=WorkspaceStore.block(kind,kind=='inspector'?'Local inspector':'Untitled '+kind)
        if(kind=='code'&&document.layout.language=='clojure')b.language='clojure'
        if(kind=='inspector') b.query=[group:target(group),space:target(space),type:target(type),limit:200]
        insertCell(b,index)
    }
    void insertCell(Map block,int index=-1){
        insertCells([block],index)
    }
    void insertCells(List<Map> blocks,int index=-1){
        if(document.blocks.size()+blocks.size()>200){message('Maximum 200 blocks; the recipe was not inserted.');return}
        Map block=blocks.find{it.kind=='code'}?:blocks.first()
        document.blocks.addAll(index<0?document.blocks.size():Math.min(index,document.blocks.size()),blocks)
        selectedBlock=block.id;dirty();rebuild()
        footer.text='Added '+block.title+'. Review the source, then run the cell.'
        revealInsertedCell(block.id as String)
    }
    void revealInsertedCell(String id){
        // Rebuilt cards have no bounds yet. Let Swing lay them out, including
        // Markdown height changes, before scrolling the new header into view.
        later{
            if(selectedBlock!=id||!cards[id])return
            def host=SwingUtilities.getWindowAncestor(stack)
            host?.validate();fitMarkdownCells();host?.validate()
            later{
                if(selectedBlock!=id||!cards[id])return
                Map view=cards[id]
                if(view.markdownDeck)((CardLayout)view.markdownDeck.layout).show(view.markdownDeck,'edit')
                def editor=view.editor?.textEditor?:view.markdownEditor?:view.noteEditor
                editor?.requestFocusInWindow()
                stack.revalidate();host?.validate()
                def viewport=SwingUtilities.getAncestorOfClass(JViewport,stack) as JViewport
                if(viewport!=null){
                    int top=Math.max(0,Math.min(view.card.y as int,stack.height-viewport.extentSize.height as int))
                    viewport.viewPosition=new Point(viewport.viewPosition.x as int,top)
                }
            }
        }
    }
    void addBeaconCell(){insertWorkflow('beacon')}
    void insertWorkflow(String id){
        if(document.layout.mode=='simple'){
            if(id.startsWith('clj-')){
                if(document.blocks[0].language!='clojure'){message('Open a Clojure file or block notebook for Clojure recipes.');return}
                Map recipe=ClojureRecipes.build(id,target(group)?:document.session.defaultGroup,target(space)?:document.layout.browser?.space,workflowPalette.outputSpace.text.trim()).last()
                def editorDocument=cards[document.blocks[0].id].editor.textEditor.document
                editorDocument.insertString(editorDocument.length,'\n;; '+recipe.title+'\n'+recipe.source,null);return
            }
            if(document.blocks[0].language=='clojure'){message('Use Clojure recipes here, or a block notebook for mixed languages.');return}
            if(!id.startsWith('groovy-')){message('Open a block notebook for AgentSpaces and Data recipes.');return}
            Map recipe=GroovyRecipes.build(id).last()
            Map block=document.blocks.first()
            def editorDocument=cards[block.id].editor.textEditor.document
            List lines=recipe.source.readLines()
            String imports=lines.findAll{it.trim().startsWith('import ')}.join('\n')
            String body=lines.findAll{!it.trim().startsWith('import ')}.join('\n')
            editorDocument.insertString(editorDocument.length,'\n// '+recipe.title+'\n'+imports+'\n({ ->\n'+body+'\n}).call()\n',null)
            selectedBlock=block.id;footer.text='Added '+recipe.title+' to the script. Run when ready.';revealInsertedCell(block.id as String);return
        }
        try{
            String g=target(group)?:document.session.defaultGroup?:document.layout.browser?.group
            String s=target(space)?:document.layout.browser?.space
            String output=workflowPalette.outputSpace.text.trim()
            if((id.startsWith('data-')||id.startsWith('clj-data-'))&&!output){
                List names=kernel.runtime!=null?kernel.runtime.context(g).group().spaceNames().toList():(document.layout.spaceTypes?.keySet()?.toList()?:[])
                output=names.find{it!=s}?:s
            }
            List<Map> inserted=id.startsWith('catalog-')?CatalogRecipes.build(id,g,markdownBase()):RecipeBook.build(id,g,s,output)
            if(id.startsWith('catalog-')&&document.publication==null)document.publication=[role:inserted.last().publication.kind,publishCell:inserted.last().id]
            if(id.startsWith('publish-')&&document.publication==null)document.publication=[role:id.substring('publish-'.length()),publishCell:inserted.last().id]
            insertCells(inserted)
        }catch(Exception e){message(e.message)}
    }
    void move(Map b,int delta) {
        int i=document.blocks.indexOf(b);int j=i+delta
        if(j>=0&&j<document.blocks.size())moveCell(b.id as String,delta>0?i+2:i-1)
    }
    void installDrag(JComponent handle,String id){
        handle.cursor=Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR)
        handle.transferHandler=new TransferHandler(){
            @Override int getSourceActions(JComponent component){TransferHandler.MOVE}
            @Override protected java.awt.datatransfer.Transferable createTransferable(JComponent component){new java.awt.datatransfer.StringSelection('agentspaces-cell:'+dragToken+':'+id)}
        }
        handle.addMouseMotionListener(new MouseMotionAdapter(){@Override void mouseDragged(MouseEvent e){handle.transferHandler.exportAsDrag(handle,e,TransferHandler.MOVE)}})
    }
    void installDrop(JComponent component,int index){
        component.transferHandler=new TransferHandler(){
            @Override boolean canImport(TransferHandler.TransferSupport support){support.isDrop()&&support.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.stringFlavor)}
            @Override boolean importData(TransferHandler.TransferSupport support){
                if(!canImport(support))return false
                String payload=support.transferable.getTransferData(java.awt.datatransfer.DataFlavor.stringFlavor)
                String prefix='agentspaces-cell:'+dragToken+':'
                if(!payload.startsWith(prefix))return false
                moveCell(payload.substring(prefix.length()),index);true
            }
        }
    }
    void moveCell(String id,int index){if(document.layout.mode=='simple')return;NotebookEdits.move(document,id,index);dirty();rebuild()}
    void deleteBlock(String id){
        if(document.layout.mode=='simple')return
        future(kernel.stopBlock(id)){
            int index=document.blocks.findIndexOf{it.id==id}
            if(index>=0){Map saved=WorkspaceStore.JSON.readValue(WorkspaceStore.JSON.writeValueAsBytes(document.blocks[index]),Map)
                deletedCells.addLast([index:index,block:saved]);while(deletedCells.size()>50)deletedCells.removeFirst()
                document.blocks.remove(index);dirty();rebuild()}
        }
    }
    void undoDelete(){
        if(deletedCells.empty)return
        if(document.blocks.size()>=200){message('Maximum 200 cells');return}
        Map deleted=deletedCells.removeLast()
        document.blocks.add(Math.min(deleted.index as int,document.blocks.size()),deleted.block)
        statuses[deleted.block.id]='idle';dirty();rebuild()
    }
    void selectMatch(Map hit){
        Map block=document.blocks.find{it.id==hit.block};if(block==null)return
        if(document.layout.collapsed?.contains(block.id)){document.layout.collapsed.remove(block.id);rebuild()}
        Map view=cards[block.id];def editor=view.editor?.textEditor?:view.markdownEditor?:view.noteEditor
        if(editor==null)return
        if(view.markdownDeck!=null)((CardLayout)view.markdownDeck.layout).show(view.markdownDeck,'edit')
        selectedBlock=block.id;view.card.scrollRectToVisible(new Rectangle(0,0,view.card.width,view.card.height))
        editor.requestFocusInWindow();editor.select(hit.start as int,hit.end as int)
    }
    void snippet(boolean write) {
        if(document.layout.mode=='simple'){message('Open a notebook to insert cells. In Simple Groovy, paste a snippet into the script editor.');return}
        try { insertCell(WorkspaceStore.block('code',write?'Write entry':'Read entries',write?SnippetFactory.write(target(group),target(space),target(type)):SnippetFactory.read(target(group),target(space),target(type)))) }
        catch(Exception e){message(e.message)}
    }
    void openDocument(Map doc,Path path){if(openNotebook!=null)openNotebook.call(doc,path);else new NotebookWindow(doc,path)}
    void runNotebook(){runNotebookAsync()}
    CompletableFuture runNotebookAsync(){
        def completion=new CompletableFuture()
        if(sharedLink!=null&&!sharedLink.runtimeReady){message('Connect the notebook’s data spaces before running cells.');return CompletableFuture.failedFuture(new IllegalStateException('Connect the notebook’s data spaces before running cells.'))}
        if(notebookRunning||peerStarting)return CompletableFuture.failedFuture(new IllegalStateException('Notebook is already running or starting'))
        Closure execute={
            notebookRunning=true;runNotebookButton.enabled=false;notebookState.text='Running…'
            kernel.runNotebook(document.blocks.collect{new LinkedHashMap(it)+[notebookIdentity:NotebookPublications.context(copyDocument())]}).whenComplete { value,error ->later{
                notebookRunning=false;runNotebookButton.enabled=true
                notebookState.text=error==null?'✓ Notebook complete':'Failed: '+rootCause(error).message
                if(error==null)completion.complete(value);else completion.completeExceptionally(error)
                if(error==null&&observations!=null){
                    def preferred=document.layout.browser
                    if(preferred){group.selectedItem=preferred.group;space.selectedItem=preferred.space;type.selectedItem=preferred.type}
                    browse()
                }
            }}
        }
        if(kernel.runtime==null&&(explicitConfig!=null||document.session.configRef||document.layout.template=='orders'))startSession(execute,{Throwable error->completion.completeExceptionally(error)})
        else execute.call()
        completion
    }
    void chooseBrowserType(String g,String s){
        String preferred=document.layout.spaceTypes?.get(s) ?: (document.layout.browser?.space==s?document.layout.browser?.type:null)
        if(!preferred)preferred=(spaceDescription(g,s).types?:[]).find{it in kernel.schemas.names()}
        if(preferred in kernel.schemas.names())type.selectedItem=preferred
        else if(kernel.schemas.names().size()==1)type.selectedItem=kernel.schemas.names()[0]
    }
    void renderEntries(Map read){
        if(read.group!=target(group)||read.space!=target(space)||read.type!=target(type))return
        Map nextTarget=[group:read.group,space:read.space,type:read.type]
        boolean unchanged=lastReadTarget==nextTarget&&objectRows==read.entries&&objects.columnCount>0
        lastReadTarget=nextTarget
        Object selectedId=objects.selectedRow>=0&&objects.selectedRow<objectRows.size()?objectRows[objects.convertRowIndexToModel(objects.selectedRow)].id:null
        objectRows=read.entries
        if(unchanged)return
        List<String> fields
        try{fields=kernel.schemas.resolve(read.type as String).recordComponents.collect{it.name}}
        catch(IllegalArgumentException stale){return} // a stopped/reset worker can invalidate a queued read
        List<String> columns=fields?:['Object']
        boolean newModel=!(objects.model instanceof SpaceTableModel)||(objects.model as SpaceTableModel).columns!=columns
        def model=newModel?new SpaceTableModel(columns):objects.model as SpaceTableModel
        model.update(objectRows.collect{it.id.toString()},objectRows.collect{row->fields?fields.collect{field->String.valueOf(recordField(row.value,field)).take(4096)}:[String.valueOf(row.value).take(4096)]})
        if(newModel){objects.model=model;objects.autoCreateRowSorter=true;(objects.rowSorter as javax.swing.table.TableRowSorter).sortsOnUpdates=true}
        if(selectedId){int row=objectRows.findIndexOf{it.id==selectedId};if(row>=0)objects.setRowSelectionInterval(row,row)}
        if(newModel)for(int col=0;col<objects.columnCount;col++)objects.columnModel.getColumn(col).preferredWidth=columns[col]=='name'?170:90
        browserStatus.text=objectRows?"${objectRows.size()} object(s) in ${read.group}/${read.space} · local view":"No ${read.type.tokenize('.').last()} objects in ${read.group}/${read.space}. Request/reply lanes may be empty. Choose a data space and its matching local type."
        entries.text=pretty(read)
    }
    void spacePopup(MouseEvent event){
        if(!event.popupTrigger)return
        def path=tree.getPathForLocation(event.x,event.y)
        if(path==null)return
        tree.selectionPath=path
        def value=((DefaultMutableTreeNode)path.lastPathComponent).userObject
        if(value instanceof CapabilityLabel){capabilityMenu(value).show(tree,event.x,event.y);return}
        if(!(value instanceof TargetLabel))return
        def popup=new JPopupMenu()
        Map row=spaceDescription(value.group as String,value.space as String)
        def read=new JMenuItem('Browse objects');read.enabled=row.attached!=false;read.addActionListener{this.browse()};popup.add(read)
        def notebook=new JMenuItem('Create browsing notebook…');notebook.addActionListener{createSpaceNotebook(row)};popup.add(notebook)
        def generate=new JMenu('Generate notebook cell');populateSpaceCells(generate);popup.add(generate)
        def add=new JMenuItem('New object…');add.enabled=row.attached!=false;add.addActionListener{newObject()};popup.add(add)
        popup.show(tree,event.x,event.y)
    }
    Map spaceDescription(String g,String s){
        discoveredSpaces.find{it.group==g&&it.space==s}?:[group:g,space:s,attached:true,types:[]]
    }
    JPopupMenu spaceCellMenu(Map tags=[:]){def menu=new JPopupMenu();populateSpaceCells(menu,tags);menu}
    void populateSpaceCells(def menu,Map tags=[:]){
        ['read':'Read entries','metadata':'Inspect entry metadata','summary':'Summarize entries','watch':'Watch changes','filter':'Read entries matching these tags'].each{op,label->
            def item=new JMenuItem(label)
            item.enabled=target(type) in kernel.schemas.names() && (op!='filter'||!tags.empty) && spaceDescription(target(group),target(space)).attached!=false
            item.addActionListener{insertSpaceCell(op as String,tags)};menu.add(item)
        }
        if(!(target(type) in kernel.schemas.names())){def hint=new JMenuItem('Register a local record type to generate cells');hint.enabled=false;menu.add(hint)}
    }
    void insertSpaceCell(String operation,Map tags=[:]){
        if(!(target(type) in kernel.schemas.names())){message('Register the matching local record type first.');return}
        if(document.layout.mode=='simple'){message('Open a notebook to insert cells.');return}
        try{insertCell(SpaceSnippets.cell(operation,target(group),target(space),target(type),tags));footer.text='Cell inserted. Review the source, then run it.'}
        catch(Exception error){message(error.message)}
    }
    void createSpaceNotebook(Map row){
        Path source=explicitConfig
        if(source==null&&file!=null&&document.session.configRef)source=WorkspaceStore.configPath(file,document.session.configRef as String)
        if(source==null){message('Configure this peer before creating a browsing notebook.');return}
        List<String> local=kernel.schemas.names()
        List<String> matching=(row.types?:[]).findAll{it in local}
        if(!matching&&target(type) in local)matching=[target(type)]
        List<Map> setup=document.blocks.findAll{it.kind=='code'&&it.role=='setup'}.collect{new LinkedHashMap(it)}
        Path config=source
        background{
            Map prepared=SpaceNotebooks.prepare(config,row,matching,setup,Files.createTempDirectory('browse-space-'))
            later{
                if(closing)return
                if(openNotebook!=null){def page=openNotebook.call(prepared.document,prepared.file);if(page instanceof WorkspaceWindow)page.startSession({page.fleetViews.selectedIndex=1})}
                else{def window=new NotebookWindow(prepared.document,prepared.file,prepared.config);window.active().startSession({window.active().fleetViews.selectedIndex=1})}
            }
        }
    }
    JPopupMenu capabilityMenu(CapabilityLabel capability){
        def menu=new JPopupMenu()
        if(capability.type=='aspace:cap/semantic-discovery'){
            def query=new JMenuItem('Insert semantic query code…')
            query.addActionListener{
                String text=JOptionPane.showInputDialog(dialogParent,'Find advertisements matching:','Semantic discovery',JOptionPane.QUESTION_MESSAGE)
                if(text!=null)insertCapability(capability,text)
            };menu.add(query)
        }
        def providers=new JMenuItem('Insert provider inspection code')
        providers.addActionListener{insertCapability(capability,null)};menu.add(providers)
        menu
    }
    void insertCard(Map row){
        String language=document.blocks.find{it.id==selectedBlock&&it.kind=='code'}?.language?:document.layout.language?:'groovy'
        Map block=CardSnippets.build(row,language)
        if(document.layout.mode=='simple'){
            def editor=cards.values().find{it.editor}?.editor?.textEditor
            if(editor!=null)editor.document.insertString(editor.document.length,'\n'+block.source,null)
        }else insertCell(block)
    }
    void insertCapability(CapabilityLabel capability,String query){
        if(document.layout.mode=='simple'){message('Open a notebook to insert a capability cell.');return}
        if(document.blocks.size()>=200){message('Maximum 200 blocks');return}
        Map block=WorkspaceStore.block('code',query==null?'Inspect '+capability.type:'Semantic discovery query',
                SnippetFactory.capability(capability.group,capability.type,query))
        insertCell(block)
        footer.text='Capability code inserted. Review it, then click Run in the cell. Queries use the group’s providers, not a pinned issuer.'
    }
    void objectPopup(MouseEvent event){
        if(!event.popupTrigger)return
        int row=objects.rowAtPoint(event.point)
        if(row>=0 && lastReadTarget!=[group:target(group),space:target(space),type:target(type)]){browserStatus.text='Refresh objects before generating a cell from this selection.';return}
        if(row>=0)objects.setRowSelectionInterval(row,row)
        def popup=new JPopupMenu()
        def add=new JMenuItem('New object…');add.addActionListener{newObject()};popup.add(add)
        if(row>=0){def copy=new JMenuItem('New object from these values…');copy.addActionListener{
            def original=objectRows[objects.convertRowIndexToModel(row)].value
            Map values=[:];kernel.schemas.resolve(lastReadTarget.type as String).recordComponents.each{c->values[c.name]=recordField(original,c.name)}
            newObject(values)
        };popup.add(copy)}
        Map tags=row>=0?(objectRows[objects.convertRowIndexToModel(row)].tags?:[:]):[:]
        def generate=new JMenu('Generate notebook cell');populateSpaceCells(generate,tags);popup.add(generate)
        popup.show(objects,event.x,event.y)
    }
    void newObject(Map initial=[:]){
        if(observations==null||kernel.schemas.names().empty){message('Run the notebook or its Types cell first. The form needs a running peer and a local record type.');return}
        String g=target(group),s=target(space)
        if(!g||!s){message('Select a space in the left menu first.');return}
        long generation=kernel.generation
        objectForm=new ObjectForm(dialogParent,kernel.schemas,g,s,target(type),initial,{String t,String json,String duration,Closure success,Closure failure->
            submitObject(g,s,t,json,duration,'{}',generation).whenComplete{result,error->later{
                if(error!=null)failure.call(rootCause(error))
                else {success.call();group.selectedItem=g;space.selectedItem=s;type.selectedItem=t;browse();footer.text='Object accepted locally; remote delivery is a separate observation.'}
            }}
        })
        objectForm.generationCheck={kernel.generation==generation && !kernel.closed}
    }
    /**
     * Why the space browser cannot read yet, or null when a group, a space, and a registered type are all chosen.
     * Refilling the group and space lists fires the browse timer with an empty selection while a notebook joins;
     * with a type already chosen (a harness group registers its records at start), an empty group or space must
     * stop here rather than reach the observation adapter as a read of group '' or space ''.
     */
    static String browseRefusal(String g,String s,String t,Collection<String> types){
        if(!g||!s)return 'Select a group and a space to browse objects.'
        if(!t||!(t in types))return 'Run the Types cell and select a local record type to browse objects.'
        null
    }
    void browse() {
        if(observations==null){browserStatus.text='Run the notebook or start a session to browse objects.';return}
        String refusal=browseRefusal(target(group),target(space),target(type),kernel.schemas.names())
        if(refusal){browserStatus.text=refusal;return}
        if(spaceDescription(target(group),target(space)).attached==false){browserStatus.text='Advertised space · create a browsing notebook to attach.';return}
        if(browserBusy)return
        String g=target(group),s=target(space),t=target(type)
        long browserGeneration=kernel.generation
        browserBusy=true
        def active=observations
        boolean scheduled=background {
            try {
                if(active==null)throw new IllegalStateException('Start Session first')
                def c=kernel.schemas.resolve(t)
                active.watch(g,s,c)
                Map read=active.read(g,s,c)
                later { if(!kernel.closed&&kernel.generation==browserGeneration&&observations != null && observations.is(active))renderEntries(read) }
            } finally { browserBusy=false }
        }
        if(!scheduled)browserBusy=false
    }
    void sendStatus(String text,boolean error=false){
        sendFeedback.foreground=error?new Color(0xb33c30):NotebookTheme.MUTED
        sendFeedback.text=text;footer.text=text
    }
    void updateSendTarget(){
        String t=target(type)
        sendTarget.text='Target: '+target(group)+' / '+target(space)+'\nLocal type: '+t
        if(!(t in kernel.schemas.names())){sendFeedback.text='Run the setup/types cell, then choose a local record type in Spaces.';return}
        List names=kernel.schemas.resolve(t).recordComponents*.name
        if(!payload.text.trim()||payload.text==generatedPayload){
            try{generatedPayload=ComposerDrafts.example(kernel.schemas,t);generatedType=t;payload.text=generatedPayload;sendFeedback.text='Fill in these fields: '+names.join(', ')}
            catch(IllegalArgumentException e){sendFeedback.text=e.message}
        }else if(generatedType!=t)sendFeedback.text='Payload retained. '+t+' expects '+names.join(', ')+'. Use type fields to replace it.'
    }
    void useTypeFields(){
        try{
            String next=ComposerDrafts.example(kernel.schemas,target(type))
            if(payload.text.trim()&&payload.text!=generatedPayload&&JOptionPane.showConfirmDialog(dialogParent,'Replace the edited JSON with fields for the selected type?','Replace payload',JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return
            generatedPayload=next;generatedType=target(type);payload.text=next
            sendStatus('Matching draft ready. Fill in values, then Preview / Send.')
        }catch(Exception e){sendStatus('Not sent: '+(e.message?:e.toString()),true)}
    }
    void send() {
        if(sendBusy)return
        String g=target(group),s=target(space),t=target(type),json=payload.text,l=lease.text,tag=tags.text
        long generation=kernel.generation
        sendBusy=true;sendEntryButton.enabled=false;sendStatus('Validating entry…')
        boolean scheduled=background {
            try{
                requireObservations()
                if(!g||!s||!t)throw new IllegalArgumentException('Choose group, space and local type in Spaces first')
                Map draft=kernel instanceof IsolatedSession?kernel.draft(g,s,t,json,l,tag):new MessageWorkbench(kernel,observations).draft(g,s,t,json,l,tag)
                String preview="Group: $g\nSpace: $s\nType: $t\nWrite lease: $l\nTags: $tag\n\n$json\n\nConfirm one explicit write. Remote completion is observed separately."
                later{
                    if(kernel.generation!=generation||target(group)!=g||target(space)!=s||target(type)!=t||payload.text!=json||lease.text!=l||tags.text!=tag){
                        sendBusy=false;sendEntryButton.enabled=true;sendStatus('Not sent: target, payload or context changed. Preview the draft again.',true);return
                    }
                    if(JOptionPane.showConfirmDialog(dialogParent,preview.take(8000),'Send entry',JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION){sendBusy=false;sendEntryButton.enabled=true;sendStatus('Send cancelled. Draft retained.');return}
                    def result=kernel instanceof IsolatedSession?kernel.send(draft):kernel.operation{observations.watch(g,s,kernel.schemas.resolve(t));new MessageWorkbench(kernel,observations).submit(draft)}
                    result.whenComplete{value,error->later{
                        sendBusy=false;sendEntryButton.enabled=true
                        if(error!=null){ConsoleLog.error('Entry submission failed',error);sendStatus('Send failed: '+rootCause(error).message+' Check Events before retrying; no automatic resend occurred.',true)}
                        else{sendStatus('Locally accepted · operation '+value.operationId+'. Remote completion is a separate observation.');if(observations!=null&&target(group)==g&&target(space)==s&&target(type)==t)browse()}
                    }}
                }
            }catch(Exception e){
                later{sendBusy=false;sendEntryButton.enabled=true;sendStatus('Not sent: '+(rootCause(e).message?:e.toString()).take(1000),true)}
            }
        }
        if(!scheduled){sendBusy=false;sendEntryButton.enabled=true;sendStatus('Not sent: workspace tools are busy. Try Preview again.',true)}
    }
    void startSession(Closure after = {},Closure failed={Throwable ignored->}) {
        if(sharedLink!=null&&explicitConfig==null){message('Notebook connection metadata has not arrived yet.');failed.call(new IllegalStateException('Notebook connection metadata has not arrived yet.'));return}
        if(kernel.runtime!=null){after.call();return}
        if(peerStarting){failed.call(new IllegalStateException('Peer is already starting'));return}
        Path cfg=explicitConfig
        if(cfg==null) {
            try { if(file!=null && document.session.configRef)cfg=WorkspaceStore.configPath(file,document.session.configRef as String) }
            catch(Exception e){message(e.message)}
        }
        if(cfg==null && document.layout.template=='orders'){cfg=NotebookTemplates.localConfiguration();explicitConfig=cfg}
        if(cfg==null){chooseYamlConfig();cfg=explicitConfig}
        if(cfg==null){failed.call(new IllegalStateException('Choose a peer configuration before running this notebook'));return}
        peerStarting=true;runNotebookButton.enabled=false;notebookState.text='Starting peer…'
        def startup=kernel.start(cfg,document.session.defaultGroup as String)
        startup.whenComplete{v,e->if(e!=null)later{peerStarting=false;runNotebookButton.enabled=true;notebookState.text='Peer startup failed: '+rootCause(e).message;failed.call(rootCause(e));if(sharedLink!=null){sharedLink.connecting=false;sharedLink.runtimeReady=false;sharedLink.connectionStatus.text=notebookState.text}}}
        future(startup) {
            control {
                def adapter=kernel instanceof IsolatedSession?new RemoteObservation(kernel):new ObservationAdapter(kernel.runtime)
                observations=adapter
                later { banner.text=kernel.runtime==null?'Stopped':"Peer ${kernel.runtime.identity().peerId().value()} | ${kernel.runtime.properties().bind} | ${kernel.runtime.spaces().groupNames()}";peerStarting=false;runNotebookButton.enabled=true;notebookState.text='Peer ready';if(sharedLink!=null)sharedLink.runtimeReady=true;after.call();onReady?.call() }
            }
        }
    }
    void restartPeer() {
        if(!(kernel instanceof IsolatedSession)&&(kernel.unresponsive||kernel.cleanupFailed)){message('This local test session needs process relaunch. Production notebook tabs use isolated workers.');return}
        def old=observations;observations=null
        control { old?.close();later { future(kernel.stopPeer()) {statuses.clear();executedSources.clear();notebookRunning=false;startSession()} } }
    }
    void resetContext() {
        def old=observations;observations=null
        control {
            old?.close()
            later { future(kernel.reset()) {
                statuses.clear();executedSources.clear()
                if(kernel.runtime!=null)control { observations=kernel instanceof IsolatedSession?new RemoteObservation(kernel):new ObservationAdapter(kernel.runtime) }
                footer.text='New compiler generation. Rerun types, then dependent blocks. Peer remains running.'
            } }
        }
    }
    static Object recordField(Object value,String name){value instanceof Map?value[name]:value."$name"()}
    CompletableFuture submitObject(String g,String s,String t,String json,String lease,String tags,long generation){
        if(kernel.generation!=generation)return CompletableFuture.failedFuture(new IllegalStateException('Context changed. Reopen the form.'))
        if(kernel instanceof IsolatedSession)return kernel.send(kernel.draft(g,s,t,json,lease,tags))
        kernel.operation{
            def composer=new MessageWorkbench(kernel,observations);observations.watch(g,s,kernel.schemas.resolve(t))
            composer.submit(composer.draft(g,s,t,json,lease,tags))
        }
    }
    void forceStopWorker(){
        if(!(kernel instanceof IsolatedSession)){kernel.interrupt();return}
        observations=null
        control{kernel.terminate();later{peerStarting=false;notebookRunning=false;runNotebookButton.enabled=true;notebookState.text='Worker stopped · source preserved';banner.text='Stopped. Run notebook to start a fresh worker.';statuses.clear();executedSources.clear()}}
    }
    void chooseConfig(){
        try{
        Path current=explicitConfig
        if(current==null&&file!=null&&document.session.configRef){try{current=WorkspaceStore.configPath(file,document.session.configRef as String)}catch(Exception ignored){}}
        Map initial=current==null&&document.layout.template=='orders'?PeerConfiguration.load(NotebookTemplates.localConfiguration()):null
        peerDialog=new PeerConfigDialog(dialogParent,current,file,chooserFactory,{Path path,String defaultGroup,boolean restart->
            explicitConfig=path;document.session.defaultGroup=defaultGroup
            document.session.configRef=file!=null&&path.startsWith(file.toAbsolutePath().parent)?file.toAbsolutePath().parent.relativize(path).toString():path.toString()
            document.layout.remove('template')
            dirty();footer.text='Configuration saved: '+path+(kernel.runtime!=null?' · restart peer to apply':' · Run notebook to start')
            if(restart)restartPeer()
        },initial);if(document.session.defaultGroup)peerDialog.defaultGroup.selectedItem=document.session.defaultGroup
        }catch(Exception e){message('Could not open peer configuration: '+rootCause(e).message)}
    }
    void chooseYamlConfig() {
        def chooser=chooserFactory.call(file?.toAbsolutePath()?.parent);chooser.dialogTitle='Choose AgentSpaces peer configuration';chooser.fileFilter=new javax.swing.filechooser.FileNameExtensionFilter('Peer configuration (*.yaml, *.yml)','yaml','yml')
        if(chooser.showOpenDialog(dialogParent)==JFileChooser.APPROVE_OPTION){
            explicitConfig=chooser.selectedFile.toPath().toAbsolutePath()
            if(file!=null && explicitConfig.startsWith(file.toAbsolutePath().parent))document.session.configRef=file.toAbsolutePath().parent.relativize(explicitConfig).toString()
            else document.session.configRef=explicitConfig.toString()
            document.layout.remove('template')
            dirty();footer.text="Configuration: $explicitConfig. Start Session performs the join."
        }
    }
    void openWorkspace() {
        def chooser=chooserFactory.call(file?.toAbsolutePath()?.parent)
        if(chooser.showOpenDialog(dialogParent)!=JFileChooser.APPROVE_OPTION)return
        Path chosen=chooser.selectedFile.toPath()
        background {
            Map loaded=store.load(chosen)
            later {
                if(Files.exists(WorkspaceStore.recovery(chosen)) && JOptionPane.showConfirmDialog(dialogParent,'A recovery copy exists. Open it instead?','Recover edits',JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION)
                    background {Map recovered=store.load(WorkspaceStore.recovery(chosen));later{openDocument(recovered,chosen)}}
                else openDocument(loaded,chosen)
            }
        }
    }
    void save(boolean choose) {
        if(file==null||choose){
            def chooser=chooserFactory.call(file?.toAbsolutePath()?.parent);chooser.selectedFile=file?.toFile()?:new File(document.layout.mode=='simple'?(document.blocks[0].language=='clojure'?'script.clj':'script.groovy'):'workspace.agconsole.json')
            if(chooser.showSaveDialog(dialogParent)!=JFileChooser.APPROVE_OPTION)return
            Path next=chooser.selectedFile.toPath().toAbsolutePath()
            if(Files.exists(next)&&next!=file&&JOptionPane.showConfirmDialog(dialogParent,'Replace existing workspace?','Save',JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return
            file=next
        }
        Map snapshot=copyDocument();long version=revision;Path destination=file
        persist {if((destination.fileName.toString().endsWith('.groovy')||destination.fileName.toString().endsWith('.clj'))&&snapshot.layout.mode=='simple')store.saveText(destination,snapshot.blocks[0].source as String);else store.save(destination,snapshot);Files.deleteIfExists(WorkspaceStore.recovery(destination));later{savedRevision=version;notebookChanged?.call();footer.text="Saved $destination"}}
    }
    Map displayForExport(){
        Map buffers=[:]
        output.each{id,buffer->synchronized(buffer){buffers[id]=buffer.toString()}}
        Map runs=[:]
        kernel.runs.each{id,run->
            Map copy=[:];['id','state','generation','source','sourceHash','started','finished'].each{k->if(run.containsKey(k))copy[k]=run[k]}
            if(!clearedResults.contains(id)&&run.containsKey('result'))copy.result=run.result
            if(!clearedResults.contains(id)&&run.error){def text=new StringWriter();run.error.printStackTrace(new PrintWriter(text));copy.error=text.toString()}
            runs[id]=copy
        }
        [outputs:buffers,runs:runs,statuses:new LinkedHashMap(statuses),
         inspectors:cards.findAll{id,view->view.inspector!=null}.collectEntries{id,view->[(id):view.inspector.text]},
         selectedCell:selectedBlock,browser:new LinkedHashMap(lastReadTarget),notebookState:notebookState.text,
         eventsFilter:eventHistory.filter.text,followEvents:eventHistory.follow.selected]
    }
    Map captureHtmlState(Map doc,Map display){
        display.runs.each{id,run->if(run.containsKey('result'))run.result=SnapshotValues.freeze(run.result)}
        Map captured=kernel instanceof IsolatedSession?kernel.capture(doc,display):NotebookSnapshot.capture(doc,display,kernel,observations)
        captured.markdownBase=markdownBase().toString()
        captured
    }
    void writeHtml(Path destination,Map doc,Map display){
        Map snapshot=captureHtmlState(doc,display)
        String html=new NotebookHtmlExporter().export(snapshot)
        // A sibling temporary file keeps a failed export from replacing an earlier presentation.
        Path target=destination.toAbsolutePath();Path temporary=Files.createTempFile(target.parent,'.notebook-html-', '.tmp')
        try{
            Files.writeString(temporary,html)
            try{Files.move(temporary,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)}
            catch(AtomicMoveNotSupportedException ignored){Files.move(temporary,target,StandardCopyOption.REPLACE_EXISTING)}
        }finally{Files.deleteIfExists(temporary)}
    }
    void exportHtml(){
        def chooser=chooserFactory.call(file?.toAbsolutePath()?.parent)
        chooser.dialogTitle='Export notebook and current local state as HTML'
        chooser.selectedFile=new File(document.title.replaceAll('[^a-zA-Z0-9_-]+','-')+'.html')
        chooser.fileFilter=new javax.swing.filechooser.FileNameExtensionFilter('HTML notebook presentation','html')
        if(chooser.showSaveDialog(dialogParent)!=JFileChooser.APPROVE_OPTION)return
        Path destination=chooser.selectedFile.toPath()
        if(!destination.fileName.toString().toLowerCase(Locale.ROOT).endsWith('.html'))destination=destination.resolveSibling(destination.fileName.toString()+'.html')
        if(Files.exists(destination)&&JOptionPane.showConfirmDialog(dialogParent,'Replace this HTML presentation?','Export HTML',JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return
        Map doc=copyDocument(),display=displayForExport();Path target=destination
        footer.text='Capturing notebook output and local peer state…'
        background{writeHtml(target,doc,display);later{footer.text='Exported HTML presentation: '+target}}
    }
    void exportScript() {
        def chooser=chooserFactory.call(file?.toAbsolutePath()?.parent);chooser.selectedFile=new File('application.groovy')
        if(chooser.showSaveDialog(dialogParent)!=JFileChooser.APPROVE_OPTION)return
        Path dest=chooser.selectedFile.toPath()
        if((Files.exists(dest)||Files.exists(dest.resolveSibling(dest.fileName.toString()+'.run.txt')))&&JOptionPane.showConfirmDialog(dialogParent,'Replace existing script?','Export',JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return
        boolean worker=JOptionPane.showConfirmDialog(dialogParent,'Keep the peer running after the blocks finish?','Worker export',JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION
        Map snapshot=copyDocument()
        background {
            Map result=new ScriptExporter().export(snapshot,worker)
            Files.writeString(dest,result.source as String)
            Files.writeString(dest.resolveSibling(dest.fileName.toString()+'.run.txt'),result.recipe as String)
            later{footer.text="Exported $dest and launch recipe"}
        }
    }
    void recoverIfNeeded() {
        if(closing||revision==savedRevision||revision==recoveredRevision||System.currentTimeMillis()-dirtySince<5000)return
        long version=revision;Map snapshot=copyDocument();Path dest=recoveryPath()
        recoveredRevision=version
        persist { store.save(dest,snapshot) }
    }
    Path recoveryPath() {
        file!=null?WorkspaceStore.recovery(file):Path.of(System.getProperty('user.home'),'.agentspaces-groovy-console','recovery',document.id+(sharedLink!=null?'-shared-'+dragToken:'')+'.agconsole.json')
    }
    boolean requestClose() {
        if(closing)return false
        if(sharedLink!=null&&!sharedLink.pending&&!sharedLink.conflict&&CollaborationSession.documentHash(copyDocument())==sharedLink.baseHash)savedRevision=revision
        if(revision!=savedRevision&&JOptionPane.showConfirmDialog(dialogParent,'Close and keep a recovery copy of unsaved edits?','Close workspace',JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return false
        closing=true;timer.stop();layoutTimer.stop();recoveryTimer.stop();browseTimer.stop()
        Map snapshot=copyDocument();Path recovery=recoveryPath()
        persist {
            if(revision!=savedRevision)store.save(recovery,snapshot)
            observations?.close();kernel.close();OutputRouter.detach(sessionSink)
            later{objectForm?.dialog?.dispose();findDialog?.dialog?.dispose();peerDialog?.dialog?.dispose();chartDialogs.toList().each{it.dispose()}}
            later{frame.dispose();io.shutdown();persistence.shutdown();onClosed?.call()}
        }
        true
    }
    private void tick() {
        renewObservations()
        if(!viewActive)return
        undoDeleteButton.enabled=!deletedCells.empty
        String executing=kernel.evaluatingBlock
        Map current=executing?document.blocks.find{it.id==executing}:null
        runningCell.text=current?(kernel.unresponsive?'Not responding: '+current.title+' · Force stop worker':'Executing: '+current.title):'Idle · '+statuses.values().count{it=='active'}+' active cell(s)'
        runningCell.foreground=current?NotebookTheme.GREEN:NotebookTheme.MUTED
        def executionBuffer=output['__execution__']
        if(executionBuffer!=null&&dirtyOutput.remove('__execution__')){String text;synchronized(executionBuffer){text=executionBuffer.toString()};updateOutput(executionOutput,text,true)}
        def sessionBuffer=output['__session__']
        if(sessionBuffer!=null&&dirtyOutput.remove('__session__')){String text;synchronized(sessionBuffer){text=sessionBuffer.toString()};updateOutput(diagnostics,text,false)}
        boolean changedTypes=document.blocks.any { candidate -> kernel.declarations.containsKey(candidate.id) && kernel.declarations[candidate.id]!=candidate.source }
        cards.each { id,v ->
            String state=statuses[id]?:'idle'
            if(executedSources.containsKey(id)&&executedSources[id]!=v.block.source)state+=' · edited since run'
            if(changedTypes && v.block.kind=='code')state+=' · types changed; reset required'
            if(state=='failed'&&kernel.scopes[id]?.size()>0)state+=' · previous worker active'
            v.card.background=id==kernel.evaluatingBlock?NotebookTheme.LAVENDER:NotebookTheme.CARD
            v.state.text=state.replace(' · edited since run',' · edited').replace(' · types changed; reset required',' · reset needed');v.state.toolTipText=state
            if(v.out!=null&&dirtyOutput.remove(id)){String text;def buffer=output[id];if(buffer==null)text='';else synchronized(buffer){text=buffer.toString()};if(v.out.text!=text){updateOutput(v.out,text,false);v.resultRevision=(v.resultRevision?:0)+1;queueLayout(id as String)}}
        }
        rolePanel.refresh()
        publicationPanel.refresh()
        List<String> names=kernel.schemas.names()
        if(names!=knownTypes){String selected=target(type);knownTypes=names;type.removeAllItems();names.each{type.addItem(it)};if(selected)type.selectedItem=selected;else if(document.layout.browser?.type in names)type.selectedItem=document.layout.browser.type}
        def active=observations
        if(active==null||pause.selected)return
        if(toolsPanel.showing && !browserBusy && System.currentTimeMillis()-lastBrowseRefresh>=1000 && target(type) in kernel.schemas.names() && target(group) && target(space)){lastBrowseRefresh=System.currentTimeMillis();browse()}
        long now=System.currentTimeMillis()
        if(snapshotBusy&&now-snapshotStarted>2000)footer.text='Observation timed out. Last local view remains visible; no operation resends.'
        if((toolsPanel.showing||explorerPanel.showing)&&!snapshotBusy&&now-lastRefresh>=1000&&now>=nextSnapshotAt){
            snapshotBusy=true;snapshotStarted=now;lastRefresh=now
            boolean scheduled=background {
                try {
                    Map snap=active.snapshot();Map history=active.events()
                    snapshotBackoff=1000;nextSnapshotAt=0
                    later {
                        if(observations != null && observations.is(active)){
                            renderTree(snap)
                            eventHistory.update(history)
                        }
                    }
                } catch(Exception e) {
                    nextSnapshotAt=System.currentTimeMillis()+(snapshotBackoff*(0.8+Math.random()*0.4)) as long
                    snapshotBackoff=Math.min(30000,snapshotBackoff*2)
                    throw e
                } finally {snapshotBusy=false}
            }
            if(!scheduled)snapshotBusy=false
        }
        cards.values().findAll{it.inspector!=null&&it.busy&&now-(it.lastRead?:now)>2000}.each{it.state.text='Observation timeout; retaining last view'}
        cards.values().findAll{it.inspector!=null&&it.block.enabled&&!it.busy}.each { v ->
            Map q=new LinkedHashMap(v.block.query)
            if(!q.group||!q.space||!q.type)return
            if(now-(v.lastRead?:0)<1000)return
            v.busy=true;v.lastRead=now
            boolean scheduled=background {
                try {
                    String text=pretty(active.read(q.group as String,q.space as String,kernel.schemas.resolve(q.type as String),q.limit as int))
                    later{if(observations != null && observations.is(active))v.inspector.text=text}
                }catch(Exception e){later{v.inspector.text=e.message}}
                finally{v.busy=false}
            }
            if(!scheduled)v.busy=false
        }
    }
    static URI appUri(Map row){
        if(row?.kind!='app'||!(row.card instanceof Map))throw new IllegalArgumentException('Select an AppCard first')
        if(row.card.host?.status=='stopped')throw new IllegalStateException('The advertised application host is stopped')
        def address=row.card.host?.url?:row.card.url
        if(!address)throw new IllegalArgumentException('This AppCard has no host URL')
        URI uri=URI.create(address.toString())
        if(!(uri.scheme in ['http','https'])||!uri.host)throw new IllegalArgumentException('Application URL must use HTTP or HTTPS')
        uri
    }
    void openApplication(Map row){background{Desktop.desktop.browse(appUri(row))}}
    void loadCardDetails(){
        Map row=selectedCard;def active=observations
        if(row==null||active==null)return
        cardProperties.load.enabled=false;cardProperties.notice.text='Loading verified card parts…'
        background{
            try{Map full=active.resolveCard(row);later{if(observations.is(active)&&selectedCard?.id==row.id&&selectedCard?.issuer==row.issuer)showCard(full,false)}}
            catch(Exception error){later{if(selectedCard?.id==row.id){cardProperties.load.enabled=true;cardProperties.notice.text='Could not load parts: '+error.message}}}
        }
    }
    void showCard(Map row,boolean reveal){
        selectedCard=row
        cardProperties.showCard(row)
        cardDetails.text=row.kind.capitalize()+'Card · '+row.title+'\nGroup: '+row.group+'\nIssuer: '+row.issuer+'\nObserved: '+(row.observation?:'Advertised')+'\nAdvertisement expires: '+(row.expiresAt?:'Unknown')+'\nSpace bindings: '+(row.spaces?row.spaces.join(', '):'None declared')+'\n\n'+pretty(row.card)
        cardDetails.caretPosition=0
        if(reveal){onCardInspection.call();if(toolsPanel instanceof JTabbedPane)((JTabbedPane)toolsPanel).selectedComponent=cardDetailsPanel}
    }
    void browseCard(){
        Map row=selectedCard;if(row==null)return
        if(!row.browseSpace){footer.text='This card has no browsable space binding.';return}
        group.selectedItem=row.group;space.selectedItem=row.browseSpace
        if(row.browseType in kernel.schemas.names())type.selectedItem=row.browseType
        else{type.selectedItem='';browserStatus.text='Register the card wire type locally to browse: '+(row.browseType?:'no entry type declared')}
        if(toolsPanel instanceof JTabbedPane)((JTabbedPane)toolsPanel).selectedIndex=0
        if(row.browseType in kernel.schemas.names())browse()
    }
    void renderTree(Map snapshot) {
        cardBrowser.update(snapshot);onDiscovery.call(cardBrowser.total)
        discoveredSpaces=snapshot.groups.collectMany{g->g.spaceCatalog?:g.spaces.collect{[group:g.name,space:it,attached:true,types:[]]}}
        String fp=snapshot.groups.collect{[name:it.name,members:it.members,ads:it.ads,spaces:it.spaces,catalog:it.spaceCatalog]}.toString()
        if(fp==treeFingerprint)return
        treeFingerprint=fp
        def root=new DefaultMutableTreeNode('Peer '+snapshot.peer)
        snapshot.groups.each { g ->
            def node=new DefaultMutableTreeNode(g.name)
            def spacesNode=new DefaultMutableTreeNode('Spaces')
            discoveredSpaces.findAll{it.group==g.name}.each { row ->
                def spaceLabel=new TargetLabel(g.name as String,row.space as String,row.attached==true)
                if(row.purpose)spaceLabel.put('purpose',row.purpose as String) // a created team space (harness-spaces)
                if(row.created&&!row.advertised&&!row.attached)spaceLabel.put('pending',true) // described; the PWS has not opened it yet
                def spaceNode=new DefaultMutableTreeNode(spaceLabel)
                (row.types?:[]).each{name->def label=new TargetLabel(g.name as String,row.space as String,row.attached==true);label.type=name;spaceNode.add(new DefaultMutableTreeNode(label))}
                spacesNode.add(spaceNode)
            }
            node.add(spacesNode)
            def peers=new DefaultMutableTreeNode('Observed peers ('+g.members.size()+')')
            g.members.each { member ->
                def peerNode=new DefaultMutableTreeNode(recordField(member,'peer')+(recordField(member,'suspect')?' (suspect)':''))
                peerNode.add(new DefaultMutableTreeNode('Roles: '+recordField(member,'roles')))
                peerNode.add(new DefaultMutableTreeNode('Endpoints: '+recordField(member,'endpoints')))
                peerNode.add(new DefaultMutableTreeNode('Channel: '+recordField(member,'channel')))
                peers.add(peerNode)
            };node.add(peers)
            def ads=new DefaultMutableTreeNode('Advertisements ('+g.ads.size()+')')
            g.ads.each { ad ->
                def adNode=new DefaultMutableTreeNode(recordField(ad,'kind')=='capability'?new CapabilityLabel(g.name as String,recordField(ad,'title') as String,recordField(ad,'issuer') as String):(recordField(ad,'kind')+': '+recordField(ad,'title')).take(4096))
                adNode.add(new DefaultMutableTreeNode(('Issuer: '+recordField(ad,'issuer')).take(4096)))
                adNode.add(new DefaultMutableTreeNode(('Details: '+recordField(ad,'detail')).take(4096)))
                ads.add(adNode)
            };node.add(ads);root.add(node)
        }
        tree.model=new DefaultTreeModel(root)
        tree.expandRow(0)
        for(int i=0;i<root.childCount;i++)tree.expandPath(new TreePath(((DefaultMutableTreeNode)root.getChildAt(i)).path))
        String selected=target(group);group.removeAllItems();snapshot.groups.each{group.addItem(it.name as String)}
        if(selected)group.selectedItem=selected;else if(document.session.defaultGroup)group.selectedItem=document.session.defaultGroup
        if(!target(space)&&document.layout.browser?.space)space.selectedItem=document.layout.browser.space
        footer.text='Local observations at '+snapshot.observedAt+'; membership and delivery may lag.'
        int peers=snapshot.groups.collect{it.members.size()}.sum()?:0
        banner.text=(kernel instanceof IsolatedSession?'Isolated worker · ':'Peer · ')+snapshot.peer+' | '+kernel.runtime?.properties()?.bind+' | groups: '+snapshot.groups.collect{it.name}.join(', ')+' | '+(peers?peers+' remote peer(s) observed':'No remote peers observed yet')
    }
    void updateSpaces() {
        if(kernel.runtime==null)return
        String g=target(group)
        background {
            try {def values=(discoveredSpaces.findAll{it.group==g}*.space+kernel.runtime.context(g).group().spaceNames().toList()).unique().sort();later{
                if(target(group)!=g)return
                String selected=target(space)
                space.removeAllItems();values.each{space.addItem(it)}
                if(selected in values)space.selectedItem=selected
                else if(document.layout.browser?.space in values)space.selectedItem=document.layout.browser.space
            }}
            catch(Exception ignored){}
        }
    }
    void handleEvent(Map event) {
        if(event.generation!=null && event.generation!=kernel.generation)return
        if(event.state=='failed')onFailure.call(event)
        if(event.block){
            if(event.state in ['compiling','failed','cancelled']||event.containsKey('result'))clearedResults.remove(event.block as String)
            if(event.state){statuses[event.block as String]=event.state as String;later{notebookChanged?.call()}}
            if(event.output){append(event.block as String,event.output as String);append('__execution__',event.output as String)}
            if(event.state in ['failed','cancelled']){
                def writer=new StringWriter();event.error?.printStackTrace(new PrintWriter(writer));append(event.block as String,writer.toString());append('__execution__',writer.toString())
            }
            if(event.state in ['succeeded','active']&&event.containsKey('result')){Object snapshot=SnapshotValues.freeze(event.result);long epoch=resultEpochs[event.block]?:0;later{if((resultEpochs[event.block]?:0)==epoch){cards[event.block]?.objects?.setSnapshot(snapshot);outputObjects.setSnapshot(snapshot);outputObjectsCell=event.block}}}
            if(event.state in ['succeeded','active']&&NotebookCharts.isChart(event.result)){long epoch=resultEpochs[event.block]?:0;later{if((resultEpochs[event.block]?:0)==epoch)renderChart(event.block as String,event.result as Map)}}
            if(event.state in ['succeeded','active']&&event.result!=null){String result='\nResult: '+(NotebookCharts.isChart(event.result)?'Chart: '+event.result.title:String.valueOf(event.result))+'\n';append(event.block as String,result);append('__execution__',result)}
        } else if(event.message)append('__session__',(event.message as String)+'\n')
    }
    Map displayRun(String id){
        Map run=kernel.runs[id]
        clearedResults.contains(id)?run?.findAll{k,v->!(k in ['result','error'])}:run
    }
    void installResultPopup(Component component,String id){
        def popup=new JPopupMenu()
        def clear=new JMenuItem('Clear output');clear.addActionListener{clearCellOutput(id)};popup.add(clear)
        def attach
        attach={Component child->
            if(child instanceof JComponent)child.componentPopupMenu=popup
            if(child instanceof Container)child.components.each{attach(it)}
        };attach(component)
    }
    void clearCellOutput(String id){
        clearedResults.add(id);resultEpochs[id]=(resultEpochs[id]?:0)+1
        output.remove(id);dirtyOutput.add(id)
        Map view=cards[id]
        if(view?.out!=null)view.out.text=''
        view?.objects?.setSnapshot(null)
        if(view?.resultTabs){int index=view.resultTabs.indexOfTab('Chart');if(index>=0)view.resultTabs.removeTabAt(index)}
        resultWindows.remove(id)?.toList()?.each{it.dispose()}
        if(outputObjectsCell==id){outputObjects.setSnapshot(null);outputObjectsCell=null}
        if(view!=null)view.resultRevision=(view.resultRevision?:0)+1
        queueLayout(id)
        footer.text='Cell output cleared.'
    }
    void renderChart(String id,Map spec){
        def view=cards[id]
        def tabs=view?.resultTabs
        if(tabs==null)return
        try{
            def image=new ImageIcon(NotebookCharts.png(spec))
            def preview=new JPanel(){@Override protected void paintComponent(Graphics graphics){
                super.paintComponent(graphics)
                double scale=Math.min(width/760d,height/440d)
                int w=(760*scale) as int,h=(440*scale) as int
                graphics.drawImage(image.image,(width-w).intdiv(2),(height-h).intdiv(2),w,h,null)
            }}
            preview.background=Color.WHITE;preview.preferredSize=new Dimension(760,440);preview.accessibleContext.accessibleName='Chart: '+spec.title
            def panel=new JPanel(new BorderLayout());panel.add(preview,BorderLayout.CENTER)
            panel.add(button('Open chart…'){
                if(chartDialogs.size()>=8){message('Close a chart window before opening another.');return}
                def dialog=new JDialog(dialogParent,'Chart · '+spec.title,Dialog.ModalityType.MODELESS)
                dialog.defaultCloseOperation=WindowConstants.DISPOSE_ON_CLOSE
                resultWindows.computeIfAbsent(id){[]}.add(dialog)
                chartDialogs.add(dialog);dialog.addWindowListener(new WindowAdapter(){@Override void windowClosed(WindowEvent event){chartDialogs.remove(dialog);resultWindows[id]?.remove(dialog)}})
                def chartContent=new JScrollPane(new JLabel(image));installResultPopup(chartContent,id);dialog.add(chartContent);dialog.setSize(800,500);dialog.setLocationRelativeTo(dialogParent);dialog.visible=true
            },BorderLayout.SOUTH)
            int index=tabs.indexOfTab('Chart');if(index>=0)tabs.setComponentAt(index,panel);else tabs.addTab('Chart',panel)
            installResultPopup(panel,id)
            tabs.selectedComponent=panel
            fitCodeCells();view.card.revalidate();stack.revalidate()
            later{if(cards[id]?.is(view)){SwingUtilities.getWindowAncestor(stack)?.validate();SwingUtilities.getWindowAncestor(stack)?.validate();if(selectedBlock==id)view.resultTabs.scrollRectToVisible(new Rectangle(0,0,view.resultTabs.width,view.resultTabs.height))}}
        }catch(Exception e){onFailure.call([block:id,error:e]);append(id,'Chart could not be rendered: '+e.message+'\n')}
    }
    static void updateOutput(javax.swing.text.JTextComponent area,String text,boolean follow){
        String before=area.text;if(before==text)return
        boolean bottom=area.caretPosition>=before.length()-1
        if(text.startsWith(before))area.document.insertString(area.document.length,text.substring(before.length()),null)
        else ConsoleAdapter.patchText(area,text)
        if(follow&&bottom)area.caretPosition=area.document.length
    }
    void append(String id,String text) {
        def buffer=output.computeIfAbsent(id){new StringBuilder()}
        synchronized(buffer){buffer.append(text);if(buffer.length()>262144)buffer.delete(0,buffer.length()-262144)}
        dirtyOutput.add(id)
    }
    static void trim(JTextArea text,int max){if(text.document.length>max)text.document.remove(0,text.document.length-max)}
    static String pretty(Object value){
        StringBuilder text=new StringBuilder()
        Writer bounded=new Writer(){
            @Override void write(char[] c,int off,int len){
                int remaining=262144-text.length()
                if(remaining<=0)throw new IOException('Display truncated')
                text.append(c,off,Math.min(len,remaining))
                if(len>remaining)throw new IOException('Display truncated')
            }
            @Override void flush(){}
            @Override void close(){}
        }
        try{WorkspaceStore.JSON.writerWithDefaultPrettyPrinter().writeValue(bounded,value)}
        catch(com.fasterxml.jackson.databind.JsonMappingException e){if(text.length()<262144)throw e;text.append('\n… display truncated')}
        catch(IOException e){if(text.length()<262144)throw e;text.append('\n… display truncated')}
        text.toString()
    }
    static String target(JComboBox combo){String.valueOf(combo.editor.item?:'')}
    static void changed(javax.swing.text.Document d,Closure callback){d.addDocumentListener(new DocumentListener(){void insertUpdate(DocumentEvent e){callback.call()};void removeUpdate(DocumentEvent e){callback.call()};void changedUpdate(DocumentEvent e){callback.call()}})}
    void dirty(){if(reconciling)return;if(revision==savedRevision||revision==recoveredRevision)dirtySince=System.currentTimeMillis();revision++;notebookChanged?.call()}
    Map copyDocument(){WorkspaceStore.JSON.readValue(WorkspaceStore.JSON.writeValueAsBytes(document),Map)}
    void requireObservations(){if(observations==null)throw new IllegalStateException('Start Session first')}
    void message(String text){JOptionPane.showMessageDialog(dialogParent,text,'AgentSpaces Groovy Console',JOptionPane.INFORMATION_MESSAGE)}
    void future(CompletableFuture f,Closure success={},String block=null){f.whenComplete{v,e->later{if(e!=null){ConsoleLog.error('Notebook operation failed',e);onFailure.call([block:block,error:rootCause(e)]);message(rootCause(e).message?:e.toString())}else success.call()}}}
    void persist(Closure action){
        persistence.submit{try{action.call()}catch(Throwable e){ConsoleLog.error('Notebook save failed',e);later{footer.text='Save failed: '+rootCause(e).message;closing=false;recoveredRevision=-1;timer.start();recoveryTimer.start()}}}
    }
    boolean background(Closure action){
        if(!jobs.tryAcquire()){footer.text='Tool busy; wait for an outstanding operation to finish.';return false}
        try {
            io.submit{try{action.call()}catch(Throwable e){ConsoleLog.error('Workspace tool failed',e);onFailure.call([error:rootCause(e)]);later{footer.text=rootCause(e).message?:e.toString();append('__session__',footer.text+'\n')}}finally{jobs.release()}}
            true
        }catch(RejectedExecutionException ignored){jobs.release();false}
    }
    void control(Closure action){
        // User lifecycle actions remain available while data readers exhaust their budget.
        io.submit{try{action.call()}catch(Throwable e){ConsoleLog.error('Workspace tool failed',e);onFailure.call([error:rootCause(e)]);later{footer.text=rootCause(e).message?:e.toString();append('__session__',footer.text+'\n')}}}
    }
    static Throwable rootCause(Throwable e){while(e.cause!=null&&e.cause!=e)e=e.cause;e}
    static void later(Closure action){SwingUtilities.invokeLater(action as Runnable)}
    static class CapabilityLabel {
        final String group,type,issuer
        CapabilityLabel(String group,String type,String issuer){this.group=group;this.type=type;this.issuer=issuer}
        @Override String toString(){'capability: '+type}
    }
    static class TargetLabel extends LinkedHashMap {
        TargetLabel(String group,String space,boolean attached=true){put('group',group);put('space',space);put('attached',attached)}
        @Override String toString(){get('type')?:get('space')+(get('attached')?'':get('pending')?' (not opened yet)':' (advertised)')+(get('purpose')?' · '+(get('purpose') as String).take(60):'')}
    }
}
