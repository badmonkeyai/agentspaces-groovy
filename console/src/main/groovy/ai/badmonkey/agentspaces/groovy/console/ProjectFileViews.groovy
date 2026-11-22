/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import javax.swing.*
import javax.swing.table.*
import javax.swing.tree.*
import javax.swing.text.*
import javax.imageio.ImageIO
import java.awt.*
import java.awt.event.*
import java.awt.image.BufferedImage
import java.nio.file.*
import java.util.List
import java.util.regex.Pattern

/** Read-only project previews. File IO/decoding stays off the event thread. */
class ProjectFileViews implements AutoCloseable {
    static final long MAX_TEXT=4L*1024*1024, MAX_IMAGE=32L*1024*1024
    static final Set<String> SOURCES=['java','clj','cljs','cljc','edn','txt','log','yaml','yml','xml','properties','sql','py','js','ts','css','html','htm','sh','kt','scala','gradle','toml','ini'] as Set
    static final Set<String> IMAGES=['png','jpg','jpeg','gif','bmp','wbmp','tif','tiff'] as Set
    final NotebookWindow window
    final Map<Path,JDialog> dialogs=[:]
    final Set<Path> loading=[] as Set
    Closure systemOpener={Path file->
        if(!Desktop.isDesktopSupported()||!Desktop.desktop.isSupported(Desktop.Action.OPEN))throw new IOException('No system app launcher is available on this desktop')
        Desktop.desktop.open(file.toFile())
    }
    boolean closed
    ProjectFileViews(NotebookWindow window){this.window=window}
    static String extension(Path file){String name=file.fileName.toString().toLowerCase(Locale.ROOT);int dot=name.lastIndexOf('.');dot<0?'':name.substring(dot+1)}
    static String kind(Path file){
        if(NotebookFiles.notebook(file))return 'notebook'
        String ext=extension(file)
        if(ext in ['csv','tsv'])return 'table'
        if(ext=='json')return 'json'
        if(ext in ['md','markdown'])return 'markdown'
        if(ext in IMAGES)return 'image'
        if(ext in SOURCES||file.fileName.toString() in ['Dockerfile','Makefile','.gitignore','.env'])return 'source'
        'system'
    }
    void openSystem(Path file){
        window.projectExplorer.io.submit{
            try{if(!Files.isRegularFile(file))throw new IOException('File does not exist: '+file);systemOpener.call(file)}
            catch(Exception e){failure(file,e,false)}
        }
    }
    void open(Path file){
        file=file.toAbsolutePath().normalize()
        if(kind(file)=='system'){openSystem(file);return}
        if(dialogs[file]?.displayable){dialogs[file].toFront();return}
        if(!loading.add(file))return
        Path chosen=file
        window.projectExplorer.io.submit{
            try{Map data=load(chosen);WorkspaceWindow.later{loading.remove(chosen);if(!closed)show(chosen,data)}}
            catch(Exception e){WorkspaceWindow.later{loading.remove(chosen)};failure(chosen,e,true)}
        }
    }
    void failure(Path file,Exception error,boolean offerSystem){
        ConsoleLog.error('Project file open failed: '+file,error)
        WorkspaceWindow.later{
            if(closed)return
            window.status.text='Cannot open '+file.fileName+': '+error.message
            if(offerSystem){int choice=JOptionPane.showOptionDialog(window.frame,error.message,'Cannot preview '+file.fileName,JOptionPane.DEFAULT_OPTION,JOptionPane.ERROR_MESSAGE,null,['Open in system app','Cancel'] as Object[],'Cancel');if(choice==0)openSystem(file)}
            else JOptionPane.showMessageDialog(window.frame,error.message,'Cannot open '+file.fileName,JOptionPane.ERROR_MESSAGE)
        }
    }
    static Map load(Path file){
        if(!Files.isRegularFile(file))throw new IOException('File does not exist: '+file)
        String type=kind(file)
        if(type=='image'){
            if(Files.size(file)>MAX_IMAGE)throw new IOException('Image exceeds the 32 MiB preview limit')
            BufferedImage image
            ImageIO.createImageInputStream(file.toFile()).withCloseable{input->
                def readers=ImageIO.getImageReaders(input)
                if(!readers.hasNext())throw new IOException('No built-in image decoder for this file')
                def reader=readers.next()
                try{reader.input=input;if((long)reader.getWidth(0)*reader.getHeight(0)>30000000L)throw new IOException('Image exceeds the 30 megapixel preview limit');image=reader.read(0)}finally{reader.dispose()}
            }
            return [kind:type,image:image]
        }
        if(Files.size(file)>MAX_TEXT)throw new IOException('File exceeds the 4 MiB preview limit; use the system app')
        String source=Files.readString(file).replaceFirst(/^\uFEFF/,'')
        if(source.indexOf(0)>=0)throw new IOException('Binary content cannot be previewed as text')
        if(type=='table'){
            List rows=fuzzycsv.FuzzyCSV.parseCsv(source,extension(file)=='tsv'?'\t' as char:',' as char)
            int columns=rows.collect{it.length}.max()?:0
            if(columns>200)throw new IOException('Table exceeds the 200-column preview limit')
            List headers=columns?(0..<columns).collect{i->rows[0].length>i&&rows[0][i]?rows[0][i]:'Column '+(i+1)}:[]
            return [kind:type,headers:headers,rows:rows.drop(1).take(10000).collect{row->(0..<columns).collect{i->i<row.length?row[i]:''}},total:Math.max(0,rows.size()-1)]
        }
        if(type=='json'){
            def node=WorkspaceStore.JSON.copy().enable(com.fasterxml.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).readTree(source)
            if(node==null)throw new IOException('JSON file is empty')
            String formatted=WorkspaceStore.JSON.writerWithDefaultPrettyPrinter().writeValueAsString(node)
            return [kind:type,tree:jsonNode('$',node),source:formatted,document:styledSource(formatted,'json')]
        }
        [kind:type,source:source,extension:extension(file),document:styledSource(source,extension(file))]
    }
    void show(Path file,Map data){
        def dialog=new JDialog(window.frame,file.fileName.toString()+' · Preview',false)
        dialog.defaultCloseOperation=WindowConstants.DISPOSE_ON_CLOSE
        def content=new JPanel(new BorderLayout(6,6));content.border=BorderFactory.createEmptyBorder(8,10,8,10)
        def toolbar=new JPanel(new BorderLayout());def path=new JLabel(file.toString());path.putClientProperty('html.disable',true);path.toolTipText=file.toString();toolbar.add(path,BorderLayout.CENTER)
        def actions=new JPanel(new FlowLayout(FlowLayout.RIGHT,4,0));actions.add(WorkspaceWindow.button('Reload'){dialog.dispose();open(file)});actions.add(WorkspaceWindow.button('Open in system app'){openSystem(file)});toolbar.add(actions,BorderLayout.EAST);content.add(toolbar,BorderLayout.NORTH)
        content.add(component(data,file.parent),BorderLayout.CENTER);dialog.contentPane=content;dialog.setSize(960,680);dialog.setLocationRelativeTo(window.frame)
        dialogs[file]=dialog;window.projectExplorer.refreshWorking();dialog.addWindowListener(new WindowAdapter(){@Override void windowClosed(WindowEvent e){if(dialogs[file]?.is(dialog))dialogs.remove(file);window.projectExplorer.refreshWorking()}})
        dialog.visible=true;window.projectExplorer.refreshWorking()
    }
    static JComponent component(Map data,Path base=null){
        switch(data.kind){
            case 'table':return table(data)
            case 'json':
                def tabs=new JTabbedPane();def tree=new JTree(data.tree as DefaultMutableTreeNode);tree.accessibleContext.accessibleName='JSON structure';tree.cellRenderer=new DefaultTreeCellRenderer(){@Override Component getTreeCellRendererComponent(JTree t,Object v,boolean s,boolean e,boolean l,int r,boolean f){def label=super.getTreeCellRendererComponent(t,v,s,e,l,r,f);label.putClientProperty('html.disable',true);label}};tabs.addTab('Structure',new JScrollPane(tree));tabs.addTab('Formatted JSON',source(data.source as String,'json',data.document as StyledDocument));return tabs
            case 'markdown':
                def tabs=new JTabbedPane();tabs.addTab('Preview',new JScrollPane(MarkdownView.render(data.source as String,base)));tabs.addTab('Source',source(data.source as String,'md',data.document as StyledDocument));return tabs
            case 'image':return image(data.image as BufferedImage)
            default:return source(data.source as String,data.extension as String,data.document as StyledDocument)
        }
    }
    static JComponent table(Map data){
        def model=new DefaultTableModel(data.rows.collect{it as Object[]} as Object[][],data.headers as Object[]){@Override boolean isCellEditable(int r,int c){false}}
        def table=new JTable(model);table.accessibleContext.accessibleName='CSV data table';table.autoResizeMode=JTable.AUTO_RESIZE_OFF;table.autoCreateRowSorter=true;table.fillsViewportHeight=true;table.cellSelectionEnabled=true;table.rowHeight=24
        def renderer=new DefaultTableCellRenderer(){@Override Component getTableCellRendererComponent(JTable t,Object v,boolean s,boolean f,int r,int c){def label=super.getTableCellRendererComponent(t,v,s,f,r,c);label.putClientProperty('html.disable',true);label.toolTipText=v==null?null:'Value: '+v;return label}}
        table.setDefaultRenderer(Object,renderer)
        def headerRenderer=table.tableHeader.defaultRenderer
        table.tableHeader.defaultRenderer={JTable t,Object v,boolean s,boolean f,int r,int c->
            def label=headerRenderer.getTableCellRendererComponent(t,v,s,f,r,c);if(label instanceof JComponent)label.putClientProperty('html.disable',true);label
        } as TableCellRenderer
        int columns=model.columnCount
        columns.times{c->
            int length=data.headers[c].toString().length();data.rows.take(100).each{length=Math.max(length,it[c].toString().length())};table.columnModel.getColumn(c).preferredWidth=Math.min(360,Math.max(100,length*8+24))
            if(data.rows&&data.rows.every{!it[c]||it[c]==~ /[-+]?(?:\d+(?:\.\d*)?|\.\d+)(?:[eE][-+]?\d+)?/}){
                (table.rowSorter as TableRowSorter).setComparator(c,{a,b->!a?(!b?0:-1):!b?1:new BigDecimal(a.toString()).compareTo(new BigDecimal(b.toString()))} as Comparator)
            }
        }
        def search=new JTextField(24);search.accessibleContext.accessibleName='Filter CSV rows';def count=new JLabel()
        long[] version=[0L]
        Closure apply={String needle,BitSet matches->
            (table.rowSorter as TableRowSorter).rowFilter=needle?new RowFilter(){@Override boolean include(RowFilter.Entry entry){matches.get(entry.identifier as int)}}:null
            count.text="${table.rowCount} / ${data.rows.size()} rows · ${columns} columns"+(data.total>data.rows.size()?" · preview of ${data.total} rows":'')
        }
        Closure calculate={String needle->BitSet matches=new BitSet(data.rows.size());data.rows.eachWithIndex{row,i->if(!needle||row.any{it.toString().toLowerCase(Locale.ROOT).contains(needle)})matches.set(i)};matches}
        def debounce=new javax.swing.Timer(150,null);debounce.repeats=false
        debounce.addActionListener{
            String needle=search.text.toLowerCase(Locale.ROOT);long expected=version[0]
            Thread.ofVirtual().start{BitSet matches=calculate(needle);WorkspaceWindow.later{if(version[0]==expected)apply(needle,matches)}}
        }
        WorkspaceWindow.changed(search.document){
            version[0]++
            if(data.rows.size()<=200){String needle=search.text.toLowerCase(Locale.ROOT);apply(needle,calculate(needle))}
            else debounce.restart()
        }
        apply('',new BitSet())
        def top=new JPanel(new BorderLayout(8,4));top.add(new JLabel('Filter rows'),BorderLayout.WEST);top.add(search,BorderLayout.CENTER);top.add(count,BorderLayout.EAST)
        def panel=new JPanel(new BorderLayout(4,6));panel.add(top,BorderLayout.NORTH);panel.add(new JScrollPane(table),BorderLayout.CENTER);panel
    }
    static DefaultMutableTreeNode jsonNode(String name,def value,int depth=0,Map budget=[remaining:5000]){
        String label=name+(value.isObject()?' { '+value.size()+' }':value.isArray()?' [ '+value.size()+' ]':': '+value.toString())
        def node=new DefaultMutableTreeNode(label);budget.remaining--
        if(value.isContainerNode()){
            if(depth>=40){node.add(new DefaultMutableTreeNode('Nested content: see Formatted JSON'));return node}
            int count=0
            if(value.isObject()){value.fields().each{entry->if(count<1000&&budget.remaining>0){count++;node.add(jsonNode(entry.key,entry.value,depth+1,budget))}}}
            else value.each{child->if(count<1000&&budget.remaining>0)node.add(jsonNode('['+(count++)+']',child,depth+1,budget))}
            if(count<value.size())node.add(new DefaultMutableTreeNode('Tree preview limited; see Formatted JSON for all content'))
        }
        node
    }
    static StyledDocument styledSource(String text,String language){
        def doc=new DefaultStyledDocument();doc.insertString(0,text,null)
        def base=new SimpleAttributeSet();StyleConstants.setForeground(base,new Color(0x1e2d41));doc.setCharacterAttributes(0,doc.length,base,true)
        Pattern tokens=Pattern.compile('(?s)("(?:\\\\.|[^"\\\\])*"|\'(?:\\\\.|[^\'\\\\])*\')|(/\\*.*?\\*/|//[^\\r\\n]*|(?m:^\\s*;[^\\r\\n]*))|\\b(class|interface|enum|record|public|private|protected|static|final|void|return|new|if|else|try|catch|throw|import|package|def|defn|let|fn|ns|require|true|false|null|nil|for|while|extends|implements)\\b|\\b\\d+(?:\\.\\d+)?\\b')
        def matcher=tokens.matcher(text)
        while(matcher.find()){
            def style=new SimpleAttributeSet();StyleConstants.setForeground(style,new Color(matcher.group(1)!=null?0x9b3c18:matcher.group(2)!=null?0x58735a:Character.isDigit(text.charAt(matcher.start()))?0x075e8a:0x6b34a0));doc.setCharacterAttributes(matcher.start(),matcher.end()-matcher.start(),style,true)
        }
        doc
    }
    static JComponent source(String text,String language,StyledDocument prepared=null){
        def area=new JTextPane(prepared?:styledSource(text,language)){@Override boolean getScrollableTracksViewportWidth(){false}}
        area.editable=false;area.font=new Font(Font.MONOSPACED,Font.PLAIN,13);area.accessibleContext.accessibleName='Read-only '+language+' source'
        area.caretPosition=0
        def lines=new JTextArea((1..Math.max(1,text.count('\n')+1)).join('\n'));lines.editable=false;lines.font=area.font;lines.background=new Color(0xf1f3f6);lines.foreground=Color.GRAY;lines.border=BorderFactory.createEmptyBorder(3,6,0,6)
        def scroll=new JScrollPane(area);scroll.setRowHeaderView(lines);scroll
    }
    static JComponent image(BufferedImage image){
        def label=new JLabel(new ImageIcon(image));label.horizontalAlignment=SwingConstants.CENTER
        def scroll=new JScrollPane(label);scroll.accessibleContext.accessibleName='Image preview'
        def zoom=new JComboBox(['Fit','25%','50%','100%','200%'] as String[])
        Closure resize={
            double scale=zoom.selectedItem=='Fit'?Math.min(1d,Math.min(Math.max(1,scroll.viewport.width-12)/(double)image.width,Math.max(1,scroll.viewport.height-12)/(double)image.height)):zoom.selectedItem.toString().replace('%','').toDouble()/100d
            int w=Math.max(1,(int)(image.width*scale)),h=Math.max(1,(int)(image.height*scale));label.icon=new ImageIcon(scale==1d?image:image.getScaledInstance(w,h,Image.SCALE_FAST))
        }
        zoom.addActionListener{resize.call()};scroll.viewport.addComponentListener(new ComponentAdapter(){@Override void componentResized(ComponentEvent e){if(zoom.selectedItem=='Fit')resize.call()}})
        def tools=new JPanel(new FlowLayout(FlowLayout.LEFT));tools.add(new JLabel("${image.width} × ${image.height} px · Zoom"));tools.add(zoom)
        def panel=new JPanel(new BorderLayout());panel.add(tools,BorderLayout.NORTH);panel.add(scroll,BorderLayout.CENTER);panel
    }
    @Override void close(){closed=true;dialogs.values().toList().each{it.dispose()};dialogs.clear()}
}
