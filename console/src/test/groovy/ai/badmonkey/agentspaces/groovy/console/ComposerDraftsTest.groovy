/* Copyright 2026 Bad Monkey, Inc. Licensed under the Apache License, Version 2.0. */
package ai.badmonkey.agentspaces.groovy.console
import org.junit.jupiter.api.Test
import static org.assertj.core.api.Assertions.*
class ComposerDraftsTest {
    @Test void examplesMatchSchemaAndMismatchExplainsHowToRecover(){
        def schemas=new RemoteSchemaCatalog()
        schemas.update([[name:'shop.Product',fields:[[name:'sku',type:'java.lang.String'],[name:'name',type:'java.lang.String'],[name:'stock',type:'int'],[name:'price',type:'double']]]])
        assertThat(schemas.decode('shop.Product',ComposerDrafts.example(schemas,'shop.Product'))).isEqualTo([sku:'',name:'',stock:0,price:0d])
        assertThatThrownBy{schemas.decode('shop.Product','{"orderId":"x"}')}.hasMessageContaining('Missing: [sku, name, stock, price]').hasMessageContaining('Unexpected: [orderId]').hasMessageContaining('Use type fields')
        ['null','[]','42'].each{json->assertThatThrownBy{schemas.decode('shop.Product',json)}.hasMessageContaining('must be a JSON object')}
    }
    @Test void optionsAreValidatedBeforePreview(){
        ComposerDrafts.options('60s','{"source":"console"}')
        assertThatThrownBy{ComposerDrafts.options('0s','{}')}.hasMessageContaining('positive')
        assertThatThrownBy{ComposerDrafts.options('60s','[]')}.hasMessageContaining('Tags must be a JSON object')
        assertThatThrownBy{ComposerDrafts.options('60s','{"source":1}')}.hasMessageContaining('strings to strings')
    }
}
