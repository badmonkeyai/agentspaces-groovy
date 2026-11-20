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
    static ConsoleTextEditor editor(String source) {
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
        String prefix = editor.textEditor.text.substring(0, editor.textEditor.selectionStart)
        prefix.count('\n') + 1
    }
    static void inspect(Object value) { ObjectBrowser.inspect(value) }
}
