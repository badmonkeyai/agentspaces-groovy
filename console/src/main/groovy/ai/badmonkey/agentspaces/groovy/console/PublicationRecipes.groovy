/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
class PublicationRecipes {
    static final List<Map> ENTRIES=['asset','model','agent','app'].collect{kind->[id:'publish-'+kind,title:'Publish '+kind.capitalize()+'Card',summary:'Insert a final Publish cell. Edit its contract before explicitly running it.']}.asImmutable()
    static List<Map> build(String id,String group,String space){
        String kind=id.substring('publish-'.length())
        if(!(kind in ['asset','model','agent','app'])||!group)throw new IllegalArgumentException('Choose a group before inserting a publisher')
        String g=SnippetFactory.literal(group),lane=SnippetFactory.literal(space?:'orders'),source
        switch(kind){
            case 'asset':source="""// Replace this sample snapshot with the validated rows from your earlier cells.
console.publishAsset {
    name 'notebook-data'
    group $g
    version '1'
    space $lane
    description 'Data prepared by this notebook'
    shape 'notebook.rows.v1'
    snapshot([[id:'example', value:42]])
}
""";break
            case 'model':source="""// This starter uses the trained state from the Groovy readiness ML notebook.
// Adapt the wire records and callback to your own model; missing training never publishes a card.
import ai.badmonkey.agentspaces.groovy.console.readiness.ReadinessProtocol.*
import ai.badmonkey.agentspaces.groovy.console.ReadinessExamples
import org.tribuo.Example
import org.tribuo.classification.LabelFactory
import org.tribuo.impl.ArrayExample
if(!binding.hasVariable('readinessModel') || readinessModel==null) return [status:'not ready', next:'Train a model first, then adapt and rerun this publisher.']
def trained=readinessModel
def names=readinessFeatureNames.clone()
console.publishModel([name:'notebook-model',version:'1',group:$g,space:$lane,
    requestType:PredictionRequest,responseType:PredictionResult,engine:'tribuo',licence:'Apache-2.0',metrics:readinessMetrics,
    predict:{request->
        def features=ReadinessExamples.features([utilization:request.utilization(),distance_km:request.distanceKm(),slack_hours:request.slackHours()])
        def label=trained.predict((Example)new ArrayExample(LabelFactory.UNKNOWN_LABEL,names,features)).output.label
        new PredictionResult(request.requestId(),'notebook-model','1',label=='AT_RISK'?1:0,label)
    }])
""";break
            case 'agent':source="""import ai.badmonkey.agentspaces.groovy.console.publication.PublicationProtocol.*
def service=group($g).bind(agent('notebook-agent-'+UUID.randomUUID()) {
    take(DatasetQuery,space:$lane,returns:DatasetReply) { query ->
        new DatasetReply(query.requestId(),query.asset(),'1','[{"status":"processed"}]')
    }
})
console.publishAgent([name:'notebook-agent',version:'1',group:$g,binding:service])
""";break
            case 'app':source="""// Replace this HTML with an exported presentation or a report from earlier cells.
console.publishApp([name:'notebook-report',version:'1',group:$g,
    html:'<!doctype html><html><body><h1>Notebook report</h1><p>Published by AgentSpaces.</p></body></html>'])
""";break
        }
        Map code=WorkspaceStore.block('code','Publish '+kind.capitalize()+'Card',source);code.role='publish';code.publication=[kind:kind]
        [WorkspaceStore.block('markdown','Publish '+kind.capitalize()+'Card','## Publish '+kind.capitalize()+'Card\nThis cell prepares a provider and activates its signed card only after the cell succeeds. Stop the cell to stop the provider and renewal. Cached cards expire by TTL. Model starter requires prepared Tribuo state; App starter serves loopback HTTP. Inserting source runs nothing.'),code]
    }
}
