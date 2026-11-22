/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import javax.swing.*
import java.awt.*
import java.awt.event.*
import java.util.List
import java.util.concurrent.*

/** Application-owned sharing controls, group chat, and inert remote notebook previews. */
class CollaborationPanel implements AutoCloseable {
    final NotebookWindow window
    final JPanel panel=new JPanel(new BorderLayout(6,6))
    final JTextArea transcript=new JTextArea()
    final JLabel state=new JLabel('No share session')
    final JLabel audience=new JLabel(' ')
    final JLabel liveStatus=new JLabel('Not sharing a local notebook')
    String publicationFailure=''
    final javax.swing.Timer sourceChanges
    final DefaultListModel<String> sharedModel=new DefaultListModel<>()
    final JList<String> shared=new JList<>(sharedModel)
    final ExecutorService executor=Executors.newSingleThreadExecutor(Thread.ofVirtual().name('console-collaboration').factory())
    final javax.swing.Timer timer
    final List<JDialog> chatWindows=[]
    final List<JTextArea> chatViews=[]
    volatile CollaborationSession session
    volatile boolean busy,closed
    volatile long connectionEpoch
    final Set<WorkspaceWindow> ownerPeersPrepared=new LinkedHashSet<>()
    final Set<String> handledEdits=new LinkedHashSet<>()
    boolean applyingRemote
    WorkspaceWindow cachedPublisher
    long cachedRevision=-1
    Map cachedDocument
    List cachedNetworkKey=[]
    WorkspaceWindow publishedPage
    List<Map> sources=[]
    Map snapshot=[:]
    final Set<String> seenMessages=new LinkedHashSet<>()
    String renderedChatKey=''
    boolean chatInitialized
    JTabbedPane shareModes
    JDialog shareDialog
    final JTextField nickname=new JTextField(System.getProperty('user.name','Developer').take(40),16)
    final JComboBox<String> editorColor=new JComboBox<String>(['#2563eb','#c2410c','#15803d','#9333ea','#be185d','#0e7490'] as String[])
    final JTextField address=new JTextField('127.0.0.1',16)
    final JTextField joinUrl=new JTextField(34)
    final JTextField beaconUrl=new JTextField(34)
    final JTextArea shareStatus=new JTextArea('Create a share or paste a friend’s beacon URL.',3,50)

    CollaborationPanel(NotebookWindow window){
        this.window=window
        editorColor.selectedIndex=new java.security.SecureRandom().nextInt(editorColor.itemCount)
        editorColor.renderer=new DefaultListCellRenderer(){
            @Override Component getListCellRendererComponent(JList list,Object value,int index,boolean selected,boolean focus){
                JLabel label=super.getListCellRendererComponent(list,value,index,selected,focus) as JLabel
                label.text='● '+value;label.foreground=Color.decode(value as String);return label
            }
        }
        shareStatus.editable=false;shareStatus.lineWrap=true;shareStatus.wrapStyleWord=true;shareStatus.opaque=false;shareStatus.accessibleContext.accessibleName='Share status'
        def heading=new JPanel();heading.layout=new BoxLayout(heading,BoxLayout.Y_AXIS)
        heading.add(state);heading.add(audience);heading.add(liveStatus)
        def actions=new JPanel(new FlowLayout(FlowLayout.LEFT,4,2))
        actions.add(WorkspaceWindow.button('Share…'){showShare()})
        actions.add(WorkspaceWindow.button('Pop out chat'){popChat()})
        heading.add(actions);panel.add(heading,BorderLayout.NORTH)
        transcript.editable=false;transcript.lineWrap=true;transcript.wrapStyleWord=true
        transcript.accessibleContext.accessibleName='Group chat history'
        chatViews.add(transcript)
        def conversation=new JPanel(new BorderLayout());conversation.add(new JScrollPane(transcript),BorderLayout.CENTER);conversation.add(composer(),BorderLayout.SOUTH)
        def publications=new JPanel(new BorderLayout());publications.add(new JLabel('Shared notebooks · live source'),BorderLayout.NORTH)
        shared.cellRenderer=new DefaultListCellRenderer(){@Override Component getListCellRendererComponent(JList list,Object value,int index,boolean selected,boolean focus){def label=super.getListCellRendererComponent(list,value,index,selected,focus);label.putClientProperty('html.disable',true);label}}
        shared.accessibleContext.accessibleName='Shared notebooks';publications.add(new JScrollPane(shared),BorderLayout.CENTER)
        def publicationActions=new JPanel(new GridLayout(0,2,4,4))
        publicationActions.add(WorkspaceWindow.button('Edit shared notebook'){editNotebook()})
        publicationActions.add(WorkspaceWindow.button('Open live notebook'){viewNotebook()})
        publicationActions.add(WorkspaceWindow.button('Make local copy'){forkNotebook()})
        shared.addMouseListener(new MouseAdapter(){@Override void mouseClicked(MouseEvent e){if(e.clickCount==2&&SwingUtilities.isLeftMouseButton(e))editNotebook()}})
        publications.add(publicationActions,BorderLayout.SOUTH)
        def split=new JSplitPane(JSplitPane.VERTICAL_SPLIT,conversation,publications);split.resizeWeight=.72d;panel.add(split,BorderLayout.CENTER)
        panel.border=BorderFactory.createEmptyBorder(6,6,6,6)
        sourceChanges=new javax.swing.Timer(500,{tick()} as ActionListener);sourceChanges.repeats=false
        timer=new javax.swing.Timer(500,{tick()} as ActionListener);timer.start()
    }
    JPanel composer(){
        def row=new JPanel(new BorderLayout(4,4));def input=new JTextField()
        input.accessibleContext.accessibleName='Chat message';input.toolTipText='Send to everyone in this share'
        def send=WorkspaceWindow.button('Send'){
            String text=input.text
            if(!session){state.text='Use Share → New share or Join share first';return}
            if(!text.trim())return
            if(text.length()>4000){state.text='Messages are limited to 4000 characters';return}
            def current=session
            execute{current.send(text);WorkspaceWindow.later{input.text=''};refresh(current)}
        }
        input.addActionListener{send.doClick()};row.add(input,BorderLayout.CENTER);row.add(send,BorderLayout.EAST);row
    }
    void joinShare(){showShare();shareModes.selectedIndex=1}
    void showShare(){
        if(shareDialog?.displayable){shareDialog.visible=true;shareDialog.toFront();shareDialog.requestFocus();return}
        shareDialog=new JDialog(window.frame,'Share and collaborate · '+window.windowId.take(8),Dialog.ModalityType.MODELESS)
        shareDialog.name='share-dialog-'+window.windowId
        shareDialog.defaultCloseOperation=WindowConstants.DISPOSE_ON_CLOSE
        def content=new JPanel(new BorderLayout(8,8));content.border=BorderFactory.createEmptyBorder(14,14,14,14)
        def settings=new JPanel(new GridLayout(0,2,8,8))
        settings.add(new JLabel('Your nickname'));settings.add(nickname)
        settings.add(new JLabel('Editor color'));settings.add(editorColor)
        settings.add(new JLabel('Local IPv4 address'))
        def network=new JPanel(new BorderLayout(4,4));network.add(address,BorderLayout.CENTER)
        def addresses=new JComboBox<String>(CollaborationSession.localAddresses() as String[]);addresses.accessibleContext.accessibleName='Available local addresses'
        addresses.addActionListener{address.text=addresses.selectedItem as String};network.add(addresses,BorderLayout.EAST);settings.add(network)
        content.add(settings,BorderLayout.NORTH)
        def tabs=new JTabbedPane();shareModes=tabs
        def host=new JPanel(new BorderLayout(6,6))
        host.add(new JLabel('<html>Create a dedicated share peer and beacon.<br>127.0.0.1 is for this computer only.<br>Choose your LAN address above to invite another computer.</html>'),BorderLayout.NORTH)
        host.add(WorkspaceWindow.button('New share'){connect(true,nickname.text,'',address.text)},BorderLayout.SOUTH)
        def join=new JPanel(new BorderLayout(6,6));join.add(new JLabel('Friend’s beacon URL'),BorderLayout.NORTH);join.add(joinUrl,BorderLayout.CENTER)
        join.add(WorkspaceWindow.button('Join share'){connect(false,nickname.text,joinUrl.text,address.text)},BorderLayout.SOUTH)
        tabs.addTab('New share',host);tabs.addTab('Join share',join)
        def middle=new JPanel();middle.layout=new BoxLayout(middle,BoxLayout.Y_AXIS);middle.add(tabs)
        middle.add(new JLabel('Session beacon URL'));beaconUrl.editable=false;middle.add(beaconUrl)
        def controls=new JPanel(new GridLayout(2,2,6,4))
        controls.add(WorkspaceWindow.button('Copy beacon URL'){if(beaconUrl.text)Toolkit.defaultToolkit.systemClipboard.setContents(new java.awt.datatransfer.StringSelection(beaconUrl.text),null)})
        controls.add(WorkspaceWindow.button('Share this notebook'){publishActive()})
        controls.add(WorkspaceWindow.button('Stop sharing notebook'){publishedPage=null;liveStatus.text='Not sharing a local notebook';def current=session;if(current)execute{current.unpublish();refresh(current)}})
        controls.add(WorkspaceWindow.button('Leave share'){leave()});middle.add(controls)
        middle.add(new JLabel('<html>Development share: reachable peers can join. Traffic is not encrypted.<br>All members see chat and explicitly shared cell sources. No code runs on receipt.</html>'))
        middle.components.each{it.alignmentX=Component.LEFT_ALIGNMENT;it.maximumSize=new Dimension(Integer.MAX_VALUE,(int)it.preferredSize.height)}
        content.add(middle,BorderLayout.CENTER);content.add(shareStatus,BorderLayout.SOUTH)
        shareDialog.add(content);shareDialog.pack();shareDialog.setSize(800,500);shareDialog.minimumSize=new Dimension(760,480);shareDialog.setLocationRelativeTo(window.frame);shareDialog.visible=true
    }
    CompletableFuture connect(boolean host,String name,String url,String local){
        if(session){shareStatus.text='Leave the current share before starting or joining another.';return CompletableFuture.failedFuture(new IllegalStateException(shareStatus.text))}
        if(busy){return CompletableFuture.failedFuture(new IllegalStateException('Share operation in progress'))}
        long attempt=++connectionEpoch
        busy=true;shareStatus.text=host?'Creating share…':'Joining share…'
        def result=new CompletableFuture()
        executor.submit{
            try{
                def next=host?CollaborationSession.host(name,local):CollaborationSession.join(name,url,local)
                if(closed||attempt!=connectionEpoch){next.close();throw new IllegalStateException('Share connection cancelled')}
                session=next
                WorkspaceWindow.later{beaconUrl.text=next.beaconUrl;state.text='Connected as '+next.nickname;audience.text='Development share · all members';shareStatus.text=host?'Share created. Click Share notebook to publish your source.':'Joined. Open a live notebook under Chat → Shared notebooks. No application peer or local file is needed.';window.showChat()}
                refresh(next);result.complete(next)
            }catch(Throwable e){ConsoleLog.error('Share connection failed',e);String failure=CollaborationSession.failure(e);WorkspaceWindow.later{shareStatus.text=failure;state.text='Share connection failed';window.status.text=failure};result.completeExceptionally(e)}finally{busy=false}
        };result
    }
    void publishActive(){
        if(!session){showShare();shareStatus.text='Create or join a share first, then click Share notebook in the upper-right toolbar.';return}
        def page=window.active()
        if(page==null){shareStatus.text='Open a notebook to share';return}
        if(page.sharedLink!=null){shareStatus.text='This is a shared editor. Its edits are sent automatically to the notebook owner.';return}
        Map doc=CollaborationSession.sourceOnly(page.copyDocument())
        String bytes=WorkspaceStore.JSON.writeValueAsString(doc)
        if(bytes.getBytes('UTF-8').length>CollaborationSession.MAX_SOURCE){shareStatus.text='Notebook source exceeds the 256 KiB sharing limit';return}
        if(JOptionPane.showConfirmDialog(shareDialog?.showing?shareDialog:window.frame,"Publish all ${doc.blocks.size()} cell sources from ‘${doc.title}’ to everyone in this share?\nReview source for secrets before publishing. Runtime state and YAML are excluded.",'Share notebook sources',JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return
        publishedPage=page;prepareOwnerPeer(page);tick();window.showChat();shareStatus.text='Sharing '+doc.title+' · source changes publish while this notebook stays open';window.status.text=shareStatus.text
    }
    void notebookChanged(WorkspaceWindow page){if(!applyingRemote&&(publishedPage?.is(page)||page.sharedLink!=null)&&session&&!closed)sourceChanges.restart()}
    void tick(){
        if(closed||busy||!session)return
        def current=session;def publisher=publishedPage;Map doc;String selected='',running=''
        if(publisher!=null&&window.notebooks.contains(publisher))prepareOwnerPeer(publisher)
        if(publishedPage&&!window.notebooks.contains(publishedPage)){publishedPage=null;liveStatus.text='Not sharing a local notebook';execute{current.unpublish()}}
        boolean unchanged=publishedPage!=null&&cachedPublisher?.is(publishedPage)&&cachedRevision==publishedPage.revision
        if(publishedPage){
            if(!unchanged){cachedDocument=publishedPage.copyDocument();cachedPublisher=publishedPage;cachedRevision=publishedPage.revision}
            doc=cachedDocument;selected=publishedPage.selectedBlock?:'';running=publishedPage.kernel.evaluatingBlock?:''
        }
        List networkKey=publisher==null ? [] : [connectionEpoch,doc?.id,publisher.kernel.generation,publisher.kernel.runtime?.identity()?.peerId()?.value(),doc?.session?.defaultGroup]
        boolean refreshNetwork=networkKey!=cachedNetworkKey||current.networkHandle==null
        window.notebooks.findAll{it.sharedLink!=null}.each{submitShared(it)}
        Map location=EditorPresenceView.location(window.active(),publishedPage,current)
        String color=editorColor.selectedItem as String
        busy=true
        execute{try{
            current.editorLocation(location,color)
            if(doc){try{
                current.publish(doc,selected,running,unchanged)
                if(refreshNetwork&&publisher?.kernel?.runtime!=null){Map connection=publisher.kernel instanceof IsolatedSession?publisher.kernel.request('notebookNetwork',[defaultGroup:doc.session.defaultGroup?:'']).get(8,TimeUnit.SECONDS) as Map:NotebookNetworks.describe(publisher.kernel.runtime,doc.session.defaultGroup as String);current.network(doc.id as String,connection);cachedNetworkKey=networkKey}
                publicationFailure=''
                WorkspaceWindow.later{if(session?.is(current))liveStatus.text='Live: '+doc.title+' · '+doc.blocks.size()+' cells · unsaved edits included'}
            }catch(Exception e){
                if(publicationFailure!=e.message)ConsoleLog.error('Notebook publication failed',e)
                publicationFailure=e.message
                WorkspaceWindow.later{shareStatus.text='Publication paused: '+e.message;liveStatus.text=shareStatus.text}
            }}
            refresh(current)
        }finally{busy=false}}
    }
    void refresh(CollaborationSession current){
        Map next=current.poll()
        WorkspaceWindow.later{if(!closed&&session?.is(current))render(next)}
    }
    void render(Map next){
        snapshot=next
        boolean incoming=(next.chat?:[]).any{!seenMessages.contains(it.id as String)&&!it.issuer.startsWith(next.peer+'/')}
        seenMessages.clear();seenMessages.addAll((next.chat?:[]).collect{it.id as String})
        if(chatInitialized&&incoming&&(window.rightViews.selectedIndex!=2||!window.rightViews.showing))popChat()
        chatInitialized=true
        String chatKey=(next.chat?:[]).collect{it.issuer+'/'+it.id}.join('|')
        if(chatKey!=renderedChatKey){
            renderedChatKey=chatKey
            String text=(next.chat?:[]).collect{m->String stamp=java.time.Instant.ofEpochMilli(m.sent as long).atZone(java.time.ZoneId.systemDefault()).toLocalTime().withNano(0).toString();"${stamp}  ${m.nickname} [${m.issuer.take(10)}]\n${m.text}\n"}.join('\n')
            chatViews.each{view->if(view.text!=text){boolean bottom=view.caretPosition>=view.document.length-1;view.text=text;if(bottom)view.caretPosition=view.document.length}}
        }
        String key=shared.selectedIndex>=0&&shared.selectedIndex<sources.size()?sources[shared.selectedIndex].issuer+'/'+sources[shared.selectedIndex].document.id:null
        sources=next.notebooks?:[]
        List<String> labels=sources.collect{row->def presence=(next.presence?:[]).find{it.issuer==row.issuer&&it.notebook==row.document.id};row.document.title+' · '+(presence?.nickname?:row.issuer.take(10))}
        List<String> before=(0..<sharedModel.size()).collect{sharedModel.get(it)}
        if(before!=labels){
            sharedModel.clear();labels.each{sharedModel.addElement(it)}
            int index=sources.findIndexOf{key==it.issuer+'/'+it.document.id};if(index>=0)shared.selectedIndex=index
        }
        if(shared.selectedIndex<0&&!sources.empty)shared.selectedIndex=0
        state.text='Connected as '+session.nickname+' · '+sources.size()+' shared notebook(s)'
        reconcileEditors(next)
        acceptEdits(next)
        window.notebooks.each{page->EditorPresenceView.render(page,next.editors?:[],next.peer as String,publishedPage?.is(page)?null:page.sharedLink?.owner as String)}
    }
    void prepareOwnerPeer(WorkspaceWindow page){
        if(page.kernel.runtime!=null||page.peerStarting||!ownerPeersPrepared.add(page))return
        if(page.explicitConfig==null&&!page.document.session.configRef){
            if(page.document.layout.template=='orders'){
                def file=NotebookTemplates.localConfiguration();Map config=PeerConfiguration.load(file)
                String host=session.runtime.properties().bind.substring(0,session.runtime.properties().bind.lastIndexOf(':'))
                config.agentspaces.bind=host+':'+CollaborationSession.freePort(host);PeerConfiguration.save(file,config);page.explicitConfig=file
            }else{
                String name=page.document.session.defaultGroup?:'workspace'
                page.document.session.defaultGroup=name;page.explicitConfig=NotebookNetworks.workspace(session,name)
            }
        }
        page.startSession{sourceChanges.restart()}
    }
    void connectNotebookSpaces(WorkspaceWindow page,boolean reconnect=false){
        Map link=page.sharedLink
        if(session==null||link==null||link.group!=session.group||link.connecting||(!reconnect&&link.runtimeReady))return
        Map record=(snapshot.networks?:[]).find{it.issuer==link.owner&&it.notebook==page.document.id}
        if(record==null){link.connectionStatus.text='Waiting for owner to connect the notebook’s data spaces…';return}
        Map network=record.descriptor
        String hash=CollaborationSession.digest(WorkspaceStore.JSON.writeValueAsString(network))
        if(!reconnect&&link.networkAttempt==hash)return
        link.networkAttempt=hash
        if(network.error){link.connectionStatus.text=network.error;return}
        link.connecting=true;link.runtimeReady=false;page.runNotebookButton.enabled=false;link.connectionStatus.text='Joining notebook spaces…'
        def current=session
        execute{
            try{
                String host=current.runtime.properties().bind.substring(0,current.runtime.properties().bind.lastIndexOf(':'))
                def config=NotebookNetworks.write(NotebookNetworks.configuration(network,host))
                if(page.kernel.runtime!=null)page.kernel.stopPeer().get(15,TimeUnit.SECONDS)
                WorkspaceWindow.later{
                    if(closed||!window.notebooks.contains(page)||!session?.is(current)){link.connecting=false;return}
                    page.explicitConfig=config;page.document.session.defaultGroup=network.defaultGroup
                    page.startSession{
                        link.runtimeReady=false;page.runNotebookButton.enabled=false
                        def joined=page.kernel instanceof IsolatedSession?page.kernel.request('awaitNotebookNetwork',[network:network]):page.kernel.operation{NotebookNetworks.awaitMembership(page.kernel.runtime,network)}
                        joined.whenComplete{result,error->WorkspaceWindow.later{
                            link.connecting=false
                            if(error!=null){ConsoleLog.error('Notebook data-space join failed',error);link.connectionStatus.text='Data-space join failed: '+CollaborationSession.failure(error);link.runtimeReady=false;return}
                            link.runtimeReady=true;page.runNotebookButton.enabled=true
                            link.connectionStatus.text='Connected to '+(result.groups as List).join(', ')+' · Run cells locally against shared data'
                            window.leftViews.selectedIndex=1;page.group.selectedItem=network.defaultGroup
                        }}
                    }
                }
            }catch(Exception e){ConsoleLog.error('Preparing notebook data spaces failed',e);WorkspaceWindow.later{link.connecting=false;link.connectionStatus.text='Data-space join failed: '+e.message}}
        }
    }
    WorkspaceWindow editNotebook(){
        Map row=selection();if(row==null)return null
        if(row.issuer.startsWith(snapshot.peer+'/')){if(publishedPage){window.editors.selectedIndex=window.notebooks.indexOf(publishedPage);return publishedPage};return null}
        def existing=window.notebooks.find{it.sharedLink?.owner==row.issuer&&it.document.id==row.document.id&&it.sharedLink.group==session.group}
        if(existing){window.editors.selectedIndex=window.notebooks.indexOf(existing);return existing}
        def page=window.addNotebook(CollaborationSession.sourceOnly(row.document))
        def label=new JLabel('Shared editor · synchronized')
        def connection=new JLabel('Waiting for notebook spaces…')
        page.sharedLink=[owner:row.issuer,group:session.group,baseHash:row.hash,status:label,connectionStatus:connection,runtimeReady:false,pending:null,conflict:false]
        page.banner.text='Shared notebook · joining its data spaces; cells execute locally only when you click Run'
        page.runNotebookButton.enabled=false
        def tools=new JPanel(new BorderLayout());def states=new JPanel(new GridLayout(0,1));states.add(label);states.add(connection);tools.add(states,BorderLayout.NORTH)
        def actions=new JPanel(new FlowLayout(FlowLayout.LEFT,5,3));tools.add(actions,BorderLayout.CENTER)
        actions.add(WorkspaceWindow.button('Reconnect spaces'){page.sharedLink.networkAttempt=null;connectNotebookSpaces(page,true)})
        actions.add(WorkspaceWindow.button('Reload shared version'){
            Map latest=sources.find{it.issuer==page.sharedLink.owner&&it.document.id==page.document.id}
            if(!latest){label.text='Owner is unavailable; draft retained';return}
            if(CollaborationSession.documentHash(page.copyDocument())!=page.sharedLink.baseHash&&JOptionPane.showConfirmDialog(window.frame,'Discard this editor’s unsent draft and reload the owner’s version?','Reload shared version',JOptionPane.OK_CANCEL_OPTION)!=JOptionPane.OK_OPTION)return
            clearPending(page);applySource(page,latest.document);page.sharedLink.baseHash=latest.hash;page.sharedLink.conflict=false;label.text='Shared editor · synchronized'
        })
        actions.add(WorkspaceWindow.button('Keep draft as local copy'){
            Map copy=CollaborationSession.sourceOnly(page.copyDocument());copy.id=UUID.randomUUID().toString();copy.title+=' (local draft)';window.addNotebook(copy)
        })
        page.notebookPanel.add(tools,BorderLayout.SOUTH);page.notebookPanel.revalidate();window.refreshTitles();connectNotebookSpaces(page);page
    }
    void applySource(WorkspaceWindow page,Map document){
        String selected=page.selectedBlock;def old=page.cards[selected]?.editor?.textEditor;int caret=old?.caretPosition?:0;boolean focused=old?.focusOwner==true
        def viewport=SwingUtilities.getAncestorOfClass(JViewport,page.stack) as JViewport;Point position=viewport?.viewPosition
        Map next=CollaborationSession.sourceOnly(document);next.session=page.document.session
        Map layout=new LinkedHashMap(page.document.layout);layout.mode=next.layout.mode;next.layout=layout
        applyingRemote=true
        try{page.reconcileDocument(next)}finally{applyingRemote=false}
        WorkspaceWindow.later{
            if(!window.notebooks.contains(page))return
            SwingUtilities.getWindowAncestor(page.stack)?.validate()
            def editor=page.cards[selected]?.editor?.textEditor
            if(editor!=null&&focused&&window.active()?.is(page))editor.requestFocusInWindow()
            if(viewport!=null&&position!=null)viewport.viewPosition=position
        }
    }
    void clearPublicationCache(){cachedPublisher=null;cachedDocument=null;cachedRevision=-1;cachedNetworkKey=[]}
    void editorClosed(WorkspaceWindow page){if(cachedPublisher?.is(page))clearPublicationCache();ownerPeersPrepared.remove(page);if(page.sharedLink!=null)clearPending(page)}
    void clearPending(WorkspaceWindow page){
        Map link=page.sharedLink;String request=link.pending?.request;link.pending=null
        def current=session;if(request&&current)execute{current.finishEdit(request)}
    }
    Map sharedDraft(WorkspaceWindow page){
        Map link=page.sharedLink
        if(link.draftRevision!=page.revision){
            link.draft=CollaborationSession.sourceOnly(page.copyDocument())
            link.draftHash=CollaborationSession.documentHash(link.draft as Map);link.draftRevision=page.revision
        }
        [document:link.draft,hash:link.draftHash]
    }
    void submitShared(WorkspaceWindow page){
        Map link=page.sharedLink
        if(link.pending||link.conflict)return
        if(link.group!=session.group){link.status.text='Different share session · draft retained';return}
        if(!sources.any{it.issuer==link.owner&&it.document.id==page.document.id}){link.status.text='Waiting for owner · draft retained';return}
        Map draft=sharedDraft(page);Map doc=draft.document;String hash=draft.hash
        if(hash==link.baseHash)return
        String base=link.baseHash
        Map pending=[request:null,hash:hash,sent:System.currentTimeMillis()];link.pending=pending;link.status.text='Sending unsaved edits to owner…'
        def current=session
        execute{
            try{
                String id=current.requestEdit(link.owner as String,doc,base)
                WorkspaceWindow.later{if(page.sharedLink.pending?.is(pending)){pending.request=id;pending.sent=System.currentTimeMillis()}else current.finishEdit(id)}
                refresh(current)
            }catch(Exception e){ConsoleLog.error('Shared edit failed',e);WorkspaceWindow.later{link.pending=null;link.conflict=true;link.status.text='Edit failed · draft retained: '+e.message}}
        }
    }
    void reconcileEditors(Map next){
        window.notebooks.findAll{it.sharedLink!=null}.each{page->
            connectNotebookSpaces(page)
            Map link=page.sharedLink
            if(link.group!=session.group){link.status.text='Different share session · draft retained';return}
            Map remote=sources.find{it.issuer==link.owner&&it.document.id==page.document.id}
            Map pending=link.pending
            Map decision=pending?.request?(next.decisions?:[]).find{it.issuer==link.owner&&it.request==pending.request&&it.notebook==page.document.id&&it.editor.startsWith(next.peer+'/')}:null
            if(decision&&decision.status!='accepted'){
                clearPending(page);link.conflict=true;link.status.text='Conflict · draft retained: '+(decision.message?:'reload shared version or keep a local copy');return
            }
            if(pending&&System.currentTimeMillis()-(pending.sent as long)>35000){clearPending(page);link.conflict=true;link.status.text='Owner did not accept in time · draft retained';return}
            if(!remote){link.status.text='Waiting for owner · draft retained';return}
            if(link.conflict)return
            String localHash=sharedDraft(page).hash
            if(remote.hash==localHash){link.baseHash=remote.hash;clearPending(page);link.status.text='Shared editor · synchronized';return}
            if(pending&&remote.hash==pending.hash){link.baseHash=remote.hash;clearPending(page);link.status.text='Shared editor · sending newer edits…';sourceChanges.restart();return}
            if(pending&&decision?.status=='accepted'&&remote.hash!=link.baseHash&&localHash==pending.hash){applySource(page,remote.document);link.baseHash=remote.hash;clearPending(page);link.status.text='Shared editor · synchronized';return}
            if(pending){
                if(decision?.status=='accepted'&&remote.hash!=link.baseHash){clearPending(page);link.conflict=true;link.status.text='Conflict after acceptance · newer draft retained'}
                else link.status.text='Waiting for owner acknowledgment · draft retained'
                return
            }
            if(localHash==link.baseHash&&!pending){if(remote.hash!=link.baseHash)applySource(page,remote.document);link.baseHash=remote.hash;link.status.text='Shared editor · synchronized';return}
            if(remote.hash!=link.baseHash){clearPending(page);link.conflict=true;link.status.text='Conflict · draft retained. Reload shared version or keep a local copy.'}
        }
    }
    void acceptEdits(Map next){
        if(publishedPage==null)return
        def page=publishedPage;def current=session
        (next.edits?:[]).findAll{it.owner.startsWith(next.peer+'/')&&it.document.id==page.document.id}.each{edit->
            String key=edit.issuer+'/'+edit.request
            if(!handledEdits.add(key))return
            while(handledEdits.size()>512)handledEdits.remove(handledEdits.iterator().next())
            String hash=CollaborationSession.documentHash(page.copyDocument())
            if(hash!=edit.baseHash){execute{current.decide(edit,'conflict',hash,'Owner source changed; draft retained');refresh(current)};return}
            Set retained=edit.document.blocks*.id as Set
            if(page.document.blocks.any{!retained.contains(it.id)&&(page.kernel.scopes[it.id]?.size()>0||page.kernel.evaluatingBlock==it.id)}){
                execute{current.decide(edit,'conflict',hash,'Stop active cells before removing them remotely');refresh(current)};return
            }
            applySource(page,edit.document)
            Map accepted=page.copyDocument();String selected=page.selectedBlock?:'',running=page.kernel.evaluatingBlock?:''
            execute{
                try{current.publish(accepted,selected,running);current.decide(edit,'accepted',edit.hash as String);refresh(current)}
                catch(Exception e){ConsoleLog.error('Applying shared edit failed',e);current.decide(edit,'failed',hash,'Publication failed; retain the draft')}
            }
        }
    }
    Map selection(){int i=shared.selectedIndex;i>=0&&i<sources.size()?sources[i]:null}
    void forkNotebook(){
        def row=selection();if(!row)return
        Map doc=CollaborationSession.sourceOnly(row.document);doc.id=UUID.randomUUID().toString();doc.title+=' (local copy — not live)'
        window.addNotebook(doc);window.status.text='Independent local copy · subsequent shared edits appear in Open live notebook'
    }
    void viewNotebook(){
        if(chatWindows.size()>=8){state.text='Close a shared view before opening another';return}
        def row=selection();if(!row)return
        def dialog=new JDialog(window.frame,'Shared notebook · '+row.document.title,Dialog.ModalityType.MODELESS)
        def cells=new JPanel();cells.layout=new BoxLayout(cells,BoxLayout.Y_AXIS)
        def live=new JLabel()
        def follow=new JCheckBox('Follow author',true);follow.accessibleContext.accessibleName='Follow author'
        Closure update={
            def latest=sources.find{it.issuer==row.issuer&&it.document.id==row.document.id}
            if(!latest){live.text='Last received source · not currently published';return}
            row=latest
            def presence=(snapshot.presence?:[]).find{it.issuer==row.issuer&&it.notebook==row.document.id}
            live.text='LIVE · read only · '+row.document.blocks.size()+' cells · unsaved edits'
            cells.removeAll()
            JComponent focused=null
            row.document.blocks.each{b->
                def cell=new JPanel(new BorderLayout(4,4));cell.accessibleContext.accessibleName='Shared cell '+b.id;boolean running=presence?.running==b.id,selected=presence?.selected==b.id
                cell.border=BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(running?new Color(24,130,83):selected?new Color(73,95,180):NotebookTheme.LINE,running||selected?3:1),BorderFactory.createEmptyBorder(8,8,8,8))
                def title=new JLabel(b.title+(running?' · RUNNING':selected?' · viewing':''));title.putClientProperty('html.disable',true);cell.add(title,BorderLayout.NORTH)
                if(b.kind=='markdown'){def preview=new JEditorPane('text/html',MarkdownView.html(b.source));preview.editable=false;cell.add(preview,BorderLayout.CENTER)}
                else {def code=ConsoleAdapter.editor(b.kind=='inspector'?WorkspaceStore.JSON.writeValueAsString(b.query):(b.source?:''));code.textEditor.editable=false;code.preferredSize=new Dimension(680,Math.max(100,Math.min(600,(b.source?:'').readLines().size()*19+30)));cell.add(code,BorderLayout.CENTER)}
                if(b.id==(presence?.running?:presence?.selected))focused=cell
                cell.maximumSize=new Dimension(Integer.MAX_VALUE,(int)cell.preferredSize.height);cells.add(cell);cells.add(Box.createVerticalStrut(8))
            };cells.revalidate();cells.repaint()
            if(follow.selected&&focused!=null){JComponent target=focused;WorkspaceWindow.later{if(dialog.displayable)target.scrollRectToVisible(new Rectangle(0,0,target.width,Math.min(120,target.height)))}}
        }
        follow.addActionListener{update.call()}
        update.call();def scroll=new JScrollPane(cells);def heading=new JPanel(new BorderLayout());heading.add(live,BorderLayout.CENTER);heading.add(follow,BorderLayout.EAST);dialog.add(heading,BorderLayout.NORTH);dialog.add(scroll,BorderLayout.CENTER);dialog.setSize(780,700);dialog.setLocationRelativeTo(window.frame)
        String last='';def refresh=new javax.swing.Timer(2000,{String key=(sources.find{it.issuer==row.issuer&&it.document.id==row.document.id}?.hash?:'')+WorkspaceStore.JSON.writeValueAsString(snapshot.presence?:[]);if(key!=last){Point position=scroll.viewport.viewPosition;update.call();last=key;if(!follow.selected)WorkspaceWindow.later{scroll.viewport.viewPosition=position}}} as ActionListener)
        refresh.start();chatWindows.add(dialog);dialog.addWindowListener(new WindowAdapter(){@Override void windowClosed(WindowEvent e){refresh.stop();chatWindows.remove(dialog)}});dialog.defaultCloseOperation=WindowConstants.DISPOSE_ON_CLOSE;dialog.visible=true
    }
    void popChat(){
        def existing=chatWindows.find{it.title=='Share chat'};if(existing){existing.visible=true;existing.toFront();return}
        def dialog=new JDialog(window.frame,'Share chat',Dialog.ModalityType.MODELESS)
        def view=new JTextArea(transcript.text);view.editable=false;view.lineWrap=true;view.wrapStyleWord=true;chatViews.add(view)
        def body=new JPanel(new BorderLayout(4,4));body.add(new JLabel('Share chat · everyone in this session'),BorderLayout.NORTH);body.add(new JScrollPane(view),BorderLayout.CENTER);body.add(composer(),BorderLayout.SOUTH)
        dialog.add(body);dialog.setSize(360,340);Rectangle bounds=window.frame.bounds
        dialog.setLocation((int)Math.max(bounds.x,bounds.x+bounds.width-dialog.width-18),(int)Math.max(bounds.y,bounds.y+bounds.height-dialog.height-36))
        chatWindows.add(dialog);dialog.defaultCloseOperation=WindowConstants.DISPOSE_ON_CLOSE
        dialog.addWindowListener(new WindowAdapter(){@Override void windowClosed(WindowEvent e){chatWindows.remove(dialog);chatViews.remove(view)}});dialog.visible=true
    }
    void leave(){
        clearPublicationCache()
        connectionEpoch++
        def previous=session;session=null;publishedPage=null;snapshot=[:];renderedChatKey='';chatInitialized=false;seenMessages.clear();sources=[];sharedModel.clear();chatViews.each{it.text=''};beaconUrl.text='';liveStatus.text='Not sharing a local notebook';state.text='No share session';audience.text=' ';shareStatus.text='Left share. Members may retain previously received source and chat.';handledEdits.clear();window.notebooks.findAll{it.sharedLink!=null}.each{it.sharedLink.status.text='Disconnected · draft retained';it.sharedLink.pending=null}
        window.notebooks.each{EditorPresenceView.render(it,[],previous?.runtime?.identity()?.peerId()?.value()?:'',it.sharedLink?.owner as String)}
        if(previous)execute{previous.close()}
        window.activate()
    }
    void execute(Closure action){if(closed)return;executor.submit{try{action.call()}catch(Throwable e){ConsoleLog.error('Share operation failed',e);WorkspaceWindow.later{if(!closed){state.text=e.message;shareStatus.text=e.message}}}}}
    @Override void close(){if(closed)return;closed=true;clearPublicationCache();connectionEpoch++;timer.stop();sourceChanges.stop();shareDialog?.dispose();chatWindows.toList().each{it.dispose()};def previous=session;session=null;executor.submit{previous?.close()};executor.shutdown()}
}
