/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console

import javax.swing.*
import java.awt.*
import java.awt.event.*
import java.awt.datatransfer.*
import java.util.List

/** A local code-generation tool. Canvas actions never start a provider or peer. */
class WorkflowDesigner extends JPanel {
    Map graph
    final NotebookWindow owner
    final JList<Map> palette=new JList<>(new DefaultListModel<Map>())
    final Canvas canvas=new Canvas(this)
    final JTabbedPane views=new JTabbedPane()
    final JTextArea description=new JTextArea(),properties=new JTextArea()
    final JLabel message=new JLabel('Drag a stage/card onto the canvas. Connect: click source, then destination.')
    final JLabel selection=new JLabel('Select a node')
    final JTextField nameField=new JTextField(16),groupField=new JTextField(10),spaceField=new JTextField(10)
    final JComboBox<String> language=new JComboBox<>(['groovy','clojure'] as String[])
    final JCheckBox demoPeer=new JCheckBox('Prepare a local demo peer',true)
    final JTextArea help=new JTextArea('1. Build → 2. Validate → 3. Generate → 4. Run notebook',2,35)
    final JToggleButton connecting=new JToggleButton('Connect')
    String selectedId,pendingSource
    Closure openNotebook
    boolean switching
    WorkflowDesigner(NotebookWindow owner,Map initial){
        super(new BorderLayout(6,6));this.owner=owner;openNotebook={Map doc,java.nio.file.Path file,java.nio.file.Path config->this.owner.addNotebook(doc,file,config)};graph=WorkflowBlueprint.parse(WorkflowBlueprint.json(initial))
        demoPeer.selected=!graph.nodes.any{it.kind in ['query','invoke']&&!it.config.starter}
        nameField.text=graph.id;groupField.text=graph.group;spaceField.text=graph.space;language.selectedItem=graph.language
        def top=new JPanel(new FlowLayout(FlowLayout.LEFT,6,2))
        top.add(new JLabel('Name'));top.add(nameField);top.add(new JLabel('Group'));top.add(groupField);top.add(new JLabel('Space'));top.add(spaceField);top.add(language)
        top.add(connecting);top.add(WorkspaceWindow.button('Delete'){removeSelected()});top.add(WorkspaceWindow.button('Disconnect'){disconnectSelected()})
        connecting.addActionListener{pendingSource=null;message.text=connecting.selected?'Click a source node, then its destination.':'Select or drag a node.'}
        connecting.toolTipText='Alternative to port dragging: click the source box, then the destination box.'
        nameField.toolTipText='Workflow identifier; use letters, digits, dots, underscores or hyphens.'
        groupField.toolTipText='AgentSpaces group name. Live cards require their original group configuration.'
        spaceField.toolTipText='Working space for typed workflow entries; a local demo creates this space and data.'
        language.toolTipText='Language of generated workflow and provider cells. Protocol records are shared JVM records.'
        demoPeer.toolTipText='Prepare an isolated local TCP peer with a fresh listener and the required spaces. Live cards need an existing group configuration instead.'
        help.editable=false;help.lineWrap=true;help.wrapStyleWord=true;help.opaque=false
        def guide=new JPanel(new BorderLayout(6,2));guide.add(help,BorderLayout.CENTER)
        def guidedActions=new JPanel(new FlowLayout(FlowLayout.RIGHT,6,2));guidedActions.add(demoPeer);guide.add(guidedActions,BorderLayout.EAST)
        def example=WorkspaceWindow.button('Working example'){loadExample()};example.toolTipText='Replace the canvas with a self-contained Input → Map → Output example. Its sample returns 14.';guidedActions.add(example)
        def insert=WorkspaceWindow.button('Insert after selected'){insertSelected()};insert.toolTipText='Select a palette stage and a canvas node. Insert it into the existing connection without creating a branch.';guidedActions.add(insert)
        def examples=WorkspaceWindow.button('Suite designs'){}
        examples.toolTipText='Known-good designs for the readiness and market notebooks. Run their Data and ML providers first.'
        examples.addActionListener{def menu=new JPopupMenu();['readiness','market'].each{suite->def item=new JMenuItem(suite.capitalize()+' card workflow');item.addActionListener{loadSuite(suite)};menu.add(item)};menu.show(examples,0,examples.height)};guidedActions.add(examples)
        def heading=new JPanel(new BorderLayout());heading.add(top,BorderLayout.NORTH);heading.add(guide,BorderLayout.SOUTH);add(heading,BorderLayout.NORTH)
        palette.cellRenderer=new DefaultListCellRenderer(){@Override Component getListCellRendererComponent(JList list,Object value,int index,boolean selected,boolean focus){super.getListCellRendererComponent(list,value instanceof Map?value.title:value,index,selected,focus)}}
        if(!GraphicsEnvironment.headless)palette.dragEnabled=true
        palette.toolTipText='Drag an item onto the canvas, or select it and use Insert after selected to preserve the pipeline connections.'
        palette.selectionMode=ListSelectionModel.SINGLE_SELECTION
        palette.transferHandler=new TransferHandler(){
            @Override int getSourceActions(JComponent c){COPY}
            @Override protected Transferable createTransferable(JComponent c){new StringSelection(WorkflowBlueprint.json(palette.selectedValue?:[:]))}
        }
        palette.addMouseListener(new MouseAdapter(){void mouseClicked(MouseEvent event){if(event.clickCount==2&&palette.selectedValue)addItem(palette.selectedValue,new Point(100,100))}})
        def catalog=new JPanel(new BorderLayout(3,3));catalog.add(new JLabel('Stages · live cards · catalog starters'),BorderLayout.NORTH);catalog.add(new JScrollPane(palette),BorderLayout.CENTER)
        catalog.add(WorkspaceWindow.button('Refresh live cards'){refreshPalette()},BorderLayout.SOUTH)
        description.font=new Font(Font.MONOSPACED,Font.PLAIN,12);properties.font=description.font
        views.addTab('Canvas',new JScrollPane(canvas));views.addTab('Description · JSON',new JScrollPane(description))
        views.addChangeListener{
            if(switching)return
            int target=views.selectedIndex
            try{syncHeader();if(target==1){if(selectedId)applyProperties(true);description.text=WorkflowBlueprint.json(graph)}else applyDescription()}
            catch(Exception error){showError(error);switching=true;views.selectedIndex=target==1?0:1;switching=false}
        }
        def inspector=new JPanel(new BorderLayout(4,4));inspector.add(selection,BorderLayout.NORTH);inspector.add(new JScrollPane(properties),BorderLayout.CENTER)
        def apply=WorkspaceWindow.button('Apply node settings'){applyProperties()};inspector.add(apply,BorderLayout.SOUTH)
        def center=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,views,inspector);center.resizeWeight=.78;inspector.preferredSize=new Dimension(260,400)
        def body=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,catalog,center);body.resizeWeight=.20;catalog.preferredSize=new Dimension(250,400);body.dividerLocation=250;center.dividerLocation=650
        add(body,BorderLayout.CENTER)
        def bottom=new JPanel(new BorderLayout(4,4));bottom.add(message,BorderLayout.CENTER)
        def actions=new JPanel(new FlowLayout(FlowLayout.RIGHT))
        actions.add(WorkspaceWindow.button('Validate'){try{prepare();WorkflowBlueprint.checkParameters(graph);message.text=demoPeer.selected?'Valid pipeline. Generate will prepare a local peer; then click Run notebook.':'Valid pipeline. Configure the generated peer for this group before running.'}catch(Exception error){showError(error)}})
        actions.add(WorkspaceWindow.button('Generate notebook'){generate()});bottom.add(actions,BorderLayout.EAST);add(bottom,BorderLayout.SOUTH)
        properties.toolTipText='JSON node settings. Apply saves them; changing nodes or views also applies valid edits. Parameters accept $value, $runId and $key.'
        description.toolTipText='Restricted workflow data, not Groovy/Clojure code. Invalid changes stay here until corrected.'
        refreshPalette();description.text=WorkflowBlueprint.json(graph)
    }
    void loadSuite(String suite){
        graph=SuiteWorkflows.design(suite);selectedId=null;properties.text='';demoPeer.selected=false
        nameField.text=graph.id;groupField.text=graph.group;spaceField.text=graph.space;language.selectedItem=graph.language
        description.text=WorkflowBlueprint.json(graph);switching=true;views.selectedIndex=0;switching=false
        help.text='Run '+suite+' Operations, Data and ML first. The suite’s Workflow tab is already configured to join them.';refreshCanvas()
    }
    void loadExample(){
        graph=WorkflowBlueprint.empty(groupField.text.trim()?:'shop',spaceField.text.trim()?:'orders');graph.language=language.selectedItem
        selectedId=null;properties.text='';demoPeer.selected=true
        description.text=WorkflowBlueprint.json(graph);switching=true;views.selectedIndex=0;switching=false
        nameField.text=graph.id;help.text='Working example: Generate notebook, then Run notebook. Expected value: 14.';refreshCanvas()
    }
    void insertSelected(){
        try{
            if(!palette.selectedValue||!selectedId)throw new IllegalArgumentException('Select a palette stage and a canvas node first.')
            Map before=graph.nodes.find{it.id==selectedId};Map item=palette.selectedValue
            if(before.kind in ['output','reduce']||item.kind in ['input','output'])throw new IllegalArgumentException('Insert a processing stage after Input or another nonterminal stage.')
            Map next=graph.edges.find{it.from==before.id}
            if(item.kind=='reduce'&&next&&graph.nodes.find{it.id==next.to}.kind!='output')throw new IllegalArgumentException('Insert a reduction immediately before Output.')
            String old=selectedId;int count=graph.nodes.size()
            addItem(item,new Point((before.x as int)+210,(before.y as int)+110))
            if(graph.nodes.size()==count)return
            if(next)graph.edges.remove(next)
            graph.edges.add([from:old,to:selectedId]);if(next)graph.edges.add([from:selectedId,to:next.to])
            message.text='Inserted '+selectedId+'. Review its settings, then Validate.';refreshCanvas()
        }catch(Exception error){showError(error)}
    }
    boolean connectNodes(String from,String to){
        try{
            Map a=graph.nodes.find{it.id==from},b=graph.nodes.find{it.id==to}
            if(!a||!b||from==to)throw new IllegalArgumentException('Connect the right output port to another box’s left input port.')
            if(a.kind=='output'||b.kind=='input')throw new IllegalArgumentException('Input starts the flow and Output ends it. Connect right → left.')
            if(a.kind=='reduce'&&b.kind!='output')throw new IllegalArgumentException('A reduction must connect directly to Output.')
            if(graph.edges.any{it.from==from})throw new IllegalArgumentException('Output port already connected. Use Insert after selected, or Disconnect first.')
            if(graph.edges.any{it.to==to})throw new IllegalArgumentException('Input port already connected. Disconnect it first; merges require explicit join semantics.')
            String cursor=to;Set seen=[] as Set
            while(cursor&&seen.add(cursor)){if(cursor==from)throw new IllegalArgumentException('That connection would create a cycle.');cursor=graph.edges.find{it.from==cursor}?.to}
            graph.edges.add([from:from,to:to]);message.text='Connected '+from+' → '+to;refreshCanvas();true
        }catch(Exception error){showError(error);false}
    }
    void refreshCanvas(){
        int width=Math.max(900,((graph.nodes.collect{it.x as int}.max()?:0) as int)+220)
        int height=Math.max(600,((graph.nodes.collect{it.y as int}.max()?:0) as int)+140)
        canvas.preferredSize=new Dimension(width,height);canvas.revalidate();canvas.repaint()
    }
    void syncHeader(){graph.id=nameField.text.trim();graph.title=nameField.text.trim();graph.group=groupField.text.trim();graph.space=spaceField.text.trim();graph.language=language.selectedItem}
    void applyDescription(){Map next=WorkflowBlueprint.parse(description.text);graph=next;nameField.text=graph.id;groupField.text=graph.group;spaceField.text=graph.space;language.selectedItem=graph.language;selectedId=null;selection.text='Select a node';properties.text='';if(graph.nodes.any{it.kind in ['query','invoke']&&!it.config.starter})demoPeer.selected=false;refreshCanvas()}
    void prepare(){if(views.selectedIndex==1)applyDescription();else{syncHeader();if(selectedId)applyProperties(true)}}
    void refreshPalette(){
        def model=palette.model;model.clear()
        ['input','map','filter','reduce','select','output'].each{kind->model.addElement([title:'Stage · '+kind,kind:kind,config:kind=='map' ? [factor:2]:kind=='filter' ? [minimum:0]:kind=='select' ? [sortBy:'value',descending:false,keyColumn:'id',valueColumn:'value']:[:]])}
        def groups=this.owner?.active()?.cardBrowser?.snapshot?.groups?:[]
        groups.each{g->(g.cards?:[]).each{row->
            if(!(row.card instanceof Map))return
            Map card=row.card,access=card.access?:[:]
            List<Map> bindings=[]
            if(ai.badmonkey.agentspaces.cards.AssetCalls.readable(access))bindings.add([kind:'query'])
            if(ai.badmonkey.agentspaces.cards.AssetCalls.invocable(access))ai.badmonkey.agentspaces.cards.AssetCalls.operations(access).each{bindings.add([kind:'invoke',operation:it])}
            bindings.each{binding->
                String kind=binding.kind
                Map config=[logicalName:access.logicalName?:card.asset,parameters:[:],space:access.space?:'data']
                if(row.issuer)config.issuer=row.issuer
                if(kind=='invoke'){
                    config.operation=binding.operation;config.resultField=''
                    try{Map schema=WorkspaceStore.JSON.readValue((access['input-schema']?:'{}').toString(),Map)
                        if(schema.properties instanceof Map)config.parameters=schema.properties.keySet().take(32).collectEntries{[(it):'<'+it+'>']}
                    }catch(Exception ignored){} // Advertised schema hints never become executable source.
                }else config.parameters=(access.required?:'').split(',').findAll{it.trim()}.collectEntries{[(it.trim()):'<'+it.trim()+'>']}
                model.addElement([title:'Live · '+row.title+' · '+kind+(binding.operation?' / '+binding.operation:''),kind:kind,group:row.group?:g.name,config:config])
            }
        }}
        CatalogRecipes.ENTRIES.findAll{it.id.startsWith('catalog-groovy-')&&!it.id.endsWith('chart-app')}.each{entry->
            String type=entry.id.substring('catalog-groovy-'.length());Map spec=CatalogRecipes.specification(type,groupField.text,this.owner?.projectExplorer?.directory)
            boolean modelType=type in ['classifier','regressor','anomaly'];Map config=[logicalName:'example-'+type,parameters:[:],starter:type,provider:[:]]
            if(modelType){config.operation=type=='anomaly'?'score':'predict';config.parameters=spec.features.collectEntries{[(it):'$value']};config.resultField=type=='regressor'?'prediction':type=='anomaly'?'score':''}
            model.addElement([title:'Catalog · '+entry.title,kind:modelType?'invoke':'query',config:config])
        }
    }
    void addItem(Map item,Point point){
        try{
            syncHeader()
            if(selectedId)applyProperties(true)
            if(item.group&&item.group!=graph.group)throw new IllegalArgumentException('Select group '+item.group+' to use this live card')
            String id='node'+(1..1000).find{n->!graph.nodes.any{it.id=='node'+n}}
            Map node=[id:id,kind:item.kind,x:Math.max(0,point.x),y:Math.max(0,point.y),config:WorkspaceStore.JSON.readValue(WorkspaceStore.JSON.writeValueAsString(item.config),Map)]
            WorkflowBlueprint.validate(graph+[nodes:graph.nodes+[node]],false)
            graph.nodes.add(node);if(item.group){demoPeer.selected=false;help.text='Live card: configure the generated peer to join '+item.group}
            selectedId=null;choose(node);refreshCanvas()
        }catch(Exception error){showError(error)}
    }
    void choose(Map node){
        if(selectedId)applyProperties(true)
        node=graph.nodes.find{it.id==node.id}
        if(connecting.selected){
            if(pendingSource==null){pendingSource=node.id;message.text='Now click the destination node.'}
            else{connectNodes(pendingSource,node.id);pendingSource=null;connecting.selected=false;}
        }
        selectedId=node.id;selection.text=node.id+' · '+node.kind
        help.text=[select:'Select: choose a numeric sort field, row key and value field. Model parameters can bind $row.field.',input:'Input begins the flow. Drag its right dot to the next box.',output:'Output ends the flow. Drop a connection onto its left dot.',map:'Map: factor multiplies value. The working example returns 7 × 2 = 14.',filter:'Filter: minimum keeps matching values; rejected inputs produce no result.',reduce:'Reduce sums per runId. Connect directly to Output; totals are incremental.',query:'Query: configure parameters/provider settings. Returned rows become JSON; value becomes row count.',invoke:'Invoke: replace <field> parameters with literals or $value. resultField can select a numeric prediction.'][node.kind]
        properties.text=WorkflowBlueprint.json(node.config);refreshCanvas()
    }
    void applyProperties(boolean propagate=false){
        if(!selectedId)return
        try{Map config=WorkspaceStore.JSON.readValue(properties.text,Map);Map copy=WorkflowBlueprint.parse(WorkflowBlueprint.json(graph));copy.nodes.find{it.id==selectedId}.config=config;WorkflowBlueprint.validate(copy,false);graph=copy;refreshCanvas()}
        catch(Exception error){if(propagate)throw error;showError(error)}
    }
    void removeSelected(){graph.nodes.removeAll{it.id==selectedId};disconnectSelected();selectedId=null;selection.text='Select a node';properties.text='';refreshCanvas()}
    void disconnectSelected(){graph.edges.removeAll{it.from==selectedId||it.to==selectedId};pendingSource=null;refreshCanvas()}
    void showError(Exception error){message.text=error.message?:error.toString();message.toolTipText=message.text}
    Map generated(){prepare();WorkflowBlueprint.checkParameters(graph);WorkflowBlueprint.notebook(graph,this.owner?.projectExplorer?.directory)}
    void generate(){
        try{Map doc=generated();java.nio.file.Path config=null,notebookFile=null
            if(demoPeer.selected){
                def prepared=WorkflowBlueprint.localDemo(graph);doc=prepared.document;config=prepared.config;notebookFile=prepared.file
            }
            def problems=WorkflowBlueprint.fileProblems(doc.layout.workflowDesigner,this.owner?.projectExplorer?.directory)
            if(problems)throw new IllegalArgumentException(problems.join(' '))
            openNotebook.call(doc,notebookFile,config)
            message.text=config?'Ready: click Run notebook. The demo peer and required spaces are prepared.':'Next: Configure peer to join the card group, then Run notebook.'
        }
        catch(Exception error){showError(error);ConsoleLog.error('Workflow notebook generation failed',error);if(this.owner?.frame!=null)JOptionPane.showMessageDialog(this.owner.frame,error.message,'Could not generate workflow notebook',JOptionPane.ERROR_MESSAGE)}
    }
    static void open(NotebookWindow owner){
        def page=owner.active();Map graph=page?.document?.layout?.workflowDesigner?:WorkflowBlueprint.empty(page?(WorkspaceWindow.target(page.group)?:page.document.session.defaultGroup?:'shop'):'shop',page?(WorkspaceWindow.target(page.space)?:page.document.layout.browser?.space?:'orders'):'orders')
        def dialog=new JDialog(owner.frame,'Workflow designer · generate a notebook',false)
        dialog.contentPane=new WorkflowDesigner(owner,graph);dialog.setSize(1200,720);dialog.setLocationRelativeTo(owner.frame);dialog.visible=true
    }
    static class Canvas extends JPanel {
        final WorkflowDesigner editor
        Map dragging
        Point origin,linkPoint
        String linkFrom
        boolean reverseLink
        Canvas(WorkflowDesigner editor){
            this.editor=editor;preferredSize=new Dimension(1800,1000);background=NotebookTheme.PAPER
            transferHandler=new TransferHandler(){
                @Override boolean canImport(TransferHandler.TransferSupport support){support.isDataFlavorSupported(DataFlavor.stringFlavor)}
                @Override boolean importData(TransferHandler.TransferSupport support){try{String text=support.transferable.getTransferData(DataFlavor.stringFlavor).toString();if(text.getBytes('UTF-8').length>262144)return false;Map item=WorkspaceStore.JSON.readValue(text,Map);if(!(item.kind in WorkflowBlueprint.KINDS))return false;editor.addItem(item,support.dropLocation.dropPoint);true}catch(Exception error){editor.showError(error);false}}
            }
            toolTipText='Drag a right-hand output dot to a left-hand input dot. Drag a box body to move it.'
            def mouse=new MouseAdapter(){
                void mousePressed(MouseEvent event){
                    if(!SwingUtilities.isLeftMouseButton(event))return
                    Map port=portAt(event.point,true);reverseLink=false
                    if(!port){port=portAt(event.point,false);reverseLink=port!=null}
                    if(port){linkFrom=port.id;linkPoint=event.point;dragging=null;editor.message.text=reverseLink?'Drag to the right output dot on the source box.':'Drag to the left input dot on the destination box.';repaint();return}
                    Map node=editor.graph.nodes.reverse().find{new Rectangle(it.x as int,it.y as int,170,76).contains(event.point)}
                    if(node){try{editor.choose(node);dragging=editor.graph.nodes.find{it.id==node.id};origin=new Point(event.x-(node.x as int),event.y-(node.y as int))}catch(Exception error){editor.showError(error)}}
                }
                void mouseDragged(MouseEvent event){
                    if(linkFrom){linkPoint=event.point;repaint()}
                    else if(dragging){dragging.x=Math.max(0,event.x-origin.x);dragging.y=Math.max(0,event.y-origin.y);editor.refreshCanvas()}
                }
                void mouseReleased(MouseEvent event){
                    if(linkFrom){Map target=portAt(event.point,reverseLink);if(target){if(reverseLink)editor.connectNodes(target.id,linkFrom);else editor.connectNodes(linkFrom,target.id)};else editor.message.text='Connection cancelled. Drop on a left input dot.';linkFrom=null;linkPoint=null;repaint()}
                    dragging=null
                }
                void mouseMoved(MouseEvent event){editor.canvas.cursor=Cursor.getPredefinedCursor(portAt(event.point,true)||portAt(event.point,false)?Cursor.CROSSHAIR_CURSOR:Cursor.DEFAULT_CURSOR)}
            };addMouseListener(mouse);addMouseMotionListener(mouse)
        }
        @Override String getToolTipText(MouseEvent event){
            Map output=portAt(event.point,true),input=portAt(event.point,false)
            output?'Output: drag to another box’s left input dot.':input?'Input: drop an output connection here, or drag to the source box’s right output dot.':'Drag a box body to move it. Select a box to configure it.'
        }
        Map portAt(Point point,boolean output){editor.graph.nodes.reverse().find{node->
            (output?node.kind!='output':node.kind!='input')&&point.distance((node.x as int)+(output?170:0),(node.y as int)+38)<=12
        }}
        @Override protected void paintComponent(Graphics graphics){
            super.paintComponent(graphics);Graphics2D g=(Graphics2D)graphics.create()
            try{
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON)
                editor.graph.edges.each{edge->Map a=editor.graph.nodes.find{it.id==edge.from},b=editor.graph.nodes.find{it.id==edge.to};if(a&&b){int x=(a.x as int)+170,y=(a.y as int)+38,tx=b.x as int,ty=(b.y as int)+38;g.color=NotebookTheme.MUTED;g.drawLine(x,y,tx,ty);double angle=Math.atan2(ty-y,tx-x);g.drawLine(tx,ty,tx-(int)(10*Math.cos(angle-.4)),ty-(int)(10*Math.sin(angle-.4)));g.drawLine(tx,ty,tx-(int)(10*Math.cos(angle+.4)),ty-(int)(10*Math.sin(angle+.4)))}}
                if(linkFrom&&linkPoint){Map source=editor.graph.nodes.find{it.id==linkFrom};g.color=NotebookTheme.GREEN;g.stroke=new BasicStroke(2f);g.drawLine((source.x as int)+(reverseLink?0:170),(source.y as int)+38,linkPoint.x as int,linkPoint.y as int);g.stroke=new BasicStroke(1f)}
                editor.graph.nodes.each{node->int x=node.x as int,y=node.y as int;g.color=node.id==editor.selectedId?NotebookTheme.LAVENDER:NotebookTheme.CARD;g.fillRoundRect(x,y,170,76,12,12);g.color=NotebookTheme.LINE;g.drawRoundRect(x,y,170,76,12,12);g.color=NotebookTheme.INK;g.font=font.deriveFont(Font.BOLD,13f);g.drawString(node.id+' · '+node.kind,x+10,y+24);g.font=font.deriveFont(11f);String hint=node.config.logicalName?:'value · rowsJson';g.drawString(hint.take(23),x+10,y+46);g.color=NotebookTheme.GREEN;if(node.kind!='input')g.fillOval(x-6,y+32,12,12);if(node.kind!='output')g.fillOval(x+164,y+32,12,12)}
            }finally{g.dispose()}
        }
    }
}
