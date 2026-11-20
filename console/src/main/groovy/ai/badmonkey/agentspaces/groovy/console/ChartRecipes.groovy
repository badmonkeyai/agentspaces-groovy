/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

class ChartRecipes {
    static final List<Map> ENTRIES=[
        [id:'chart-line',title:'Line / trend',summary:'Plot a small numeric time series inline and in notebook HTML exports.'],
        [id:'chart-bar',title:'Bar / category comparison',summary:'Compare category totals with a native chart.'],
        [id:'chart-scatter',title:'Scatter / relationships',summary:'Plot paired numeric observations without connecting lines.'],
        [id:'chart-histogram',title:'Histogram / distribution',summary:'Bin numeric observations and plot their frequencies.'],
        [id:'chart-pie',title:'Pie / proportions',summary:'Show nonnegative category shares of a positive total.'],
        [id:'chart-space',title:'Space data / sales chart',summary:'Write sample observations to a space, read them back, and plot category totals.']
    ].asImmutable()
    static List<Map> build(String id,String group,String space){
        Map entry=ENTRIES.find{it.id==id};if(!entry)throw new IllegalArgumentException('Unknown chart recipe')
        String code='import ai.badmonkey.agentspaces.groovy.console.NotebookCharts\n'
        List<Map> blocks=[]
        switch(id){
            case 'chart-line':code+="NotebookCharts.plot('line', 'Weekly requests', [1,2,3,4,5,6], [12,18,14,28,31,37])\n";break
            case 'chart-bar':code+="NotebookCharts.plot('bar', 'Revenue by region', ['EU','US','APAC'], [170,80,120])\n";break
            case 'chart-scatter':code+="NotebookCharts.plot('scatter', 'Size vs latency', [1,2,3,4,5,6], [8,11,10,17,14,22])\n";break
            case 'chart-histogram':code+="NotebookCharts.histogram('Request latency distribution', [5,6,6,7,9,10,10,11,12,14,15,19], 6)\n";break
            case 'chart-pie':code+="NotebookCharts.plot('pie', 'Work by region', ['EU','US','APAC'], [45,30,25])\n";break
            case 'chart-space':
                if(!group||!space)throw new IllegalArgumentException('Select a configured group and space for the chart')
                String ns='chartrecipes.r'+UUID.randomUUID().toString().replace('-','')
                blocks<<DataRecipes.cell('Chart observations · Types','package '+ns+'\nrecord Sale(String region, double amount) {}\n','setup')
                code+='import '+ns+'.Sale\n'+"""def lane = group(${SnippetFactory.literal(group)}).space(${SnippetFactory.literal(space)})
def batch = UUID.randomUUID().toString()
[new Sale('EU',120d),new Sale('US',80d),new Sale('EU',50d)].each { lane.write(it, ai.badmonkey.agentspaces.api.space.Lease.of(java.time.Duration.ofMinutes(5)), [batch:batch]) }
def rows = lane.readAll(ai.badmonkey.agentspaces.api.space.Template.of(Sale).whereTag('batch', ai.badmonkey.agentspaces.api.space.Matchers.eq(batch)), 200)
def totals = rows.groupBy { it.region() }.collectEntries { region, sales -> [(region):sales.sum { it.amount() }] }
NotebookCharts.plot('bar', 'Sales from this peer’s space', totals.keySet().toList(), totals.values().toList())
""";break
        }
        [WorkspaceStore.block('markdown',entry.title,'## '+entry.title+'\n'+entry.summary+'\n\nReturn the chart specification as the final expression. The console displays a Chart tab below the editor and offers Open chart for a larger view. HTML export embeds a PNG without external assets. Charts are static local observations, capped at 200 points with finite numeric values. Sample-only plots need no peer; the space recipe needs a configured peer and writes leased sample data. No file or browser is opened automatically.')]+blocks+[DataRecipes.cell(entry.title,code)]
    }
}
