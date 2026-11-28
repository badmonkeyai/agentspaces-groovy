/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards.ginq
import ai.badmonkey.examples.cards.assets.TableAsset
import ai.badmonkey.examples.cards.Rows
import java.util.function.Supplier
import static org.apache.groovy.ginq.GinqGroovyMethods.GQ
/** GINQ is compiled with this pack, never evaluated from requester source. */
class GinqQueryAsset extends TableAsset {
 GinqQueryAsset(Map config,Supplier input){super(config,input)}
 @Override List<ai.badmonkey.agentspaces.api.ad.AssetCard> describeAssets(ai.badmonkey.agentspaces.common.id.GroupId group,ai.badmonkey.agentspaces.common.id.PeerId issuer,java.time.Instant now){
  def cards=new ArrayList(super.describeAssets(group,issuer,now));def base=cards.first()
  ['select','byRegion','highValue'].each{plan->
   String required=plan=='byRegion'?'region':plan=='highValue'?'minimum':''
   Map access=new LinkedHashMap(base.access());access.putAll([parameters:required?required+',limit':'limit',required:required,logicalName:name+'.'+plan])
   cards.add(new ai.badmonkey.agentspaces.api.ad.AssetCard(base.id()+'/query/'+plan,issuer,group,now,base.ttl(),wireName+'/query/'+plan,base.uri()+'#'+plan,'Compiled GINQ: '+plan,'query:'+plan,base.freshness(),base.costHints(),access))
  };cards
 }
 @Override ai.badmonkey.agentspaces.connect.AssetProvider.QueryResult query(String asset,Map<String,String> parameters){
  if(asset==wireName)return super.query(asset,parameters)
  String prefix=wireName+'/query/'
  if(!asset.startsWith(prefix)||!(asset.substring(prefix.length()) in ['select','byRegion','highValue']))return ai.badmonkey.agentspaces.connect.AssetProvider.QueryResult.failed('Unknown compiled read')
  if(parameters.containsKey('query'))return ai.badmonkey.agentspaces.connect.AssetProvider.QueryResult.failed('Saved read has a fixed query')
  super.query(wireName,new LinkedHashMap(parameters)+[query:asset.substring(prefix.length())])
 }
 protected String description(){'Compiled GINQ reads: select, byRegion, highValue; string-valued tables'}
 protected Map access(){[parameters:'query,region,minimum,limit',required:'']}
 protected List<Map<String,String>> execute(Map<String,String> p){
  Rows.parameters(p,'query','region','minimum','limit')
  String query=p.getOrDefault('query','select')
  if(!(query in ['select','byRegion','highValue']))throw new IllegalArgumentException('Unknown compiled query')
  if(query=='highValue'&&!p.containsKey('minimum'))throw new IllegalArgumentException('minimum is required')
  if(query=='byRegion'&&!p.containsKey('region'))throw new IllegalArgumentException('region is required')
  int limit=Integer.parseInt(p.getOrDefault('limit','200'));if(limit<1||limit>200)throw new IllegalArgumentException('limit must be 1..200')
  double minimum=Rows.number(p.getOrDefault('minimum','0'))
  def rows=Rows.copy(input.get())
  def selected=GQ {
   from row in rows
   where (query=='select'||query=='byRegion'&&row['region']==p['region']||query=='highValue'&&Rows.number(row['amount'])>=minimum)
   select row
  }
  selected.toList().take(limit)
 }
}
