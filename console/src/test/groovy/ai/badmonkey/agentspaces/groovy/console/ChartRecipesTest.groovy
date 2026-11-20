/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.util.concurrent.TimeUnit
import javax.imageio.ImageIO
import static org.assertj.core.api.Assertions.*

class ChartRecipesTest {
    @Test @Timeout(50L) void everyChartExecutesInAWorkerAndRendersOffline(){
        def session=new IsolatedSession()
        try{
            session.start(NotebookTemplates.localConfiguration(),'shop').get(15,TimeUnit.SECONDS)
            ChartRecipes.ENTRIES.each{entry->
                def blocks=ChartRecipes.build(entry.id,'shop','orders');session.runNotebook(blocks).get(10,TimeUnit.SECONDS)
                Map chart=session.lastResult as Map
                assertThat(NotebookCharts.isChart(chart)).isTrue()
                def image=ImageIO.read(new ByteArrayInputStream(NotebookCharts.png(chart)))
                assertThat(image.width).isEqualTo(760);assertThat(image.height).isEqualTo(440)
                assertThat(image.getRGB(0,0,760,440,null,0,760).count{it!=java.awt.Color.WHITE.RGB} as int).isGreaterThan(1000)
                assertThat(NotebookCharts.html(chart)).contains('data:image/png;base64,','<figure>')
                if(entry.id=='chart-space')assertThat([chart.x,chart.y].transpose().collectEntries{[(it[0]):it[1]]}).containsEntry('EU',170d).containsEntry('US',80d)
            }
        }finally{session.close()}
    }
    @Test void invalidSpecsAreRefusedAndHtmlExportEmbedsAnEscapedPlot(){
        assertThatThrownBy{NotebookCharts.plot('line','bad',[1],[Double.NaN])}.isInstanceOf(IllegalArgumentException)
        assertThatThrownBy{NotebookCharts.plot('bar','bad',[1,2],[1])}.isInstanceOf(IllegalArgumentException)
        assertThatThrownBy{NotebookCharts.plot('pie','bad',['x'],[-1])}.isInstanceOf(IllegalArgumentException)
        assertThatThrownBy{NotebookCharts.plot('line','bad',(1..201).toList(),(1..201).toList())}.isInstanceOf(IllegalArgumentException)
        def kernel=new SessionKernel()
        try{
            Map chart=NotebookCharts.plot('bar','<script>unsafe</script>',['x'],[1])
            Map doc=NotebookTemplates.simple('42');String id=doc.blocks[0].id
            def snapshot=NotebookSnapshot.capture(doc,[runs:[(id):[result:chart]],statuses:[:],outputs:[:]],kernel,null)
            String html=new NotebookHtmlExporter().export(snapshot)
            assertThat(html).contains('data:image/png;base64,','&lt;script&gt;unsafe&lt;/script&gt;').doesNotContain('<script>unsafe')
        }finally{kernel.close()}
    }
}
