package ai.badmonkey.agentspaces.groovy.console

import ai.badmonkey.agentspaces.a2ui.*
import ai.badmonkey.agentspaces.api.space.*
import ai.badmonkey.examples.cards.CatalogHost
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.nio.file.Files
import java.time.Duration
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*

class SurfaceChartRefreshTest {
 @Test @Timeout(40L) void refreshActionPublishesUpdatedSurfaceData(){
  def root=Files.createTempDirectory('surface-refresh-')
  def session=new SessionKernel()
  def source
  def feed
  try{
   CatalogWorkbench.files(root)
   session.start(root.resolve('catalog.yaml'),'catalog').get(15,TimeUnit.SECONDS)
   def g=session.runtime.context('catalog').group()
   def host=new CatalogHost('catalog',g.id(),g.identity(),g.clock(),g.space('data'),g.discovery(),{String name->g.space(name)} as java.util.function.Function)
   source=host.start('transform',[name:'source',rows:[[region:'East',amount:'42']]])
   feed=NotebookSurfaceCharts.start(g,'chart','source')
   def lane=g.space('views')
   def template=Template.of(Surface).where('app',Matchers.eq('chart'))
   int before=lane.readAll(template,100).count{it.kind()=='updateDataModel'}
   def action=new SurfaceAction(1,'chart','main','test',[name:'refresh'],null)
   lane.write(action,Lease.of(Duration.ofMinutes(1)))
   ConsolePeerTest.until{lane.readAll(template,100).count{it.kind()=='updateDataModel'}>before}
   assertThat(lane.readAll(template,100).findAll{it.kind()=='updateDataModel'}.toString()).contains('42')
  }finally{feed?.binding?.close();source?.close();session.close();root.toFile().deleteDir()}
 }
}
