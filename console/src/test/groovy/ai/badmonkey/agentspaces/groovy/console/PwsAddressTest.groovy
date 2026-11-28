/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import ai.badmonkey.agentspaces.bootstrap.BeaconDocument
import ai.badmonkey.agentspaces.identity.PeerIdentity
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.time.Instant

import static org.assertj.core.api.Assertions.*

/** The new-peer dialog's personal workspace (PWS-A-01, A-02, A-04), against a signed beacon document on loopback. */
class PwsAddressTest {
    static final String HOME_ID='zFhaRdKEorVwVZRpZxxibZuqVffTiey2JQb3rV2NbVpJt'
    @TempDir Path dir

    static List<BeaconDocument.Group> groups(String homeSeed='127.0.0.1:7671'){[
        new BeaconDocument.Group('home','aspace://'+HOME_ID,null,[new BeaconDocument.Seed('tls','192.168.1.20:7672',0),
                new BeaconDocument.Seed('tcp',homeSeed,1)],null,null,null,null),
        new BeaconDocument.Group('crew','aspace://zOther',null,[new BeaconDocument.Seed('tcp','127.0.0.1:7700',0)],null,null,null,null)]}

    static HttpServer serve(byte[] body){
        def server=HttpServer.create(new InetSocketAddress(InetAddress.loopbackAddress,0),0)
        server.createContext(BeaconDocument.WELL_KNOWN){exchange->
            exchange.responseHeaders.add('Content-Type','application/json');exchange.sendResponseHeaders(200,body.length)
            exchange.responseBody.withCloseable{it.write(body)}
        }
        server.start();server
    }

    static String url(HttpServer server){'http://127.0.0.1:'+server.address.port}

    static byte[] signed(List<BeaconDocument.Group> groups){
        BeaconDocument.signed(PeerIdentity.generate(),Instant.now(),Duration.ofMinutes(5),groups).toBytes()
    }

    @Test void theAddressComesFromTheVariableElseALiveAddressFile(){
        assertThat(PwsAddress.resolve([AGENTSPACES_PWS:'off'],dir)).isNull()
        assertThat(PwsAddress.resolve([AGENTSPACES_PWS:' http://127.0.0.1:7670/ '],dir)).isEqualTo('http://127.0.0.1:7670')
        assertThat(PwsAddress.resolve([:],dir)).as('no file').isNull()
        Files.createDirectories(dir.resolve('.agentspaces'))
        Path file=dir.resolve('.agentspaces/pws.json')
        Files.writeString(file,'{"version":1,"url":"http://127.0.0.1:7670","pid":'+ProcessHandle.current().pid()+',"peer":"zPeer","home":"aspace://zHome"}')
        Files.setPosixFilePermissions(file,java.nio.file.attribute.PosixFilePermissions.fromString('rw-------'))
        assertThat(PwsAddress.resolve([:],dir)).isEqualTo('http://127.0.0.1:7670')
        assertThat(PwsAddress.target([:],dir)).containsEntry('peer','zPeer').containsEntry('home','zHome')
        assertThat(PwsAddress.target([AGENTSPACES_PWS:'http://127.0.0.1:9999'],dir).peer).as('another PWS takes no pins').isNull()
        Files.setPosixFilePermissions(file,java.nio.file.attribute.PosixFilePermissions.fromString('rw-rw-rw-'))
        assertThat(PwsAddress.resolve([:],dir)).as('an address file others can write is not trusted').isNull()
        Files.setPosixFilePermissions(file,java.nio.file.attribute.PosixFilePermissions.fromString('rw-------'))
        Files.writeString(file,'{"version":1,"url":"http://127.0.0.1:7670","pid":999999999}')
        assertThat(PwsAddress.resolve([:],dir)).as('a PWS whose process is gone').isNull()
    }

    @Test void aNewPeerJoinsTheHomeGroupByIdThroughItsLoopbackSeedAndKeepsTheBeacon(){
        def server=serve(signed(groups()))
        try{
            Map found=PwsAddress.defaults([AGENTSPACES_PWS:url(server)],dir)
            assertThat(found.url).isEqualTo(url(server))
            Map group=found.configuration.agentspaces.groups[0]
            assertThat(group.name).isEqualTo('home')
            assertThat(group.join).isEqualTo('aspace://'+HOME_ID)
            assertThat(group.seeds).containsExactly('tcp://127.0.0.1:7671')
            assertThat(group.bootstrap.url).isEqualTo(url(server)+BeaconDocument.WELL_KNOWN)
            assertThat(found.configuration.agentspaces.security.profile).isEqualTo('dev-local')
            PeerConfiguration.validate(found.configuration)
            assertThat(PwsAddress.defaults([AGENTSPACES_PWS:url(server),AGENTSPACES_PWS_GROUP:'crew'],dir)
                    .configuration.agentspaces.groups[0].seeds).containsExactly('tcp://127.0.0.1:7700')
        }finally{server.stop(0)}
    }

    @Test void anUnsignedOrTamperedDocumentOrOneWithoutALoopbackSeedIsNotUsed(){
        def unsigned=serve(new BeaconDocument(1,null,null,null,300,groups(),null).toBytes())
        def tampered=serve(new String(signed(groups()),'UTF-8').replace('127.0.0.1:7671','127.0.0.1:9999').getBytes('UTF-8'))
        def remote=serve(signed(groups('10.0.0.5:7671')))
        def named=serve(signed(groups('127.evil.example:7671')))
        try{
            assertThat(PwsAddress.defaults([AGENTSPACES_PWS:url(unsigned)],dir).error).contains('does not verify')
            assertThat(PwsAddress.defaults([AGENTSPACES_PWS:url(tampered)],dir).error).contains('does not verify')
            assertThat(PwsAddress.defaults([AGENTSPACES_PWS:url(remote)],dir).error).contains('no loopback TCP seed')
            assertThat(PwsAddress.defaults([AGENTSPACES_PWS:url(named)],dir).error).as('a DNS name is no loopback seed').contains('no loopback TCP seed')
            assertThat(PwsAddress.defaults([AGENTSPACES_PWS:'http://192.0.2.1:7670'],dir).error).contains('plain HTTP off this machine')
            assertThat(PwsAddress.defaults([AGENTSPACES_PWS:'off'],dir)).isNull()
        }finally{[unsigned,tampered,remote,named]*.stop(0)}
    }

    @Test void aPinnedPwsRefusesAnotherSignerAndAnotherHomeGroup(){
        def issuer=PeerIdentity.generate()
        def server=serve(BeaconDocument.signed(issuer,Instant.now(),Duration.ofMinutes(5),groups()).toBytes())
        try{
            String peer=issuer.peerId().value()
            assertThat(PwsAddress.defaults([AGENTSPACES_PWS:url(server),AGENTSPACES_PWS_PEER:'zSomeoneElse'],dir).error).contains('not the pinned')
            assertThat(PwsAddress.defaults([AGENTSPACES_PWS:url(server),AGENTSPACES_PWS_PEER:peer],dir).configuration.agentspaces.groups[0].bootstrap['beacon-peer'])
                    .as('the re-ask is pinned too').isEqualTo(peer)
            assertThatThrownBy{PwsAddress.group([url:url(server),peer:peer,home:'zNotHome',directory:null])}.hasMessageContaining('not the PWS')
        }finally{server.stop(0)}
    }

    /** The aspace-inv1 golden vector the Rust, TypeScript, Python, and PWS clients pass (social-golden.json). */
    @Test void theLocalInviteIsFoundWhereThePwsKeepsItAndSignsThisPeersCredential(){
        String key='aspace-inv1-N9BAGDAC8ZW79GD8-000G40R40M30E209185GR38E1W-QXN6CVVNDSJ6AWJBCNWNG83QEVM71E9KAKSA1CJC4FSA6V64X0724CGRR6WQJ9QXT0C3JTHBKDMPJVKPD5T6AJV5F5C20J5DF7GN5997H3GENG6WC4WR5KM4T45MNJGFEES34966WS455M84CNKQ4VVNE1W2TYHK9HPPGX9JB53M4CTM9NVNCD3H8CSPMYJCES25MP348CVNCHBKAD654YJ568V3AMB5D9Q4GVKEDXT42SKMCNS4TTBCDHMQ66R0000T2PY1YG06AV31C9JPRV3QCNJPPSBECGPPGRB3DDMQ6TB7DSGQ8XBJCNC40Q546HGMCRBX7Q6YDTG7QPPQEY8813T9WHR98Q3PP7C12C4EREY3Y7YE5DW6FM0W9NQNHGQJ7T96ZBGDF4EHKB0YPFSHGR9QD0MQ9R7FY@beacon.example.org'
        assertThat(PwsAddress.hkdf(PwsAddress.base32Decode(key.split('-')[3]),'invite-sign',32).encodeHex().toString())
                .isEqualTo('132dd4ffcd318089f105df4053094f0ed52cee25b747ae45c3eb1ea9be6a050e')
        String body=key.substring(PwsAddress.INVITE_PREFIX.length(),key.indexOf('@'))
        assertThat(Base64.encoder.encodeToString(PwsAddress.base32Decode(body.split('-')[2]))).isEqualTo('v2pmb3VuZGVyS2V5WCB3duhwuTNU8qCyTCPyo2zE6A4iMhjBuXkm/dAYOWorm2lpbnZpdGVLZXlYIEiteeFSpSeI4OrA3GE5gs6E0QtKyg9zsjIkxuZIUtEEZWdyb3VweC16M0xtaHUyWUdCM1RNd1Y0cUMzanpMdkRaWGRDN1ZFc1NMUnpFMjY1UWVqbkhubm90QWZ0ZXJNaWxsaXMbAAABoVvB9ABlbGFiZWxsd2Vla2VuZC1oYWNraXNpZ25hdHVyZVhAXKQ0YUZhfT3N5uoHva13eQgI9J5HCUXHax2BEwjsO8Px/OK3hn0BxNb1jC8j6Sb64NeR0ZrB6z8xhhN2gpdODv8=')
        def candidate=PeerIdentity.generate()
        assertThat(PwsAddress.credential(key,candidate.peerId())).isNotBlank()
        Path pws=dir.resolve('elsewhere/pws');Files.createDirectories(pws.resolve('local'));Files.createDirectories(dir.resolve('.agentspaces'))
        Map pinned=[url:'http://127.0.0.1:7670',peer:'zPeer',home:null,directory:pws.toString()]
        assertThat(PwsAddress.localInvite(pinned,'home',[:])).isNull()
        Path invite=pws.resolve('local/home.invite')
        Files.writeString(invite,key+'\n')
        Files.setPosixFilePermissions(invite,java.nio.file.attribute.PosixFilePermissions.fromString('rw-------'))
        assertThat(PwsAddress.localInvite(pinned,'home',[:])).isEqualTo(key)
        assertThat(PwsAddress.localInvite(pinned+[peer:null],'home',[:])).as('an unpinned PWS gets no invite').isNull()
        assertThat(PwsAddress.localInvite(pinned,'../home',[:])).isNull()
        assertThat(PwsAddress.localInvite(pinned+[directory:null],'home',[AGENTSPACES_PWS_HOME:pws.toString()])).isEqualTo(key)
        Files.setPosixFilePermissions(invite,java.nio.file.attribute.PosixFilePermissions.fromString('rw-rw-rw-'))
        assertThat(PwsAddress.localInvite(pinned,'home',[:])).as('a file others can write is not trusted').isNull()
        Map config=PwsAddress.configuration([name:'home',join:'aspace://zHome',seeds:['tcp://127.0.0.1:7671'],beacon:'http://127.0.0.1:7670/b'],
                key,dir.resolve('keys'))
        Map other=PwsAddress.configuration([name:'home',join:'aspace://zHome',seeds:['tcp://127.0.0.1:7671'],beacon:'http://127.0.0.1:7670/b'])
        assertThat(other.agentspaces.bind).as('each notebook binds a port of its own').isNotEqualTo('127.0.0.1:7751')
        assertThat(config.agentspaces.keystore).isEqualTo(dir.resolve('keys').toAbsolutePath().toString())
        assertThat(config.agentspaces.groups[0]['join-credential'] as String).isNotBlank()
        PeerConfiguration.validate(config)
    }
}
