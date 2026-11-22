/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import javax.swing.*
import java.awt.event.*
import static org.assertj.core.api.Assertions.*
class NotebookScrollingTest {
    @Test void wheelUsesCellUntilItsBoundaryThenReachesNotebookInBothDirections(){
        SwingUtilities.invokeAndWait{
            def cell=new JScrollPane(new JTextArea(('code\n')*100))
            def body=new JPanel();body.add(cell)
            def notebook=new JScrollPane(body)
            cell.setSize(200,100);cell.doLayout();cell.viewport.viewSize=cell.viewport.view.preferredSize
            cell.verticalScrollBar.value=30
            int local=0,parent=0
            cell.mouseWheelListeners.each{cell.removeMouseWheelListener(it)}
            notebook.mouseWheelListeners.each{notebook.removeMouseWheelListener(it)}
            cell.addMouseWheelListener({local++} as MouseWheelListener)
            notebook.addMouseWheelListener({parent++;assertThat(it.preciseWheelRotation).isEqualTo(it.wheelRotation<0?-0.5d:0.5d)} as MouseWheelListener)
            NotebookScrolling.install(cell);NotebookScrolling.install(cell)
            def wheel={int direction->cell.dispatchEvent(new MouseWheelEvent(cell,MouseEvent.MOUSE_WHEEL,1,0,5,5,5,5,0,false,MouseWheelEvent.WHEEL_UNIT_SCROLL,3,direction,direction*0.5d))}
            wheel(1);wheel(-1)
            assertThat(local).isZero();assertThat(parent).isZero()
            cell.verticalScrollBar.value=cell.verticalScrollBar.maximum-cell.verticalScrollBar.visibleAmount;wheel(1)
            cell.verticalScrollBar.value=0;wheel(-1)
            assertThat(parent).isEqualTo(2);assertThat(local).isZero()
            cell.verticalScrollBar.visible=false;wheel(1)
            assertThat(parent).isEqualTo(3)
        }
    }
}
