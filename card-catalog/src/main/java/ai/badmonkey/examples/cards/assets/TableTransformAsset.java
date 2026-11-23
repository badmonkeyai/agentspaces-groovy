/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards.assets;

import ai.badmonkey.examples.cards.Rows;
import java.util.*;
import java.util.function.Supplier;

public final class TableTransformAsset extends TableAsset {
  public TableTransformAsset(Map<String, ?> config, Supplier<List<Map<String, String>>> input) {
    super(config, input);
  }

  protected String description() {
    return "Bounded table projection, equality filtering, and grouped numeric sums";
  }

  protected Map<String, String> access() {
    return Map.of("parameters", "operation,columns,field,value,groupBy");
  }

  protected List<Map<String, String>> execute(Map<String, String> p) {
    Rows.parameters(p, "operation", "columns", "field", "value", "groupBy");
    List<Map<String, String>> rows = input.get();
    return switch (p.getOrDefault("operation", "project")) {
      case "project" -> {
        String columns = p.getOrDefault("columns", "");
        if (columns.isBlank()) yield rows;
        List<String> fields = Arrays.asList(columns.split(","));
        yield rows.stream()
            .map(
                row -> {
                  Map<String, String> out = new LinkedHashMap<>();
                  for (String f : fields) {
                    if (!row.containsKey(f))
                      throw new IllegalArgumentException("Unknown column: " + f);
                    out.put(f, row.get(f));
                  }
                  return out;
                })
            .toList();
      }
      case "filter" -> {
        String field = Objects.requireNonNull(p.get("field"), "field required");
        String value = Objects.requireNonNull(p.get("value"), "value required");
        if (rows.stream().anyMatch(r -> !r.containsKey(field)))
          throw new IllegalArgumentException("Unknown field");
        yield rows.stream().filter(r -> value.equals(r.get(field))).toList();
      }
      case "sum" -> {
        String field = Objects.requireNonNull(p.get("field"), "field required"),
            group = p.getOrDefault("groupBy", "");
        Map<String, Double> sums = new TreeMap<>();
        for (var row : rows) {
          String key =
              group.isEmpty()
                  ? "all"
                  : Objects.requireNonNull(row.get(group), "Unknown grouping column");
          sums.merge(key, Rows.number(row.get(field)), Double::sum);
        }
        yield sums.entrySet().stream()
            .map(e -> Map.of("group", e.getKey(), "sum", Double.toString(e.getValue())))
            .toList();
      }
      default -> throw new IllegalArgumentException("operation must be project, filter, or sum");
    };
  }
}
