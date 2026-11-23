/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import javax.swing.*
import java.awt.*
import java.awt.geom.*
import java.util.List

/** Small resolution-independent line icons; no platform font or image dependency. */
class NotebookIcons implements Icon {
    static final Map<String,String> ACTIONS=[
        'Configure peer…':'settings','Save':'save','Save as…':'saveAs','Find / replace…':'search','Undo delete':'undo',
        '■ Interrupt':'stop','▶ Run':'play','Stop':'stop','Refresh objects':'refresh',
        'Edit Markdown':'edit','Preview':'preview','Open notebook / script…':'open','Close tab':'close'
    ].asImmutable()
    final String kind
    NotebookIcons(String kind){this.kind=kind}
    int getIconWidth(){18}
    int getIconHeight(){18}
    static void decorate(JButton button,String label){
        String kind=ACTIONS[label]
        if(!kind)return
        button.text='';button.icon=new NotebookIcons(kind)
        button.toolTipText=label=='Configure peer…'?'Configure peer':label=='Save as…'?'Save as… — save to another file':label=='▶ Run'?'Run cell':label=='■ Interrupt'?'Interrupt execution':label
        button.accessibleContext.accessibleName=label=='▶ Run'?'Run cell':label=='■ Interrupt'?'Interrupt execution':label
        button.margin=new Insets(5,6,5,6)
        button.putClientProperty('JButton.minimumWidth',30)
        button.preferredSize=new Dimension(32,30)
    }
    void paintIcon(Component component,Graphics original,int x,int y){
        Graphics2D g=(Graphics2D)original.create()
        try{
            g.translate(x,y);g.scale(0.75d,0.75d)
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON)
            g.color=component.enabled?component.foreground:NotebookTheme.MUTED.brighter()
            g.stroke=new BasicStroke(1.7f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND)
            switch(kind){
                case 'save':case 'saveAs':
                    path(g,[[4,3],[17,3],[21,7],[21,21],[3,21],[3,3],[4,3]])
                    path(g,[[7,3],[7,9],[16,9],[16,3]])
                    g.draw(new Rectangle2D.Double(7,14,10,7))
                    if(kind=='saveAs'){g.color=NotebookTheme.CARD;g.fill(new Ellipse2D.Double(12,12,12,12));g.color=component.enabled?NotebookTheme.GREEN:NotebookTheme.MUTED;path(g,[[15,20],[20,15],[22,17],[17,22],[14,23],[15,20]])};break
                case 'search':g.draw(new Ellipse2D.Double(3,3,12,12));path(g,[[14,14],[21,21]]);break
                case 'undo':path(g,[[8,4],[3,9],[8,14]]);path(g,[[3,9],[14,9]]);g.draw(new Arc2D.Double(9,9,12,12,-90,180,Arc2D.OPEN));break
                case 'stop':g.fill(new RoundRectangle2D.Double(5,5,14,14,2,2));break
                case 'play':def p=new Path2D.Double();p.moveTo(7,3);p.lineTo(21,12);p.lineTo(7,21);p.closePath();g.fill(p);break
                case 'refresh':g.draw(new Arc2D.Double(4,4,16,16,35,285,Arc2D.OPEN));path(g,[[16,3],[20,7],[21,2]]);break
                case 'edit':path(g,[[4,16],[16,4],[20,8],[8,20],[3,21],[4,16]]);path(g,[[13,7],[17,11]]);break
                case 'preview':def p=new Path2D.Double();p.moveTo(2,12);p.curveTo(7,3,17,3,22,12);p.curveTo(17,21,7,21,2,12);g.draw(p);g.draw(new Ellipse2D.Double(9,9,6,6));break
                case 'print':
                    g.draw(new Rectangle2D.Double(6,2,12,7));g.draw(new RoundRectangle2D.Double(2,8,20,10,2,2));g.color=NotebookTheme.CARD;g.fill(new Rectangle2D.Double(6,13,12,9));g.color=component.foreground;g.draw(new Rectangle2D.Double(6,13,12,9));path(g,[[9,16],[15,16]]);path(g,[[9,19],[15,19]]);break
                case 'project':
                    g.draw(new RoundRectangle2D.Double(3,3,18,18,2,2));g.draw(new Rectangle2D.Double(6,7,4,4));path(g,[[13,8],[18,8]]);g.draw(new Rectangle2D.Double(6,14,4,4));path(g,[[13,15],[18,15]]);break
                case 'open':path(g,[[3,19],[3,5],[10,5],[12,8],[21,8],[21,11]]);path(g,[[3,20],[7,11],[23,11],[19,20],[3,20]]);break
                case 'paneLeft':case 'paneRight':case 'paneBottom':
                    g.draw(new RoundRectangle2D.Double(3,4,18,16,2,2))
                    if(kind=='paneLeft'){g.draw(new Line2D.Double(9,4,9,20));if(component instanceof AbstractButton&&component.selected)g.fill(new Rectangle2D.Double(4,5,4,14))}
                    if(kind=='paneRight'){g.draw(new Line2D.Double(15,4,15,20));if(component instanceof AbstractButton&&component.selected)g.fill(new Rectangle2D.Double(16,5,4,14))}
                    if(kind=='paneBottom'){g.draw(new Line2D.Double(3,14,21,14));if(component instanceof AbstractButton&&component.selected)g.fill(new Rectangle2D.Double(4,15,16,4))};break
                case 'focus':path(g,[[3,9],[3,3],[9,3]]);path(g,[[15,3],[21,3],[21,9]]);path(g,[[21,15],[21,21],[15,21]]);path(g,[[9,21],[3,21],[3,15]]);break
                case 'settings':
                    g.draw(new Ellipse2D.Double(6,6,12,12));g.draw(new Ellipse2D.Double(10,10,4,4))
                    8.times{i->double a=i*Math.PI/4;path(g,[[12+8*Math.cos(a),12+8*Math.sin(a)],[12+11*Math.cos(a),12+11*Math.sin(a)]])};break
                case 'close':path(g,[[6,6],[18,18]]);path(g,[[18,6],[6,18]]);break
            }
        }finally{g.dispose()}
    }
    private static void path(Graphics2D g,List points){
        def p=new Path2D.Double();points.eachWithIndex{point,i->if(i==0)p.moveTo((double)point[0],(double)point[1]);else p.lineTo((double)point[0],(double)point[1])};g.draw(p)
    }
}
