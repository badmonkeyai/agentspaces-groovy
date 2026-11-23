/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console

class SuiteWorkflows {
    static Map design(String suite){
        if(!(suite in ['readiness','market']))throw new IllegalArgumentException('Unknown workflow suite')
        SuiteWorkflows.getResourceAsStream('/'+suite+'/workflow.design.json').withCloseable{stream->if(stream==null)throw new IllegalArgumentException('Missing suite design');WorkflowBlueprint.parse(stream.getText('UTF-8'))}
    }
    static Map create(String suite){
        boolean readiness=suite=='readiness'
        String asset=readiness?'logistics-readiness':'synthetic-market-features'
        Map graph=WorkflowBlueprint.empty(suite,'data')
        graph.namespace='designer.d'+(readiness?'a':'b')*32
        graph.id=suite+'-card-workflow';graph.title=readiness?'Readiness · workflow':'Market · workflow';graph.language=readiness?'groovy':'clojure'
        List fields=readiness ? ['utilization','distance_km','slack_hours']:['momentum','volatility','volumeRatio']
        Map rules=fields.collectEntries{[(it):[required:true,type:'number']]}
        graph.nodes=[
            [id:'input',kind:'input',x:30,y:80,config:[:]],
            [id:'dataset',kind:'query',x:240,y:80,config:[logicalName:asset,parameters:[:]]],
            [id:'validate',kind:'query',x:450,y:80,config:[logicalName:'validated',starter:'validate',provider:[sourceAsset:asset,rules:rules],parameters:[view:'valid']]],
            [id:'select',kind:'select',x:660,y:80,config:[sortBy:readiness?'slack_hours':'day',descending:!readiness,keyColumn:readiness?'shipment_id':'symbol',valueColumn:readiness?'slack_hours':'momentum']],
            [id:'predict',kind:'invoke',x:870,y:80,config:[logicalName:readiness?'readiness-predict':'market-predict',operation:'predict',resultField:readiness?'late':'up',parameters:readiness ? [utilization:'$row.utilization',distanceKm:'$row.distance_km',slackHours:'$row.slack_hours']:[momentum:'$row.momentum',volatility:'$row.volatility',volumeRatio:'$row.volumeRatio']]],
            [id:'output',kind:'output',x:1080,y:80,config:[:]]]
        graph.edges=(0..<(graph.nodes.size()-1)).collect{[from:graph.nodes[it].id,to:graph.nodes[it+1].id]}
        WorkflowBlueprint.validate(graph)
    }
}
