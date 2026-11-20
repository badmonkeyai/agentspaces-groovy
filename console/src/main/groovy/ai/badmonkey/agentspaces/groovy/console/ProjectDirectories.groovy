/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import java.nio.file.*

/** Finder provides no terminal working directory; retain a meaningful project instead of '/'. */
class ProjectDirectories {
    static Path stateFile(){Path.of(System.getProperty('user.home'),'.aspace','console','project-directory.txt')}
    static Path defaultDirectory(Path notebook=null){
        Path cwd=Path.of(System.getProperty('user.dir')).toAbsolutePath().normalize()
        boolean finderLike=System.getProperty('os.name').startsWith('Mac')&&(cwd==cwd.root||cwd.toString().contains('.app/Contents'))
        Path remembered=null
        if(finderLike){try{if(Files.size(stateFile())<16384)remembered=Path.of(Files.readString(stateFile()).trim())}catch(Exception ignored){}}
        String pwd=System.getenv('PWD')
        choose(cwd,notebook?.toAbsolutePath()?.parent,remembered,pwd?Path.of(pwd):null,Path.of(System.getProperty('user.home')),finderLike)
    }
    static Path choose(Path cwd,Path notebook,Path remembered,Path environment,Path home,boolean finderLike){
        if(!finderLike&&Files.isDirectory(cwd))return cwd.toAbsolutePath().normalize()
        for(Path candidate:[notebook,remembered,environment,home]){
            if(candidate!=null&&candidate.absolute&&candidate.normalize()!=candidate.root&&!candidate.toString().contains('.app/Contents')&&Files.isDirectory(candidate))return candidate.toAbsolutePath().normalize()
        }
        home.toAbsolutePath().normalize()
    }
    static void remember(Path directory,Path target=stateFile()){
        Path selected=directory.toRealPath()
        if(selected==selected.root)return
        Files.createDirectories(target.parent)
        Path temporary=Files.createTempFile(target.parent,'project-directory-','.tmp')
        try{
            Files.writeString(temporary,selected.toString())
            try{Files.move(temporary,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)}
            catch(AtomicMoveNotSupportedException ignored){Files.move(temporary,target,StandardCopyOption.REPLACE_EXISTING)}
        }finally{Files.deleteIfExists(temporary)}
    }
}
