/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards.assets;

import ai.badmonkey.agentspaces.api.ad.AssetCard;
import ai.badmonkey.agentspaces.common.id.*;
import java.sql.*;
import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;

/** Only constructor-owned templates run. Requesters never submit SQL. */
public final class DuckDbQueryAsset extends TableAsset {
  private final Map<String, String> queries;

  public DuckDbQueryAsset(Map<String, ?> config, Supplier<List<Map<String, String>>> input) {
    super(config, input);
    Object raw = config.get("queries");
    if (!(raw instanceof Map<?, ?> map) || map.isEmpty())
      throw new IllegalArgumentException("queries must declare named SELECT templates");
    Map<String, String> checked = new LinkedHashMap<>();
    map.forEach(
        (k, v) -> {
          String sql = v.toString();
          if (!sql.stripLeading().toLowerCase(Locale.ROOT).startsWith("select ")
              || sql.contains(";")
              || sql.toLowerCase(Locale.ROOT)
                  .matches(
                      "(?s).*\\b(read_csv|read_parquet|read_json|httpfs|attach|install|load|copy|pragma)\\b.*"))
            throw new IllegalArgumentException("Only local SELECT templates are supported");
          if (!k.toString().matches("[A-Za-z0-9._-]{1,80}"))
            throw new IllegalArgumentException("Query names must be identifiers");
          template(sql);
          checked.put(k.toString(), sql);
        });
    queries = Map.copyOf(checked);
  }

  private record Template(String sql, List<String> names) {}

  // Preserve SQL literals, identifiers and comments; only :identifier tokens become binds.
  private static Template template(String sql) {
    StringBuilder out = new StringBuilder();
    List<String> names = new ArrayList<>();
    char quote = 0;
    boolean line = false, block = false;
    for (int i = 0; i < sql.length(); i++) {
      char c = sql.charAt(i), next = i + 1 < sql.length() ? sql.charAt(i + 1) : 0;
      if (line) {
        out.append(c);
        if (c == '\n') line = false;
        continue;
      }
      if (block) {
        out.append(c);
        if (c == '*' && next == '/') {
          out.append(next);
          i++;
          block = false;
        }
        continue;
      }
      if (quote != 0) {
        out.append(c);
        if (c == quote) {
          if (next == quote) {
            out.append(next);
            i++;
          } else quote = 0;
        }
        continue;
      }
      if (c == '\'' || c == '"') {
        quote = c;
        out.append(c);
        continue;
      }
      if (c == '-' && next == '-') {
        line = true;
        out.append(c);
        continue;
      }
      if (c == '/' && next == '*') {
        block = true;
        out.append(c);
        continue;
      }
      if (c == ':' && next == ':') {
        out.append("::");
        i++;
        continue;
      }
      if (c == ':' && (Character.isLetter(next) || next == '_')) {
        int end = i + 2;
        while (end < sql.length()
            && (Character.isLetterOrDigit(sql.charAt(end)) || sql.charAt(end) == '_')) end++;
        String name = sql.substring(i + 1, end);
        if (Set.of("query", "limit").contains(name))
          throw new IllegalArgumentException("query and limit are reserved transport parameters");
        names.add(name);
        out.append('?');
        i = end - 1;
        continue;
      }
      if (c == '?')
        throw new IllegalArgumentException(
            "Use named :parameters rather than positional SQL binds");
      out.append(c);
    }
    return new Template(out.toString(), List.copyOf(names));
  }

  @Override
  public List<AssetCard> describeAssets(GroupId group, PeerId issuer, Instant now) {
    List<AssetCard> cards = new ArrayList<>(super.describeAssets(group, issuer, now));
    AssetCard base = cards.getFirst();
    queries.forEach(
        (name, sql) -> {
          Map<String, String> access = new LinkedHashMap<>(base.access());
          String required = String.join(",", new LinkedHashSet<>(template(sql).names()));
          String parameters = required.isEmpty() ? "limit" : required + ",limit";
          access.put("parameters", parameters);
          access.put("required", required);
          access.put("logicalName", this.name + "." + name);
          cards.add(
              new AssetCard(
                  base.id() + "/query/" + name,
                  issuer,
                  group,
                  now,
                  base.ttl(),
                  wireName + "/query/" + name,
                  base.uri() + "#query/" + name,
                  "Saved read: " + name,
                  "query:" + name,
                  base.freshness(),
                  base.costHints(),
                  access));
        });
    return List.copyOf(cards);
  }

  @Override
  public QueryResult query(String asset, Map<String, String> parameters) {
    if (asset.equals(wireName)) return super.query(asset, parameters);
    String prefix = wireName + "/query/";
    if (!asset.startsWith(prefix) || !queries.containsKey(asset.substring(prefix.length())))
      return QueryResult.failed("Unknown saved query");
    if (parameters.containsKey("query"))
      return QueryResult.failed("Saved queries do not accept a query selector");
    Map<String, String> args = new LinkedHashMap<>(parameters);
    args.put("query", asset.substring(prefix.length()));
    return super.query(wireName, args);
  }

  protected String description() {
    return "Named local SELECT templates over a bounded input table; input columns are strings, use"
        + " explicit CAST for numeric analysis";
  }

  protected Map<String, String> access() {
    Set<String> names = new LinkedHashSet<>(List.of("query", "limit"));
    queries.values().forEach(sql -> names.addAll(template(sql).names()));
    return Map.of("parameters", String.join(",", names));
  }

  protected List<Map<String, String>> execute(Map<String, String> p) throws Exception {
    String sql = queries.get(p.getOrDefault("query", queries.keySet().iterator().next()));
    if (sql == null) throw new IllegalArgumentException("Unknown query template");
    Template plan = template(sql);
    Set<String> allowed = new LinkedHashSet<>(plan.names());
    allowed.add("query");
    allowed.add("limit");
    int limit = 200;
    try {
      limit = Integer.parseInt(p.getOrDefault("limit", "200"));
    } catch (NumberFormatException e) {
      throw new IllegalArgumentException("limit must be 1..200");
    }
    if (limit < 1 || limit > 200) throw new IllegalArgumentException("limit must be 1..200");
    if (!allowed.containsAll(p.keySet()))
      throw new IllegalArgumentException("Unknown query parameter");
    if (!p.keySet().containsAll(plan.names()))
      throw new IllegalArgumentException("Required parameters: " + plan.names());
    var rows = input.get();
    if (rows.isEmpty()) return List.of();
    List<String> columns = new ArrayList<>(rows.get(0).keySet());
    for (String c : columns)
      if (!c.matches("[A-Za-z_][A-Za-z0-9_]{0,63}"))
        throw new IllegalArgumentException("SQL column names must be identifiers");
    try (Connection db = DriverManager.getConnection("jdbc:duckdb:")) {
      try (Statement statement = db.createStatement()) {
        statement.execute("SET enable_external_access=false");
        statement.execute("SET memory_limit='64MB'");
        statement.execute(
            "create table input ("
                + String.join(",", columns.stream().map(c -> "\"" + c + "\" varchar").toList())
                + ")");
      }
      try (PreparedStatement insert =
          db.prepareStatement(
              "insert into input values ("
                  + String.join(",", Collections.nCopies(columns.size(), "?"))
                  + ")")) {
        for (var row : rows) {
          for (int i = 0; i < columns.size(); i++) insert.setString(i + 1, row.get(columns.get(i)));
          insert.executeUpdate();
        }
      }
      try (PreparedStatement query = db.prepareStatement(plan.sql())) {
        for (int i = 0; i < plan.names().size(); i++)
          query.setString(i + 1, p.get(plan.names().get(i)));
        query.setQueryTimeout(3);
        try (ResultSet result = query.executeQuery()) {
          List<Map<String, String>> out = new ArrayList<>();
          while (out.size() < limit && result.next()) {
            Map<String, String> row = new LinkedHashMap<>();
            for (int i = 1; i <= result.getMetaData().getColumnCount(); i++) {
              String value = result.getString(i);
              if (value == null)
                throw new IllegalArgumentException("Use COALESCE to encode SQL NULL explicitly");
              row.put(result.getMetaData().getColumnLabel(i), value);
            }
            out.add(row);
          }
          return out;
        }
      }
    }
  }
}
