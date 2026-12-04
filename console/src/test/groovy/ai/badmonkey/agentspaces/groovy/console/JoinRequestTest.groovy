/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import ai.badmonkey.agentspaces.identity.PeerIdentity
import com.sun.net.httpserver.HttpServer
import groovy.json.JsonOutput
import groovy.json.JsonSlurper
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import java.nio.file.Path
import java.time.Duration
import java.util.concurrent.atomic.AtomicInteger

import static org.assertj.core.api.Assertions.*

/** The console's join request (PWS-N-11) against a workspace stand-in on loopback. */
class JoinRequestTest {
    @TempDir Path dir

    static HttpServer workspace(Closure<String> code){
        def polls=new AtomicInteger()
        def server=HttpServer.create(new InetSocketAddress(InetAddress.loopbackAddress,0),0)
        server.createContext('/pws/join/requests'){exchange->
            String body
            int status=200
            if(exchange.requestMethod=='POST'){
                Map asked=new JsonSlurper().parse(exchange.requestBody) as Map
                status=202
                body=JsonOutput.toJson([id:'r1',status:'pending',code:code.call(Base64.decoder.decode(asked.publicKey as String)),group:asked.group])
            }else{
                body=polls.getAndIncrement()==0?JsonOutput.toJson([id:'r1',status:'pending']):JsonOutput.toJson([id:'r1',status:'approved',credential:'c1:Y3JlZA=='])
            }
            byte[] bytes=body.bytes
            exchange.responseHeaders.add('Content-Type','application/json');exchange.sendResponseHeaders(status,bytes.length)
            exchange.responseBody.withCloseable{it.write(bytes)}
        }
        server.start();server
    }

    @Test
    void aRequestShowsTheCodeWaitsAndGivesTheCredential(){
        def server=workspace{byte[] key->JoinRequest.verificationCode(key)}
        try{
            JoinRequest request=JoinRequest.of('http://127.0.0.1:'+server.address.port+'/#/groups',dir.resolve('keys'))
            String code=request.post('zGroup1','console')
            assertThat(code).matches('[0-9A-Z]{3}-[0-9A-Z]{3}')
            assertThat(request.group).isEqualTo('aspace://zGroup1')
            Map outcome=request.await(Duration.ofSeconds(10),Duration.ofMillis(50))
            assertThat(outcome).containsEntry('status','approved').containsEntry('credential','c1:Y3JlZA==')
        }finally{server.stop(0)}
    }

    @Test
    void aCodeThatIsNotThisKeysIsRefused(){
        def server=workspace{byte[] key->'AAA-AAA'}
        try{
            JoinRequest request=JoinRequest.of('http://127.0.0.1:'+server.address.port,dir.resolve('keys'))
            assertThatThrownBy{request.post('aspace://zGroup1','console')}.hasMessageContaining('do not approve it')
        }finally{server.stop(0)}
    }

    @Test
    void theCodeIsThePwssForAKnownKey(){
        // The PWS's InviteKeys.verificationCode for the 32-byte key 0x07 repeated (computed by the PWS).
        assertThat(JoinRequest.verificationCode(([7] * 32) as byte[])).isEqualTo('9ER-6Z3')
    }
}
