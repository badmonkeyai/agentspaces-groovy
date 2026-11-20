/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import java.net.http.*
import java.nio.ByteBuffer
import java.nio.charset.StandardCharsets
import java.time.Duration
import java.util.concurrent.*
import java.util.concurrent.Flow

/** Bounded JSON HTTP calls. OAuth token responses never leave this helper. */
class NotebookHttp {
    static final int MAX_BYTES=1048576
    static URI endpoint(String value,boolean local=false){
        URI uri=URI.create(value)
        boolean loopback=uri.host in ['localhost','127.0.0.1','[::1]','::1']
        if(!uri.host||uri.userInfo||uri.fragment||!(uri.scheme=='https'||(local&&loopback&&uri.scheme=='http')))throw new IllegalArgumentException('Use HTTPS, or explicitly enable HTTP for a loopback fixture')
        uri
    }
    static Object json(String url,String method='GET',Map body=null,boolean local=false,Map headers=[:]){
        def request=HttpRequest.newBuilder(endpoint(url,local)).timeout(Duration.ofSeconds(10)).header('Accept','application/json')
        headers.each{k,v->request.header(k as String,v as String)}
        if(body!=null)request.header('Content-Type','application/json').method(method,HttpRequest.BodyPublishers.ofString(WorkspaceStore.JSON.writeValueAsString(body)))
        else request.method(method,HttpRequest.BodyPublishers.noBody())
        exchange(request.build())
    }
    static Map discovery(String issuer,boolean local=false){
        String base=issuer.replaceAll('/+$','');endpoint(base,local)
        Map document=json(base+'/.well-known/openid-configuration','GET',null,local) as Map
        if(document.issuer?.replaceAll('/+$','')!=base)throw new IllegalStateException('OIDC discovery issuer mismatch')
        document
    }
    static Object oauthGet(String issuer,String clientId,String clientSecret,String scope,String resource,boolean local=false){
        if(!clientId||!clientSecret)throw new IllegalArgumentException('OAuth client id and secret are required')
        Map metadata=discovery(issuer,local)
        URI tokenUri=endpoint(metadata.token_endpoint as String,local),origin=endpoint(issuer,local)
        if(tokenUri.scheme!=origin.scheme||tokenUri.host!=origin.host||tokenUri.port!=origin.port)throw new IllegalStateException('Token endpoint must have the same origin as the issuer')
        String form=[grant_type:'client_credentials',client_id:clientId,client_secret:clientSecret,scope:scope].collect{k,v->URLEncoder.encode(k,'UTF-8')+'='+URLEncoder.encode(v?:'','UTF-8')}.join('&')
        def request=HttpRequest.newBuilder(tokenUri).timeout(Duration.ofSeconds(10)).header('Content-Type','application/x-www-form-urlencoded').POST(HttpRequest.BodyPublishers.ofString(form)).build()
        Map tokens=exchange(request) as Map
        String token=tokens.access_token as String
        if(!token||!tokens.token_type?.equalsIgnoreCase('Bearer'))throw new IllegalStateException('Token endpoint returned no bearer access token')
        if(!(token ==~ /[A-Za-z0-9._~+\/-]+=*/)||token.length()>32768)throw new IllegalStateException('Invalid bearer access token')
        def response=json(resource,'GET',null,local,['Authorization':'Bearer '+token])
        redact(response,[token,clientSecret])
    }
    static Object redact(Object value,List<String> secrets){
        if(value instanceof Map)return value.collectEntries{k,v->[(k):k.toString().toLowerCase(Locale.ROOT) in ['access_token','refresh_token','id_token','client_secret','authorization']?'[redacted]':redact(v,secrets)]}
        if(value instanceof List)return value.collect{redact(it,secrets)}
        if(value instanceof String){String result=value;secrets.findAll{it}.each{result=result.replace(it,'[redacted]')};return result}
        value
    }
    static Object exchange(HttpRequest request){
        def client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build()
        def future=client.sendAsync(request,{info->new LimitedBody()} as HttpResponse.BodyHandler<byte[]>)
        try{
            def response=future.get(12,TimeUnit.SECONDS)
            if(response.statusCode()<200||response.statusCode()>=300)throw new IllegalStateException('HTTP request failed with status '+response.statusCode())
            String type=response.headers().firstValue('Content-Type').orElse('')
            if(!type.toLowerCase(Locale.ROOT).contains('json'))throw new IllegalStateException('Expected a JSON response')
            WorkspaceStore.JSON.readValue(response.body() as byte[],Object)
        }catch(TimeoutException ignored){future.cancel(true);throw new IllegalStateException('HTTP request timed out')}
        finally{client.shutdownNow()}
    }
    private static class LimitedBody implements HttpResponse.BodySubscriber<byte[]> {
        final CompletableFuture<byte[]> body=new CompletableFuture<>()
        final ByteArrayOutputStream bytes=new ByteArrayOutputStream()
        Flow.Subscription subscription
        CompletionStage<byte[]> getBody(){body}
        void onSubscribe(Flow.Subscription value){subscription=value;value.request(1)}
        void onNext(List<ByteBuffer> chunks){
            for(ByteBuffer chunk:chunks){
                if(bytes.size()+chunk.remaining()>MAX_BYTES){subscription.cancel();body.completeExceptionally(new IllegalStateException('HTTP response exceeds 1 MiB'));return}
                byte[] part=new byte[chunk.remaining()];chunk.get(part);bytes.write(part)
            };subscription.request(1)
        }
        void onError(Throwable error){body.completeExceptionally(new IllegalStateException('HTTP response could not be read'))}
        void onComplete(){body.complete(bytes.toByteArray())}
    }
}
