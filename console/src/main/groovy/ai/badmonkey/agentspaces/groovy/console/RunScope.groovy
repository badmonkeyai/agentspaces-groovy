/*
 * Copyright 2026 Bad Monkey, Inc.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may obtain a copy at https://www.apache.org/licenses/LICENSE-2.0
 */
package ai.badmonkey.agentspaces.groovy.console


import java.util.concurrent.*

/** Idempotent, reverse-order cleanup, including cleanup added while a scope is closing. */
class RunScope implements AutoCloseable {
    private final List<AutoCloseable> resources = []
    private boolean closed
    synchronized <T extends AutoCloseable> T manage(T resource) {
        if (closed) { resource.close(); throw new IllegalStateException('Run scope already closed') }
        resources.add(resource)
        resource
    }
    void onClose(Closure action) { manage({ action.call() } as AutoCloseable) }
    synchronized int size() { resources.size() }
    @Override void close() {
        List<AutoCloseable> pending
        synchronized (this) {
            if (closed) return
            closed = true
            pending = new ArrayList<>(resources).reverse()
            resources.clear()
        }
        Exception failure = null
        pending.each { r ->
            try { r.close() } catch (Exception e) {
                if (failure == null) failure = new IllegalStateException('Resource cleanup failed', e)
                else failure.addSuppressed(e)
            }
        }
        if (failure != null) throw failure
    }
    void closeWithin(long millis = 5000) {
        def task = new FutureTask<Void>({ close(); null } as Callable<Void>)
        Thread.ofVirtual().name('console-cleanup').start(task)
        try { task.get(millis, TimeUnit.MILLISECONDS) }
        catch (TimeoutException e) { task.cancel(true); throw new IllegalStateException('Cleanup timed out; restart the session before activation', e) }
        catch (ExecutionException e) { throw new IllegalStateException('Cleanup failed; restart the session before activation', e.cause) }
    }
}
