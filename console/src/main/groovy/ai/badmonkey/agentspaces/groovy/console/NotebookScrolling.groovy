/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import javax.swing.*
import java.awt.*
import java.awt.event.*

/** Keep nested editors scrollable, then continue naturally through the notebook. */
class NotebookScrolling {
    static void install(Component component){
        if(component instanceof JScrollPane && !(component instanceof SyntaxScrollPane) && !component.getClientProperty('agentspaces.scrollChain')){
            JScrollPane pane=(JScrollPane)component
            bind(pane)
            pane.addPropertyChangeListener('UI',{event->bind(pane)} as java.beans.PropertyChangeListener)
        }
        if(component instanceof Container)component.components.each{install(it)}
    }
    private static void bind(JScrollPane pane){
        def previous=pane.getClientProperty('agentspaces.scrollChain')
        def delegates=pane.mouseWheelListeners.findAll{!it.is(previous)}
        pane.mouseWheelListeners.each{pane.removeMouseWheelListener(it)}
        MouseWheelListener handler={MouseWheelEvent event->
            if(!scroll(pane,event))delegates.each{it.mouseWheelMoved(event)}
        } as MouseWheelListener
        pane.putClientProperty('agentspaces.scrollChain',handler)
        pane.addMouseWheelListener(handler)
    }
    /** Handle precise rotation ourselves; zero whole-wheel ticks still carry trackpad movement. */
    static boolean scroll(JScrollPane pane,MouseWheelEvent event){
        if(!pane.wheelScrollingEnabled||event.controlDown||event.metaDown||event.altDown)return false
        boolean horizontal=event.shiftDown
        JScrollBar bar=horizontal?pane.horizontalScrollBar:pane.verticalScrollBar
        double rotation=event.preciseWheelRotation
        if(rotation==0)return false
        int direction=rotation<0?-1:1
        boolean room=bar.visible && (direction<0?bar.value>bar.minimum:bar.value+bar.visibleAmount<bar.maximum)
        if(room){
            String key=horizontal?'agentspaces.wheelX':'agentspaces.wheelY'
            double remainder=(pane.getClientProperty(key)?:0d) as double
            if(remainder*rotation<0)remainder=0d
            int increment=event.scrollType==MouseWheelEvent.WHEEL_BLOCK_SCROLL?Math.max(1,bar.getBlockIncrement(direction)):Math.max(1,bar.getUnitIncrement(direction))*event.scrollAmount
            double pixels=remainder+rotation*increment
            int delta=(int)pixels
            pane.putClientProperty(key,pixels-delta)
            bar.value=Math.max(bar.minimum,Math.min(bar.maximum-bar.visibleAmount,bar.value+delta))
            event.consume();return true
        }
        pane.putClientProperty(horizontal?'agentspaces.wheelX':'agentspaces.wheelY',0d)
        JScrollPane parent=(JScrollPane)SwingUtilities.getAncestorOfClass(JScrollPane,pane)
        if(parent==null)return false
        Point point=SwingUtilities.convertPoint(pane,event.point,parent)
        def forwarded=new MouseWheelEvent(parent,event.getID(),event.getWhen(),event.getModifiersEx(),(int)point.x,(int)point.y,event.getXOnScreen(),event.getYOnScreen(),event.clickCount,event.popupTrigger,event.scrollType,event.scrollAmount,event.wheelRotation,event.preciseWheelRotation)
        parent.dispatchEvent(forwarded);event.consume();true
    }
    /** RTextScrollPane retains its gutter/folding, while UI refreshes cannot bypass routing. */
    static class SyntaxScrollPane extends org.fife.ui.rtextarea.RTextScrollPane {
        SyntaxScrollPane(org.fife.ui.rtextarea.RTextArea area){super(area)}
        @Override protected void processMouseWheelEvent(MouseWheelEvent event){
            if(!NotebookScrolling.scroll(this,event))super.processMouseWheelEvent(event)
        }
    }
}
