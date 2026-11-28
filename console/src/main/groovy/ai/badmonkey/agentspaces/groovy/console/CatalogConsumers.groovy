/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console
/** Clients depend only on standard cards and records, not provider implementation classes. */
class CatalogConsumers {
 static List<Map> blocks(String language,String type=null){
  boolean clj=language=='clojure';List out=[]
  Closure add={String key,String title,String source,String clojure,String role='action'->if(type==null||type==key){Map b=WorkspaceStore.block('code',title,clj?clojure:source);b.language=language;b.role=role;out<<b}}
  String groovy="""def g=group('catalog')
def card=g.discovery().find(ai.badmonkey.agentspaces.api.ad.AssetCard){it.access().logicalName==LOGICAL}.find()
if(!card)return [status:'waiting',next:'Run the matching Publish cell, then retry.']
def client=new ai.badmonkey.agentspaces.connect.DataQueryClient(g.space('data'),'catalog-reader',Set.of(card.issuer()))
"""
  Closure gprefix={String name->groovy.replace('LOGICAL',SnippetFactory.literal(name))}
  Closure cprefix={String name->'(let [g (aspace-group "catalog") card (first (.find (.discovery g) ai.badmonkey.agentspaces.api.ad.AssetCard (reify java.util.function.Predicate (test [_ c] (= "'+name+'" (.get (.access c) "logicalName")))))) client (ai.badmonkey.agentspaces.connect.DataQueryClient. (.space g "data") "catalog-reader" (java.util.HashSet. [(.issuer card)]))] '}
  add('ginq','Use compiled GINQ from a standard client',gprefix('example-ginq')+"client.fetch(card.asset(),[query:'highValue',minimum:'30'],java.time.Duration.ofSeconds(3)).orElseThrow().result().rows()",cprefix('example-ginq')+'(.rows (.result (.orElseThrow (.fetch client (.asset card) {"query" "highValue" "minimum" "30"} (java.time.Duration/ofSeconds 3))))))')
  add('paged-csv','Read all 520 rows in bounded pages',gprefix('example-paged-csv')+"""int offset=0,count=0
String version=null
def page
do {
 Map parameters=[offset:offset.toString(),limit:'200']
 if(version)parameters.version=version
 page=client.fetch(card.asset(),parameters,java.time.Duration.ofSeconds(3)).orElseThrow().result()
 if(page.error())throw new IllegalStateException(page.error())
 if(!page.rows().empty)version=page.rows().first().get('_sourceVersion')
 count+=page.rows().size();offset=page.rows().empty?-1:Integer.parseInt(page.rows().last().get('_nextOffset'))
}while(offset>=0)
[rowsRead:count,pageSize:200]
""",cprefix('example-paged-csv')+'(loop [offset 0 total 0 version nil] (let [result (.result (.orElseThrow (.fetch client (.asset card) (cond-> {"offset" (str offset) "limit" "200"} version (assoc "version" version)) (java.time.Duration/ofSeconds 3)))) rows (.rows result) next (if (seq rows) (Integer/parseInt (get (last rows) "_nextOffset")) -1)] (when (.error result) (throw (IllegalStateException. (.error result)))) (if (neg? next) {"rowsRead" (+ total (count rows)) "pageSize" 200} (recur next (+ total (count rows)) (get (first rows) "_sourceVersion"))))))')
  add('html-report','Publish the HTML artifact as an AppCard',gprefix('example-html-report')+"def report=client.fetch(card.asset(),[:],java.time.Duration.ofSeconds(3)).orElseThrow().result();if(report.error())throw new IllegalStateException(report.error());console.publishApp([name:'catalog-report',group:'catalog',html:report.rows().first().get('html')])",cprefix('example-html-report')+'(let [result (.result (.orElseThrow (.fetch client (.asset card) {} (java.time.Duration/ofSeconds 3))))] (when (.error result) (throw (IllegalStateException. (.error result)))) (.publishApp console {"name" "catalog-report" "group" "catalog" "html" (get (first (.rows result)) "html")})))','publish')
  out
 }
}
