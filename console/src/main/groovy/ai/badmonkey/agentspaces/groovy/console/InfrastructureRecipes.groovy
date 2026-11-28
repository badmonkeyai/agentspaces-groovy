/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console
class InfrastructureRecipes {
 static final List<Map> ENTRIES=InfrastructureNotebooks.TITLES.collectMany{kind,title->['groovy','clojure'].collect{language->[id:'infra-'+language+'-'+kind,title:title+' · '+language,category:'Agents and Infrastructure',summary:'Insert an editable, source-only '+title+'. Uses tasks, model-requests, views or flow-control as documented.']}}
 static List<Map> build(String id,String group){
  Map entry=ENTRIES.find{it.id==id};if(!entry)throw new IllegalArgumentException('Unknown infrastructure recipe')
  String language=id.startsWith('infra-clojure-')?'clojure':'groovy',kind=id.substring(('infra-'+language+'-').length())
  if(!group)throw new IllegalArgumentException('Choose a group with the required spaces')
  InfrastructureNotebooks.blocks(kind,language).collect{b->Map block=new LinkedHashMap(b);block.id=UUID.randomUUID().toString();if(block.source)block.source=block.source.replace("'catalog'",SnippetFactory.literal(group)).replace('"catalog"',WorkspaceStore.JSON.writeValueAsString(group));block}
 }
}
