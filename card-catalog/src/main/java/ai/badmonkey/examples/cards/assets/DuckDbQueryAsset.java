/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards.assets;

import ai.badmonkey.examples.cards.Rows;
import java.sql.*;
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
          checked.put(k.toString(), sql);
        });
    queries = Map.copyOf(checked);
  }

  protected String description() {
    return "Named local SELECT templates over a bounded input table; input columns are strings, use"
        + " explicit CAST for numeric analysis";
  }

  protected Map<String, String> access() {
    return Map.of("parameters", "query");
  }

  protected List<Map<String, String>> execute(Map<String, String> p) throws Exception {
    Rows.parameters(p, "query");
    String sql = queries.get(p.getOrDefault("query", queries.keySet().iterator().next()));
    if (sql == null) throw new IllegalArgumentException("Unknown query template");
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
      try (Statement query = db.createStatement()) {
        query.setQueryTimeout(3);
        try (ResultSet result = query.executeQuery(sql)) {
          List<Map<String, String>> out = new ArrayList<>();
          while (result.next()) {
            if (out.size() >= 200) throw new IllegalArgumentException("Query exceeds 200 rows");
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
