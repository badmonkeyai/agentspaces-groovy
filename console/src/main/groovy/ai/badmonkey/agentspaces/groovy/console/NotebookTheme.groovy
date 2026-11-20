/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console


import javax.swing.*
import javax.swing.border.*
import javax.swing.plaf.FontUIResource
import java.awt.*

/** Site drafts' paper/ink/mint palette, applied to native notebook components. */
class NotebookTheme {
    static final Color PAPER=new Color(0xf5f3ec)
    static final Color CARD=new Color(0xfcfbf7)
    static final Color INK=new Color(0x22242b)
    static final Color MUTED=new Color(0x60616b)
    static final Color LINE=new Color(0xdeddd6)
    static final Color MINT=new Color(0x82dbb5)
    static final Color GREEN=new Color(0x285a43)
    static final Color LAVENDER=new Color(0xeae5f1)
    private static boolean installed
    static synchronized void install(){
        if(installed)return
        // The notebook uses Java painting; optional platform hooks are unnecessary.
        System.setProperty(com.formdev.flatlaf.FlatSystemProperties.USE_NATIVE_LIBRARY,'false')
        UIManager.setLookAndFeel(new com.formdev.flatlaf.FlatLightLaf())
        def font=new FontUIResource(Font.SANS_SERIF,Font.PLAIN,13)
        UIManager.defaults.keys().toList().findAll{it.toString().endsWith('.font')}.each{UIManager.put(it,font)}
        ['Panel.background':PAPER,'Viewport.background':CARD,'ScrollPane.background':CARD,
         'Label.foreground':INK,'Label.font':font,'Button.background':CARD,'Button.foreground':INK,
         'TextField.background':CARD,'TextField.foreground':INK,'TextArea.background':CARD,'TextArea.foreground':INK,
         'EditorPane.background':CARD,'EditorPane.foreground':INK,'List.background':CARD,'List.foreground':INK,
         'Tree.background':PAPER,'Tree.foreground':INK,'Tree.selectionBackground':MINT,'Tree.selectionForeground':INK,
         'TabbedPane.background':PAPER,'TabbedPane.selected':CARD,'TabbedPane.contentAreaColor':CARD,
         'TabbedPane.foreground':MUTED,'Table.background':CARD,'Table.foreground':INK,'Table.gridColor':LINE,
         'Table.selectionBackground':LAVENDER,'Table.selectionForeground':INK,'TableHeader.background':PAPER,
         'SplitPane.background':LINE,'SplitPane.dividerSize':5,'ScrollBar.width':11,
         'TextField.selectionBackground':MINT,'TextArea.selectionBackground':MINT,
         'CheckBox.background':PAPER,'CheckBox.foreground':MUTED,'ComboBox.background':CARD,
         'ComboBox.foreground':INK,'ToolTip.background':INK,'ToolTip.foreground':CARD].each{k,v->UIManager.put(k,v)}
        ['defaultFont':font,'Component.arc':6,'Component.focusWidth':1,'Component.innerFocusWidth':0,
         'Component.borderColor':LINE,'Component.focusColor':MINT,'Component.focusedBorderColor':GREEN,
         'Button.arc':6,'Button.borderColor':LINE,'Button.focusedBorderColor':GREEN,'TextComponent.arc':5,
         'TabbedPane.underlineColor':GREEN,'TabbedPane.tabHeight':34,'TabbedPane.contentSeparatorHeight':1,
         'TabbedPane.selectedBackground':CARD,'Tree.rowHeight':25,'Tree.wideSelection':true,
         'Table.showHorizontalLines':true,'Table.showVerticalLines':false].each{k,v->UIManager.put(k,v)}

        installed=true
    }
    static void button(JButton button,boolean primary=false){
        button.font=new Font(Font.SANS_SERIF,primary?Font.BOLD:Font.PLAIN,13)
        button.background=primary?MINT:CARD;button.foreground=INK
        button.opaque=true;button.contentAreaFilled=true
        button.margin=new Insets(6,11,6,11)
        button.putClientProperty(com.formdev.flatlaf.FlatClientProperties.STYLE,primary?'arc: 6; borderColor: #285a43; focusedBorderColor: #285a43':'arc: 6; borderColor: #deddd6; focusedBorderColor: #285a43')
        button.cursor=Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
    }
    static JLabel caption(String text){
        def label=new JLabel(text);label.font=new Font(Font.SANS_SERIF,Font.BOLD,11);label.foreground=MUTED
        label.border=new EmptyBorder(9,12,9,12);label
    }
}
