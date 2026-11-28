package ai.badmonkey.examples.cards.ginq
import ai.badmonkey.examples.cards.CatalogHost
import org.junit.jupiter.api.Test
import static org.assertj.core.api.Assertions.*
class GinqPackTest {
 @Test void compiledQueriesUseOnlyNamedPlansAndBoundValues(){
  assertThat(CatalogHost.TYPES).contains('ginq')
  def provider=new GinqQueryAsset([name:'query'],{->[[region:'East',amount:'42'],[region:'West',amount:'27']]} as java.util.function.Supplier)
  assertThat(provider.query('query',[query:'byRegion',region:'East']).rows()).hasSize(1)
  assertThat(provider.query('query',[query:'highValue',minimum:'30']).rows()).hasSize(1)
  assertThat(provider.query('query',[query:'select',limit:'1']).rows()).hasSize(1)
  assertThat(provider.query('query',[query:'{System.exit(1)}']).error()).contains('Unknown')
  assertThat(provider.query('query',[query:'byRegion']).error()).contains('required')
 }
}
