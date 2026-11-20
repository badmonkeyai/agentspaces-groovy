/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import ai.badmonkey.agentspaces.api.ad.*
import ai.badmonkey.agentspaces.identity.AdvertisementSigner
import ai.badmonkey.agentspaces.groovy.console.readiness.ReadinessProtocol.*
import fuzzycsv.FuzzyCSV
import fuzzycsv.FuzzyCSVTable
import java.sql.DriverManager
import java.time.Duration
import java.util.concurrent.*

/** Supporting seams; visible notebook cells still show merge, SQL, GINQ, training and serving. */
class ReadinessExamples {
    static final String GROUP='readiness',ASSET='logistics-readiness',MODEL='readiness-cart',VERSION='demo-v2'
    static List<Shipment> sample(){
        (0..<32).collect{int i ->
            double utilization=0.3d+(i%7)*0.1d
            double distance=100d+(i%5)*180d
            double slack=4d+(i%6)*7d
            int late=(slack < 19d && utilization >= 0.5d) ? 1 : 0
            new Shipment('S'+i,utilization,distance,slack,late)
        }
    }
    static List<Map> merge(List<Shipment> rows){
        List left=[['shipment_id','utilization','distance_km','slack_hours','late']]
        List right=[['shipmnt_id','utilization','distance_km','slack_hours','late']]
        rows.eachWithIndex{row,i->(i<rows.size().intdiv(2)?left:right).add([row.id(),row.utilization(),row.distanceKm(),row.slackHours(),row.late()])}
        def old=FuzzyCSV.ACCURACY_THRESHOLD.get()
        try{FuzzyCSV.ACCURACY_THRESHOLD.set(0.8d);FuzzyCSVTable.tbl(left).mergeByColumn(right).toMapList()}
        finally{FuzzyCSV.ACCURACY_THRESHOLD.set(old)}
    }
    static List<Map> sql(List<Map> rows,String query){
        if(rows.size()>200)throw new IllegalArgumentException('Demo query input capped at 200 rows')
        Class.forName('org.duckdb.DuckDBDriver')
        DriverManager.getConnection('jdbc:duckdb:').withCloseable{db->
            db.createStatement().withCloseable{it.execute('create table shipments(shipment_id varchar, utilization double, distance_km double, slack_hours double, late integer)')}
            db.prepareStatement('insert into shipments values(?,?,?,?,?)').withCloseable{statement->rows.each{r->statement.setString(1,r.shipment_id as String);statement.setDouble(2,r.utilization as double);statement.setDouble(3,r.distance_km as double);statement.setDouble(4,r.slack_hours as double);statement.setInt(5,r.late as int);statement.addBatch()};statement.executeBatch()}
            db.createStatement().withCloseable{statement->statement.executeQuery(query).withCloseable{result->
                List out=[];while(result.next()&&out.size()<200){Map row=[:];(1..result.metaData.columnCount).each{i->row[result.metaData.getColumnLabel(i)]=result.getObject(i)};out<<row};out
            }}
        }
    }
    static AutoCloseable advertise(def group,Closure<Advertisement> factory){
        def scheduler=Executors.newSingleThreadScheduledExecutor(Thread.ofVirtual().factory())
        Closure publish={group.discovery().publish(new AdvertisementSigner().sign(factory.call(),group.identity()))}
        try{publish.call();scheduler.scheduleAtFixedRate({publish.call()} as Runnable,20,20,TimeUnit.SECONDS)}catch(Throwable e){scheduler.shutdownNow();throw e}
        {scheduler.shutdownNow()} as AutoCloseable
    }
    static AssetCard assetCard(def g,int count){
        new AssetCard('aspace://'+g.id().value()+'/asset/'+ASSET,g.identity().peerId(),g.id(),g.clock().instant(),Duration.ofSeconds(60),ASSET,
            'aspace://'+g.id().value()+'/asset/'+ASSET,'Synthetic logistics readiness dataset; query via leased entries','readiness.row.v1','snapshot',
            [rows:count.toString()],[mode:'read-only',space:'data-requests',requestType:AssetQuery.name,responseType:AssetResult.name,asset:ASSET,rowSchema:'readiness.row.v1',entrySpace:'assets',entryType:Shipment.name])
    }
    static ModelCard modelCard(def g,Map metrics){
        new ModelCard('aspace://'+g.id().value()+'/model/'+MODEL+'@'+VERSION,g.identity().peerId(),g.id(),g.clock().instant(),Duration.ofSeconds(60),MODEL,VERSION,
            ['classify'],'tabular',[features:'utilization,distanceKm,slackHours',normalization:'u,distanceKm/1000,slackHours/48',space:'models',requestType:PredictionRequest.name,responseType:PredictionResult.name],
            'synthetic-demo',[upstream:'generated logistics readiness; not operational training data'],metrics.collectEntries{k,v->[(k):v.toString()]},[price:'demo'],[:],'tribuo',[g.identity().peerId()])
    }
    static double[] features(Map r){[r.utilization as double,(r.distance_km as double)/1000d,(r.slack_hours as double)/48d] as double[]}
}
