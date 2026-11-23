/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards.assets;

import ai.badmonkey.examples.cards.Rows;
import java.util.*;
import java.util.function.Supplier;

public final class LookupJoinAsset extends TableAsset {
  private final Supplier<List<Map<String, String>>> right;
  private final String leftKey, rightKey, prefix, kind;

  public LookupJoinAsset(
      Map<String, ?> config,
      Supplier<List<Map<String, String>>> left,
      Supplier<List<Map<String, String>>> right) {
    super(config, left);
    this.right = right;
    leftKey = Rows.text(config, "leftKey", "");
    rightKey = Rows.text(config, "rightKey", leftKey);
    prefix = Rows.text(config, "rightPrefix", "right_");
    kind = Rows.text(config, "join", "left");
    if (leftKey.isBlank() || !Set.of("left", "inner").contains(kind))
      throw new IllegalArgumentException("Configure leftKey and left/inner join");
  }

  protected String description() {
    return "Exact-key left/inner lookup join; duplicate reference keys and output collisions fail";
  }

  protected List<Map<String, String>> execute(Map<String, String> p) {
    Rows.parameters(p);
    Map<String, Map<String, String>> index = new HashMap<>();
    for (var row : right.get()) {
      String key = row.get(rightKey);
      if (key == null || key.isBlank()) throw new IllegalArgumentException("Missing reference key");
      if (index.put(key, row) != null)
        throw new IllegalArgumentException("Duplicate reference key: " + key);
    }
    List<Map<String, String>> out = new ArrayList<>();
    for (var left : input.get()) {
      String key = left.get(leftKey);
      if (key == null || key.isBlank()) throw new IllegalArgumentException("Missing left key");
      var match = index.get(key);
      if (match == null && kind.equals("inner")) continue;
      Map<String, String> result = new LinkedHashMap<>(left);
      if (result.containsKey("_matched"))
        throw new IllegalArgumentException("Reserved _matched column");
      result.put("_matched", String.valueOf(match != null));
      if (match != null)
        match.forEach(
            (k, v) -> {
              if (result.putIfAbsent(prefix + k, v) != null)
                throw new IllegalArgumentException("Output column collision: " + prefix + k);
            });
      out.add(result);
    }
    return out;
  }
}
