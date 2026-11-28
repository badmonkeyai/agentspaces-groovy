package ai.badmonkey.examples.cards.ginq
import ai.badmonkey.examples.cards.spi.CatalogProviderFactory
import ai.badmonkey.agentspaces.connect.AssetProvider
import java.util.function.Supplier
class GinqPack implements CatalogProviderFactory {
 String type(){'ginq'}
 AssetProvider create(Map<String,?> config,Supplier<List<Map<String,String>>> input){new GinqQueryAsset(config,input)}
}
