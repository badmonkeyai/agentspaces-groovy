/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*
class ClojureRecipesTest {
    @Test @Timeout(100L) void everyRecipeExecutesInTheNotebookWorker(){
        def session=new IsolatedSession()
        def server=com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress('127.0.0.1',0),0)
        server.createContext('/json'){exchange->byte[] body='{"ok":true}'.bytes;exchange.sendResponseHeaders(200,body.length);exchange.responseBody.withCloseable{it.write(body)}};server.start()
        try{
            session.start(NotebookTemplates.localConfiguration(),'shop').get(15,TimeUnit.SECONDS)
            ClojureRecipes.ENTRIES.each{entry->
                List blocks=ClojureRecipes.build(entry.id,'shop','orders','catalogue')
                assertThat(blocks.last().language).isEqualTo('clojure')
                if(entry.id=='clj-connect')blocks.last().source=blocks.last().source.replace('https://httpbin.org/get','http://127.0.0.1:'+server.address.port+'/json')
                session.runNotebook(blocks).get(15,TimeUnit.SECONDS)
                Map result=session.lastResult as Map
                switch(entry.id){
                    case 'clj-space':assertThat(result[':count']).isEqualTo(3);break
                    case 'clj-take':assertThat(result[':result'].value).isEqualTo(14);break
                    case 'clj-reply':assertThat(result[':reply'].value).isEqualTo(18);break
                    case 'clj-data-map':assertThat(result[':mapped']*.value).containsExactlyInAnyOrder(20,50,80);break
                    case 'clj-data-filter':assertThat(result[':selected']).hasSize(2);break
                    case 'clj-data-reduce':assertThat(result[':totals']*.value).containsExactly(50,25);break
                    case 'clj-connect':assertThat(result[':status']).isEqualTo(200);assertThat(result[':body']).contains('true');break
                    case 'clj-chart':assertThat(NotebookCharts.png(result).length).isGreaterThan(100);break
                }
                session.stopBlock(blocks.last().id).get(5,TimeUnit.SECONDS)
            }
        }finally{session.close();server.stop(0)}
    }
}
