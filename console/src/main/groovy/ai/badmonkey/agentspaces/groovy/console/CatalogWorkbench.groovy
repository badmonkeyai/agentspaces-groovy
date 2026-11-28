/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console
import java.nio.file.*
import javax.swing.*
/** All paths create editable source. Nothing starts until Run. */
class CatalogWorkbench {
 static final List<String> EXTENDED=['json','validate','join','rolling','match','regressor','anomaly','ginq','html-report','paged-csv']
 static Map document(Path root,String language,String type=null){
  boolean clj=language=='clojure'
  Map doc=WorkspaceStore.empty();doc.title=type?'New '+type+' service':'More card examples · '+language
  doc.session=[defaultGroup:'catalog',configRef:'catalog.yaml'];doc.layout=[mode:'stack',language:language]
  doc.blocks=[WorkspaceStore.block('markdown','Start here','# '+doc.title+'\nRun the notebook to publish services. Each publisher is editable and owned by its cell. Stop Publish closes it. Fleet → Cards inspects live providers and inserts clients. This example is offline: local JSON and CSV files are prepared in the project folder. GINQ is a separately installed, compiled pack. Opening this notebook starts nothing.')]
  List types=type ? [type] : EXTENDED
  types.each{t->doc.blocks.addAll(CatalogRecipes.build('catalog-'+language+'-'+t,'catalog',root))}
  Map client=WorkspaceStore.block('code','Discover the published services',clj?'(mapv (fn [c] {"asset" (.asset c) "access" (.access c)}) (.find (.discovery (aspace-group "catalog")) ai.badmonkey.agentspaces.api.ad.AssetCard (reify java.util.function.Predicate (test [_ c] true))))':"group('catalog').discovery().find(ai.badmonkey.agentspaces.api.ad.AssetCard) { true }.collect { [asset:it.asset(),access:it.access()] }")
  client.language=language;doc.blocks<<client
  doc.blocks.addAll(CatalogConsumers.blocks(language,type))
  WorkspaceStore.validate(doc)
 }
 static void files(Path root){
  Files.createDirectories(root)
  Files.writeString(root.resolve('orders.csv'),'id,region,amount\n'+(1..24).collect{it+','+(it%2?'East':'West')+','+it}.join('\n')+'\n')
  Files.writeString(root.resolve('large.csv'),'id,region,amount\n'+(1..520).collect{it+','+(it%2?'East':'West')+','+it}.join('\n')+'\n')
  Files.writeString(root.resolve('records.jsonl'),'{"id":"A","amount":42}\n{"id":"B","amount":27}\n')
  PeerConfiguration.save(root.resolve('catalog.yaml'),[agentspaces:[bind:'127.0.0.1:'+LocalPorts.one(),security:[profile:'dev-local'],content:[enabled:true,store:[backends:['memory']]],groups:[[name:'catalog',founding:'notebook-catalog-labs-v1',spaces:['data','results','tasks','model-requests','views','flow-control'].collect{[name:it,'settle-window-millis':100]}]]]])
 }
 static void open(NotebookWindow window,String language,String type=null){
  Path root=Files.createTempDirectory('catalog-labs-');files(root)
  Map doc=document(root,language,type);Path file=root.resolve('catalog.agconsole.json');new WorkspaceStore().save(file,doc);window.addNotebook(doc,file,root.resolve('catalog.yaml'))
 }
 static void choose(NotebookWindow window){
  def choices=CatalogRecipes.ENTRIES.findAll{it.id.startsWith('catalog-groovy-')}
  String selected=JOptionPane.showInputDialog(window.frame,'Choose a reusable service. Configure and run its Publish cell.','New card service',JOptionPane.PLAIN_MESSAGE,null,choices*.title as Object[],choices.first().title)
  if(selected==null)return
  String type=choices.find{it.title==selected}.id.substring('catalog-groovy-'.length())
  String language=JOptionPane.showInputDialog(window.frame,'Notebook language','New card service',JOptionPane.PLAIN_MESSAGE,null,['groovy','clojure'] as Object[],'groovy')
  if(language)open(window,language,type)
 }
}
