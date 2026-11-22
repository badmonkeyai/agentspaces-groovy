/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import java.nio.file.*
class ProjectFileActions {
    static Path named(Path root,Path folder,String name){
        if(!name?.trim()||name!=name.trim()||name in ['.','..']||name.contains('/')||name.contains('\\'))throw new IllegalArgumentException('Enter a file name without directory separators')
        Path realRoot=root.toRealPath(),realFolder=folder.toRealPath()
        if(!realFolder.startsWith(realRoot))throw new IllegalArgumentException('Choose a folder inside this project')
        ConsoleProject.resolve(realRoot,realRoot.relativize(realFolder.resolve(name)).toString())
    }
    static Path create(Path root,Path folder,String name,String extension){
        String actual=name?.endsWith(extension)?name:name+extension
        // Validate the entered name too, before appending an extension.
        named(root,folder,name)
        Path path=named(root,folder,actual)
        if(extension=='.agconsole.json')Files.write(path,WorkspaceStore.JSON.writerWithDefaultPrettyPrinter().writeValueAsBytes(WorkspaceStore.empty()),StandardOpenOption.CREATE_NEW)
        else Files.writeString(path,extension=='.md'?'# '+name+'\n':'',StandardOpenOption.CREATE_NEW)
        path
    }
    static Path rename(Path root,Path source,String name){
        if(!Files.isRegularFile(source,LinkOption.NOFOLLOW_LINKS)||Files.isSymbolicLink(source))throw new IllegalArgumentException('Choose a regular file')
        // Working Files may contain files opened outside the explorer root. Rename stays beside that file.
        Path folder=source.toAbsolutePath().parent
        Path target=named(folder,folder,name)
        if(target==source.toAbsolutePath().normalize())return target
        Files.move(source,target)
        target
    }
}
