/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import javax.swing.*
import javax.swing.text.JTextComponent
import java.awt.*
import java.nio.file.*
import java.util.List

class LauncherFilesProbe {
    static List<Component> all(Container parent){parent.components.toList().collectMany{c->[c]+(c instanceof Container?all(c):[])}}
    static void main(String[] args){
        try{
            FleetConsoleLauncher.main(args)
            JFrame frame;JTabbedPane tabs
            SwingUtilities.invokeAndWait{
                frame=Window.windows.find{it instanceof JFrame&&it.name?.startsWith('notebook-window-')} as JFrame
                tabs=all(frame).find{it instanceof JTabbedPane&&it.accessibleContext.accessibleName=='Notebook editors'} as JTabbedPane
                assert tabs.tabCount==2
            }
            ["println 'CLI script'",'42'].eachWithIndex{source,index->
                SwingUtilities.invokeAndWait{
                    tabs.selectedIndex=index
                    def editor=all(frame).find{it instanceof JTextComponent&&it.showing&&it.accessibleContext?.accessibleName=='Groovy source'}
                    editor.text=source
                    all(frame).find{it instanceof JButton&&it.showing&&it.accessibleContext?.accessibleName=='Save'}.doClick()
                }
                Path file=Path.of(args[-2+index]);long deadline=System.currentTimeMillis()+10000
                while(!Files.exists(file)){if(System.currentTimeMillis()>deadline)throw new IllegalStateException('CLI save timed out');Thread.sleep(20)}
            }
            System.exit(0)
        }catch(Throwable error){ConsoleLog.error('Launcher fixture failed',error);System.exit(2)}
    }
}
