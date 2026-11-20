/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

/** Separate process so the deliberately uncooperative script cannot hang the test JVM. */
class StuckSessionProbe {
    static void main(String[] args) {
        def kernel=new SessionKernel()
        kernel.evaluate(WorkspaceStore.block('code','Uncooperative','while (true) { Thread.onSpinWait() }'))
        long until=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(5)
        while(kernel.evaluationThread==null&&System.nanoTime()<until)Thread.sleep(10)
        kernel.interrupt()
        Thread.sleep(2300)
        boolean marked=kernel.unresponsive
        kernel.close()
        println marked?'UNRESPONSIVE_REQUIRES_RELAUNCH':'FAILED_TO_MARK_UNRESPONSIVE'
        System.exit(marked?0:1)
    }
}
