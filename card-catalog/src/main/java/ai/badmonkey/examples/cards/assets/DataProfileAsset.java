/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards.assets;

import ai.badmonkey.examples.cards.Rows;
import java.util.*;
import java.util.function.Supplier;

public final class DataProfileAsset extends TableAsset {
  public DataProfileAsset(Map<String, ?> config, Supplier<List<Map<String, String>>> input) {
    super(config, input);
  }

  protected String description() {
    return "Per-column count, missing, distinct, and numeric range/mean over bounded rows";
  }

  protected List<Map<String, String>> execute(Map<String, String> p) {
    Rows.parameters(p);
    var rows = input.get();
    Set<String> columns = new TreeSet<>();
    rows.forEach(r -> columns.addAll(r.keySet()));
    List<Map<String, String>> result = new ArrayList<>();
    for (String column : columns) {
      List<String> values =
          rows.stream().map(r -> r.get(column)).filter(v -> v != null && !v.isBlank()).toList();
      Map<String, String> profile = new LinkedHashMap<>();
      profile.put("column", column);
      profile.put("rows", String.valueOf(rows.size()));
      profile.put("missing", String.valueOf(rows.size() - values.size()));
      profile.put("distinct", String.valueOf(new HashSet<>(values).size()));
      try {
        double[] numbers = values.stream().mapToDouble(Rows::number).toArray();
        if (numbers.length > 0) {
          profile.put("type", "numeric");
          profile.put("min", Double.toString(Arrays.stream(numbers).min().orElseThrow()));
          profile.put("max", Double.toString(Arrays.stream(numbers).max().orElseThrow()));
          profile.put("mean", Double.toString(Arrays.stream(numbers).average().orElseThrow()));
        } else profile.put("type", "empty");
      } catch (IllegalArgumentException e) {
        profile.put("type", "text");
      }
      result.add(profile);
    }
    return result;
  }
}
