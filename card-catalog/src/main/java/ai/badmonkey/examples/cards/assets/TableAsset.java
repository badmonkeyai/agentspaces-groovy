/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards.assets;

import ai.badmonkey.agentspaces.api.ad.AssetCard;
import ai.badmonkey.agentspaces.common.id.*;
import ai.badmonkey.agentspaces.connect.AssetProvider;
import ai.badmonkey.examples.cards.*;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;

public abstract class TableAsset implements AssetProvider {
  protected final Map<String, ?> config;
  protected final Supplier<List<Map<String, String>>> input;
  public final String name;
  public final String wireName;
  protected final Duration freshness;

  protected TableAsset(Map<String, ?> config, Supplier<List<Map<String, String>>> input) {
    this.config = Map.copyOf(config);
    this.input = input;
    name = Rows.text(config, "name", getClass().getSimpleName());
    if (!name.matches("[A-Za-z0-9._-]{1,80}"))
      throw new IllegalArgumentException("name must be 1–80 identifier characters");
    wireName = Rows.text(config, "wireName", name);
    freshness = Duration.parse(Rows.text(config, "freshness", "PT30S"));
    if (freshness.isZero() || freshness.isNegative())
      throw new IllegalArgumentException("freshness must be positive");
  }

  public List<AssetCard> describeAssets(GroupId group, PeerId issuer, Instant now) {
    Map<String, String> access =
        new LinkedHashMap<>(
            Map.of(
                "mode",
                "read-only",
                "protocol",
                "aspace:cap/data-query",
                "requestType",
                "ai.badmonkey.agentspaces.connect.DataQueryEntries$DataQuery",
                "responseType",
                "ai.badmonkey.agentspaces.connect.DataQueryEntries$DataResult",
                "space",
                "data",
                "logicalName",
                name));
    access.put("query", "aspace:cap/data-query");
    access.put("parameters", "");
    access.put("required", "");
    access.putAll(access());
    return List.of(
        new AssetCard(
            "aspace://" + group.value() + "/asset/" + name + "/peer/" + issuer.value(),
            issuer,
            group,
            now,
            Duration.ofMinutes(1),
            wireName,
            Rows.text(config, "uri", "catalog:" + name),
            description(),
            "table:" + name + ":" + Rows.text(config, "columns", ""),
            freshness.toString(),
            Map.of("maxRows", "200"),
            access));
  }

  protected Map<String, String> access() {
    return Map.of();
  }

  protected abstract String description();

  protected abstract List<Map<String, String>> execute(Map<String, String> parameters)
      throws Exception;

  public QueryResult query(String asset, Map<String, String> parameters) {
    if (!wireName.equals(asset)) return QueryResult.failed("Unknown asset");
    try {
      return QueryResult.of(
          Rows.copy(
              execute(
                  ai.badmonkey.agentspaces.cards.AssetCalls.decode(access(), parameters)
                      .strings())));
    } catch (Exception e) {
      return QueryResult.failed(
          e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
    }
  }
}
