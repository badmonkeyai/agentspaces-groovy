/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.*
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*
class ConsoleLogTest {
    @TempDir Path directory
    @Test void separateProcessesCreateSeparateLogsAndCaptureUncaughtFailures(){
        def children=(1..2).collect{new ProcessBuilder(Path.of(System.getProperty('java.home'),'bin','java').toString(),'-Dagentspaces.console.logDirectory='+directory,'-cp',System.getProperty('java.class.path'),ConsoleLogProbe.name).redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()}
        try{children.each{p->assertThat(p.waitFor(15,TimeUnit.SECONDS)).isTrue();Path log=directory.resolve('aspace-groovy.'+p.pid()+'.log');assertThat(Files.readString(log)).contains('role=log-test','Synthetic space error','Uncaught exception on main','IllegalStateException','Synthetic fatal connection failure')}}finally{children.each{it.destroyForcibly()}}
    }
}
