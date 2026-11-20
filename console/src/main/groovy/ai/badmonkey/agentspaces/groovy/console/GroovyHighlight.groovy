/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console


import org.apache.groovy.parser.antlr4.GroovyLangLexer
import groovyjarjarantlr4.v4.runtime.CharStreams

/** Lexer-only highlighting: source is never compiled and @Grab is never resolved. */
class GroovyHighlight {
    static String html(String source){
        try{
            def lexer=new GroovyLangLexer(CharStreams.fromString(source));lexer.removeErrorListeners()
            int count=source.codePointCount(0,source.length())
            int[] offsets=new int[count+1];int at=0
            for(int i=0;i<count;i++){offsets[i]=at;at+=Character.charCount(source.codePointAt(at))};offsets[count]=source.length()
            StringBuilder out=new StringBuilder();int cursor=0
            lexer.allTokens.each{token->
                int begin=offsets[Math.max(0,Math.min(count,token.startIndex))]
                int end=offsets[Math.max(0,Math.min(count,token.stopIndex+1))]
                if(begin<cursor)return
                out.append(MarkdownView.escape(source.substring(cursor,begin)))
                String name=lexer.vocabulary.getSymbolicName(token.type)?:''
                String style=name.toLowerCase(Locale.ROOT).contains('string')?'string':
                    name.toLowerCase(Locale.ROOT).contains('comment')?'comment':
                    name in ['IntegerLiteral','FloatingPointLiteral']?'number':
                    name=='CapitalizedIdentifier'?'type':
                    name==name.toUpperCase(Locale.ROOT)&&name==~/[A-Z_]+/&&name.size()>1?'keyword':''
                String text=MarkdownView.escape(source.substring(begin,end))
                out.append(style?'<span class="tok-'+style+'">'+text+'</span>':text);cursor=end
            }
            out.append(MarkdownView.escape(source.substring(cursor))).toString()
        }catch(Exception ignored){MarkdownView.escape(source)}
    }
}
