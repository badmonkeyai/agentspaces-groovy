/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console

import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import com.sun.net.httpserver.HttpServer
import java.util.concurrent.*
import static org.assertj.core.api.Assertions.*

class ConnectRecipesTest {
    @Test @Timeout(65L) void generatedRecipesUseLocalRestAndOidcAndKeepTokensOutOfOutput(){
        def server=HttpServer.create(new InetSocketAddress('127.0.0.1',0),0)
        def executor=Executors.newVirtualThreadPerTaskExecutor();server.executor=executor
        String base='http://127.0.0.1:'+server.address.port
        server.createContext('/'){exchange->
            String path=exchange.requestURI.path;int status=200;Object body
            switch(path){
                case '/.well-known/openid-configuration':body=[issuer:base,token_endpoint:base+'/token',authorization_endpoint:base+'/authorize'];break
                case '/token':
                    String form=exchange.requestBody.getText('UTF-8')
                    if(!form.contains('grant_type=client_credentials')||!form.contains('client_secret=secret')){status=400;body=[error:'bad client']}
                    else body=[access_token:'private-fixture-token',token_type:'Bearer'];break
                case '/api/test':
                    if(exchange.requestHeaders.getFirst('Authorization')!='Bearer private-fixture-token'){status=401;body=[error:'unauthorized']}
                    else body=[authorized:true,authorization:'Bearer private-fixture-token',echo:'private-fixture-token'];break
                case '/posts/1':body=[id:1,title:'fixture',body:'REST sample'];break
                case '/posts':body=[id:101]+WorkspaceStore.JSON.readValue(exchange.requestBody,Map);break
                case '/redirect':status=302;body=[message:'do not follow'];exchange.responseHeaders.set('Location',base+'/posts/1');break
                case '/large':body=[value:'x'*(NotebookHttp.MAX_BYTES+1)];break
                default:status=404;body=[error:'not found']
            }
            byte[] bytes=WorkspaceStore.JSON.writeValueAsBytes(body);exchange.responseHeaders.set('Content-Type','application/json');exchange.sendResponseHeaders(status,bytes.length)
            try{exchange.responseBody.write(bytes)}finally{exchange.close()}
        }
        server.start();def session=new IsolatedSession();List<Map> events=[]
        session.listeners.add({event->synchronized(events){events.add(event)}} as java.util.function.Consumer<Map>)
        try{
            session.start(NotebookTemplates.localConfiguration(),'shop').get(15,TimeUnit.SECONDS)
            ConnectRecipes.ENTRIES.each{entry->
                def blocks=ConnectRecipes.build(entry.id,'shop','orders')
                blocks.findAll{it.kind=='code'}.each{block->
                    block.source=block.source.replace("System.getenv('AGCONSOLE_REST_BASE')",SnippetFactory.literal(base)).replace("System.getenv('AGCONSOLE_OIDC_ISSUER')",SnippetFactory.literal(base)).replace("System.getenv('AGCONSOLE_HTTP_LOOPBACK') == 'true'",'true')
                    ['CLIENT_ID':'m2m','CLIENT_SECRET':'secret','SCOPE':'api','RESOURCE':base+'/api/test'].each{key,value->block.source=block.source.replace("System.getenv('AGCONSOLE_OAUTH_${key}')",SnippetFactory.literal(value))}
                }
                session.runNotebook(blocks).get(15,TimeUnit.SECONDS)
                if(entry.id=='connect-oauth'){
                    assertThat(session.lastResult.authorized).isTrue()
                    assertThat(session.lastResult.toString()).doesNotContain('private-fixture-token')
                }
            }
            assertThat(events.toString()).doesNotContain('private-fixture-token','access_token')
            assertThatThrownBy{NotebookHttp.json(base+'/posts/1')}.isInstanceOf(IllegalArgumentException)
            assertThatThrownBy{NotebookHttp.json(base+'/redirect','GET',null,true)}.hasMessageContaining('302')
            assertThatThrownBy{NotebookHttp.json(base+'/large','GET',null,true)}.hasRootCauseMessage('HTTP response exceeds 1 MiB')
        }finally{session.close();server.stop(0);executor.shutdownNow()}
    }
    @Test void credentialEndpointsRequireHttpsAndChartCategoryNamesAreStable(){
        assertThatThrownBy{NotebookHttp.endpoint('http://example.com',true)}.isInstanceOf(IllegalArgumentException)
        assertThatThrownBy{NotebookHttp.endpoint('https://user:password@example.com')}.isInstanceOf(IllegalArgumentException)
        assertThat(RecipeBook.CATEGORIES.takeRight(2)).containsExactly('Connect','Charts')
    }
}
