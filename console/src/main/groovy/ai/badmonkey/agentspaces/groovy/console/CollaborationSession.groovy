/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import ai.badmonkey.agentspaces.runtime.FleetRuntime
import ai.badmonkey.agentspaces.runtime.PropertiesLoader
import ai.badmonkey.agentspaces.beacon.*
import ai.badmonkey.agentspaces.bootstrap.*
import ai.badmonkey.agentspaces.api.spi.BeaconRequest
import ai.badmonkey.agentspaces.api.space.*
import ai.badmonkey.agentspaces.groovy.console.collaboration.ConsoleCollaborationProtocol.*
import java.time.Duration
import java.net.http.*
import java.security.MessageDigest

/** Dedicated development collaboration peer. No script compilation or notebook runtime references. */
class CollaborationSession implements AutoCloseable {
    static final int MAX_SOURCE=262144, CHUNK=6000
    final FleetRuntime runtime
    final String group, nickname
    final Object chat, notebooks, editorSpace
    final List<EntryHandle> publication=[]
    final ArrayDeque<EntryHandle> messages=new ArrayDeque<>()
    final Map<String,List<EntryHandle>> editHandles=[:]
    final ArrayDeque<EntryHandle> decisions=new ArrayDeque<>()
    EntryHandle networkHandle
    String networkHash=''
    String presenceKey=''
    long presenceSent
    final Map<String,Map> decodedSources=[:]
    String editorFingerprint=''
    long editorSent
    EntryHandle editorPresence
    EntryHandle presence
    BeaconServer beacon
    String beaconUrl='',publishedHash=''
    boolean closed
    long publicationClock
    long lastRenew

    private CollaborationSession(FleetRuntime runtime,String group,String nickname){
        this.runtime=runtime;this.group=group;this.nickname=nickname
        editorSpace=runtime.context(group).group().space('editor')
        chat=runtime.context(group).group().space('console-chat')
        notebooks=runtime.context(group).group().space('console-notebooks')
    }
    static String nickname(String value){
        String name=value?.trim()
        if(!name||name.length()>40||name.any{Character.isISOControl(it as char)})throw new IllegalArgumentException('Choose a nickname of 1–40 characters')
        name
    }
    static List<String> localAddresses(){
        List<String> values=['127.0.0.1']
        NetworkInterface.networkInterfaces.each{network->if(network.up&&!network.loopback)network.inetAddresses.each{ip->if(ip instanceof Inet4Address&&!ip.anyLocalAddress&&!ip.loopbackAddress)values.add(ip.hostAddress)}}
        values.unique()
    }
    static String failure(Throwable error){
        List<String> messages=[]
        Throwable cause=error
        while(cause!=null){String text=cause.message?:cause.class.simpleName;if(text&&!messages.contains(text))messages.add(text);if(cause.cause?.is(cause))break;cause=cause.cause}
        messages.join(' · ').take(3000)
    }
    static int freePort(String host){new ServerSocket(0,50,InetAddress.getByName(host)).withCloseable{it.localPort}}
    static CollaborationSession host(String name,String host='127.0.0.1'){
        name=nickname(name);host=address(host)
        String group='console-share-'+UUID.randomUUID().toString()
        def session=start(name,host,group,[])
        try{
            session.beacon=new BeaconServer(BeaconDocumentSource.of(session.runtime.node(),session.runtime.identity()),20d,null)
            session.beacon.start(new InetSocketAddress(host,0));session.beaconUrl=session.beacon.url();session
        }catch(Throwable e){session.close();throw e}
    }
    static String address(String host){
        // Bind a concrete local IPv4 address, so the beacon advertises a usable address.
        if(!(host==~/\d{1,3}(\.\d{1,3}){3}/)||InetAddress.getByName(host).anyLocalAddress)throw new IllegalArgumentException('Use a concrete local IPv4 address, such as 127.0.0.1 or your LAN address')
        host
    }
    static CollaborationSession join(String name,String url,String host='127.0.0.1'){
        name=nickname(name);host=address(host)
        URI uri=URI.create(url.trim())
        if(!(uri.scheme in ['http','https'])||!uri.host||uri.userInfo||uri.fragment||uri.query||uri.path!=BeaconDocument.WELL_KNOWN)throw new IllegalArgumentException('Paste the full AgentSpaces beacon URL')
        def request=HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10)).GET().build()
        Map json
        try{json=NotebookHttp.exchange(request) as Map}catch(Exception e){throw new IllegalStateException('Could not read beacon at '+uri+'. Keep the host share open and check the address, port, and Local Network permission. '+failure(e),e)}
        def document=BeaconDocument.parse(WorkspaceStore.JSON.writeValueAsBytes(json))
        if(!document.verifies())throw new IllegalArgumentException('Beacon signature is invalid')
        def groups=document.groups().findAll{it.name()==~/console-share-[0-9a-f-]{36}/}
        if(groups.empty)throw new IllegalArgumentException('This beacon is not a notebook share. Ask the host to use Share → New share and copy that beacon URL.')
        if(groups.size()!=1)throw new IllegalArgumentException('This beacon advertises multiple console shares; ask the host for a single share URL')
        String group=groups[0].name()
        def options=UrlLocator.Options.defaults().withAllowPlain(true).withAllowPrivate(true).withBeaconPeer(document.signer().get())
        def hint=new UrlLocator([uri],options,null).locate(new BeaconRequest(group,Optional.empty(),'tcp',['tcp'] as Set))
        if(hint.empty)throw new IllegalArgumentException('Beacon has no reachable console share seeds')
        def session=start(name,host,group,hint.endpoints().collect{it.transport()+'://'+it.address()})
        try{
            long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(10)
            while(!session.runtime.context(group).group().runtime().membership().allMembers().any{it.id()==document.signer().get()}){
                if(System.nanoTime()>=deadline)throw new IllegalStateException('Beacon was read, but the TCP share peer did not connect at '+hint.endpoints().collect{it.address()}.join(', ')+'. Check the host peer port, Local Network permission, and firewall. A 127.0.0.1 URL only works on the same computer.')
                Thread.sleep(50)
            }
            session.beaconUrl=url.trim();session
        }catch(Throwable e){session.close();throw e}
    }
    private static CollaborationSession start(String nickname,String host,String group,List seeds){
        // The core advertises the configured port, so select a concrete ephemeral
        // port rather than advertising :0. Retry if another process wins the bind.
        for(int attempt=0;attempt<5;attempt++){
            Map config=[bind:host+':'+freePort(host),'tick-millis':100,security:[profile:'dev-local'],content:[enabled:true,store:[backends:['memory']]],pdt:[enabled:true,store:[kind:'memory']],groups:[[name:group,founding:group,seeds:seeds,spaces:[[name:'editor'],[name:'console-chat'],[name:'console-notebooks'],[name:'data'],[name:'files']]]]]
            try{return new CollaborationSession(FleetRuntime.start(PropertiesLoader.map(config)),group,nickname)}
            catch(RuntimeException e){
                Throwable cause=e
                while(cause.cause!=null&&cause.cause!=cause)cause=cause.cause
                if(!(cause instanceof java.net.BindException)||attempt==4)throw e
            }
        }
        throw new IllegalStateException('Could not allocate a share peer port')
    }

    static String digest(String text){MessageDigest.getInstance('SHA-256').digest(text.getBytes('UTF-8')).encodeHex().toString()}
    static Map sourceOnly(Map document){
        WorkspaceStore.validate(document)
        Map clean=[formatVersion:1,id:document.id,title:document.title,session:[configRef:'',defaultGroup:''],layout:[mode:document.layout.mode],blocks:document.blocks.collect{Map b->
            Map cell=[id:b.id,kind:b.kind,title:b.title,enabled:b.enabled]
            if(b.kind=='code')cell.role=b.role
            if(b.kind=='inspector')cell.query=new LinkedHashMap(b.query);else cell.source=b.source
            cell
        }]
        WorkspaceStore.validate(clean)
    }
    synchronized void send(String text){
        ensureOpen()
        if(!text?.trim()||text.length()>4000)throw new IllegalArgumentException('Messages must contain 1–4000 characters')
        messages.add(chat.write(new Chat(UUID.randomUUID().toString(),nickname,System.currentTimeMillis(),text),Lease.of(Duration.ofMinutes(30))))
        while(messages.size()>200)messages.removeFirst().cancel()
    }
    synchronized void publish(Map document,String selected='',String running='',boolean unchanged=false){
        ensureOpen()
        if(!unchanged||publication.empty){
        String text=WorkspaceStore.JSON.writeValueAsString(sourceOnly(document))
        if(text.getBytes('UTF-8').length>MAX_SOURCE)throw new IllegalArgumentException('Sharing supports notebooks up to 256 KiB of source')
        String hash=digest(text)
        if(hash!=publishedHash){
            String revision=UUID.randomUUID().toString();long sent=Math.max(System.currentTimeMillis(),publicationClock+1);publicationClock=sent
            String encoded=text.getBytes('UTF-8').encodeBase64().toString()
            int count=(int)Math.ceil(encoded.length()/(double)CHUNK)
            List<EntryHandle> next=[]
            try{count.times{i->next.add(notebooks.write(new NotebookPart(document.id as String,revision,sent,i,count,hash,encoded.substring(i*CHUNK,Math.min(encoded.length(),(i+1)*CHUNK))),Lease.of(Duration.ofSeconds(90))))}}
            catch(Throwable e){next.each{it.cancel()};throw e}
            publication.each{it.cancel()};publication.clear();publication.addAll(next);publishedHash=hash
        }
        }
        String key=[document.id,selected,running].toString()
        if(key!=presenceKey||System.currentTimeMillis()-presenceSent>=2000){
            presence?.cancel();presenceKey=key;presenceSent=System.currentTimeMillis()
            presence=notebooks.write(new Presence(document.id as String,nickname,selected?:'',running?:'',presenceSent),Lease.of(Duration.ofSeconds(20)))
        }
        if(System.currentTimeMillis()-lastRenew>20000){publication.each{it.renew(Duration.ofSeconds(90))};networkHandle?.renew(Duration.ofSeconds(90));lastRenew=System.currentTimeMillis()}
    }
    synchronized void editorLocation(Map location, String color) {
        ensureOpen()
        String fingerprint=WorkspaceStore.JSON.writeValueAsString([location,color])
        long now=System.currentTimeMillis()
        if(fingerprint==editorFingerprint&&now-editorSent<2000)return
        editorFingerprint=fingerprint;editorSent=now
        editorPresence?.cancel();editorPresence=null
        if(!location)return
        if(!(color==~ /#[0-9a-fA-F]{6}/))color='#2563eb'
        editorPresence=editorSpace.write(new EditorPresence(location.notebook as String,location.owner as String,
            (location.file?:'').toString().take(256),(location.cell?:'').toString(),nickname,color,
            Math.max(0,(location.dot?:0) as int),Math.max(0,(location.mark?:0) as int),System.currentTimeMillis()),Lease.of(Duration.ofSeconds(8)))
    }
    synchronized void network(String notebook,Map descriptor){
        ensureOpen()
        String json=WorkspaceStore.JSON.writeValueAsString(descriptor)
        if(json.getBytes('UTF-8').length>65536)throw new IllegalArgumentException('Notebook connection metadata exceeds 64 KiB')
        String hash=notebook+'/'+digest(json)
        if(hash==networkHash)return
        def next=notebooks.write(new NotebookNetwork(notebook,json,System.currentTimeMillis()),Lease.of(Duration.ofSeconds(90)))
        networkHandle?.cancel();networkHandle=next;networkHash=hash
    }
    static String documentHash(Map document){digest(WorkspaceStore.JSON.writeValueAsString(sourceOnly(document)))}
    synchronized String requestEdit(String owner,Map document,String baseHash){
        ensureOpen()
        if(editHandles.size()>=20)throw new IllegalStateException('Too many pending shared edits')
        String text=WorkspaceStore.JSON.writeValueAsString(sourceOnly(document))
        if(text.getBytes('UTF-8').length>MAX_SOURCE)throw new IllegalArgumentException('Shared edits support up to 256 KiB of source')
        if(!owner||!(baseHash==~/[0-9a-f]{64}/))throw new IllegalArgumentException('A shared edit needs its owner and base revision')
        String id=UUID.randomUUID().toString(),hash=digest(text),encoded=text.getBytes('UTF-8').encodeBase64().toString()
        int count=(int)Math.ceil(encoded.length()/(double)CHUNK)
        List<EntryHandle> handles=[]
        try{count.times{i->handles.add(notebooks.write(new EditPart(document.id as String,owner,id,baseHash,i,count,hash,encoded.substring(i*CHUNK,Math.min(encoded.length(),(i+1)*CHUNK))),Lease.of(Duration.ofSeconds(45))))}}
        catch(Throwable e){handles.each{it.cancel()};throw e}
        editHandles[id]=handles;id
    }
    synchronized void finishEdit(String id){editHandles.remove(id)?.each{it.cancel()}}
    synchronized void decide(Map edit,String status,String hash,String message=''){
        ensureOpen()
        decisions.add(notebooks.write(new EditDecision(edit.document.id as String,edit.request as String,edit.issuer as String,status,hash,message,System.currentTimeMillis()),Lease.of(Duration.ofMinutes(2))))
        while(decisions.size()>200)decisions.removeFirst().cancel()
    }
    private List<Map> edits(){
        List<Map> result=[]
        notebooks.readAllIssued(Template.of(EditPart),512).groupBy{it.issuer().toString()+'/'+it.entry().request()}.values().each{rows->
            try{
                def first=rows[0].entry();UUID.fromString(first.request());int count=first.count()
                if(count<1||count>64||rows.size()!=count||!first.owner()||!(first.baseHash()==~/[0-9a-f]{64}/))return
                def sorted=rows.sort{it.entry().index()}
                if(sorted.withIndex().any{row,i->def e=row.entry();e.index()!=i||e.count()!=count||e.hash()!=first.hash()||e.owner()!=first.owner()||e.notebook()!=first.notebook()||e.baseHash()!=first.baseHash()||e.text().length()>CHUNK})return
                byte[] bytes=sorted.collect{it.entry().text()}.join('').decodeBase64()
                if(bytes.length>MAX_SOURCE)return
                String text=new String(bytes,'UTF-8');if(digest(text)!=first.hash())return
                Map doc=sourceOnly(WorkspaceStore.JSON.readValue(text,Map));if(doc.id!=first.notebook())return
                result.add([request:first.request(),issuer:rows[0].issuer().toString(),owner:first.owner(),baseHash:first.baseHash(),hash:first.hash(),document:doc])
            }catch(Exception ignored){}
        };result.take(20)
    }
    synchronized void unpublish(){networkHandle?.cancel();networkHandle=null;networkHash='';publication.each{it.cancel()};publication.clear();presence?.cancel();presence=null;presenceKey='';publishedHash=''}
    synchronized Map poll(){
        ensureOpen()
        def chats=chat.readAllIssued(Template.of(Chat),200).findAll{row->def m=row.entry();m.id()!=null&&m.nickname()!=null&&m.text()!=null}.collect{issued->def m=issued.entry();[id:m.id(),issuer:issued.issuer().toString(),nickname:m.nickname().take(40),sent:m.sent(),text:m.text().take(4000)]}.sort{a,b->a.sent<=>b.sent?:a.id<=>b.id}
        List sources=[]
        def parts=notebooks.readAllIssued(Template.of(NotebookPart),512)
        parts.groupBy{it.issuer().toString()+'/'+it.entry().notebook()+'/'+it.entry().revision()}.values().each{rows->
            try{
                def first=rows[0].entry();int count=first.count()
                if(count<1||count>64||rows.size()!=count)return
                def sorted=rows.sort{it.entry().index()}
                if(sorted.withIndex().any{row,i->row.entry().index()!=i||row.entry().count()!=count||row.entry().hash()!=first.hash()||row.entry().text().length()>CHUNK})return
                String cacheKey=rows[0].issuer().toString()+'/'+first.notebook()+'/'+first.revision()+'/'+first.hash()
                if(decodedSources.containsKey(cacheKey)){sources.add(decodedSources[cacheKey]);return}
                byte[] decoded=sorted.collect{it.entry().text()}.join('').decodeBase64()
                if(decoded.length>MAX_SOURCE)return
                String text=new String(decoded,'UTF-8')
                if(text.getBytes('UTF-8').length>MAX_SOURCE||digest(text)!=first.hash())return
                Map doc=sourceOnly(WorkspaceStore.JSON.readValue(text,Map))
                if(doc.id!=first.notebook())return
                Map complete=[issuer:rows[0].issuer().toString(),sent:first.sent(),document:doc,hash:first.hash()]
                if(decodedSources.size()>=64)decodedSources.clear()
                decodedSources[cacheKey]=complete;sources.add(complete)
            }catch(Exception ignored){} // Malformed or incomplete publications never replace complete sources.
        }
        sources=sources.groupBy{it.issuer+'/'+it.document.id}.values().collect{it.max{it.sent}}.take(20)
        def live=notebooks.readAllIssued(Template.of(Presence),200).findAll{it.entry().nickname()!=null&&it.entry().notebook()!=null}.collect{row->def p=row.entry();[issuer:row.issuer().toString(),notebook:p.notebook(),nickname:p.nickname().take(40),selected:p.selected(),running:p.running(),sent:p.sent()]}.findAll{Math.abs(System.currentTimeMillis()-it.sent)<25000}.groupBy{it.issuer+'/'+it.notebook}.values().collect{it.max{it.sent}}
        [editors:editorSpace.readAllIssued(Template.of(EditorPresence),200).collect{row->def p=row.entry();[issuer:row.issuer().toString(),notebook:p.notebook(),owner:p.owner(),file:p.file(),cell:p.cell(),nickname:p.nickname(),color:p.color(),dot:p.dot(),mark:p.mark(),sent:p.sent()]}.findAll{it.nickname&&it.color==~ /#[0-9a-fA-F]{6}/ && Math.abs(System.currentTimeMillis()-it.sent)<10000}.groupBy{it.issuer}.values().collect{it.max{it.sent}},chat:chats,notebooks:sources,presence:live,networks:notebooks.readAllIssued(Template.of(NotebookNetwork),100).findAll{it.entry().json()!=null&&it.entry().json().getBytes('UTF-8').length<=65536}.collect{row->try{[issuer:row.issuer().toString(),notebook:row.entry().notebook(),sent:row.entry().sent(),descriptor:WorkspaceStore.JSON.readValue(row.entry().json(),Map)]}catch(Exception ignored){null}}.findAll{it!=null}.groupBy{it.issuer+'/'+it.notebook}.values().collect{it.max{it.sent}},edits:edits(),decisions:notebooks.readAllIssued(Template.of(EditDecision),200).findAll{def d=it.entry();d.request()!=null&&d.editor()!=null&&d.notebook()!=null&&d.status() in ['accepted','conflict','failed']}.collect{row->def d=row.entry();[issuer:row.issuer().toString(),notebook:d.notebook(),request:d.request(),editor:d.editor(),status:d.status(),hash:d.hash(),message:d.message()]},peer:runtime.identity().peerId().value(),group:group,beacon:beaconUrl]
    }
    void ensureOpen(){if(closed)throw new IllegalStateException('Share session is closed')}
    @Override synchronized void close(){if(closed)return;closed=true;decodedSources.clear();try{editorPresence?.cancel();editHandles.values().flatten().each{it.cancel()};editHandles.clear();unpublish()}catch(Exception ignored){};beacon?.close();runtime.close()}
}
