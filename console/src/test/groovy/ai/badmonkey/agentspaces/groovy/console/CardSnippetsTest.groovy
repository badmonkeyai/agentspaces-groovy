/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import static org.assertj.core.api.Assertions.*
class CardSnippetsTest {
    @Test void generatesBothLanguagesWithoutGuessingCustomConstructors(){
        ['asset','model','agent','app'].each{kind->
            Map row=[kind:kind,group:'shop',id:"card'\n\"x",issuer:'peer',title:'example',card:[access:[space:'data',requestType:'custom.Input',responseType:'custom.Output'],limits:[space:'inference',requestType:'custom.Input',responseType:'custom.Output']]]
            Map groovy=CardSnippets.build(row)
            new GroovyClassLoader().parseClass(groovy.source as String)
            assertThat(groovy.source as String).contains('ad.issuer().value()','not-ready')
            Map clj=CardSnippets.build(row,'clojure')
            def reader=new java.io.PushbackReader(new StringReader(clj.source as String))
            while(clojure.lang.LispReader.read(reader,false,reader,false)!=reader){}
            assertThat(clj.language).isEqualTo('clojure')
            if(kind in ['asset','model'])assertThat(groovy.source as String).contains('configure-request','console.request')
        }
    }
    @Test void datasetContractGetsConcreteTrustedRequest(){
        Map row=[kind:'asset',group:'shop',id:'a',issuer:'p',title:'rows',card:[access:[space:'data',requestType:'ai.badmonkey.agentspaces.groovy.console.publication.PublicationProtocol$DatasetQuery',responseType:'ai.badmonkey.agentspaces.groovy.console.publication.PublicationProtocol$DatasetReply']]]
        def source=CardSnippets.build(row).source
        new GroovyClassLoader().parseClass(source as String)
        assertThat(source as String).contains('DatasetQuery(UUID.randomUUID()','card.asset()')
    }
    @Test void standardCardsGenerateTheirStandardClientsInBothLanguages(){
        ['aspace:cap/data-query','aspace:cap/asset-invoke'].each{protocol->
            Map row=[kind:'asset',group:'shop',id:'a',issuer:'p',title:'standard',card:[access:[protocol:protocol,space:'data','invoke-ops':'predict']]]
            def groovy=CardSnippets.build(row).source
            new GroovyClassLoader().parseClass(groovy as String)
            assertThat(groovy as String).doesNotContain('console.request')
            def clj=CardSnippets.build(row,'clojure').source
            def reader=new java.io.PushbackReader(new StringReader(clj as String))
            while(clojure.lang.LispReader.read(reader,false,reader,false)!=reader){}
        }
    }

}
