/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import javax.swing.table.AbstractTableModel
/** Retains the table/sorter/columns across observation updates. Mutated only on the EDT. */
class SpaceTableModel extends AbstractTableModel {
    final List<String> columns
    List<String> ids=[]
    List<List<Object>> rows=[]
    SpaceTableModel(List<String> columns){this.columns=new ArrayList<>(columns)}
    int getRowCount(){rows.size()}
    int getColumnCount(){columns.size()}
    String getColumnName(int column){columns[column]}
    Object getValueAt(int row,int column){rows[row][column]}
    boolean isCellEditable(int row,int column){false}
    void update(List<String> nextIds,List<List<Object>> nextRows){
        if(ids!=nextIds){ids=new ArrayList<>(nextIds);rows=nextRows;fireTableDataChanged();return}
        List<Integer> changed=[]
        nextRows.eachWithIndex{row,i->if(rows[i]!=row)changed.add(i)}
        rows=nextRows
        changed.each{fireTableRowsUpdated(it,it)}
    }
}
