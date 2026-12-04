/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console


import javax.swing.*
import javax.swing.event.*
import java.awt.*
import java.util.List
import java.nio.file.*

/** Group-level editor preserves settings outside its owned fields. Saving never starts code. */
class PeerConfigDialog {
    final JDialog dialog
    final JTextField path=new JTextField(),bind=new JTextField(),keystore=new JTextField()
    final JComboBox<String> profile=new JComboBox(['mtls','dev-local','mtls-oidc','zero-trust'] as String[])
    final DefaultListModel<String> groupModel=new DefaultListModel<>()
    final JList<String> groups=new JList<>(groupModel)
    final JTextField name=new JTextField(),founding=new JTextField(),join=new JTextField(),seeds=new JTextField(),spaces=new JTextField()
    final JTextField beaconUrl=new JTextField()
    final JCheckBox fileSharing=new JCheckBox('Enable content and persistent trees')
    boolean fileSharingChanged=false
    final JCheckBox localBeacon=new JCheckBox('Allow HTTP and private addresses')
    final JLabel error=new JLabel(' '),identity=new JLabel(' '),pws=new JLabel(' ')
    final JComboBox<String> defaultGroup=new JComboBox<>()
    final Closure chooserFactory,onSave
    Map source
    int selected=-1
    boolean loading=false
    PeerConfigDialog(Window owner,Path current,Path notebook,Closure chooserFactory,Closure onSave,Map initial=null,Closure personalWorkspace={PwsAddress.defaults()}){
        this.chooserFactory=chooserFactory;this.onSave=onSave
        // A new peer joins the personal workspace's home group when a PWS answers (PWS-A-04); every field stays editable.
        Map workspace=current==null&&initial==null?personalWorkspace.call() as Map:null
        if(workspace?.configuration)pws.text='Joins your personal workspace at '+workspace.url+'. Edit anything before saving.'
        else if(workspace?.error)pws.text='Personal workspace at '+workspace.url+' not read: '+workspace.error
        source=current!=null?PeerConfiguration.load(current):(initial?:(workspace?.configuration as Map)?:PeerConfiguration.defaults())
        path.text=current?.toString()?:notebook?.toAbsolutePath()?.resolveSibling(notebook.fileName.toString().replaceFirst(/\.[^.]+$/,'')+'-peer.yaml')?.toString()?:Path.of(System.getProperty('user.home'),'.agentspaces-groovy-console','peer-'+UUID.randomUUID()+'.yaml').toString()
        dialog=new JDialog(owner,'Configure peer',Dialog.ModalityType.MODELESS);dialog.defaultCloseOperation=WindowConstants.DISPOSE_ON_CLOSE
        def settings=new JPanel(new GridLayout(0,2,8,8))
        [['Configuration YAML',path],['Bind address',bind],['Security profile',profile],['Identity directory (optional)',keystore],['Default script group',defaultGroup],['File sharing',fileSharing]].each{row->settings.add(new JLabel(row[0]));settings.add(row[1]);row[1].accessibleContext.accessibleName=row[0]}
        def form=new JPanel(new GridLayout(0,2,8,8))
        [['Group name',name],['Founding label',founding],['Existing join reference',join],['Seed addresses (comma separated)',seeds],['Space names (comma separated)',spaces],['Beacon URL (optional)',beaconUrl],['Local development beacon',localBeacon]].each{row->form.add(new JLabel(row[0]));form.add(row[1]);row[1].accessibleContext.accessibleName=row[0]}
        def groupTools=new JPanel(new FlowLayout(FlowLayout.LEFT))
        groupTools.add(WorkspaceWindow.button('Add group'){commitGroup();source.agentspaces.groups.add([name:'group-'+(source.agentspaces.groups.size()+1),founding:'group-'+UUID.randomUUID(),seeds:[],spaces:[[name:'data']]]);refresh(source.agentspaces.groups.size()-1)})
        groupTools.add(WorkspaceWindow.button('Remove group'){if(selected>=0&&source.agentspaces.groups.size()>1){source.agentspaces.groups.remove(selected);selected=-1;refresh(0)}})
        groupTools.add(WorkspaceWindow.button('Request to join…'){requestToJoin()})
        def groupBody=new JPanel(new BorderLayout(8,8));groupBody.add(new JScrollPane(groups),BorderLayout.WEST);groupBody.add(form,BorderLayout.CENTER);groupBody.add(groupTools,BorderLayout.SOUTH)
        def actions=new JPanel(new FlowLayout(FlowLayout.RIGHT))
        actions.add(WorkspaceWindow.button('Import YAML…'){importYaml()})
        actions.add(WorkspaceWindow.button('Choose save path…'){choosePath()})
        actions.add(WorkspaceWindow.button('Validate'){try{commitGroup();PeerConfiguration.validate(model());error.text='Valid configuration. Save does not start a peer.'}catch(Exception e){error.text=e.message}})
        actions.add(WorkspaceWindow.button('Save'){save(false)})
        actions.add(WorkspaceWindow.button('Save & restart peer'){save(true)})
        def footer=new JPanel(new GridLayout(0,1,4,4));footer.add(pws);footer.add(identity);footer.add(error);footer.add(actions)
        def body=new JPanel(new BorderLayout(12,12));body.border=BorderFactory.createEmptyBorder(18,18,18,18);body.add(settings,BorderLayout.NORTH);body.add(groupBody,BorderLayout.CENTER);body.add(footer,BorderLayout.SOUTH)
        groups.addListSelectionListener{e->if(!e.valueIsAdjusting&&!loading){commitGroup();select(groups.selectedIndex)}}
        WorkspaceWindow.changed(keystore.document){identity.text=keystore.text.trim()?'Persistent identity in '+keystore.text:'Ephemeral identity: a new peer identity after each restart.'}
        name.addFocusListener(new java.awt.event.FocusAdapter(){@Override void focusLost(java.awt.event.FocusEvent e){
            if(loading||selected<0||!name.text.trim())return
            String previous=source.agentspaces.groups[selected].name
            if(previous==name.text.trim())return
            String wanted=defaultGroup.selectedItem==previous?name.text.trim():defaultGroup.selectedItem
            source.agentspaces.groups[selected].name=name.text.trim();groupModel.set(selected,name.text.trim())
            defaultGroup.removeAllItems();source.agentspaces.groups.each{defaultGroup.addItem(it.name as String)};defaultGroup.selectedItem=wanted
        }})
        fileSharing.addActionListener{fileSharingChanged=true}
        loadFields();dialog.contentPane=body;dialog.setSize(900,640);dialog.setLocationRelativeTo(owner);dialog.visible=true
    }
    void loadFields(){
        fileSharing.selected=source.agentspaces.content?.enabled==true&&source.agentspaces.pdt?.enabled==true;fileSharingChanged=false
        bind.text=source.agentspaces.bind?:'';keystore.text=source.agentspaces.keystore?:'';profile.selectedItem=source.agentspaces.security?.profile?:'mtls';selected=-1;refresh(0)
    }
    void refresh(int index){
        loading=true;groupModel.clear();defaultGroup.removeAllItems()
        source.agentspaces.groups.each{groupModel.addElement(it.name as String);defaultGroup.addItem(it.name as String)}
        groups.selectedIndex=index;loading=false;select(index)
    }
    void select(int index){
        selected=index;if(index<0)return
        Map g=source.agentspaces.groups[index]
        beaconUrl.text=g.bootstrap?.url instanceof List?g.bootstrap.url.join(', '):(g.bootstrap?.url?:'');localBeacon.selected=g.bootstrap?.get('url-allow-plain')==true&&g.bootstrap?.get('url-allow-private')==true
        name.text=g.name?:'';founding.text=g.founding?:'';join.text=g.join?:'';seeds.text=(g.seeds?:[]).join(', ');spaces.text=(g.spaces?:[]).collect{it.name}.join(', ')
    }
    static List<String> split(String value){value.split(',').collect{it.trim()}.findAll{it}}
    void commitGroup(){
        if(selected<0)return
        Map g=source.agentspaces.groups[selected]
        g.name=name.text.trim()
        if(founding.text.trim())g.founding=founding.text.trim();else g.remove('founding')
        if(join.text.trim())g.join=join.text.trim();else g.remove('join')
        if(beaconUrl.text.trim()){
            Map bootstrap=new LinkedHashMap((g.bootstrap?:[:]) as Map)
            List urls=split(beaconUrl.text)
            bootstrap.url=urls.size()==1?urls[0]:urls
            bootstrap['url-allow-plain']=localBeacon.selected;bootstrap['url-allow-private']=localBeacon.selected
            g.bootstrap=bootstrap
        }else if(g.bootstrap instanceof Map){g.bootstrap.remove('url')}
        g.seeds=split(seeds.text)
        Map existing=(g.spaces?:[]).collectEntries{[(it.name):it]}
        g.spaces=split(spaces.text).collect{existing[it]?:[name:it]}
    }
    Map model(){
        if(fileSharingChanged){
            if(!(source.agentspaces.content instanceof Map))source.agentspaces.content=[:]
            if(!(source.agentspaces.pdt instanceof Map))source.agentspaces.pdt=[:]
            source.agentspaces.content.enabled=fileSharing.selected;source.agentspaces.pdt.enabled=fileSharing.selected
            if(fileSharing.selected){
                if(!source.agentspaces.content.store)source.agentspaces.content.store=[backends:['memory']]
                if(!source.agentspaces.pdt.store)source.agentspaces.pdt.store=[kind:'memory']
            }
        }
        source.agentspaces.bind=bind.text.trim()
        if(keystore.text.trim())source.agentspaces.keystore=keystore.text.trim();else source.agentspaces.remove('keystore')
        if(!(source.agentspaces.security instanceof Map))source.agentspaces.security=[:]
        source.agentspaces.security.profile=profile.selectedItem
        source
    }
    /**
     * Asks a personal workspace to admit this peer to the selected group, an invite group of that workspace
     * (PWS-N-11): shows the verification code the owner compares, waits for them, and puts the credential
     * in the group's join-credential. The peer needs a lasting identity for that, so an empty identity
     * directory gets one of its own.
     */
    void requestToJoin(){
        commitGroup()
        if(selected<0)return
        Map g=source.agentspaces.groups[selected]
        String groupId=(g.join?:'') as String
        if(!groupId.startsWith('aspace://')){error.text='Put the group\'s aspace:// id in the join reference first.';return}
        String suggested=''
        try{String first=split(beaconUrl.text).find();if(first){URI u=URI.create(first);suggested=u.scheme+'://'+u.rawAuthority}}catch(Exception ignored){}
        String url=JOptionPane.showInputDialog(dialog,'The address of the personal workspace that holds '+groupId+' (for example http://192.168.1.20:7671):',suggested)
        if(!url?.trim())return
        if(!keystore.text.trim())keystore.text=Path.of(System.getProperty('user.home'),'.agentspaces-groovy-console','keys',UUID.randomUUID().toString()).toString()
        Path keys=Path.of(keystore.text.trim())
        String who='Groovy console on '+(InetAddress.localHost.hostName?:'this machine')
        error.text='Asking '+url.trim()+'…'
        Thread.startDaemon('join-request'){
            try{
                JoinRequest request=JoinRequest.of(url.trim(),keys)
                String code=request.post(groupId,who)
                SwingUtilities.invokeLater{error.text='Verification code '+code+': the owner approves only if they see the same code. Waiting for them…'}
                Map outcome=request.await(java.time.Duration.ofMinutes(10),java.time.Duration.ofSeconds(2)){!dialog.displayable}
                SwingUtilities.invokeLater{
                    if(outcome==null)error.text='No answer within 10 minutes; the request stays pending at the workspace.'
                    else if(outcome.status=='approved'){g['join-credential']=outcome.credential;error.text='Approved. Save to keep the credential in this group; the peer presents it when it joins.'}
                    else error.text='The request ended: '+outcome.status+(outcome.reason?' ('+outcome.reason+')':'')+'.'
                }
            }catch(Exception e){SwingUtilities.invokeLater{error.text=e.message?:e.class.simpleName}}
        }
    }
    void importYaml(){
        def chooser=chooserFactory.call(null);chooser.dialogTitle='Import existing peer YAML'
        if(chooser.showOpenDialog(dialog)==JFileChooser.APPROVE_OPTION){try{source=PeerConfiguration.load(chooser.selectedFile.toPath());path.text=chooser.selectedFile.toPath().toAbsolutePath().toString();loadFields()}catch(Exception e){error.text=e.message}}
    }
    void choosePath(){def chooser=chooserFactory.call(null);chooser.selectedFile=Path.of(path.text).toFile();if(chooser.showSaveDialog(dialog)==JFileChooser.APPROVE_OPTION)path.text=chooser.selectedFile.toPath().toAbsolutePath().toString()}
    void save(boolean restart){
        try{
            String wanted=defaultGroup.selectedItem as String
            commitGroup();Map result=model();PeerConfiguration.validate(result)
            if(!(wanted in result.agentspaces.groups*.name))wanted=result.agentspaces.groups[0].name
            Path target=Path.of(path.text).toAbsolutePath()
            PeerConfiguration.save(target,result)
            onSave.call(target,wanted,restart);dialog.dispose()
        }catch(Exception e){error.text=e.message?:'Configuration could not be saved'}
    }
}
