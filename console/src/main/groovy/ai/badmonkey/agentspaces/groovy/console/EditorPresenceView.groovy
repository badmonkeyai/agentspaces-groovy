/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import javax.swing.*
import javax.swing.text.*
import java.awt.*
import java.util.List
/** Decorations never change source, the local caret, or scroll position. */
class EditorPresenceView {
    static JTextComponent editor(Map v){(v?.editor?.textEditor?:v?.markdownEditor?:v?.noteEditor) as JTextComponent}
    static Map location(WorkspaceWindow page,WorkspaceWindow publisher,CollaborationSession session){
        if(page==null||(!page.is(publisher)&&page.sharedLink==null))return null
        def text=editor(page.cards[page.selectedBlock])
        [notebook:page.document.id,owner:page.sharedLink?.owner?.toString()?.tokenize('/')?.first()?:session.runtime.identity().peerId().value(),file:page.file?.fileName?.toString()?:page.document.title,cell:page.selectedBlock?:'',dot:text?.caret?.dot?:0,mark:text?.caret?.mark?:0]
    }
    static void render(WorkspaceWindow page,List<Map> locations,String localPeer,String owner){
        String documentOwner=owner?.tokenize('/')?.first()?:localPeer
        Map byCell=locations.findAll{!it.issuer.startsWith(localPeer+'/')&&it.owner?.tokenize('/')?.first()==documentOwner&&it.notebook==page.document.id}.groupBy{it.cell}
        page.cards.each{id,v->
            def text=editor(v)
            def peers=byCell[id]?:[]
            List fingerprint=[v.sourceRevision?:0,peers.collect{[it.issuer,it.nickname,it.color,it.dot,it.mark]}]
            if(v.remotePresenceFingerprint==fingerprint)return
            v.remotePresenceFingerprint=fingerprint
            (v.remoteCursorTags?:[]).each{text?.highlighter?.removeHighlight(it)};v.remoteCursorTags=[]
            JLabel label=v.remotePresenceLabel
            if(label==null&&peers.empty)return
            if(label==null){label=new JLabel();label.border=BorderFactory.createEmptyBorder(2,12,3,12);v.card.add(label,BorderLayout.SOUTH);v.remotePresenceLabel=label}
            boolean wasVisible=label.visible
            List<String> names=[]
            peers.each{p->
                Color color=Color.decode(p.color as String)
                int dot=Math.max(0,Math.min((p.dot?:0) as int,text?.document?.length?:0)),mark=Math.max(0,Math.min((p.mark?:0) as int,text?.document?.length?:0))
                int line=text?text.document.defaultRootElement.getElementIndex(dot):0
                int column=text?dot-text.document.defaultRootElement.getElement(line).startOffset:0
                String name=(p.nickname as String).take(40).replace('&','&amp;').replace('<','&lt;').replace('>','&gt;')
                names.add('<span style="color:'+p.color+'">'+name+' · '+(line+1)+':'+(column+1)+'</span>')
                if(text){
                    if(dot!=mark)v.remoteCursorTags.add(text.highlighter.addHighlight(Math.min(dot,mark),Math.max(dot,mark),new DefaultHighlighter.DefaultHighlightPainter(new Color(color.red,color.green,color.blue,55))))
                    v.remoteCursorTags.add(text.highlighter.addHighlight(dot,dot,new CursorPainter(color)))
                }
            }
            label.text=names?'<html>'+names.join('&nbsp;&nbsp;&nbsp;')+'</html>':'';label.visible=!peers.empty
            if(peers)label.foreground=Color.decode(peers[0].color as String)
            if(wasVisible!=label.visible)v.card.revalidate()
        }
    }
    static class CursorPainter extends LayeredHighlighter.LayerPainter {
        final Color color
        CursorPainter(Color color){this.color=color}
        void paint(Graphics g,int start,int end,Shape bounds,JTextComponent c){draw(g,start,c)}
        Shape paintLayer(Graphics g,int start,int end,Shape bounds,JTextComponent c,View view){draw(g,start,c)}
        private Shape draw(Graphics g,int offset,JTextComponent c){try{Rectangle r=c.modelToView2D(offset).bounds;g.color=color;g.fillRect((int)r.x,(int)r.y,2,(int)r.height);g.fillRect((int)r.x,(int)r.y,6,3);return r}catch(BadLocationException ignored){return null}}
    }
}
