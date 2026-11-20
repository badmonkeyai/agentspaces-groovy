/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import javax.swing.*
import java.awt.Color
import java.awt.image.BufferedImage
import static org.assertj.core.api.Assertions.*
class EditorPresencePainterTest {
    @Test void remoteCaretPaintsAtEndOfDocumentWithoutChangingLocalCaret(){
        SwingUtilities.invokeAndWait{
            def area=new JTextArea('println 42');area.setSize(400,100);area.caretPosition=2
            Color color=new Color(147,51,234)
            area.highlighter.addHighlight(area.document.length,area.document.length,new EditorPresenceView.CursorPainter(color))
            def image=new BufferedImage(400,100,BufferedImage.TYPE_INT_RGB)
            def graphics=image.createGraphics();try{area.paint(graphics)}finally{graphics.dispose()}
            int pixels=0
            for(int x=0;x<400;x++)for(int y=0;y<100;y++)if(image.getRGB(x,y)==color.RGB)pixels++
            assertThat(pixels).isGreaterThan(5)
            assertThat(area.caretPosition).isEqualTo(2)
        }
    }
}
