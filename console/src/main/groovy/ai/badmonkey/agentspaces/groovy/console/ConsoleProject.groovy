/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import java.nio.file.*
import java.util.zip.*

/** Portable, source-only projects. Opening never executes scripts or joins a share. */
class ConsoleProject {
    static final long MAX_BYTES=268435456L
    static final Set OMIT=['.git','.aspace','.console','target','build','node_modules'] as Set
    static Path resolve(Path root,String relative){
        if(!relative||relative.contains('\\')||Path.of(relative).absolute)throw new IllegalArgumentException('Project paths must be relative: '+relative)
        Path base=root.toAbsolutePath().normalize(),path=base.resolve(relative).normalize()
        if(!path.startsWith(base)||path==base)throw new IllegalArgumentException('Project path escapes workspace: '+relative)
        Path part=base
        for(Path name:base.relativize(path)){part=part.resolve(name);if(Files.isSymbolicLink(part))throw new IllegalArgumentException('Project symlinks are not supported: '+relative)}
        path
    }
    static List<String> inventory(Path directory){
        Path root=directory.toAbsolutePath().normalize()
        List<String> out=[]
        Files.walkFileTree(root,new SimpleFileVisitor<Path>(){
            @Override FileVisitResult preVisitDirectory(Path dir,java.nio.file.attribute.BasicFileAttributes attrs){
                dir!=root&&(OMIT.contains(dir.fileName.toString())||dir.fileName.toString().startsWith('.'))?FileVisitResult.SKIP_SUBTREE:FileVisitResult.CONTINUE
            }
            @Override FileVisitResult visitFile(Path file,java.nio.file.attribute.BasicFileAttributes attrs){
                String name=file.fileName.toString()
                if(attrs.regularFile&&!name.startsWith('.')&&name!='project.json'&&!name.endsWith('.zip')&&!name.endsWith('.pem')&&!name.endsWith('.key'))out.add(root.relativize(file).toString().replace('\\','/'))
                if(out.size()>10000)throw new IllegalArgumentException('Project exceeds 10,000 files; choose a smaller project folder')
                FileVisitResult.CONTINUE
            }
        });out.sort()
    }
    static Map validate(Map project){
        if(project.projectVersion!=1||!(project.notebooks instanceof List)||project.notebooks.size()>100)throw new IllegalArgumentException('Unsupported console project')
        if(!(project.files instanceof List)||project.files.size()>10000)throw new IllegalArgumentException('Invalid project files')
        if(project.collaboration!=null&&!(project.collaboration instanceof Map))throw new IllegalArgumentException('Invalid collaboration metadata')
        (project.collaboration?:[:]).each{k,v->if(k!='reconnectAutomatically'&&!(v instanceof String))throw new IllegalArgumentException('Invalid collaboration value: '+k)}
        if(project.layout!=null&&(!(project.layout instanceof Map)||!project.layout.every{k,v->k in ['left','right','bottom']&&v instanceof Boolean}))throw new IllegalArgumentException('Invalid project layout')
        Set paths=[] as Set
        project.files.each{if(!(it instanceof String)||Path.of(it).normalize().toString()=='project.json'||!paths.add(Path.of(it).normalize().toString()))throw new IllegalArgumentException('Invalid or duplicate project asset')}
        project.notebooks.each{WorkspaceStore.validate(it.document as Map);if(it.configuration!=null)PeerConfiguration.validate(it.configuration as Map)}
        project
    }
    static void write(Path target,Map project){
        validate(project);Path destination=target.toAbsolutePath();Files.createDirectories(destination.parent)
        Path temporary=Files.createTempFile(destination.parent,'.project-', '.tmp')
        try{byte[] bytes=WorkspaceStore.JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(project);if(bytes.length>16777216)throw new IllegalArgumentException('Project manifest exceeds 16 MiB');Files.write(temporary,bytes);Files.move(temporary,destination,StandardCopyOption.REPLACE_EXISTING)}finally{Files.deleteIfExists(temporary)}
    }
    static Map read(Path manifest){
        if(Files.size(manifest)>16777216)throw new IllegalArgumentException('Project manifest exceeds 16 MiB')
        Map project=validate(WorkspaceStore.JSON.readValue(Files.readAllBytes(manifest),Map))
        Path root=manifest.toAbsolutePath().parent
        // Relative workspace references are relocatable. Exported bundles always use '.'.
        String location=(project.workspaceLocation?:'.') as String
        Path workspace=location=='.'?root:resolve(root,location)
        if(!Files.isDirectory(workspace))throw new IllegalArgumentException('Project workspace is missing: '+workspace)
        project.files.each{resolve(workspace,it as String)}
        project.notebooks.each{if(it.path)resolve(workspace,it.path as String)}
        [manifest:project,root:workspace]
    }
    static void zip(Path target,Map project,Path root){
        validate(project)
        List<String> files=project.files.collect{it as String};long total=0
        files.each{String name->Path path=resolve(root,name);if(!Files.isRegularFile(path))throw new IllegalArgumentException('Missing project asset: '+name);total+=Files.size(path)}
        if(total>MAX_BYTES)throw new IllegalArgumentException('Project assets exceed 256 MiB')
        Path destination=target.toAbsolutePath(),temp=Files.createTempFile(destination.parent,'.project-','.zip')
        try{
            new ZipOutputStream(Files.newOutputStream(temp)).withCloseable{zip->
                Map portable=new LinkedHashMap(project);portable.workspaceLocation='.'
                byte[] manifest=WorkspaceStore.JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(portable);if(manifest.length>16777216)throw new IllegalArgumentException('Project manifest exceeds 16 MiB');zip.putNextEntry(new ZipEntry('project.json'));zip.write(manifest);zip.closeEntry()
                files.each{name->zip.putNextEntry(new ZipEntry(name));Files.copy(resolve(root,name),zip);zip.closeEntry()}
            }
            Files.move(temp,destination,StandardCopyOption.REPLACE_EXISTING)
        }finally{Files.deleteIfExists(temp)}
    }
    /** Extract into a new directory only; reject traversal, duplicate names and oversized archives. */
    static Path unzip(Path archive,Path destination){
        if(Files.exists(destination))throw new IllegalArgumentException('Import destination must be a new folder')
        Files.createDirectories(destination.parent)
        Path staging=Files.createTempDirectory(destination.parent,'.project-import-')
        try{
            long total=0;int count=0;Set names=[] as Set
            new ZipInputStream(Files.newInputStream(archive)).withCloseable{zip->
                ZipEntry entry
                byte[] buffer=new byte[8192]
                while((entry=zip.nextEntry)!=null){
                    if(++count>10001)throw new IllegalArgumentException('Archive contains too many files')
                    Path file=resolve(staging,entry.name)
                    if(!names.add(file))throw new IllegalArgumentException('Duplicate archive path')
                    if(entry.directory){Files.createDirectories(file);continue}
                    Files.createDirectories(file.parent)
                    Files.newOutputStream(file,StandardOpenOption.CREATE_NEW).withCloseable{out->int n;while((n=zip.read(buffer))!=-1){total+=n;if(total>MAX_BYTES)throw new IllegalArgumentException('Archive exceeds 256 MiB');out.write(buffer,0,n)}}
                }
            }
            Path manifest=staging.resolve('project.json');Map loaded=read(manifest)
            if(loaded.manifest.workspaceLocation!='.')throw new IllegalArgumentException('ZIP project workspace must be relative to its manifest')
            loaded.manifest.files.each{if(!Files.isRegularFile(resolve(staging,it as String)))throw new IllegalArgumentException('Archive is missing asset: '+it)}
            Files.move(staging,destination);destination.resolve('project.json')
        }finally{
            if(Files.exists(staging))Files.walk(staging).withCloseable{stream->stream.sorted(Comparator.reverseOrder()).forEach{Files.deleteIfExists(it)}}
        }
    }
}
