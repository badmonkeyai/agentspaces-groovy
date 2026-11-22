/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.EnabledIfSystemProperty
import javax.swing.*
import javax.swing.text.StyleConstants
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*

@EnabledIfSystemProperty(named='console.desktop',matches='true')
class CollaborationDesktopTest {
    @Test void newWindowKeepsShareFormsAndOwnersIndependent(){
        NotebookWindow first,second
        try{
            SwingUtilities.invokeAndWait{
                first=new NotebookWindow(WorkspaceStore.empty());second=first.newWindow()
                first.collaboration.showShare();second.collaboration.showShare()
                first.collaboration.nickname.text='Alice';second.collaboration.nickname.text='Bob'
                assertThat(first.collaboration.nickname.text).isEqualTo('Alice')
                assertThat(second.collaboration.nickname.text).isEqualTo('Bob')
                assertThat(first.collaboration.shareDialog.owner).isSameAs(first.frame)
                assertThat(second.collaboration.shareDialog.owner).isSameAs(second.frame)
                assertThat(first.collaboration.shareDialog.name).isNotEqualTo(second.collaboration.shareDialog.name)
            }
        }finally{SwingUtilities.invokeAndWait{second?.dispose();first?.dispose()}}
    }
    @Test void colorsAndPersistentShareChatViewsWorkAcrossTabClosure(){
        NotebookWindow window,friend
        try{
            SwingUtilities.invokeAndWait{
                Map doc=WorkspaceStore.empty();doc.blocks[0].source="// comment\ndef value = 'hello' + 42"
                window=new NotebookWindow(doc)
                def editor=window.active().cards[doc.blocks[0].id].editor.textEditor
                def style={int offset->
                    if(editor instanceof org.fife.ui.rsyntaxtextarea.RSyntaxTextArea){
                        def token=editor.getTokenListForLine(editor.getLineOfOffset(offset))
                        while(token!=null&&!token.containsPosition(offset))token=token.nextToken
                        return editor.getForegroundForToken(token)
                    }
                    StyleConstants.getForeground(editor.styledDocument.getCharacterElement(offset).attributes)
                }
                assertThat(style(2)).isNotEqualTo(style(doc.blocks[0].source.indexOf('hello')))
                assertThat(style(doc.blocks[0].source.indexOf('def'))).isEqualTo(new java.awt.Color(0x6B34A0))
                assertThat(style(doc.blocks[0].source.indexOf('hello'))).isEqualTo(new java.awt.Color(0x9B3C18))
                window.collaboration.showShare()
                assertThat(NotebookInsertionDesktopTest.descendants(window.collaboration.shareDialog).findAll{it instanceof JButton}*.text).contains('New share','Join share','Copy beacon URL')
            }
            window.collaboration.connect(true,'Alice','','127.0.0.1').get(15,TimeUnit.SECONDS)
            SwingUtilities.invokeAndWait{
                friend=new NotebookWindow(WorkspaceStore.empty())
                friend.collaboration.showShare();friend.collaboration.nickname.text='Bob'
                friend.collaboration.joinUrl.text=window.collaboration.session.beaconUrl
                NotebookInsertionDesktopTest.descendants(friend.collaboration.shareDialog).find{it instanceof JButton&&it.text=='Join share'}.doClick()
                def confirm=new javax.swing.Timer(100,null)
                confirm.addActionListener{
                    def dialog=java.awt.Window.windows.find{it instanceof JDialog&&it.title=='Share notebook sources'&&it.showing}
                    if(dialog){def pane=NotebookInsertionDesktopTest.descendants(dialog).find{it instanceof JOptionPane};pane.value=JOptionPane.OK_OPTION;confirm.stop()}
                }
                confirm.start()
                try{NotebookInsertionDesktopTest.descendants(window.header).find{it instanceof JButton&&it.text=='Share notebook'}.doClick()}finally{confirm.stop()}
                assertThat(window.collaboration.publishedPage).isSameAs(window.active())
            }
            ConsolePeerTest.until{friend.collaboration.session!=null&&!friend.collaboration.sources.empty}
            SwingUtilities.invokeAndWait{
                friend.rightViews.selectedIndex=0
                def input=NotebookInsertionDesktopTest.descendants(window.collaboration.panel).find{it instanceof JTextField&&it.accessibleContext.accessibleName=='Chat message'}
                input.text='Hello from the host UI';input.postActionEvent()
            }
            ConsolePeerTest.until{friend.collaboration.transcript.text.contains('Hello from the host UI')}
            ConsolePeerTest.until{friend.collaboration.chatWindows.any{it.title=='Share chat'&&it.showing}}
            SwingUtilities.invokeAndWait{
                friend.collaboration.viewNotebook()
                assertThat(friend.collaboration.chatWindows*.showing).contains(true)
                friend.collaboration.forkNotebook()
                assertThat(friend.active().document.session.configRef).isEmpty()
                assertThat(friend.active().kernel.process).isNull()
            }
            String added
            SwingUtilities.invokeAndWait{
                def page=window.active();page.addBlock('code');added=page.document.blocks.last().id
                page.cards[added].editor.textEditor.text="println 'unsaved live addition'"
                assertThat(page.file).isNull()
            }
            ConsolePeerTest.until{friend.collaboration.sources.any{it.document.blocks.any{it.id==added&&it.source.contains('unsaved live addition')}}}
            ConsolePeerTest.until{
                boolean visible=false
                SwingUtilities.invokeAndWait{
                    def viewer=friend.collaboration.chatWindows.find{it.title.startsWith('Shared notebook · ')}
                    visible=viewer!=null&&NotebookInsertionDesktopTest.descendants(viewer).any{it instanceof javax.swing.text.JTextComponent&&it.text.contains('unsaved live addition')}
                    if(visible){assertThat(NotebookInsertionDesktopTest.descendants(viewer).find{it instanceof JCheckBox&&it.text=='Follow author'}.selected).isTrue();assertThat(NotebookInsertionDesktopTest.descendants(viewer).any{it instanceof JLabel&&it.text.contains('2 cells')}).isTrue()}
                };visible
            }
            SwingUtilities.invokeAndWait{
                def editor=window.active().cards[added].editor.textEditor
                editor.document.insertString(editor.document.length,"\nprintln 'another unsaved edit'",null)
                assertThat(friend.active().document.title).contains('not live')
                assertThat(friend.active().document.blocks).hasSize(1)
            }
            ConsolePeerTest.until{friend.collaboration.sources.any{it.document.blocks.any{it.id==added&&it.source.contains('another unsaved edit')}}}
            ConsolePeerTest.until{
                boolean visible=false
                SwingUtilities.invokeAndWait{
                    def viewer=friend.collaboration.chatWindows.find{it.title.startsWith('Shared notebook · ')}
                    visible=NotebookInsertionDesktopTest.descendants(viewer).any{it instanceof javax.swing.text.JTextComponent&&it.text.contains('another unsaved edit')&&!it.editable}
                };visible
            }
            SwingUtilities.invokeAndWait{
                window.showChat();assertThat(window.rightViews.selectedIndex).isEqualTo(2)
                window.collaboration.popChat();assertThat(window.collaboration.chatWindows*.showing).contains(true)
                assertThat(window.collaboration.beaconUrl.text).contains('/.well-known/agentspaces/beacon.json')
                def picture=new java.awt.image.BufferedImage(window.frame.width,window.frame.height,java.awt.image.BufferedImage.TYPE_INT_RGB)
                def graphics=picture.createGraphics();window.frame.printAll(graphics);graphics.dispose()
                javax.imageio.ImageIO.write(picture,'png',new File('/tmp/console-share.png'))
                picture=new java.awt.image.BufferedImage(window.collaboration.shareDialog.width,window.collaboration.shareDialog.height,java.awt.image.BufferedImage.TYPE_INT_RGB)
                graphics=picture.createGraphics();window.collaboration.shareDialog.printAll(graphics);graphics.dispose()
                javax.imageio.ImageIO.write(picture,'png',new File('/tmp/console-share-dialog.png'))
                window.active().savedRevision=window.active().revision
                window.active().requestClose()
            }
            ConsolePeerTest.until{window.notebooks.empty}
            assertThat(window.collaboration.session.runtime.isRunning()).isTrue()
            SwingUtilities.invokeAndWait{assertThat(window.header.showing).isTrue();window.collaboration.leave()}
        }finally{SwingUtilities.invokeAndWait{friend?.dispose();window?.dispose()}}
    }
}
