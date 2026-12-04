/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import ai.badmonkey.agentspaces.identity.FileKeystore
import ai.badmonkey.agentspaces.identity.PeerIdentity
import groovy.json.JsonOutput
import groovy.json.JsonSlurper

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.time.Duration

/**
 * Asks a personal workspace to admit this peer to one of its invite groups (agentspaces-pws.md PWS-N-11):
 * posts the peer's PeerID and public key to {@code <workspace>/pws/join/requests}, checks the verification
 * code the workspace answers against this key's (the owner approves only when the code they see matches
 * the one shown here), and polls until the owner decides. An approved request gives the credential the
 * group's {@code join-credential} carries.
 */
class JoinRequest {
    static final String PATH='/pws/join/requests'
    static final String ALPHABET='0123456789ABCDEFGHJKMNPQRSTVWXYZ'
    static final int MAX_ANSWER=64*1024

    final String origin
    final PeerIdentity identity
    final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build()
    String id,code,group

    JoinRequest(String workspaceUrl,PeerIdentity identity){
        URI uri=URI.create(workspaceUrl.trim())
        if(!(uri.scheme in ['http','https'])||!uri.host)throw new IllegalArgumentException('A workspace URL is http:// or https://, not '+workspaceUrl)
        if(uri.userInfo)throw new IllegalArgumentException('A workspace URL carries no user or password')
        origin=uri.scheme+'://'+uri.rawAuthority
        this.identity=identity
    }

    static JoinRequest of(String workspaceUrl,java.nio.file.Path keystore){new JoinRequest(workspaceUrl,FileKeystore.loadOrCreate(keystore))}

    /** The workspace's verification code of a raw public key: SHA-256, four bytes in Crockford base32, {@code ABC-DEF}. */
    static String verificationCode(byte[] rawPublicKey){
        byte[] digest=MessageDigest.getInstance('SHA-256').digest(rawPublicKey)
        StringBuilder out=new StringBuilder();int buffer=0,bits=0
        for(int i=0;i<4;i++){buffer=(buffer<<8)|(digest[i]&0xff);bits+=8;while(bits>=5){out.append(ALPHABET.charAt((buffer>>(bits-5))&31));bits-=5}}
        if(bits>0)out.append(ALPHABET.charAt((buffer<<(5-bits))&31))
        String code=out.substring(0,6)
        code.substring(0,3)+'-'+code.substring(3)
    }

    /** Posts the request; returns the code the owner should see. */
    String post(String groupId,String name,String note=''){
        group=groupId.trim().startsWith('aspace://')?groupId.trim():'aspace://'+groupId.trim()
        String body=JsonOutput.toJson([group:group,peer:identity.peerId().value(),publicKey:Base64.encoder.encodeToString(identity.rawPublicKey()),name:name?:'',note:note?:''])
        def request=HttpRequest.newBuilder(URI.create(origin+PATH)).timeout(Duration.ofSeconds(10))
                .header('Content-Type','application/json').header('Accept','application/json').POST(HttpRequest.BodyPublishers.ofString(body)).build()
        Map answer=send(request)
        if(!(answer.status in [200,202]))throw new IllegalStateException('The workspace refused the request: '+(answer.body.error?:'HTTP '+answer.status))
        id=answer.body.id as String
        if(!id||!(id==~/[A-Za-z0-9_-]+/))throw new IllegalStateException('The workspace answered no usable request id')
        String ours=verificationCode(identity.rawPublicKey())
        if(answer.body.code!=ours)throw new IllegalStateException('The workspace shows code '+answer.body.code+' but this peer\'s key gives '+ours+'; do not approve it')
        code=ours
    }

    /** Asks once: null while pending, else [status:'approved', credential:...] or [status:'denied'|'revoked'|..., reason:...]. */
    Map check(){
        def request=HttpRequest.newBuilder(URI.create(origin+PATH+'/'+id)).timeout(Duration.ofSeconds(10)).header('Accept','application/json').GET().build()
        Map answer=send(request)
        if(answer.status!=200)throw new IllegalStateException('The workspace answered '+answer.status+(answer.body.error?': '+answer.body.error:''))
        String status=answer.body.status?:'ended'
        if(status=='pending')return null
        if(status=='approved'){
            String credential=answer.body.credential as String
            if(!credential||credential=~/\s/)throw new IllegalStateException('Approved with no usable credential')
            return [status:status,credential:credential]
        }
        [status:status,reason:answer.body.reason?:'']
    }

    /** Polls until the owner decides or {@code timeout} passes (then null). */
    Map await(Duration timeout,Duration every=Duration.ofSeconds(2),Closure<Boolean> cancelled={false}){
        long deadline=System.nanoTime()+timeout.toNanos()
        while(true){
            Map outcome=check()
            if(outcome!=null)return outcome
            if(System.nanoTime()>deadline||cancelled.call())return null
            Thread.sleep(Math.min(every.toMillis(),Math.max(1L,(deadline-System.nanoTime()).intdiv(1_000_000L) as long)))
        }
    }

    private Map send(HttpRequest request){
        HttpResponse<byte[]> response=client.send(request,HttpResponse.BodyHandlers.ofByteArray())
        if(response.body().length>MAX_ANSWER)throw new IllegalStateException('The workspace\'s answer is over 64 KiB')
        Map body
        try{body=new JsonSlurper().parse(response.body()) as Map}catch(Exception ignored){body=[:]}
        [status:response.statusCode(),body:body?:[:]]
    }
}
