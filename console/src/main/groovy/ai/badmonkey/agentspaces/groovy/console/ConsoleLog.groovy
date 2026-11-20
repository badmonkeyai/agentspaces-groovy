/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import java.nio.file.*
import java.nio.charset.StandardCharsets
import java.time.Instant

/** Process-local stderr capture, including JUL/SLF4J diagnostics and uncaught EDT failures. */
class ConsoleLog {
    private static Path destination
    static synchronized Path start(String role='desktop'){
        if(destination!=null)return destination
        Path directory=System.getProperty('agentspaces.console.logDirectory')?Path.of(System.getProperty('agentspaces.console.logDirectory')):Path.of(System.getProperty('user.home'),'.aspace','console','logs')
        Files.createDirectories(directory)
        destination=directory.resolve('aspace-groovy.'+ProcessHandle.current().pid()+'.log').toAbsolutePath()
        def file=new BufferedOutputStream(Files.newOutputStream(destination,StandardOpenOption.CREATE,StandardOpenOption.APPEND))
        PrintStream original=System.err
        System.setErr(new PrintStream(new OutputStream(){
            @Override synchronized void write(int value){original.write(value);file.write(value)}
            @Override synchronized void write(byte[] bytes,int offset,int length){original.write(bytes,offset,length);file.write(bytes,offset,length)}
            @Override synchronized void flush(){original.flush();file.flush()}
        },true,StandardCharsets.UTF_8))
        Thread.setDefaultUncaughtExceptionHandler({Thread thread,Throwable error->ConsoleLog.error('Uncaught exception on '+thread.name,error)} as Thread.UncaughtExceptionHandler)
        System.err.println(Instant.now().toString()+' INFO Console startup · role='+role+' pid='+ProcessHandle.current().pid()+' cwd='+System.getProperty('user.dir')+' log='+destination)
        Runtime.runtime.addShutdownHook(new Thread({->System.err.flush();file.flush()} as Runnable,'console-log-flush'))
        destination
    }
    static Path path(){destination}
    static void error(String operation,Throwable error){
        System.err.println(Instant.now().toString()+' ERROR '+operation)
        error.printStackTrace(System.err)
    }
}
