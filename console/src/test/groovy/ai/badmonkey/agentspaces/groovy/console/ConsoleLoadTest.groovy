/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import java.nio.file.*
import java.util.concurrent.*
import static org.assertj.core.api.Assertions.*

/** Reproducible display load, separate from fabric throughput or transport benchmarks. */
@EnabledIfSystemProperty(named='console.performance',matches='true')
class ConsoleLoadTest {
    @Test void editingRemainsResponsiveForSixtySecondsAtOneThousandEventsPerSecond() {
        WorkspaceWindow window
        Path temp=Files.createTempDirectory('console-load-')
        def fixture=new ConsolePeerTest(temp:temp)
        Path yaml=fixture.config('load',ConsolePeerTest.port())
        Map doc=WorkspaceStore.empty();doc.blocks[0].source='n = 1'
        List<Double> latencies=[]
        try{
            SwingUtilities.invokeAndWait{window=new WorkspaceWindow(doc,null,yaml);window.startSession()}
            ConsolePeerTest.until{window.observations!=null}
            def editor=window.cards[doc.blocks[0].id].editor.textEditor
            for(int second=0;second<60;second++){
                long start=System.nanoTime()
                for(int i=0;i<1000;i++){
                    window.observations.record([kind:'SYNTHETIC_LOAD',group:'shop',space:'orders',entryId:"$second-$i".toString()])
                    window.handleEvent([block:doc.blocks[0].id,output:'output under load\n'])
                }
                long sent=System.nanoTime()
                SwingUtilities.invokeAndWait{editor.document.insertString(editor.document.length,' ',null)}
                latencies.add((System.nanoTime()-sent)/1_000_000d)
                long remaining=TimeUnit.SECONDS.toNanos(1)-(System.nanoTime()-start)
                if(remaining>0)TimeUnit.NANOSECONDS.sleep(remaining)
            }
            def sorted=latencies.sort(false)
            double p95=sorted[(int)Math.ceil(sorted.size()*0.95)-1]
            Map report=[os:System.getProperty('os.name'),arch:System.getProperty('os.arch'),java:System.getProperty('java.version'),
                        cores:Runtime.runtime.availableProcessors(),maxHeapBytes:Runtime.runtime.maxMemory(),events:60000,
                        seconds:60,p95EditMillis:p95,dropped:window.observations.events().dropped]
            Path reportPath=Path.of('target/console-load-report.json')
            Files.writeString(reportPath,WorkspaceStore.JSON.writerWithDefaultPrettyPrinter().writeValueAsString(report))
            assertThat(p95).withFailMessage(report.toString()).isLessThan(100d)
            assertThat(window.observations.events().events).hasSize(5000)
            assertThat(window.observations.events().dropped).isEqualTo(55000L)
            assertThat(window.output[doc.blocks[0].id].length()).isLessThanOrEqualTo(262144)
        }finally{
            window?.observations?.close();window?.kernel?.close()
            SwingUtilities.invokeAndWait{window?.timer?.stop();window?.recoveryTimer?.stop();window?.frame?.dispose();window?.io?.shutdownNow();window?.persistence?.shutdownNow();if(window!=null)OutputRouter.detach(window.sessionSink)}
            temp.toFile().deleteDir()
        }
    }
}
