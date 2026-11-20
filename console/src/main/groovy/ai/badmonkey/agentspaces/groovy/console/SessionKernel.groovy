/*
 * Copyright 2026 Bad Monkey, Inc.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may obtain a copy at https://www.apache.org/licenses/LICENSE-2.0
 */
package ai.badmonkey.agentspaces.groovy.console


import ai.badmonkey.agentspaces.groovy.FleetShell
import ai.badmonkey.agentspaces.groovy.Fleet
import ai.badmonkey.agentspaces.runtime.FleetRuntime
import ai.badmonkey.agentspaces.runtime.PropertiesLoader
import java.nio.file.Path
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.*
import java.util.function.Consumer

/** One serialized binding/compiler lifetime around a separately owned peer. */
class SessionKernel implements AutoCloseable {
    final ExecutorService executor = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<Runnable>(200), Thread.ofVirtual().name('console-evaluation-', 0).factory(), new ThreadPoolExecutor.AbortPolicy())
    final Map<String, RunScope> scopes = new ConcurrentHashMap<>()
    final Map<String, Map> runs = new ConcurrentHashMap<>()
    final Map<String, String> declarations = new ConcurrentHashMap<>()
    final SchemaCatalog schemas = new SchemaCatalog()
    final List<Consumer<Map>> listeners = new CopyOnWriteArrayList<>()
    volatile FleetRuntime runtime
    volatile GroovyShell shell
    volatile Binding binding
    volatile String sessionDefaultGroup = ''
    volatile long generation = 0
    volatile Thread evaluationThread
    volatile String evaluatingBlock
    volatile boolean unresponsive = false
    volatile boolean cleanupFailed = false
    volatile boolean closed = false
    volatile Object lastResult
    private RunScope currentScope
    private final Closure<Map> extraBindings
    long cleanupMillis = 5000

    SessionKernel(Closure<Map> extraBindings = { [:] }) { this.extraBindings = extraBindings; newGeneration() }

    CompletableFuture start(Path yaml, String defaultGroup = '') {
        submit {
            ensureResponsive()
            if (runtime != null) throw new IllegalStateException('Session already started')
            def properties = NotebookBootstrap.properties(yaml)
            if(properties.keystore && !Path.of(properties.keystore).absolute)properties.keystore=yaml.toAbsolutePath().parent.resolve(properties.keystore).normalize().toString()
            FleetShell.refuseServing(properties)
            FleetRuntime next = Fleet.builder(properties).start()
            try {
                if (defaultGroup && !next.spaces().groupNames().contains(defaultGroup)) throw new IllegalArgumentException('session.defaultGroup: group is not joined')
                synchronized (this) {
                    if (closed) throw new IllegalStateException('Workspace closed during peer startup')
                    runtime = next
                    sessionDefaultGroup = defaultGroup
                    newGeneration(defaultGroup)
                }
                signal([state:'session', message: FleetShell.banner(next)])
            } catch (Throwable e) { synchronized(this) { if(runtime.is(next))runtime=null };next.close();throw e }
            null
        }
    }

    private void newGeneration(String defaultGroup = sessionDefaultGroup) {
        generation++
        def oldShell = shell
        binding = new Binding()
        def configuration = FleetShell.compilerConfiguration()
        configuration.scriptBaseClass = ConsoleScript.name
        shell = new GroovyShell(getClass().classLoader, binding, configuration)
        oldShell?.classLoader?.close()
        runs.clear()
        lastResult = null
        schemas.clear()
        declarations.clear()
        if (runtime != null) {
            FleetShell.bindings(runtime).each { k,v -> binding.setVariable(k,v) }
            if (defaultGroup) binding.setVariable('space', { String name -> runtime.context(defaultGroup).group().space(name) })
            binding.setVariable('bind', { Object agent ->
                requireScope()
                def bound = runtime.bind(agent)
                bound.each { currentScope.manage(it) }
                bound
            })
        }
        if(runtime==null){
            ['group','space'].each{name->binding.setVariable(name,{Object... ignored->
                throw new IllegalStateException('No AgentSpaces peer is running. Configure peer, then Start peer or Run notebook before accessing groups and spaces.')
            })}
        }
        binding.setVariable('console', new ConsoleHelpers(this))
        extraBindings.call().each { k,v -> binding.setVariable(k,v) }
    }

    CompletableFuture evaluate(Map block, String selected = null, int firstLine = 1) {
        Map snapshot = new LinkedHashMap(block)
        String source = selected == null ? (snapshot.source ?: '') : ('\n' * (firstLine-1)) + selected
        submit {
            ensureResponsive()
            if (snapshot.kind != 'code') throw new IllegalArgumentException('Only code blocks execute')
            String id = snapshot.id
            if (declarations.containsKey(id)) {
                if (declarations[id] != source) throw new IllegalStateException('Type declarations changed: Reset Context, then rerun dependent blocks')
                signal([block:id, state:'succeeded', message:'Types already compiled in this generation'])
                return null
            }
            def run = [id:UUID.randomUUID().toString(), block:id, generation:generation, source:source,
                       sourceHash:MessageDigest.getInstance('SHA-256').digest(source.getBytes('UTF-8')).encodeHex().toString(),
                       started:Instant.now().toString(), state:'compiling']
            runs[id] = run
            evaluationThread = Thread.currentThread()
            evaluatingBlock = id
            RunScope fresh = null
            try {
                signal(run)
                Set<Class> beforeClasses = shell.classLoader.loadedClasses.toSet()
                Class scriptClass = shell.classLoader.parseClass(source, "Block_${id.replace('-','_')}.groovy")
                // Parse first, so bad edits preserve the old live worker.
                stopScope(id)
                synchronized (this) {
                    if (closed) throw new IllegalStateException('Workspace closed during compilation')
                    fresh = new RunScope()
                    currentScope = fresh
                    scopes[id] = fresh
                }
                run.state = 'running'; signal(run)
                OutputRouter.enter({ text -> signal([block:id, generation:run.generation, output:text]) } as Consumer<String>)
                def runOutput = new PrintWriter(new Writer() {
                    @Override void write(char[] c, int off, int len) { signal([block:id, generation:run.generation, output:new String(c,off,len)]) }
                    @Override void flush() { }
                    @Override void close() { }
                }, true)
                if (Script.isAssignableFrom(scriptClass)) {
                    Script script = (Script) scriptClass.getDeclaredConstructor().newInstance()
                    script.binding = binding
                    if (script instanceof ConsoleScript) script.consoleOutput = runOutput
                    lastResult = script.run()
                } else { lastResult = null }
                shell.classLoader.loadedClasses.each { c -> if (c.isRecord() && !c.name.startsWith('groovy.')) schemas.register(c) }
                if (shell.classLoader.loadedClasses.any { c -> !beforeClasses.contains(c) && !Script.isAssignableFrom(c) && !Closure.isAssignableFrom(c) && !c.synthetic }) declarations[id] = source
                run.state = fresh.size() > 0 ? 'active' : 'succeeded'
                run.result = lastResult
                run.finished = Instant.now().toString()
                signal(run)
                lastResult
            } catch (Throwable e) {
                ConsoleLog.error('Cell execution failed: '+id,e)
                if (fresh != null) {
                    try { stopScope(id) } catch (Throwable cleanup) { e.addSuppressed(cleanup) }
                }
                run.state = e instanceof InterruptedException ? 'cancelled' : 'failed'
                run.error = e
                signal(run)
                throw e
            } finally {
                OutputRouter.leave()
                currentScope = null
                evaluationThread = null
                evaluatingBlock = null
            }
        }
    }

    CompletableFuture runNotebook(List<Map> blocks) {
        CompletableFuture chain = CompletableFuture.completedFuture(null)
        blocks.findAll { it.kind == 'code' && it.enabled }.each { b -> chain=chain.thenCompose { evaluate(b) } }
        chain
    }

    CompletableFuture runAll(List<Map> blocks) {
        CompletableFuture chain = CompletableFuture.completedFuture(null)
        blocks.findAll { it.kind == 'code' && it.enabled && it.role != 'worker' }.each { b -> chain = chain.thenCompose { evaluate(b) } }
        chain
    }

    CompletableFuture operation(Closure action) { submit { ensureResponsive(); action.call() } }

    CompletableFuture stopBlock(String id) { submit { ensureResponsive(); stopScope(id); signal([block:id, state:'idle']); null } }
    private void stopScope(String id) {
        def scope = scopes[id]
        if (scope != null) {
            try { scope.closeWithin(cleanupMillis); scopes.remove(id) }
            catch (Throwable e) { cleanupFailed = true; throw e }
        }
    }

    void interrupt() {
        Thread target = evaluationThread
        String block = evaluatingBlock
        if (target == null) return
        target.interrupt()
        Thread.ofVirtual().name('console-interrupt-watch').start {
            Thread.sleep(2000)
            if (evaluationThread == target && evaluatingBlock == block) {
                unresponsive = true
                signal([block:block, state:'unresponsive', message:'Code ignored interruption. Save source and relaunch this process.'])
            }
        }
    }

    CompletableFuture reset() { submit { ensureResponsive(); closeScopes(); newGeneration(); signal([state:'reset', generation:generation]); null } }
    CompletableFuture stopPeer() {
        submit {
            ensureResponsive(); closeScopes()
            runtime?.close(); runtime = null
            newGeneration(); signal([state:'stopped']); null
        }
    }
    private void closeScopes() { new ArrayList<String>(scopes.keySet()).reverseEach { stopScope(it) } }
    private void ensureResponsive() {
        if (closed) throw new IllegalStateException('Workspace is closed')
        if (unresponsive || cleanupFailed) throw new IllegalStateException('Session requires process relaunch; save source first')
    }
    private RunScope requireScope() {
        if (closed || currentScope == null || Thread.currentThread() != evaluationThread) throw new IllegalStateException('Manage resources during foreground evaluation')
        currentScope
    }
    private CompletableFuture submit(Closure action) {
        CompletableFuture f = new CompletableFuture()
        if (closed || unresponsive) { f.completeExceptionally(new IllegalStateException('Session unavailable; relaunch process')); return f }
        try {
            executor.submit {
                try { f.complete(action.call()) } catch (Throwable e) { f.completeExceptionally(e) }
            }
        } catch (RejectedExecutionException e) { f.completeExceptionally(new IllegalStateException('Evaluation queue full or closed', e)) }
        f
    }
    void signal(Map event) {
        def copy = Collections.unmodifiableMap(new LinkedHashMap(event))
        listeners.each { l -> try { l.accept(copy) } catch (Exception ignored) { /* a view cannot break evaluation */ } }
    }
    @Override void close() {
        FleetRuntime closing
        synchronized(this) {
            if (closed) return
            closed = true
            closing = runtime
            runtime = null
        }
        interrupt()
        executor.shutdownNow()
        // Cleanup never waits on a blocked evaluation queue.
        scopes.values().each { try { it.closeWithin(cleanupMillis) } catch (Exception ignored) { } }
        scopes.clear()
        closing?.close()
    }
    static class ConsoleHelpers {
        final SessionKernel kernel
        ConsoleHelpers(SessionKernel kernel) { this.kernel = kernel }
        def manage(AutoCloseable value) { kernel.requireScope().manage(value) }
        void onClose(Closure action) { kernel.requireScope().onClose(action) }
        void register(Class type) { kernel.schemas.register(type) }
    }
}
