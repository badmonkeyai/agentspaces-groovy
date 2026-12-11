/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import java.nio.file.*

/** A separate replica preserves running notebooks and owns its own port and identity. */
class SpaceNotebooks {
    static Map configuration(Path source,Map row,Path directory) {
        Map root=PeerConfiguration.load(source)
        Map a=root.agentspaces
        Map group=(a.groups as List).find{it.name==row.group}
        if(group==null)throw new IllegalArgumentException('Group is not configured: '+row.group)
        if(group['join-credential']||group.joinCredential) {
            Map target=PwsAddress.target()
            if(target==null)throw new IllegalStateException('This group needs a fresh admission credential. Configure a separate peer for this notebook.')
            Map found=PwsAddress.group(target,row.group as String)
            if(found.join!=group.join)throw new IllegalStateException('Personal workspace group differs from the notebook group')
            String invite=PwsAddress.localInvite(target,row.group as String)
            if(!invite)throw new IllegalStateException('No local invite is available. Configure a separate peer for this notebook.')
            root=PwsAddress.configuration(found,invite,directory.resolve('identity'));a=root.agentspaces;group=a.groups[0]
        } else {
            a.remove('keystore') // never start two peers with one identity
            a.bind='127.0.0.1:'+LocalPorts.one();a.remove('advertise')
            a.groups=[group]
            if(a.security?.profile!='dev-local')throw new IllegalStateException('Configure a separate peer identity and transport for this security profile before attaching.')
        }
        // A browsing replica must not open the source peer's persistent stores concurrently.
        if(a.content?.enabled)a.content.store=[backends:['memory']]
        if(a.pdt?.enabled)a.pdt.store=[kind:'memory']
        Map existing=(group.spaces?:[]).find{it.name==row.space}
        if(existing==null) {
            if(!row.advertised)throw new IllegalStateException('No space advertisement is available. Configure this space explicitly before attaching.')
            if(row.conflicting)throw new IllegalStateException('Space advertisements disagree on policy. Configure this space explicitly before attaching.')
            if(row.admission!='GROUP'||row.replication!='FULL')throw new IllegalStateException('This space needs explicit admission or shard configuration. Configure peer before attaching.')
            group.spaces=(group.spaces?:[])+[[name:row.space,strategy:row.strategy,admission:'group']]
        }
        PeerConfiguration.validate(root)
    }

    static Map prepare(Path source,Map row,List<String> types,List<Map> setup,Path directory) {
        Files.createDirectories(directory)
        Map config=configuration(source,row,directory)
        Path yaml=directory.resolve('peer.yaml'),file=directory.resolve('space.agconsole.json')
        PeerConfiguration.save(yaml,config)
        Map doc=SpaceSnippets.notebook(row.group as String,row.space as String,types,setup)
        doc.session.configRef='peer.yaml'
        new WorkspaceStore().save(file,doc)
        [document:doc,file:file,config:yaml]
    }
}
