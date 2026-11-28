/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console
import ai.badmonkey.agentspaces.groovy.ContentExtensions
import java.time.Duration
class NotebookArtifacts {
 static def publish(def group,byte[] bytes,String name='artifact.bin'){
  if(bytes.length>16*1024*1024)throw new IllegalArgumentException('Example artifacts are bounded to 16 MiB')
  def content=ContentExtensions.getContent(group)
  ContentExtensions.publish(content,[name:name,mediaType:'application/octet-stream',lease:'1h'],bytes)
 }
 static Map verify(def group,String root){
  def fetch=ContentExtensions.getContent(group).fetch(root)
  try{
   if(!fetch.await(Duration.ofSeconds(5)))throw new IllegalStateException('Artifact fetch timed out')
   [root:root,bytes:fetch.manifest().orElseThrow().size(),complete:true]
  }finally{if(!fetch.complete())fetch.cancel()}
 }
}
