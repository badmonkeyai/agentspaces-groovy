/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console


/** Self-contained, script-free HTML presentation of source and captured local state. */
class NotebookHtmlExporter {
    static String esc(Object value){MarkdownView.escape(value==null?'':String.valueOf(value))}
    static String pre(Object value,String cls='output'){'<pre class="'+cls+'">'+esc(value)+'</pre>'}
    static String pretty(Object value){WorkspaceStore.JSON.writerWithDefaultPrettyPrinter().writeValueAsString(value)}
    static String markdown(String source,String base=null){String full=MarkdownView.html(source,base?java.nio.file.Path.of(base):null,true);full.substring(full.indexOf('<body>')+6,full.lastIndexOf('</body>'))}
    String export(Map snapshot){
        Map doc=snapshot.document
        Map display=snapshot.display?:[:]
        StringBuilder html=new StringBuilder('<!doctype html><html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">')
        html.append('<meta http-equiv="Content-Security-Policy" content="default-src \'none\'; style-src \'unsafe-inline\'; img-src data:; base-uri \'none\'; form-action \'none\'">')
        html.append('<title>').append(esc(doc.title)).append(' · AgentSpaces Notebook</title><style>').append(css()).append('</style></head><body>')
        html.append('<aside class="rail"><div class="brand">BAD MONKEY<br><strong>AgentSpaces</strong></div><div class="rail-label">NOTEBOOK SNAPSHOT</div><nav>')
        doc.blocks.eachWithIndex{block,i->html.append('<a href="#cell-').append(i).append('">').append(String.format('%02d',i+1)).append(' &nbsp; ').append(esc(block.title)).append('</a>')}
        html.append('<a href="#state">Shared spaces</a><a href="#bindings">Variables</a><a href="#events">Events</a></nav></aside>')
        html.append('<main><header class="hero"><div class="eyebrow">AGENTSPACES / EXPORTED NOTEBOOK</div><h1>').append(esc(doc.title)).append('</h1><p>Source, results, and a captured view of the local peer.</p><div class="chips"><span>Captured ').append(esc(snapshot.capturedAt)).append('</span><span>').append(doc.blocks.size()).append(' cells</span><span>Generation ').append(esc(snapshot.generation)).append('</span></div></header>')
        doc.blocks.eachWithIndex{block,i->
            Map run=display.runs?.get(block.id)?:[:]
            String status=display.statuses?.get(block.id)?:run.state?:'not run'
            html.append('<section class="cell ').append(esc(block.kind)).append('" id="cell-').append(i).append('"><div class="cell-head"><span class="cell-number">').append(String.format('%02d',i+1)).append('</span><h2>').append(esc(block.title)).append('</h2><span class="badge">').append(esc(block.kind)).append('</span><span class="status">').append(esc(status)).append('</span></div>')
            if(!block.enabled)html.append('<p class="notice">This cell was disabled.</p>')
            if(block.kind=='code'){
                html.append('<div class="code-label">').append(block.language=='clojure'?'CLOJURE':'GROOVY').append('</div><pre class="source"><code>').append(block.language=='clojure'?esc(block.source?:''):GroovyHighlight.html(block.source?:'')).append('</code></pre>')
                if(run.source && run.source!=block.source)html.append('<p class="notice">Source changed after its last run. Output below belongs to the earlier source.</p><details><summary>Source used for last run</summary><pre class="source"><code>').append(GroovyHighlight.html(run.source as String)).append('</code></pre></details>')
                String output=display.outputs?.get(block.id)?:''
                if(output)html.append('<div class="output-label">CAPTURED OUTPUT</div>').append(pre(output))
                if(NotebookCharts.isChart(run.result)){try{html.append(NotebookCharts.html(run.result as Map))}catch(Exception ignored){html.append(pre('Chart unavailable'))}}
                if(run.containsKey('result')&&run.result!=null)html.append('<details open><summary>Result</summary>').append(value(run.result)).append('</details>')
                if(run.error)html.append('<div class="error">').append(pre(run.error)).append('</div>')
                if(run.sourceHash)html.append('<details><summary>Run metadata</summary>').append(pre(pretty(run.findAll{k,v->!(k in ['result','source','error'])}))).append('</details>')
            }else if(block.kind=='markdown')html.append('<div class="prose">').append(markdown(block.source?:'',snapshot.markdownBase as String)).append('</div>')
            else if(block.kind=='inspector')html.append(pre(pretty(block.query))).append(pre(display.inspectors?.get(block.id)?:'Inspector has no captured output.'))
            else html.append(pre(block.source?:''))
            html.append('</section>')
        }
        if(snapshot.publications)html.append('<section class="cell"><h2>Publications</h2>').append(value(snapshot.publications)).append('</section>')
        html.append('<section class="cell" id="state"><div class="eyebrow">LOCAL PEER STATE</div><h2>Shared spaces</h2><p class="muted">').append(esc(snapshot.observation)).append(' Each type/space view contains up to 200 readable entries; taken, expired, or undecodable values can be absent.</p>')
        if(snapshot.peer)html.append('<details><summary>Peer, joined groups, members and advertisements</summary>').append(pre(pretty(snapshot.peer))).append('</details>')
        if(!snapshot.spaces)html.append('<p>No running peer or registered space types were available.</p>')
        snapshot.spaces?.each{view->
            html.append('<details class="space-view"').append(view.entries?' open':'').append('><summary>').append(esc(view.group)).append(' / ').append(esc(view.space)).append(' <span class="muted">').append(esc(view.type)).append(' · ').append(view.entries?.size()?:0).append(' objects</span></summary>')
            if(view.reason)html.append('<p class="notice">').append(esc(view.reason)).append('</p>')
            if(view.entries)html.append(value(view.entries.collect{it instanceof Map?it.value:it})).append('<details><summary>Entry ids, issuers, tags and leases</summary>').append(pre(pretty(view.entries))).append('</details>')
            else html.append('<p class="muted">No readable matching objects at capture time.</p>')
            html.append('<details><summary>View metadata</summary>').append(pre(pretty(view.findAll{k,v->k!='entries'}))).append('</details></details>')
        }
        if(snapshot.spaceViewsOmitted)html.append('<p class="notice">').append(snapshot.spaceViewsOmitted).append(' type/space views exceeded the capture budget.</p>')
        html.append('</section><section class="cell" id="bindings"><h2>Notebook variables</h2><p class="muted">').append(esc(snapshot.bindingStatus)).append('</p>').append(value(snapshot.bindings)).append('</section>')
        html.append('<section class="cell" id="events"><h2>Observed events</h2><p class="muted">').append(snapshot.events?.size()?:0).append(' retained events; ').append(snapshot.eventsDropped?:0).append(' older events dropped before capture.</p><details><summary>Event history</summary>').append(value(snapshot.events?:[])).append('</details></section>')
        html.append('<section class="cell"><h2>Execution output</h2>').append(pre(display.outputs?.get('__execution__')?:'No execution output.')).append('<details><summary>Session diagnostics</summary>').append(pre(display.outputs?.get('__session__')?:'No diagnostics.')).append('</details>')
        html.append('<details><summary>Display state and capture limits</summary>').append(pre(pretty([display:display.findAll{k,v->!(k in ['outputs','runs','inspectors'])},limits:snapshot.limits,valueBudget:snapshot.valueBudget,generationChanged:snapshot.generationChanged,finishedAt:snapshot.finishedAt]))).append('</details><details><summary>Captured notebook snapshot (JSON)</summary>').append(pre(pretty(snapshot))).append('</details></section>')
        html.append('<footer>AgentSpaces notebook snapshot · Static, self-contained HTML. Source is displayed, never executed. Live runtime objects and private identity material are not serialized. Existing display/history and value bounds apply.</footer></main></body></html>')
        html.toString()
    }
    String exportAll(List<Map> snapshots,String title='AgentSpaces project'){
        if(!snapshots)throw new IllegalArgumentException('Open a notebook before exporting')
        String first=export(snapshots[0])
        String head=first.substring(0,first.indexOf('<body>'))
        head=head.replace('<title>'+esc(snapshots[0].document.title)+' · AgentSpaces Notebook</title>','<title>'+esc(title)+'</title>')
        StringBuilder html=new StringBuilder(head+'<body><aside class="rail"><div class="brand">AgentSpaces project</div><nav>')
        snapshots.eachWithIndex{snapshot,i->html.append('<a href="#chapter-').append(i).append('">').append(i+1).append(' · ').append(esc(snapshot.document.title)).append('</a>')}
        html.append('</nav></aside><main><h1>').append(esc(title)).append('</h1>')
        snapshots.eachWithIndex{snapshot,i->
            String page=export(snapshot)
            String content=page.substring(page.indexOf('<main>')+6,page.lastIndexOf('</main>'))
            content=content.replaceAll('id="([^"]+)"', 'id="chapter-'+i+'-$1"').replaceAll('href="#([^"]+)"','href="#chapter-'+i+'-$1"')
            html.append('<article id="chapter-').append(i).append('" style="break-before:page"><div class="eyebrow">CHAPTER ').append(i+1).append('</div>').append(content).append('</article>')
        }
        html.append('</main></body></html>').toString()
    }
    static String value(Object data){
        if(data instanceof List && data && data.every{it instanceof Map}){
            Set keys=new LinkedHashSet();data.each{keys.addAll(it.keySet())}
            StringBuilder table=new StringBuilder('<div class="table-wrap"><table><thead><tr>')
            keys.each{table.append('<th>').append(esc(it)).append('</th>')};table.append('</tr></thead><tbody>')
            data.each{row->table.append('<tr>');keys.each{k->def v=row[k];table.append('<td>').append(esc(v instanceof Map||v instanceof List?pretty(v):v)).append('</td>')};table.append('</tr>')}
            table.append('</tbody></table></div>').toString()
        }else pre(data instanceof Map||data instanceof List?pretty(data):data)
    }
    static String css(){'''
:root{--ink:#22242b;--paper:#f5f3ec;--card:#fcfbf7;--muted:#60616b;--line:#deddd6;--mint:#82dbb5;--lav:#eae5f1;--green:#285a43}
*{box-sizing:border-box}html{scroll-behavior:smooth}body{margin:0;background:var(--paper);color:var(--ink);font:15px/1.65 'DM Sans',Inter,-apple-system,BlinkMacSystemFont,'Segoe UI',sans-serif}
.rail{position:fixed;inset:0 auto 0 0;width:242px;padding:30px 22px;border-right:1px solid var(--line);overflow:auto}.brand{font-size:11px;letter-spacing:.15em;color:var(--green)}.brand strong{display:block;font-size:24px;letter-spacing:-.04em;color:var(--ink)}.rail-label{font-size:10px;letter-spacing:.14em;color:var(--muted);margin:36px 0 12px}.rail a{display:block;color:var(--muted);text-decoration:none;font-size:12px;padding:8px 9px;border-radius:5px;line-height:1.5}.rail a:hover{background:var(--lav);color:var(--ink)}main{max-width:1280px;margin-left:242px;padding:48px clamp(22px,5vw,70px) 60px}.eyebrow{font:11px/1.5 'DM Mono',monospace;letter-spacing:.16em;color:var(--green)}h1{font-size:clamp(30px,4vw,49px);letter-spacing:-.045em;line-height:1.1;margin:14px 0}h2{font-size:23px;letter-spacing:-.025em}h3{font-size:18px}.hero{padding-bottom:30px}.hero p,.muted{color:var(--muted)}.chips{display:flex;gap:8px;flex-wrap:wrap;margin-top:22px}.chips span,.badge{font-size:11px;padding:5px 10px;border:1px solid var(--line);border-radius:30px;background:var(--card)}.chips span:last-child{background:var(--mint);border-color:var(--mint)}
.cell{background:var(--card);border:1px solid var(--line);border-radius:8px;margin:0 0 22px;padding:24px;box-shadow:0 2px 5px #22242b03;scroll-margin-top:20px}.cell-head{display:flex;gap:12px;align-items:center;border-bottom:1px solid var(--line);padding-bottom:14px;margin-bottom:20px}.cell-head h2{font-size:15px;margin:0;flex:1}.cell-number{font:12px monospace;color:var(--muted)}.badge{text-transform:uppercase;letter-spacing:.05em;background:var(--lav);border:0}.status{font-size:11px;color:var(--green)}.prose{max-width:76ch}.prose h1{font-size:31px}.prose h2{font-size:24px}.prose li{margin-bottom:6px}code,pre{font-family:'DM Mono','SFMono-Regular',Consolas,monospace}.prose code{padding:2px 5px;background:var(--lav);border-radius:3px}.source{background:#f1f3f3;border:1px solid #e2e6e4;color:#253143;line-height:1.7;tab-size:4}.output{background:#fffefb;border-left:3px solid var(--mint);line-height:1.6}.code-label,.output-label{font:10px monospace;letter-spacing:.14em;color:var(--muted);margin:18px 0 8px}pre{white-space:pre;overflow:auto;max-height:650px;padding:18px;font-size:12px;border-radius:4px;margin:10px 0 16px}.tok-keyword{color:#765394;font-weight:600}.tok-string{color:#287052}.tok-number{color:#a64b37}.tok-type{color:#235d83}.tok-comment{color:#6c7472;font-style:italic}summary{cursor:pointer;font-size:13px;font-weight:600;padding:10px 0;overflow-wrap:anywhere}details{margin-top:14px}.space-view{padding:8px 14px;border:1px solid var(--line);border-radius:5px}.notice{padding:10px 13px;background:#f2e9b8;border-radius:4px;font-size:13px}.error{border-left:3px solid #c4553f}.table-wrap{max-width:100%;overflow:auto}table{border-collapse:collapse;width:100%;font-size:12px;text-align:left;margin:14px 0}th{background:#efeee8;color:var(--muted);font-size:10px;text-transform:uppercase;letter-spacing:.06em}th,td{padding:11px 13px;border-bottom:1px solid var(--line);vertical-align:top;white-space:pre-wrap;overflow-wrap:anywhere;min-width:100px}td:first-child{color:var(--green)}footer{font-size:11px;color:var(--muted);padding:20px 0}
@media(max-width:900px){.rail{display:none}main{margin:0;padding:28px 16px}.cell{padding:18px}.cell-head{flex-wrap:wrap}}@media print{.rail{display:none}main{margin:0;max-width:none;padding:0}.cell{box-shadow:none;break-inside:avoid}.hero{padding-bottom:10px}pre{white-space:pre-wrap;max-height:none}details>*{display:block}summary{list-style:none}body{background:white}}
'''}
}
