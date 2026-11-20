/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console


import javax.swing.*
import java.awt.*

/** A typed, inert object draft. Only Create invokes the caller's write callback. */
class ObjectForm {
    final JDialog dialog
    final JComboBox<String> types
    final JPanel fieldsPanel=new JPanel(new GridLayout(0,2,8,8))
    final Map<String,JComponent> fields=[:]
    final JTextField lease=new JTextField('60s')
    final JLabel error=new JLabel(' ')
    final JButton create
    final Object schemas
    final Map initial
    Closure generationCheck={true}
    final Closure submit
    ObjectForm(Window owner, Object schemas, String group, String space, String selectedType, Map initial=[:], Closure submit) {
        this.schemas=schemas;this.initial=initial;this.submit=submit
        dialog=new JDialog(owner,'New object in '+group+'/'+space,Dialog.ModalityType.MODELESS)
        dialog.defaultCloseOperation=WindowConstants.DISPOSE_ON_CLOSE
        types=new JComboBox(schemas.names() as String[])
        types.accessibleContext.accessibleName='Object type'
        if(selectedType in schemas.names())types.selectedItem=selectedType
        create=WorkspaceWindow.button('Create object') { createObject() }
        create.name='createObject'
        def top=new JPanel(new GridLayout(0,1,4,4))
        top.add(new JLabel('Target: '+group+' / '+space));top.add(new JLabel('Type'));top.add(types)
        def actions=new JPanel(new FlowLayout(FlowLayout.RIGHT));actions.add(WorkspaceWindow.button('Cancel'){dialog.dispose()});actions.add(create)
        def lower=new JPanel(new BorderLayout());lower.add(error,BorderLayout.NORTH);lower.add(actions,BorderLayout.SOUTH)
        def body=new JPanel(new BorderLayout(10,10));body.border=BorderFactory.createEmptyBorder(16,16,16,16)
        body.add(top,BorderLayout.NORTH);body.add(new JScrollPane(fieldsPanel),BorderLayout.CENTER);body.add(lower,BorderLayout.SOUTH)
        types.addActionListener{rebuild()};rebuild()
        dialog.contentPane=body;dialog.setSize(520,430);dialog.setLocationRelativeTo(owner);dialog.visible=true
    }
    void rebuild() {
        fields.clear();fieldsPanel.removeAll();error.text=' ';create.enabled=true
        try {
            schemas.resolve(types.selectedItem as String).recordComponents.each { c ->
                if(!(c.type in [String,Integer.TYPE,Long.TYPE,Double.TYPE,Boolean.TYPE,Integer,Long,Double,Boolean]))throw new IllegalArgumentException('Use a script for complex field '+c.name)
                JComponent field
                if(c.type in [Boolean.TYPE,Boolean])field=new JCheckBox('',initial[c.name] == true)
                else field=new JTextField(initial.containsKey(c.name)?String.valueOf(initial[c.name]):c.type==String?'':'0')
                field.name=c.name;field.accessibleContext.accessibleName=c.name
                fields[c.name]=field;fieldsPanel.add(new JLabel(c.name+' ('+c.type.simpleName+')'));fieldsPanel.add(field)
            }
            fieldsPanel.add(new JLabel('Write lease'));lease.accessibleContext.accessibleName='Object write lease';fieldsPanel.add(lease)
        }catch(Exception e){error.text=e.message;create.enabled=false}
        fieldsPanel.revalidate();fieldsPanel.repaint()
    }
    String payload() {
        Map value=[:]
        schemas.resolve(types.selectedItem as String).recordComponents.each { c ->
            def field=fields[c.name]
            if(field instanceof JCheckBox)value[c.name]=field.selected
            else if(c.type==String)value[c.name]=((JTextField)field).text
            else {
                String text=((JTextField)field).text.trim()
                Object number=WorkspaceStore.JSON.readValue(text,Object)
                if(!(number instanceof Number))throw new IllegalArgumentException(c.name+': enter a number')
                if(c.type in [Integer, Integer.TYPE, Long, Long.TYPE] && number.toString().contains('.'))throw new IllegalArgumentException(c.name+': enter a whole number')
                value[c.name]=number
            }
        }
        String json=WorkspaceStore.JSON.writeValueAsString(value)
        schemas.decode(types.selectedItem as String,json);json
    }
    void createObject() {
        try {
            if(!generationCheck.call())throw new IllegalStateException('Context changed. Reopen the object form.')
            String json=payload();create.enabled=false;error.text='Creating…'
            submit.call(types.selectedItem as String,json,lease.text,{
                dialog.dispose()
            },{ Throwable e ->create.enabled=true;error.text=e.message?:'Create failed'})
        }catch(Exception e){create.enabled=true;error.text=e.message}
    }
}
