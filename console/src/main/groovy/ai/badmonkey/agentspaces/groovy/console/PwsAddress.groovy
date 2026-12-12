/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import ai.badmonkey.agentspaces.bootstrap.BeaconDocument
import ai.badmonkey.agentspaces.common.crypto.Ed25519
import ai.badmonkey.agentspaces.identity.FileKeystore
import ai.badmonkey.agentspaces.common.id.PeerId
import ai.badmonkey.agentspaces.peering.node.JoinCredentials

import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration

/**
 * The personal workspace (PWS) a new peer joins (agentspaces-pws.md PWS-A-01, A-02, A-04). The address is
 * AGENTSPACES_PWS (a URL, or off), else ~/.agentspaces/pws.json while its process lives. The PWS's beacon
 * document must verify; its home group gives the join reference and the loopback TCP seeds, and the peer
 * keeps the beacon URL in its bootstrap chain, so it asks the PWS again when the seeds move.
 */
class PwsAddress {
    static final String HOME='home'
    static final int MAX_DOCUMENT=64*1024

    /** Whether `file` is a regular file of this user's that no one else can write. */
    static boolean ownedPrivately(Path file){
        try{
            if(!Files.isRegularFile(file,java.nio.file.LinkOption.NOFOLLOW_LINKS))return false
            if(Files.getOwner(file,java.nio.file.LinkOption.NOFOLLOW_LINKS).name!=System.getProperty('user.name'))return false
            def perms=Files.getPosixFilePermissions(file,java.nio.file.LinkOption.NOFOLLOW_LINKS)
            !perms.contains(java.nio.file.attribute.PosixFilePermission.GROUP_WRITE)&&!perms.contains(java.nio.file.attribute.PosixFilePermission.OTHERS_WRITE)
        }catch(UnsupportedOperationException ignored){Files.isRegularFile(file)}catch(Exception ignored){false}
    }

    /** Whether a URL's host is literal loopback (127.x.x.x, ::1) or localhost. */
    static boolean loopbackUrl(String url){
        try{
            String host=URI.create(url).host?:''
            host=='localhost'||host=='[::1]'||host=='::1'||host==~/127\.\d{1,3}\.\d{1,3}\.\d{1,3}/
        }catch(Exception ignored){false}
    }

    /**
     * The PWS to join, or null: AGENTSPACES_PWS (a URL, or off), else ~/.agentspaces/pws.json while its process
     * lives. The address file (this user's, writable by no one else) gives the pins: the PeerID that must sign
     * the beacon, the home group's id, and the PWS's directory; a URL naming that PWS takes them too. Another
     * URL is unpinned unless AGENTSPACES_PWS_PEER names its PeerID.
     */
    static Map target(Map<String,String> env=System.getenv(),Path userHome=Path.of(System.getProperty('user.home'))){
        Map file=null
        Path path=userHome.resolve('.agentspaces').resolve('pws.json')
        if(ownedPrivately(path)){
            try{
                Map address=WorkspaceStore.JSON.readValue(path.toFile(),Map)
                boolean alive=address.pid instanceof Number&&ProcessHandle.of(address.pid as long).map{it.alive}.orElse(false)
                if(address.version==1&&address.url instanceof String&&address.url&&alive){
                    file=[url:(address.url as String).replaceAll('/+$',''),peer:address.peer?:null,
                          home:(address.home as String)?.replaceFirst('^aspace://',''),directory:address.directory?:null]
                }
            }catch(Exception ignored){}
        }
        String configured=env.AGENTSPACES_PWS?.trim()
        if(!configured)return file
        if(configured.equalsIgnoreCase('off'))return null
        String url=configured.replaceAll('/+$','')
        if(file?.url==url)return file
        [url:url,peer:env.AGENTSPACES_PWS_PEER?.trim()?:null,home:null,directory:null]
    }

    /** The PWS address, or null (see {@link #target}). */
    static String resolve(Map<String,String> env=System.getenv(),Path userHome=Path.of(System.getProperty('user.home'))){
        target(env,userHome)?.url
    }

    /**
     * The group `name` of the PWS `target` (a target map, or a URL): its name, join reference, loopback TCP seeds,
     * beacon URL, and signer, from its beacon document, which must be signed by the pinned PeerID when there is
     * one; the home group of a pinned PWS must be the one its address file names.
     */
    static Map group(Object pws,String name=HOME){
        Map target=pws instanceof Map?pws:[url:pws as String,peer:null,home:null,directory:null]
        boolean onLoopback=loopbackUrl(target.url as String)
        if((target.url as String).startsWith('http://')&&!onLoopback&&!target.peer)
            throw new IllegalStateException(target.url+' is plain HTTP off this machine; name the PWS\'s PeerID in AGENTSPACES_PWS_PEER, or use https')
        URI beacon=URI.create((target.url as String)+BeaconDocument.WELL_KNOWN)
        def request=HttpRequest.newBuilder(beacon).timeout(Duration.ofSeconds(3)).header('Accept','application/json').GET().build()
        def client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).followRedirects(HttpClient.Redirect.NEVER).build()
        HttpResponse<byte[]> response=client.send(request,HttpResponse.BodyHandlers.ofByteArray())
        if(response.statusCode()!=200)throw new IllegalStateException('The PWS beacon at '+beacon+' answered '+response.statusCode())
        if(response.body().length>MAX_DOCUMENT)throw new IllegalStateException('The PWS beacon document is larger than 64 KiB')
        BeaconDocument document=BeaconDocument.parse(response.body())
        if(!document.verifies())throw new IllegalStateException('The PWS beacon document does not verify')
        String signer=document.signer().map{it.value()}.orElse(null)
        if(target.peer&&signer!=target.peer)throw new IllegalStateException('The PWS beacon is signed by '+signer+', not the pinned '+target.peer)
        def group=document.groupByName(name).orElseThrow{new IllegalStateException('The PWS has no group named '+name)}
        if(!group.id())throw new IllegalStateException('The PWS group '+name+' carries no id')
        String id=group.id().replaceFirst('^aspace://','')
        if(target.home&&name==HOME&&id!=target.home)throw new IllegalStateException('The beacon\'s home group is '+id+', not the PWS\'s '+target.home)
        List<String> seeds=group.seeds().findAll{(it.transport()?:'tcp')=='tcp'&&loopback(it.address())}
                .sort{it.priority()}.collect{'tcp://'+it.address()}
        if(seeds.empty)throw new IllegalStateException('The PWS group '+name+' lists no loopback TCP seed')
        [name:group.name(),join:'aspace://'+id,seeds:seeds,beacon:beacon.toString(),signer:signer,
         pinned:target.peer!=null,loopback:onLoopback]
    }

    /** Whether a seed address is literal loopback: 127.x.x.x:port or [::1]:port (never a DNS name). */
    static boolean loopback(String address){
        address!=null&&(address==~/127\.\d{1,3}\.\d{1,3}\.\d{1,3}:\d{1,5}/||address==~/\[::1\]:\d{1,5}/)
    }

    /**
     * A new peer's configuration that joins the PWS's group (`group` as {@link #group} answers it), with file
     * sharing on. With `invite` (the PWS's local invite, PWS-N-09) the peer keeps its identity in `keystore`
     * and carries the join credential the invite lets it sign for itself.
     */
    static Map configuration(Map group,String invite=null,Path keystore=null){
        Map bootstrap=[url:group.beacon,'url-allow-plain':group.loopback!=false||group.pinned==true,'url-allow-private':true]
        if(group.signer&&group.pinned)bootstrap['beacon-peer']=group.signer
        Map g=[name:group.name,join:group.join,seeds:group.seeds,bootstrap:bootstrap,spaces:SPACES.collect{[name:it]}]
        // A port of its own, so two notebooks on this machine never contend for one.
        int port=new ServerSocket(0,0,InetAddress.loopbackAddress).withCloseable{it.localPort}
        Map a=[bind:'127.0.0.1:'+port,security:[profile:'dev-local'],
               content:[enabled:true,store:[backends:['memory']]],pdt:[enabled:true,store:[kind:'memory']],groups:[g]]
        if(invite){
            a.keystore=keystore.toAbsolutePath().toString()
            g['join-credential']=credential(invite,FileKeystore.loadOrCreate(keystore).peerId())
        }
        [agentspaces:a]
    }

    /**
     * The PWS's local invite for `group` (PWS-N-09), for a PWS whose signer is pinned: `local/<group>.invite` in
     * its directory (the address file's, else AGENTSPACES_PWS_HOME), this user's and writable by no one else.
     * Null for an open group, and for an unpinned PWS, which could be anyone's.
     */
    static String localInvite(Map target,String group,Map<String,String> env=System.getenv()){
        if(!target?.peer||!group||group.contains('/')||group.contains('\\')||group.startsWith('.'))return null
        String dir=target.directory?:env.AGENTSPACES_PWS_HOME?.trim()
        if(!dir)return null
        Path file=Path.of(dir).resolve('local').resolve(group+'.invite')
        if(!ownedPrivately(file))return null
        String key=Files.readString(file).trim()
        key.startsWith(INVITE_PREFIX)?key:null
    }

    /**
     * The spaces a peer joining the PWS opens: files (file sharing), data (where the console's recipes and
     * card-catalog notebooks write; the PWS holds it too, so it is kept while no notebook is open), and the
     * coding-agent harness's task, note and created-space spaces, so the console works in the same spaces as the
     * agents (HarnessTypes). A team-* space is opened by a browsing notebook.
     */
    static final List<String> SPACES=['files','data',HarnessTypes.TASKS,HarnessTypes.NOTES,HarnessTypes.SPACES].asImmutable()
    static final String INVITE_PREFIX='aspace-inv1-'
    private static final String ALPHABET='0123456789ABCDEFGHJKMNPQRSTVWXYZ'

    /**
     * The join credential an invite key (`aspace-inv1-<code>-<secret>-<delegation>[@host]`) lets `peer`
     * sign for itself: the secret's HKDF gives the invite signing key, which signs the founder's delegation
     * for this peer (the PWS's `InviteKeys`, the Rust and TypeScript clients' `aspace-inv1`).
     */
    static String credential(String inviteKey,PeerId peer){
        if(!inviteKey?.startsWith(INVITE_PREFIX))throw new IllegalArgumentException('not an aspace-inv1 invite key')
        String body=inviteKey.substring(INVITE_PREFIX.length())
        int at=body.indexOf('@');if(at>=0)body=body.substring(0,at)
        List<String> parts=body.split('-') as List
        if(parts.size()!=3)throw new IllegalArgumentException('the invite key carries no delegation')
        byte[] secret=base32Decode(parts[1])
        if(secret.length!=16)throw new IllegalArgumentException('an invite secret is 16 bytes')
        def signing=Ed25519.fromSeed(hkdf(secret,'invite-sign',32))
        JoinCredentials.issueDelegated(Base64.encoder.encodeToString(base32Decode(parts[2])),signing.private,peer)
    }

    static byte[] hkdf(byte[] ikm,String info,int length){
        Mac extract=Mac.getInstance('HmacSHA256');extract.init(new SecretKeySpec('aspace-inv1'.getBytes('US-ASCII'),'HmacSHA256'))
        byte[] prk=extract.doFinal(ikm)
        Mac expand=Mac.getInstance('HmacSHA256');expand.init(new SecretKeySpec(prk,'HmacSHA256'))
        def out=new ByteArrayOutputStream();byte[] previous=new byte[0]
        for(int i=1;out.size()<length;i++){expand.update(previous);expand.update(info.getBytes('UTF-8'));expand.update((byte)i);previous=expand.doFinal();out.write(previous,0,previous.length)}
        Arrays.copyOf(out.toByteArray(),length)
    }

    static byte[] base32Decode(String text){
        def out=new ByteArrayOutputStream();int buffer=0,bits=0
        for(char c:text.toUpperCase(Locale.ROOT).toCharArray()){
            if(c==(char)'-'||c==(char)' ')continue
            int value=c==(char)'O'?0:(c==(char)'I'||c==(char)'L')?1:ALPHABET.indexOf((int)c)
            if(value<0)throw new IllegalArgumentException('not Crockford base32: '+c)
            buffer=(buffer<<5)|value;bits+=5
            if(bits>=8){out.write((buffer>>(bits-8))&0xFF);bits-=8;buffer&=(1<<bits)-1}
        }
        out.toByteArray()
    }

    /** The configuration a new peer starts from when a PWS answers, with the PWS's URL; null without one. */
    static Map defaults(Map<String,String> env=System.getenv(),Path userHome=Path.of(System.getProperty('user.home'))){
        Map target=target(env,userHome)
        if(target==null)return null
        String url=target.url
        try{
            Map group=group(target,env.AGENTSPACES_PWS_GROUP?.trim()?:HOME)
            String invite=localInvite(target,group.name as String,env)
            // An identity of its own per notebook, so two notebooks never join with one PeerID.
            Path keys=userHome.resolve('.agentspaces-groovy-console').resolve('pws-keys').resolve(UUID.randomUUID().toString())
            [url:url,configuration:configuration(group,invite,keys),invite:invite!=null]
        }catch(Exception e){[url:url,error:e.message?:e.class.simpleName]}
    }
}
