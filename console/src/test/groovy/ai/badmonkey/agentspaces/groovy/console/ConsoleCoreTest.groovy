/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.*
import java.util.concurrent.*
import static org.assertj.core.api.Assertions.*

class ConsoleCoreTest {
    @TempDir Path temp
    static Map code(String source) { WorkspaceStore.block('code','test',source) }
    static Object await(CompletableFuture future) { future.get(15,TimeUnit.SECONDS) }

    @Test void workspaceRecoveryValidationAndPathBoundaries() {
        def store=new WorkspaceStore();Map doc=WorkspaceStore.empty();Path file=temp.resolve('workspace.json')
        doc.blocks[0].source="// source is inert\nthrow new AssertionError('must not run')"
        store.save(file,doc)
        assertThat(store.load(file)).isEqualTo(doc)
        store.save(WorkspaceStore.recovery(file),doc)
        assertThat(store.load(WorkspaceStore.recovery(file))).isEqualTo(doc)
        doc.blocks.add(new LinkedHashMap(doc.blocks[0]))
        assertThatThrownBy{store.save(file,doc)}.hasMessageContaining('duplicate')
        assertThat(store.load(file).blocks).hasSize(1)
        doc.blocks.remove(1);doc.session.password='secret'
        assertThatThrownBy{store.save(file,doc)}.hasMessageContaining('only configRef')
        Files.writeString(temp.resolve('runtime.yaml'),'agentspaces: {}')
        assertThat(WorkspaceStore.configPath(file,'runtime.yaml')).isEqualTo(temp.resolve('runtime.yaml').toRealPath())
        assertThatThrownBy{WorkspaceStore.configPath(file,'../escape.yaml')}.isInstanceOf(Exception)
    }

    @Test void spaceAccessWithoutAPeerReportsTheRequiredAction(){
        def kernel=new SessionKernel()
        try{
            ['group("readiness")','space("shipments")'].each{source->
                assertThatThrownBy{await(kernel.evaluate(code(source)))}.hasMessage('No AgentSpaces peer is running. Configure peer, then Start peer or Run notebook before accessing groups and spaces.')
            }
            assertThat(await(kernel.evaluate(code('21 * 2')))).isEqualTo(42)
        }finally{kernel.close()}
    }
    @Test void runsShareBindingsPreserveSourceAndReportOutput() {
        def kernel=new SessionKernel();def events=new CopyOnWriteArrayList<Map>()
        kernel.listeners.add({events.add(it)} as java.util.function.Consumer<Map>)
        try {
            Map first=code("shared = 40; println 'hello'; shared")
            assertThat(await(kernel.evaluate(first))).isEqualTo(40)
            assertThat(await(kernel.evaluate(code('shared + 2')))).isEqualTo(42)
            assertThat(events.findAll{it.output}.collect{it.output}.join('')).contains('hello')
            assertThat(kernel.runs[first.id].source).isEqualTo(first.source)
            assertThat(kernel.runs[first.id].sourceHash).hasSize(64)
            assertThatThrownBy{await(kernel.evaluate(code('def local = 1; throw new IllegalArgumentException("broken")')))}.isInstanceOf(IllegalArgumentException)
            assertThat(await(kernel.evaluate(code('shared')))).isEqualTo(40)
        }finally{kernel.close()}
    }

    @Test void compileBeforeCleanupAndReverseOrderOwnership() {
        List calls=new CopyOnWriteArrayList()
        def kernel=new SessionKernel({[calls:calls]})
        try {
            Map worker=code("console.onClose { calls << 'first' }; console.onClose { calls << 'second' }; 9")
            worker.role='worker'
            await(kernel.evaluate(worker));assertThat(kernel.runs[worker.id].state).isEqualTo('active')
            String good=worker.source;worker.source='if ('
            assertThatThrownBy{await(kernel.evaluate(worker))}.isInstanceOf(Exception)
            assertThat(calls).isEmpty();assertThat(kernel.scopes).containsKey(worker.id)
            worker.source=good
            for(int i=0;i<100;i++)await(kernel.evaluate(worker))
            assertThat(kernel.scopes).hasSize(1)
            assertThat(calls).hasSize(200)
            assertThat(calls.take(2)).containsExactly('second','first')
            await(kernel.stopBlock(worker.id));assertThat(kernel.scopes).isEmpty()
            assertThat(calls).hasSize(202)
        }finally{kernel.close()}
    }

    @Test void cleanupFailurePoisonsActivationAndClosesRemainingResources() {
        List calls=[]
        def scope=new RunScope()
        scope.onClose{calls.add(1)};scope.onClose{throw new IOException('bad')};scope.onClose{calls.add(3)}
        assertThatThrownBy{scope.closeWithin()}.hasMessageContaining('Cleanup failed')
        assertThat(calls).containsExactly(3,1)
        scope.close();assertThat(calls).hasSize(2)
        def kernel=new SessionKernel();kernel.cleanupMillis=50
        try {
            Map b=code('console.onClose { Thread.sleep(10000) }')
            await(kernel.evaluate(b))
            assertThatThrownBy{await(kernel.evaluate(b))}.isInstanceOf(Exception)
            assertThat(kernel.cleanupFailed).isTrue()
            assertThatThrownBy{await(kernel.evaluate(code('42')))}.isInstanceOf(IllegalStateException)
        }finally{kernel.close()}
    }

    @Test void typeChangesRequireResetAndRunAllSkipsWorkers() {
        def kernel=new SessionKernel()
        try {
            Map types=code('package shop\nrecord Order(String id, int count) {}')
            await(kernel.evaluate(types));assertThat(kernel.schemas.names()).contains('shop.Order')
            def entry=kernel.schemas.decode('shop.Order','{"id":"o-1","count":2}')
            assertThat(entry.id()).isEqualTo('o-1')
            types.source='package shop\nrecord Order(String id) {}'
            assertThatThrownBy{await(kernel.evaluate(types))}.hasMessage('Type declarations changed: Reset Context, then rerun dependent blocks')
            await(kernel.reset());assertThat(kernel.schemas.names()).isEmpty()
            await(kernel.evaluate(types))
            assertThat(kernel.schemas.decode('shop.Order','{"id":"x"}').id()).isEqualTo('x')
            def worker=code('throw new AssertionError("worker must not auto-start")');worker.role='worker'
            assertThat(await(kernel.runAll([code('n=1'),worker,code('n+=2')]))).isEqualTo(3)
        }finally{kernel.close()}
    }

    @Test void schemaValidationAndSnippetEscapingNeverLoadRemoteClasses() {
        def catalog=new SchemaCatalog()
        assertThatThrownBy{catalog.resolve('java.lang.Runtime')}.hasMessageContaining('Unknown local type')
        assertThat(SnippetFactory.read("group'\\x",'orders','shop.Order')).contains("group('group\\'\\\\x')")
        assertThatThrownBy{SnippetFactory.read('g','s','x); System.exit(0)')}.hasMessageContaining('locally registered')
    }

    @Test void interruptibleRunReturnsControlAndSelectionKeepsLineNumbers() {
        def kernel=new SessionKernel()
        try {
            def running=kernel.evaluate(code('Thread.sleep(30000)'))
            long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(5)
            while(kernel.evaluationThread==null&&System.nanoTime()<until)Thread.sleep(10)
            kernel.interrupt()
            assertThatThrownBy{await(running)}.isInstanceOf(InterruptedException)
            assertThat(await(kernel.evaluate(code('42')))).isEqualTo(42)
            def b=code('line1\nline2\nthrow new RuntimeException("selection")')
            assertThatThrownBy{await(kernel.evaluate(b,'throw new RuntimeException("selection")',3))}.isInstanceOf(Exception)
            assertThat(kernel.runs[b.id].error.stackTrace.any{it.fileName?.startsWith('Block_')&&it.lineNumber==3}).isTrue()
        }finally{kernel.close()}
    }

    @Test void exportKeepsTypesTopLevelAndRejectsUnsupportedConsoleHelpers() {
        Map doc=WorkspaceStore.empty()
        doc.blocks=[code('package shop\nrecord Order(String id) {}'),code("package shop\norder = new Order('o-1')\nprintln order")]
        Map result=new ScriptExporter().export(doc,true)
        assertThat(result.source).startsWith('package shop').contains('record Order').contains('Fleet.start').contains('CountDownLatch')
        assertThat(result.source.indexOf('record Order')).isLessThan(result.source.indexOf('try {'))
        // Conversion validates syntax without trying to start a peer.
        new org.codehaus.groovy.ast.builder.AstBuilder().buildFromString(org.codehaus.groovy.control.CompilePhase.CONVERSION,false,result.source)
        doc.blocks[1].source='console.manage(null)'
        assertThatThrownBy{new ScriptExporter().export(doc)}.hasMessageContaining('console helpers')
    }
    @Test void outputStaysWithTheOriginatingScriptAndRawStreamsRouteOnce() {
        OutputRouter.install()
        def kernel=new SessionKernel();def events=new CopyOnWriteArrayList<Map>()
        kernel.listeners.add({events.add(it)} as java.util.function.Consumer<Map>)
        try {
            Map worker=code("callback = { println 'from original worker' }; System.out.println('raw stdout'); System.err.println('raw stderr')")
            await(kernel.evaluate(worker))
            Map other=code("println 'from next block'; callback()")
            await(kernel.evaluate(other))
            String origin=events.findAll{it.block==worker.id&&it.output}.collect{it.output}.join('')
            String next=events.findAll{it.block==other.id&&it.output}.collect{it.output}.join('')
            assertThat(origin).contains('raw stdout','raw stderr','from original worker')
            assertThat(next).contains('from next block').doesNotContain('from original worker')
        }finally{kernel.close();OutputRouter.uninstall()}
    }

    @Test void uncooperativeCodeIsMarkedUnresponsiveInADisposableProcess() {
        Path log=temp.resolve('stuck.log')
        Process process=new ProcessBuilder(Path.of(System.getProperty('java.home'),'bin','java').toString(),'-cp',System.getProperty('java.class.path'),StuckSessionProbe.name).redirectErrorStream(true).redirectOutput(log.toFile()).start()
        try {
            assertThat(process.waitFor(12,TimeUnit.SECONDS)).isTrue()
            assertThat(process.exitValue()).withFailMessage(Files.readString(log)).isZero()
            assertThat(Files.readString(log)).contains('UNRESPONSIVE_REQUIRES_RELAUNCH')
        }finally{process.destroyForcibly()}
    }

    @Test void markdownAndSimpleNotebooksRoundTripAndPlainSourceSavesAtomically(){
        Map doc=NotebookTemplates.tutorial()
        WorkspaceStore.validate(doc)
        Path file=temp.resolve('markdown.json')
        def store=new WorkspaceStore();store.save(file,doc)
        assertThat(store.load(file).blocks.count{it.kind=='markdown'}).isGreaterThan(3)
        Map simple=NotebookTemplates.simple('println 42')
        WorkspaceStore.validate(simple)
        simple.blocks.add(WorkspaceStore.block())
        assertThatThrownBy{WorkspaceStore.validate(simple)}.hasMessageContaining('exactly one code block')
        Path source=temp.resolve('input.groovy')
        store.saveText(source,'println 1');store.saveText(source,'println 2')
        assertThat(Files.readString(source)).isEqualTo('println 2')
        assertThatThrownBy{store.saveText(source,'x'*262145)}.hasMessageContaining('256 KiB')
        assertThat(Files.readString(source)).isEqualTo('println 2')
        String html=MarkdownView.html('**hello**\n<script>x</script>\n<img src="https://invalid/a">')
        assertThat(html).contains('<b>hello</b>','&lt;script&gt;').doesNotContain('<script>','<img')
    }

}
