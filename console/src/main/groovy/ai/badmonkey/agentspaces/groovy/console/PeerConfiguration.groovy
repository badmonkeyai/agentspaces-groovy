/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console


import ai.badmonkey.agentspaces.runtime.PropertiesLoader
import ai.badmonkey.agentspaces.groovy.FleetShell
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory
import java.nio.file.*

/** Edit owned keys, preserve advanced YAML, and validate before replacing a file. */
class PeerConfiguration {
    static final ObjectMapper YAML=new ObjectMapper(new YAMLFactory())
    static Map defaults(){[agentspaces:[bind:'127.0.0.1:7751',security:[profile:'mtls'],groups:[[name:'shop',founding:'shop-v1',seeds:[],spaces:[[name:'orders']]]]]]}
    static Map load(Path path){
        if(path==null)return defaults()
        if(Files.size(path)>1048576)throw new IllegalArgumentException('Peer configuration exceeds 1 MiB')
        Map source=PropertiesLoader.tree(path)
        source.containsKey('agentspaces')?source:[agentspaces:source]
    }
    static void endpoint(String value,String key){
        try{
            URI uri=URI.create(value.contains('://')?value:'tcp://'+value)
            if(!(uri.scheme in ['tcp','tls','ws','wss'])||!uri.host||uri.port<1||uri.port>65535||uri.rawUserInfo||uri.rawQuery||uri.rawFragment)throw new IllegalArgumentException()
        }catch(Exception ignored){throw new IllegalArgumentException(key+': use host:port or a transport URL with a port (1–65535)')}
    }
    static Map validate(Map root){
        Map a=root.agentspaces as Map
        if(a==null)throw new IllegalArgumentException('agentspaces: configuration is required')
        if(a.bind)endpoint(a.bind as String,'bind')
        if(!(a.groups instanceof List)||a.groups.empty)throw new IllegalArgumentException('groups: add at least one group')
        validateBootstrap(a.bootstrap)
        Set names=[] as Set
        a.groups.eachWithIndex{g,i->
            if(!(g.name instanceof String)||!g.name.trim())throw new IllegalArgumentException('groups['+i+'].name: required')
            if(!names.add(g.name))throw new IllegalArgumentException('groups: duplicate group name '+g.name)
            if(!g.founding&&!g.join&&!g['founding-document']&&!g.foundingDocument)throw new IllegalArgumentException(g.name+': supply a founding label, signed founding-document or an existing join reference')
            validateBootstrap(g.bootstrap)
            (g.seeds?:[]).each{endpoint(it as String,g.name+'.seeds')}
            if(!(g.spaces instanceof List)||g.spaces.empty)throw new IllegalArgumentException(g.name+': add at least one space')
            Set spaces=[] as Set
            g.spaces.each{s->if(!s.name||!spaces.add(s.name))throw new IllegalArgumentException(g.name+': space names must be nonempty and unique')}
        }
        def props=PropertiesLoader.map(NotebookBootstrap.coreTree(a));FleetShell.refuseServing(props)
        if(!(props.security.profile in ['dev-local','mtls','mtls-oidc','zero-trust']))throw new IllegalArgumentException('security.profile: choose a supported profile')
        root
    }
    static void validateBootstrap(Object settings){
        if(settings==null)return
        if(!(settings instanceof Map))throw new IllegalArgumentException('bootstrap: use a settings map')
        if(!settings.url)return
        List urls=settings.url instanceof List?settings.url:[settings.url]
        if(urls.size()>16)throw new IllegalArgumentException('bootstrap.url: at most 16 URLs')
        urls.each{value->
            try{def uri=URI.create(value as String);if(!(uri.scheme in ['http','https'])||!uri.host||uri.rawUserInfo)throw new IllegalArgumentException()}
            catch(Exception ignored){throw new IllegalArgumentException('Beacon URL: use an HTTP or HTTPS URL without credentials')}
        }
    }
    static void save(Path path,Map root){
        validate(root)
        byte[] bytes=YAML.writeValueAsBytes(root)
        if(bytes.length>1048576)throw new IllegalArgumentException('Peer configuration exceeds 1 MiB')
        Path target=path.toAbsolutePath();Files.createDirectories(target.parent)
        Path temp=Files.createTempFile(target.parent,'.peer-config-', '.yaml')
        try{
            Files.write(temp,bytes)
            try{Files.move(temp,target,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING)}
            catch(AtomicMoveNotSupportedException ignored){Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING)}
        }finally{Files.deleteIfExists(temp)}
    }
}
