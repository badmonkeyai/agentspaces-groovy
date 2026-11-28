/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console
import ai.badmonkey.agentspaces.a2ui.*
import ai.badmonkey.agentspaces.api.ad.AssetCard
import ai.badmonkey.agentspaces.connect.DataQueryClient
import ai.badmonkey.agentspaces.groovy.Agents
import java.time.Duration
/** Standard A2UI chart feed and refresh action, for an existing compatible renderer/host. */
class NotebookSurfaceCharts {
 static Map start(def g,String name,String asset){
  def pen=new Surfaces(g.space('views'),name,g.clock())
  Closure draw={
   def cards=g.discovery().find(AssetCard,{c->c.access().logicalName==asset||c.asset()==asset} as java.util.function.Predicate)
   if(cards.size()!=1)throw new IllegalStateException('Choose one live source asset')
   def card=cards.first()
   def result=new DataQueryClient(g.space(card.access().space?:'data'),'chart-feed',Set.of(card.issuer())).fetch(card.asset(),[:],Duration.ofSeconds(3)).orElseThrow()
   if(result.result().error())throw new IllegalStateException(result.result().error())
   def rows=result.result().rows().collect{row->
    double value=Double.parseDouble(row.amount)
    if(!Double.isFinite(value))throw new IllegalArgumentException('Chart values must be finite')
    [label:row.region,y:value]
   }
   pen.data('main','/',[rows:rows])
   [rows:rows.size()]
  }
  def binding=g.bind(Agents.agent([description:'A2UI chart feed for '+asset,goals:['Refresh a source-backed chart']],name+'-feed'){
   notify(SurfaceAction,space:'views',where:['app='+name]){action->
    if(action.surfaceId()!='main'||action.action().name!='refresh')throw new IllegalArgumentException('Unsupported chart action')
    draw.call();null
   }
  })
  try{
   pen.create('main',Surface.BASIC_CATALOG).components('main',[
    Surfaces.column('root',['title','plot','refreshButton']),
    Surfaces.text('title','Source-backed chart','h2'),
    Surfaces.chart('plot','bar','Amount by region',[[name:'Amount',path:'/rows']],'label','')+['@catalogId':VizCatalog.ID],
    Surfaces.button('refreshButton','refreshText','refresh',[:],'primary'),Surfaces.text('refreshText','Refresh source',null)])
   draw.call()
   [binding:binding,pen:pen,refresh:draw,app:name,source:asset]
  }catch(Throwable e){binding.close();throw e}
 }
}
