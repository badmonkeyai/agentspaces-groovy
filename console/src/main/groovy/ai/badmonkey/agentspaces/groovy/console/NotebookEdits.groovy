/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console


/** Pure document edits never run code or replace peer resources. */
class NotebookEdits {
    static void move(Map document,String id,int insertion){
        int from=document.blocks.findIndexOf{it.id==id}
        if(from<0)throw new IllegalArgumentException('Unknown cell')
        def block=document.blocks.remove(from)
        int target=Math.max(0,Math.min(document.blocks.size(),insertion-(from<insertion?1:0)))
        document.blocks.add(target,block)
    }
    static List<Map> matches(Map document,String needle,boolean caseSensitive=false){
        if(!needle)return []
        List result=[]
        document.blocks.findAll{it.source instanceof String}.each{b->
            String source=b.source
            for(int i=0;i<=source.length()-needle.length();){
                if(source.regionMatches(!caseSensitive,i,needle,0,needle.length())){
                    if(result.size()>=10000)throw new IllegalArgumentException('More than 10,000 matches; narrow the search')
                    result.add([block:b.id,title:b.title,start:i,end:i+needle.length(),line:source.substring(0,i).count('\n')+1,original:source.substring(i,i+needle.length())]);i+=needle.length()
                }else i++
            }
        };result
    }
    static int replace(Map document,String needle,String replacement,boolean caseSensitive=false){
        def hits=matches(document,needle,caseSensitive);Map<String,String> revised=[:]
        hits.groupBy{it.block}.each{id,rows->
            StringBuilder text=new StringBuilder(document.blocks.find{it.id==id}.source as String)
            rows.reverseEach{hit->text.replace(hit.start as int,hit.end as int,replacement)}
            if(text.toString().getBytes('UTF-8').length>262144)throw new IllegalArgumentException('Replacement exceeds the 256 KiB cell limit')
            revised[id]=text.toString()
        }
        revised.each{id,source->document.blocks.find{it.id==id}.source=source}
        hits.size()
    }
}
