/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards.spi;

import ai.badmonkey.agentspaces.connect.AssetProvider;
import java.util.*;
import java.util.function.Supplier;

/** Optional, locally installed implementations. Configuration cannot load code. */
public interface CatalogProviderFactory {
  String type();

  AssetProvider create(Map<String, ?> configuration, Supplier<List<Map<String, String>>> input);
}
