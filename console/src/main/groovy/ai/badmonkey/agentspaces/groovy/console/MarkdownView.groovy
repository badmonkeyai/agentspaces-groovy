/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console


import javax.swing.*
import java.nio.file.Path

/** Small offline Markdown renderer. Escape source before producing any HTML. */
class MarkdownView {
    static String escape(String source) { source.replace('&','&amp;').replace('<','&lt;').replace('>','&gt;').replace('"','&quot;') }
    static String inline(String text,Path base=null,boolean embed=false,Map budget=[:]) {
        def matcher=(text =~ /`([^`]+)`|!\[([^\]]*)\]\((<[^>]+>|[^)]+)\)/)
        StringBuilder result=new StringBuilder();int end=0
        while(matcher.find()){
            result.append(emphasis(text.substring(end,matcher.start())))
            if(matcher.group(1)!=null)result.append('<code>').append(escape(matcher.group(1))).append('</code>')
            else result.append(MarkdownImages.image(matcher.group(2),matcher.group(3),base,embed,budget))
            end=matcher.end()
        }
        result.append(emphasis(text.substring(end))).toString()
    }
    static String emphasis(String text){escape(text).replaceAll(/\*\*([^*]+)\*\*/,'<b>$1</b>')}
    static String html(String source,Path base=null,boolean embed=false) {
        StringBuilder out=new StringBuilder('<html><head><style>body { font-family: sans-serif; font-size: 14px; font-weight: normal; color: #22242b; margin: 16px; background-color: #fcfbf7; } h1 { font-size: 26px; } h2 { font-size: 18px; } pre,code { font-family: monospace; background-color: #eae5f1; } li { margin-bottom: 5px; }</style></head><body>')
        Map budget=[:]
        boolean code=false,list=false
        source.readLines().each { line ->
            if(line.startsWith('```')) { if(list){out.append('</ul>');list=false};out.append(code?'</pre>':'<pre>');code=!code }
            else if(code) out.append(escape(line)).append('\n')
            else {
                if(!(line ==~ /\s*[-*] .*/) && list){out.append('</ul>');list=false}
                if(line.startsWith('# '))out.append('<h1>').append(inline(line.substring(2),base,embed,budget)).append('</h1>')
                else if(line.startsWith('## '))out.append('<h2>').append(inline(line.substring(3),base,embed,budget)).append('</h2>')
                else if(line.startsWith('### '))out.append('<h3>').append(inline(line.substring(4),base,embed,budget)).append('</h3>')
                else if(line ==~ /\s*[-*] .*/) {if(!list){out.append('<ul>');list=true};out.append('<li>').append(inline(line.replaceFirst(/\s*[-*] /,''),base,embed,budget)).append('</li>')}
                else if(line.trim())out.append('<p>').append(inline(line,base,embed,budget)).append('</p>')
            }
        }
        if(code)out.append('</pre>');if(list)out.append('</ul>')
        out.append('</body></html>').toString()
    }
    static JEditorPane render(String source,Path base=null) {
        def pane=new JEditorPane('text/html',html(source,base));pane.editable=false;pane.font=new java.awt.Font(java.awt.Font.SANS_SERIF,java.awt.Font.PLAIN,13)
        pane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES,true)
        pane.accessibleContext.accessibleName='Rendered Markdown'
        pane.caretPosition=0;pane
    }
}
