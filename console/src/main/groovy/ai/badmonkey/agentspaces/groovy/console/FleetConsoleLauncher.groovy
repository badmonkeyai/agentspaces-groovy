/*
 * Copyright 2026 Bad Monkey, Inc.
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may obtain a copy at https://www.apache.org/licenses/LICENSE-2.0
 */
package ai.badmonkey.agentspaces.groovy.console


import javax.swing.*
import java.awt.GraphicsEnvironment
import java.nio.file.*

/** Opening source never starts a runtime or resolves a script dependency. */
class FleetConsoleLauncher {
    static void main(String[] args) {
        ConsoleLog.start('desktop')
        if(args.toList()==['--check-share']){CollaborationSmoke.host();return}
        if(args.length==2&&args[0]=='--check-share-guest'){CollaborationSmoke.guest(args[1]);return}
        if(args.contains('--check-editor')){
            String previous=System.getProperty('agentspaces.console.editor')
            try{
                System.setProperty('agentspaces.console.editor','rsyntax')
                javax.swing.SwingUtilities.invokeAndWait{
                    NotebookTheme.install()
                    def editor=ConsoleAdapter.editor('record Sample(int value) {}\nnew Sample(42).value()')
                    if(!(editor instanceof ConsoleAdapter.SyntaxEditor))throw new IllegalStateException('RSyntax trial editor missing')
                    if(!editor.textEditor.codeFoldingEnabled)throw new IllegalStateException('Code folding unavailable')
                    editor.textEditor.select(0,6)
                    if(ConsoleAdapter.selection(editor)!='record')throw new IllegalStateException('Editor selection failed')
                    ConsoleAdapter.patchText(editor.textEditor,'// packaged editor\n'+ConsoleAdapter.text(editor))
                    if(editor.textEditor.selectedText!='record')throw new IllegalStateException('Range patch lost the selection')
                }
            }finally{if(previous==null)System.clearProperty('agentspaces.console.editor');else System.setProperty('agentspaces.console.editor',previous)}
            println 'Bundled Swing editor verified: FlatLaf, RSyntax Groovy lexer, folding, selection and range patches.'
            // This one-shot qualification command initializes the macOS UI event loop.
            // Exit explicitly after success; the interactive launcher never takes this branch.
            System.exit(0)
            return
        }
        if(args.contains('--check-worker')){
            def session=new IsolatedSession()
            try{
                def result=session.evaluate(WorkspaceStore.block('code','Packaged runtime check','''record PackagedCheck(int value) {}
def rows = ai.badmonkey.agentspaces.groovy.console.ReadinessExamples.merge(ai.badmonkey.agentspaces.groovy.console.ReadinessExamples.sample())
assert ai.badmonkey.agentspaces.groovy.console.ReadinessExamples.sql(rows, 'select count(*) as n from shipments')[0].n == 32
def chart = ai.badmonkey.agentspaces.groovy.console.NotebookCharts.plot('bar', 'Bundle check', ['rows'], [32])
chart.renderer = 'xchart'
assert ai.badmonkey.agentspaces.groovy.console.NotebookCharts.png(chart).length > 100
def factory = new org.tribuo.classification.LabelFactory()
def dataset = new org.tribuo.MutableDataset(new org.tribuo.provenance.SimpleDataSourceProvenance('Bundled ML check', factory), factory)
dataset.add(new org.tribuo.impl.ArrayExample(new org.tribuo.classification.Label('READY'), ['load'] as String[], [0.1d] as double[]))
dataset.add(new org.tribuo.impl.ArrayExample(new org.tribuo.classification.Label('AT_RISK'), ['load'] as String[], [0.9d] as double[]))
def model = new org.tribuo.classification.dtree.CARTClassificationTrainer(3, 1.0f, 0.0f, 1.0f, false, new org.tribuo.classification.dtree.impurity.GiniIndex(), 42L).train(dataset)
def example = new org.tribuo.impl.ArrayExample(factory.unknownOutput, ['load'] as String[], [0.95d] as double[])
assert model.predict((org.tribuo.Example) example).output.label == 'AT_RISK'
def beacon = new ai.badmonkey.agentspaces.beacon.BeaconServer({ null } as java.util.function.Supplier, 50d, null)
try { beacon.start(new java.net.InetSocketAddress('127.0.0.1', 0)); new PackagedCheck(42).value() }
finally { beacon.close() }
''')).get(30,java.util.concurrent.TimeUnit.SECONDS)
                if(result!=42)throw new IllegalStateException('Worker returned an unexpected result')
                Map clj=WorkspaceStore.block('code','Bundled Clojure','(+ 20 22)');clj.language='clojure'
                if(session.evaluate(clj).get(15,java.util.concurrent.TimeUnit.SECONDS)!=42)throw new IllegalStateException('Bundled Clojure evaluation failed')
                session.start(NotebookTemplates.localConfiguration(),'shop').get(15,java.util.concurrent.TimeUnit.SECONDS)
                Map pub=WorkspaceStore.block('code','Bundled publication',"console.publishAsset([name:'bundle-check',group:'shop',space:'orders',shape:'check.v1',snapshot:[[value:42]]])");pub.role='publish'
                if(session.evaluate(pub).get(15,java.util.concurrent.TimeUnit.SECONDS).state!='active')throw new IllegalStateException('Bundled publication failed')
                println 'Bundled notebook worker verified: Groovy record compilation, beacon HTTP startup, FuzzyCSV/DuckDB/XChart/Tribuo, and evaluation returned 42.'
            }finally{session.close()}
            return
        }
        if(args.contains('--serve')||args.contains('--serve-project')){NotebookServer.launch(args);return}
        if(args.contains('--help')) {
            println 'Headless: --serve notebook.agconsole.json [--yaml peer.yaml], or --serve-project project.json'
            println 'Open a console project: agentspaces-groovy-console /path/to/project.json'
            println 'Usage: agentspaces-groovy-console [--yaml agentspaces.yaml] [--project directory] [notebook.agconsole.json|script.groovy ...]'
            println 'With no file, open the guided shop notebook. Click Run notebook to start its peer and code. Opening source executes nothing.'
            return
        }
        if(GraphicsEnvironment.isHeadless())throw new IllegalStateException('A desktop display is required; use FleetShell for a terminal session')
        List<String> options=args.toList();Path config=null,project=null
        ['--yaml','--project'].each{flag->
            int index=options.indexOf(flag)
            if(index>=0){
                if(index+1>=options.size())throw new IllegalArgumentException(flag+' requires a path')
                Path value=Path.of(options[index+1]).toAbsolutePath().normalize()
                if(flag=='--yaml')config=value;else project=value
                options.remove(index+1);options.remove(index)
            }
        }
        if(options.any{it.startsWith('-')})throw new IllegalArgumentException('Use --help for console options')
        if(project!=null&&!Files.isDirectory(project))throw new IllegalArgumentException('--project must name an existing directory')
        if(options.size()==1&&Path.of(options[0]).fileName.toString()=='project.json'){
            Map loaded=ProjectActions.prepare(Path.of(options[0]).toAbsolutePath())
            OutputRouter.install();SwingUtilities.invokeLater{ProjectActions.restore(loaded)};return
        }
        List<Map> documents=options.collect{String value->Path path=Path.of(value).toAbsolutePath().normalize();[file:path,document:NotebookFiles.open(path)]}
        if(project==null)project=ProjectDirectories.defaultDirectory(documents?documents[0].file as Path:null)
        if(documents.empty)documents.add([file:null,document:NotebookTemplates.tutorial()])
        Path selectedConfig=config,selectedProject=project
        OutputRouter.install()
        SwingUtilities.invokeLater {
            NotebookTheme.install()
            Map first=documents[0];Path file=first.file;Map doc=first.document
            if(file!=null&&Files.exists(WorkspaceStore.recovery(file))&&JOptionPane.showConfirmDialog(null,'A recovery copy exists. Restore those edits?','Recover workspace',JOptionPane.YES_NO_OPTION)==JOptionPane.YES_OPTION)
                doc=new WorkspaceStore().load(WorkspaceStore.recovery(file))
            def window=new NotebookWindow(doc,file,selectedConfig,selectedProject)
            documents.drop(1).each{entry->window.addNotebook(entry.document as Map,entry.file as Path,selectedConfig)}
        }
    }
}
