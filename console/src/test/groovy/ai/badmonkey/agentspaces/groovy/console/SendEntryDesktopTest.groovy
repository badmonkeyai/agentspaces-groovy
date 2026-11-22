/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import java.awt.Window
import static org.assertj.core.api.Assertions.*

@EnabledIfSystemProperty(named='console.desktop',matches='true')
class SendEntryDesktopTest {
    void edt(Closure action){SwingUtilities.invokeAndWait(action as Runnable)}
    @Test @Timeout(60L) void invalidDraftStaysVisibleAndValidDraftWritesOnceWithAnOperationId(){
        NotebookWindow window
        Timer confirm
        try{
            edt{window=new NotebookWindow(NotebookTemplates.tutorial());window.active().runNotebook()}
            def page=window.active()
            ConsolePeerTest.until{page.notebookState.text=='✓ Notebook complete'&&page.type.selectedItem=='shop.Product'}
            edt{
                assertThat(WorkspaceStore.JSON.readValue(page.payload.text,Map).keySet()).containsExactlyInAnyOrder('sku','name','stock','price')
                page.payload.text='{"orderId":"wrong","item":"wrong"}';page.send()
            }
            ConsolePeerTest.until{page.sendFeedback.text.startsWith('Not sent:')&&!page.sendBusy}
            edt{
                assertThat(page.sendFeedback.text).contains('Missing:','sku','Unexpected:','orderId')
                assertThat(page.payload.text).contains('orderId')
                assertThat(page.sendEntryButton.enabled).isTrue()
                page.payload.text='{"sku":"send-test","name":"Tent","stock":3,"price":99.0}'
                confirm=new Timer(50,{event->
                    Window.windows.findAll{it instanceof JDialog&&it.visible&&it.title=='Send entry'}.each{dialog->
                        def pane=dialog.contentPane.components.find{it instanceof JOptionPane}
                        pane.value=JOptionPane.OK_OPTION;confirm.stop()
                    }
                } as java.awt.event.ActionListener)
                confirm.start();page.send()
            }
            ConsolePeerTest.until{page.sendFeedback.text.startsWith('Locally accepted')&&!page.sendBusy}
            edt{assertThat(page.sendFeedback.text).matches('Locally accepted · operation [0-9a-f-]{36}\\..*')}
            def entries=page.observations.read('shop','catalogue',page.kernel.schemas.resolve('shop.Product')).entries
            assertThat(entries).hasSize(4)
        }finally{edt{confirm?.stop();window?.dispose()}}
    }
}
