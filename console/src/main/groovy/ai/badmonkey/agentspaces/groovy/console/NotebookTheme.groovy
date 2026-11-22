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
        ['defaultFont':font,'Component.arc':8,'Component.focusWidth':1,'Component.innerFocusWidth':0,
         'Component.borderColor':LINE,'Component.focusColor':MINT,'Component.focusedBorderColor':GREEN,
         'Button.arc':8,'Button.borderColor':LINE,'Button.focusedBorderColor':GREEN,'TextComponent.arc':5,
         'TabbedPane.underlineColor':GREEN,'TabbedPane.tabHeight':34,'TabbedPane.contentSeparatorHeight':1,
         'TabbedPane.selectedBackground':CARD,'Tree.rowHeight':25,'Tree.wideSelection':true,
         'Table.showHorizontalLines':true,'Table.showVerticalLines':false].each{k,v->UIManager.put(k,v)}

        applyDensity()
        installed=true
    }
    static boolean compact(){Boolean.parseBoolean(System.getProperty('agentspaces.console.compact','true'))}
    static void applyDensity(){
        UIManager.put('Button.margin',compact()?new Insets(4,9,4,9):new Insets(7,12,7,12))
        UIManager.put('Table.rowHeight',compact()?24:28)
        UIManager.put('Tree.rowHeight',compact()?24:28)
        UIManager.put('TabbedPane.tabHeight',compact()?31:36)
        UIManager.put('Component.minimumHeight',compact()?26:30)
        UIManager.put('ScrollBar.showButtons',false)
        UIManager.put('Table.alternateRowColor',new Color(0xf2f5f2))
    }
    static void refreshDensity(Container root){
        root.components.each{component->
            if(component instanceof JButton){component.margin=component.icon!=null?(compact()?new Insets(3,5,3,5):new Insets(5,6,5,6)):(compact()?new Insets(4,9,4,9):new Insets(7,12,7,12))}
            if(component instanceof Container)refreshDensity(component)
        }
    }
    static void button(AbstractButton button,boolean primary=false){
        button.font=new Font(Font.SANS_SERIF,primary?Font.BOLD:Font.PLAIN,13)
        button.background=primary?MINT:CARD;button.foreground=INK
        button.opaque=true;button.contentAreaFilled=true
        button.margin=compact()?new Insets(4,9,4,9):new Insets(7,12,7,12)
        button.putClientProperty(com.formdev.flatlaf.FlatClientProperties.STYLE,primary?'arc: 8; borderColor: #285a43; focusedBorderColor: #285a43':'arc: 8; borderColor: #deddd6; focusedBorderColor: #285a43')
        button.cursor=Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
    }
    static JLabel caption(String text){
        def label=new JLabel(text);label.font=new Font(Font.SANS_SERIF,Font.BOLD,11);label.foreground=MUTED
        label.border=new EmptyBorder(9,12,9,12);label
    }
}
