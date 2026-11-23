/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Timeout
import java.nio.file.*
import java.util.concurrent.TimeUnit
import static org.assertj.core.api.Assertions.*
class CatalogNotebooksTest {
    @Test @Timeout(120L) void bothGuidedNotebooksRunTheSameSevenProviders(){
        ['groovy','clojure'].each{language->
            Path root=Files.createTempDirectory('catalog-book-');def session=new IsolatedSession()
            try{
                Map doc=CatalogNotebooks.prepare(root,language)
                session.start(root.resolve('catalog.yaml'),'catalog').get(20,TimeUnit.SECONDS)
                session.runNotebook(doc.blocks).get(45,TimeUnit.SECONDS)
                assertThat(session.metadata.publications.findAll{it.state=='active'}).hasSize(7)
                def result=session.lastResult
                if(language=='clojure'){
                    assertThat(result[':ingestion'].ok).isEqualTo(true)
                    assertThat(result[':prediction'].ok).isEqualTo(true)
                }else{
                    assertThat(result.ingestion.ok).isEqualTo(true)
                    assertThat(result.prediction.ok).isEqualTo(true)
                }
            }finally{session.close();root.toFile().deleteDir()}
        }
    }
}
