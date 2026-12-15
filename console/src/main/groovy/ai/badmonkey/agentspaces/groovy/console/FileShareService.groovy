/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import ai.badmonkey.agentspaces.groovy.console.files.SharedFile
import ai.badmonkey.agentspaces.groovy.files.FetchOptions
import ai.badmonkey.agentspaces.groovy.files.FileShare
import ai.badmonkey.agentspaces.groovy.files.FileShareUnavailableException
import ai.badmonkey.agentspaces.groovy.files.ShareOptions
import ai.badmonkey.agentspaces.groovy.files.Source
import java.nio.file.Path

/**
 * The console's adapter over the Groovy library's file API ({@link FileShare}, srad/agentspaces-gradle.md GP-L-05).
 * It finds the notebook peer's group, words the console's messages, and turns the API's results into the maps the
 * panels and the worker protocol carry. The file-share rules live in {@link FileShare}.
 */
class FileShareService {
    static Map inspect(Path project,Path file){
        def source=FileShare.inspect(project,file)
        [path:source.file().toString(),key:source.path(),size:source.size(),name:source.name(),mediaType:source.mediaType()]
    }
    static List<Map> list(SessionKernel kernel){
        kernel.schemas.register(SharedFile)
        List<Map> rows=[]
        kernel.runtime.spaces().groupNames().each{g->
            def context=kernel.runtime.context(g)
            FileShare files
            try{files=FileShare.over(context)}catch(FileShareUnavailableException ignored){return}
            context.group().spaceNames().each{s->
                if(rows.size()<1000)files.list(s as String,'',Math.min(200,1000-rows.size())).each{file->
                    rows.add([group:g,space:s,key:file.key(),size:file.size(),mediaType:file.mediaType(),root:file.root()])
                }
            }
        };rows
    }
    static Map publish(SessionKernel kernel,Path project,Path file,String group,String space){
        requirePeer(kernel,group,space)
        FileShare.inspect(project,file)
        def shared=over(kernel,group).share(space,[Source.of(project,file)],ShareOptions.defaults()).items().first()
        kernel.schemas.register(SharedFile)
        [location:'file-share',key:shared.key(),root:shared.root(),size:shared.size(),group:group,space:space,type:SharedFile.name,entryId:shared.noticeId()]
    }
    /** Fetches the selected keys of one space into a folder the person picked; a file that differs is kept. */
    static Map download(SessionKernel kernel,String group,String space,List<String> keys,Path folder){
        requirePeer(kernel,group,space,'downloading shared files')
        if(folder==null)throw new IllegalArgumentException('Choose a folder to download into')
        def fetched=over(kernel,group).fetch(space,paths(space,keys),folder,FetchOptions.defaults().withOverwrite(false))
        [group:group,space:space,folder:folder.toString(),written:fetched.written()*.key(),unchanged:fetched.unchanged()*.key(),
         refused:(fetched.refused()+fetched.skipped()).collect{[key:it.key(),reason:it.reason()]},bytes:fetched.bytes()]
    }
    /** Removes the selected keys of one space from the file-share map and cancels this peer's notices for them. */
    static Map remove(SessionKernel kernel,String group,String space,List<String> keys){
        requirePeer(kernel,group,space,'removing shared files')
        def removed=over(kernel,group).remove(space,paths(space,keys))
        [group:group,space:space,removed:removed.keys(),noticesCancelled:removed.noticesCancelled(),noticesLeft:removed.noticesLeft()]
    }
    private static void requirePeer(SessionKernel kernel,String group,String space,String before='adding a file to its space'){
        if(kernel.runtime==null)throw new IllegalStateException('Start the notebook peer before '+before)
        if(!group||!space)throw new IllegalArgumentException('Select the target group and space in Space Details first')
    }
    /** Keys under the space as literal paths, so a file name with a wildcard selects only itself. */
    private static List<String> paths(String space,List<String> keys){
        if(!keys)throw new IllegalArgumentException('Select one or more shared files first')
        String prefix=space+'/'
        keys.collect{String key->
            if(!key.startsWith(prefix)||key.length()==prefix.length())throw new IllegalArgumentException("$key is not a file of space $space")
            FileShare.literal(key.substring(prefix.length()))
        }
    }
    private static FileShare over(SessionKernel kernel,String group){
        try{FileShare.over(kernel.runtime.context(group))}
        catch(FileShareUnavailableException e){
            throw new IllegalStateException(e.missing()==FileShareUnavailableException.PDT
                ?'In Configure peer, enable File sharing (content and persistent trees), then Save & restart peer'
                :'File sharing requires agentspaces.content.enabled: true; restart the peer after enabling it')
        }
    }
}
