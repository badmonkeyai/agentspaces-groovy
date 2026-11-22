/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import ai.badmonkey.agentspaces.groovy.console.files.SharedFile
import ai.badmonkey.agentspaces.pdt.blob.*
import ai.badmonkey.agentspaces.pdt.values.PMap
import ai.badmonkey.agentspaces.api.space.*
import java.nio.file.*
import java.time.Duration
import java.util.function.UnaryOperator

/** Explicit single-file publication into a named persistent file-share map. */
class FileShareService {
    static final long MAX_BYTES=64L*1024*1024
    static Map inspect(Path project,Path file){
        Path root=project.toRealPath(),real=file.toRealPath()
        if(!real.startsWith(root)||Files.isSymbolicLink(file)||!Files.isRegularFile(real,LinkOption.NOFOLLOW_LINKS))throw new IllegalArgumentException('Share a regular file inside the project; symbolic links are not uploaded')
        long size=Files.size(real)
        if(size>MAX_BYTES)throw new IllegalArgumentException('File sharing supports files up to 64 MiB')
        String key=root.relativize(real).toString().replace('\\','/')
        [path:real.toString(),key:key,size:size,name:real.fileName.toString(),mediaType:Files.probeContentType(real)?:'application/octet-stream']
    }
    static List<Map> list(SessionKernel kernel){
        kernel.schemas.register(SharedFile)
        List<Map> rows=[]
        kernel.runtime.spaces().groupNames().each{g->kernel.runtime.context(g).group().spaceNames().each{s->
            if(rows.size()<1000)kernel.runtime.context(g).group().space(s).readAll(Template.of(SharedFile),Math.min(200,1000-rows.size())).each{file->
                rows.add([group:g,space:s,key:file.key(),size:file.size(),mediaType:file.mediaType(),root:file.root()])
            }
        }};rows
    }
    static Map publish(SessionKernel kernel,Path project,Path file,String group,String space){
        if(kernel.runtime==null)throw new IllegalStateException('Start the notebook peer before adding a file to its space')
        if(!group||!space)throw new IllegalArgumentException('Select the target group and space in Space Details first')
        Map source=inspect(project,file)
        def context=kernel.runtime.context(group)
        def pdt=context.pdt().orElseThrow{new IllegalStateException('In Configure peer, enable File sharing (content and persistent trees), then Save & restart peer')}
        if(context.content().empty)throw new IllegalStateException('File sharing requires agentspaces.content.enabled: true; restart the peer after enabling it')
        String key=space+'/'+source.key
        def store=pdt.treeStore().store()
        PBlob blob
        Files.newInputStream(Path.of(source.path as String)).withCloseable{input->
            def bounded=new FilterInputStream(input){long count
                @Override int read(byte[] bytes,int off,int len){int n=super.read(bytes,off,len);if(n>0){count+=n;if(count>MAX_BYTES)throw new IOException('File grew beyond the 64 MiB sharing limit')};n}
                @Override int read(){int n=super.read();if(n>=0&&++count>MAX_BYTES)throw new IOException('File grew beyond the 64 MiB sharing limit');n}
            }
            blob=PBlob.of(bounded,store)
        }
        context.content().get().holdTree(blob.root())
        def ref=pdt.treeRef('file-share')
        def entry=new FileEntry(blob.root(),blob.size(),FileEntry.REGULAR,source.mediaType as String)
        ref.swap({PMap map->map.assoc(key,entry)} as UnaryOperator)
        kernel.schemas.register(SharedFile)
        def metadata=new SharedFile('file-share',key,source.name as String,blob.root(),blob.size(),source.mediaType as String,System.currentTimeMillis())
        def handle=context.group().space(space).write(metadata,Lease.of(Duration.ofMinutes(30)),[location:'file-share',key:key])
        [location:'file-share',key:key,root:blob.root(),size:blob.size(),group:group,space:space,type:SharedFile.name,entryId:handle.entryId().toString()]
    }
}
