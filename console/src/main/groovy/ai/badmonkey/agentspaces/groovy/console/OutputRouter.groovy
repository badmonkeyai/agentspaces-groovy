/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import java.nio.charset.StandardCharsets
import java.util.concurrent.CopyOnWriteArrayList
import java.util.function.Consumer

/** One optional process-wide router. Unattributable executor output stays session output. */
class OutputRouter {
    private static final InheritableThreadLocal<Consumer<String>> CURRENT = new InheritableThreadLocal<>()
    private static final List<Consumer<String>> SESSION = new CopyOnWriteArrayList<>()
    private static PrintStream originalOut
    private static PrintStream originalErr
    private static boolean installed

    static synchronized void install() {
        if (installed) return
        originalOut=System.out; originalErr=System.err
        System.setOut(stream(originalOut));System.setErr(stream(originalErr))
        installed=true
    }
    static void attach(Consumer<String> sink) { SESSION.add(sink) }
    static void detach(Consumer<String> sink) { SESSION.remove(sink) }
    static void enter(Consumer<String> sink) { CURRENT.set(sink) }
    static void leave() { CURRENT.remove() }
    private static PrintStream stream(PrintStream original) {
        new PrintStream(new OutputStream() {
            @Override void write(int b) { write([b as byte] as byte[],0,1) }
            @Override void write(byte[] bytes,int off,int len) {
                String text=new String(bytes,off,len,StandardCharsets.UTF_8)
                Consumer<String> sink=CURRENT.get()
                if(sink!=null) sink.accept(text)
                else {
                    original.write(bytes,off,len)
                    SESSION.each { it.accept(text) }
                }
            }
            @Override void flush(){original.flush()}
        },true,StandardCharsets.UTF_8)
    }
    static synchronized void uninstall() {
        if(!installed)return
        System.setOut(originalOut);System.setErr(originalErr);installed=false;SESSION.clear();CURRENT.remove()
    }
}
