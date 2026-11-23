/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import ai.badmonkey.agentspaces.groovy.Agents
import ai.badmonkey.agentspaces.api.ad.*
import ai.badmonkey.agentspaces.groovy.console.market.MarketProtocol.*
import java.time.Duration
/** Typed service/lifecycle bridge; transformations and Tribuo training live in the Clojure cells. */
class MarketServices {
    public static final String ASSET='synthetic-market-features',MODEL='market-direction-cart'
    static List<Bar> bars(){
        Random random=new Random(42);List<Bar> rows=[]
        ['ALFA','BRAV','CHAR'].eachWithIndex{symbol,index->double close=80d+index*30
            (0..<36).each{day->close*=1d+0.003d*Math.sin(day*0.6d+index)+0.012d*random.nextGaussian();rows.add(new Bar(symbol,day,close,100000L+random.nextInt(90000)))}
        };rows
    }
    static AssetCard findAsset(def g){g.discovery().find(AssetCard){it.access().logicalName==ASSET}.find()}
    static ModelCard findModel(def g){g.discovery().find(ModelCard){it.name()==MODEL}.find()}
    static Map plain(Map data){data.collectEntries{k,v->[(k.toString().replaceFirst('^:','')):v]}}
    static Map asset(def console,def g,List<Feature> rows){
        console.publishAsset([name:ASSET,group:'market',version:'synthetic-v1',space:'data',protocol:'data-query',
            description:'Synthetic trailing stock features',shape:'market.feature.v1',schema:Feature,snapshot:rows,
            entrySpace:'features',entryType:Feature])
    }
    static Map model(def console,def g,Map raw,clojure.lang.IFn predict){
        console.publishModel([name:MODEL,group:'market',version:'synthetic-v1',space:'models',
            description:'Synthetic next-day direction classifier',requestType:PredictionRequest,responseType:PredictionResult,
            toolName:'market-predict',inputSchema:'{"type":"object","properties":{"momentum":{"type":"string","description":"Finite numeric feature"},"volatility":{"type":"string","description":"Finite numeric feature"},"volumeRatio":{"type":"string","description":"Finite numeric feature"}},"required":["momentum","volatility","volumeRatio"],"additionalProperties":false}',toolRequest:{Map params,String id->
                if(params.keySet()!=['momentum','volatility','volumeRatio'].toSet())throw new IllegalArgumentException('Expected momentum, volatility, volumeRatio')
                try{new PredictionRequest(id,MODEL,Double.parseDouble(params.momentum),Double.parseDouble(params.volatility),Double.parseDouble(params.volumeRatio))}
                catch(NumberFormatException e){throw new IllegalArgumentException('Features must be numbers')}
            },tasks:['classify'],features:'momentum,volatility,volumeRatio',engine:'tribuo',licence:'Apache-2.0',
            upstream:'Seeded synthetic prices; not a trading strategy',metrics:plain(raw),predict:predict])
    }
}
