/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards.assets;

import ai.badmonkey.examples.cards.Rows;
import java.util.*;
import java.util.function.Supplier;

public final class RollingFeaturesAsset extends TableAsset {
  private final String groupField, timeField, valueField, timeType;
  private final int window;

  public RollingFeaturesAsset(Map<String, ?> config, Supplier<List<Map<String, String>>> input) {
    super(config, input);
    groupField = Rows.text(config, "groupBy", "");
    timeField = Rows.text(config, "time", "");
    valueField = Rows.text(config, "value", "");
    timeType = Rows.text(config, "timeType", "number");
    window = Integer.parseInt(Rows.text(config, "window", "3"));
    if (timeField.isBlank()
        || valueField.isBlank()
        || window < 2
        || window > 100
        || !Set.of("number", "instant").contains(timeType))
      throw new IllegalArgumentException(
          "Configure time/value, window 2–100 and number/instant timeType");
  }

  protected String description() {
    return "Ordered trailing windows including current row: lag, mean, population stddev, and"
        + " one-step return; no future rows";
  }

  private int compare(Map<String, String> a, Map<String, String> b) {
    String left = Objects.requireNonNull(a.get(timeField), "Missing time"),
        right = Objects.requireNonNull(b.get(timeField), "Missing time");
    return timeType.equals("instant")
        ? java.time.Instant.parse(left).compareTo(java.time.Instant.parse(right))
        : Double.compare(Rows.number(left), Rows.number(right));
  }

  protected List<Map<String, String>> execute(Map<String, String> p) {
    Rows.parameters(p);
    Map<String, List<Map<String, String>>> groups = new TreeMap<>();
    for (var row : input.get()) {
      String group =
          groupField.isEmpty()
              ? "all"
              : Objects.requireNonNull(row.get(groupField), "Missing group");
      groups.computeIfAbsent(group, k -> new ArrayList<>()).add(row);
    }
    List<Map<String, String>> out = new ArrayList<>();
    for (var rows : groups.values()) {
      rows.sort(this::compare);
      for (int i = 0; i < rows.size(); i++) {
        if (i > 0 && compare(rows.get(i), rows.get(i - 1)) == 0)
          throw new IllegalArgumentException("Duplicate time in a group");
        var row = rows.get(i);
        for (String reserved :
            List.of("_lag", "_rollingMean", "_rollingStddev", "_return", "_windowCount"))
          if (row.containsKey(reserved))
            throw new IllegalArgumentException("Reserved rolling column");
        double current = Rows.number(row.get(valueField));
        double[] values = new double[i - Math.max(0, i - window + 1) + 1];
        for (int j = 0; j < values.length; j++)
          values[j] = Rows.number(rows.get(i - values.length + 1 + j).get(valueField));
        double mean = Arrays.stream(values).average().orElseThrow(),
            variance = Arrays.stream(values).map(v -> (v - mean) * (v - mean)).average().orElse(0);
        if (!Double.isFinite(mean) || !Double.isFinite(variance))
          throw new IllegalArgumentException("Rolling numeric overflow");
        Map<String, String> result = new LinkedHashMap<>(row);
        result.put("_rollingMean", Double.toString(mean));
        result.put("_rollingStddev", Double.toString(Math.sqrt(variance)));
        result.put("_windowCount", String.valueOf(values.length));
        if (i > 0) {
          double previous = Rows.number(rows.get(i - 1).get(valueField));
          result.put("_lag", Double.toString(previous));
          if (previous != 0) {
            double change = current / previous - 1;
            if (!Double.isFinite(change)) throw new IllegalArgumentException("Return overflow");
            result.put("_return", Double.toString(change));
          }
        }
        out.add(result);
      }
    }
    return out;
  }
}
