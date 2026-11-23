/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console

/** Bounded, deterministic row selection and scalar bindings for visual workflows. */
class WorkflowRows {
    static Map select(String json,String sortBy,boolean descending,String keyColumn,String valueColumn){
        if(json.getBytes('UTF-8').length>2097152)throw new IllegalArgumentException('Rows exceed 2 MiB')
        def rows=WorkspaceStore.JSON.readValue(json,List)
        if(!rows||rows.size()>200||!rows.every{it instanceof Map})throw new IllegalArgumentException('Select needs 1–200 row objects')
        rows.each{row->number(row[sortBy],sortBy);number(row[valueColumn],valueColumn);if(row[keyColumn]==null)throw new IllegalArgumentException('Missing key column '+keyColumn)}
        def sorted=rows.sort(false){a,b->int order=Double.compare(number(a[sortBy],sortBy),number(b[sortBy],sortBy));(descending?-order:order)?:a[keyColumn].toString().compareTo(b[keyColumn].toString())}
        Map row=sorted.first()
        [key:row[keyColumn].toString(),value:number(row[valueColumn],valueColumn),json:WorkspaceStore.JSON.writeValueAsString(row)]
    }
    static double number(Object value,String field){
        double result
        try{result=Double.parseDouble(value.toString())}catch(Exception ignored){throw new IllegalArgumentException('Missing/nonnumeric row field '+field)}
        if(!Double.isFinite(result))throw new IllegalArgumentException('Non-finite row field '+field)
        result
    }
    static String field(String json,String name){
        Map row=WorkspaceStore.JSON.readValue(json,Map);Object value=row[name]
        if(value==null||value instanceof Map||value instanceof List)throw new IllegalArgumentException('Missing/scalar row field required: '+name)
        value.toString()
    }
}
