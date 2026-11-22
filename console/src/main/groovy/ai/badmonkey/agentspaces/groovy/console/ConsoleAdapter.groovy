/*
 * Copyright 2026 Bad Monkey, Inc.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may obtain a copy at https://www.apache.org/licenses/LICENSE-2.0
 */
package ai.badmonkey.agentspaces.groovy.console


import groovy.console.ui.ConsoleTextEditor
import groovy.console.ui.ObjectBrowser
import javax.swing.*

/** Only this adapter depends on Groovy Console UI classes. */
class ConsoleAdapter {
    static String backend(){System.getProperty('agentspaces.console.editor',System.getenv('AGCONSOLE_EDITOR')?:'groovy')}
    static JComponent editor(String source,String language='groovy') {
        if(language=='clojure')return new SyntaxEditor(source,language)
        if(backend()=='rsyntax')return new SyntaxEditor(source)
        groovyEditor(source)
    }
    static ConsoleTextEditor groovyEditor(String source) {
        def editor = new ConsoleTextEditor()
        editor.showLineNumbers = true
        // Groovy 6 uses SmartDocumentFilter's lexer-token style names.
        // Configure those styles after construction and before inserting source.
        def styles=javax.swing.text.StyleContext.defaultStyleContext
        def lexer=org.apache.groovy.parser.antlr4.GroovyLexer
        Map<Integer,Integer> palette=[:]
        groovy.console.ui.text.SmartDocumentFilter.HIGHLIGHTED_TOKEN_TYPE_LIST.each{palette[it]=0x6B34A0}
        [lexer.StringLiteral,lexer.GStringBegin,lexer.GStringEnd,lexer.GStringPart].each{palette[it]=0x9B3C18}
        [lexer.IntegerLiteral,lexer.FloatingPointLiteral].each{palette[it]=0x075E8A}
        palette[lexer.NL]=0x58735A;palette[lexer.AT]=0x805500
        [lexer.LPAREN,lexer.RPAREN].each{palette[it]=0x185C93}
        palette.each{token,rgb->def style=styles.getStyle(token.toString());if(style!=null)javax.swing.text.StyleConstants.setForeground(style,new java.awt.Color(rgb))}
        javax.swing.text.StyleConstants.setForeground(styles.getStyle('default'),new java.awt.Color(0x1E2D41))
        editor.textEditor.font = new java.awt.Font(java.awt.Font.MONOSPACED, java.awt.Font.PLAIN, 13)
        editor.textEditor.text = source
        editor.textEditor.accessibleContext.accessibleName = 'Groovy source'
        editor
    }
    static String text(Object editor) { editor.textEditor.text }
    static String selection(Object editor) { editor.textEditor.selectedText }
    static int selectionLine(Object editor) {
        editor.textEditor.document.defaultRootElement.getElementIndex(editor.textEditor.selectionStart)+1
    }
    /** Replace only the changed range; unchanged documents keep their undo and selection. */
    static boolean patchText(javax.swing.text.JTextComponent area,String next){
        String old=area.text
        if(old==next)return false
        int prefix=0,tail=0
        while(prefix<old.length()&&prefix<next.length()&&old.charAt(prefix)==next.charAt(prefix))prefix++
        while(tail<old.length()-prefix&&tail<next.length()-prefix&&old.charAt(old.length()-1-tail)==next.charAt(next.length()-1-tail))tail++
        int removed=old.length()-prefix-tail,inserted=next.length()-prefix-tail
        int dot=area.caret.dot,mark=area.caret.mark
        area.document.remove(prefix,removed)
        area.document.insertString(prefix,next.substring(prefix,prefix+inserted),null)
        Closure<Integer> map={int value->Math.max(0,Math.min(next.length(),(value<prefix||(value==prefix&&(removed>0||(dot!=mark&&value==Math.max(dot,mark)))))?value:value>=prefix+removed?value+inserted-removed:prefix+Math.min(inserted,value-prefix)))}
        area.caret.setDot(map(mark));area.caret.moveDot(map(dot));true
    }
    static class SyntaxEditor extends JPanel {
        final org.fife.ui.rsyntaxtextarea.RSyntaxTextArea textEditor=new org.fife.ui.rsyntaxtextarea.RSyntaxTextArea()
        SyntaxEditor(String source,String language='groovy'){
            super(new java.awt.BorderLayout())
            textEditor.syntaxEditingStyle=language=='clojure'?org.fife.ui.rsyntaxtextarea.SyntaxConstants.SYNTAX_STYLE_CLOJURE:org.fife.ui.rsyntaxtextarea.SyntaxConstants.SYNTAX_STYLE_GROOVY
            textEditor.codeFoldingEnabled=true;textEditor.antiAliasingEnabled=true;textEditor.tabSize=4
            textEditor.font=new java.awt.Font(java.awt.Font.MONOSPACED,java.awt.Font.PLAIN,13)
            textEditor.background=NotebookTheme.CARD;textEditor.foreground=NotebookTheme.INK
            textEditor.currentLineHighlightColor=new java.awt.Color(0xf0f4ef)
            textEditor.selectionColor=NotebookTheme.LAVENDER
            def scheme=textEditor.syntaxScheme.clone()
            def tokens=org.fife.ui.rsyntaxtextarea.TokenTypes
            scheme.styles.findAll{it!=null}.each{it.foreground=NotebookTheme.INK;it.background=null}
            [tokens.LITERAL_NUMBER_DECIMAL_INT,tokens.LITERAL_NUMBER_FLOAT,tokens.LITERAL_NUMBER_HEXADECIMAL,tokens.FUNCTION].each{scheme.getStyle(it).foreground=new java.awt.Color(0x075e8a)}
            [tokens.ERROR_IDENTIFIER,tokens.ERROR_NUMBER_FORMAT,tokens.ERROR_STRING_DOUBLE,tokens.ERROR_CHAR].each{scheme.getStyle(it).foreground=new java.awt.Color(0xb33c30)}
            [tokens.RESERVED_WORD,tokens.RESERVED_WORD_2,tokens.DATA_TYPE].each{scheme.getStyle(it).foreground=new java.awt.Color(0x6b34a0)}
            [tokens.LITERAL_STRING_DOUBLE_QUOTE,tokens.LITERAL_CHAR,tokens.LITERAL_BACKQUOTE].each{scheme.getStyle(it).foreground=new java.awt.Color(0x9b3c18)}
            [tokens.COMMENT_EOL,tokens.COMMENT_MULTILINE,tokens.COMMENT_DOCUMENTATION].each{scheme.getStyle(it).foreground=new java.awt.Color(0x58735a)}
            textEditor.syntaxScheme=scheme
            textEditor.text=source;textEditor.discardAllEdits()
            textEditor.accessibleContext.accessibleName=language=='clojure'?'Clojure source':'Groovy source (RSyntax trial)'
            add(new NotebookScrolling.SyntaxScrollPane(textEditor),java.awt.BorderLayout.CENTER)
        }
    }
    static void inspect(Object value) { ObjectBrowser.inspect(value) }
}
