package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.nio.file.*
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*
class InfrastructureNotebooksTest {
 @Test @Timeout(240L) void everyInfrastructureExampleRunsInBothLanguages(){
  ['groovy','clojure'].each{language->InfrastructureNotebooks.TITLES.keySet().each{kind->
   Path root=Files.createTempDirectory('infrastructure-'+kind+'-');def kernel=new IsolatedSession()
   try{
    Map doc=InfrastructureNotebooks.prepare(root,kind,language)
    kernel.start(root.resolve('catalog.yaml'),'catalog').get(20,TimeUnit.SECONDS)
    try{kernel.runNotebook(doc.blocks).get(40,TimeUnit.SECONDS)}catch(Exception e){throw new AssertionError(kind+' / '+language+' failed: '+e.message,e)}
    assertThat(kernel.runs.values().any{it.state=='failed'}).as(kind+' '+language).isFalse()
    if(kind=='llm')assertThat(WorkspaceStore.JSON.writeValueAsString(kernel.lastResult)).contains('OFFLINE MOCK')
    if(kind=='recovery')assertThat(WorkspaceStore.JSON.writeValueAsString(kernel.lastResult)).contains('135460')
    if(kind=='deployment')assertThat(WorkspaceStore.JSON.writeValueAsString(kernel.lastResult)).contains('42')
    if(kind=='a2ui')assertThat(WorkspaceStore.JSON.writeValueAsString(kernel.lastResult)).contains('createSurface','updateComponents','updateDataModel')
   }finally{kernel.close();root.toFile().deleteDir()}
  }}
 }
 @Test @Timeout(100L) void extendedCatalogRunsInBothLanguages(){
  ['groovy','clojure'].each{language->
   Path root=Files.createTempDirectory('expanded-catalog-');def kernel=new IsolatedSession()
   try{CatalogWorkbench.files(root);Map doc=CatalogWorkbench.document(root,language);kernel.start(root.resolve('catalog.yaml'),'catalog').get(20,TimeUnit.SECONDS);kernel.runNotebook(doc.blocks).get(40,TimeUnit.SECONDS);assertThat(kernel.metadata.publications.findAll{it.state=='active'&&it.catalogType}).hasSize(CatalogWorkbench.EXTENDED.size())}
   finally{kernel.close();root.toFile().deleteDir()}
  }
 }
}
