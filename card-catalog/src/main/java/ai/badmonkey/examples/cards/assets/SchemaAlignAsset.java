/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards.assets;

import ai.badmonkey.examples.cards.Rows;
import java.util.*;
import java.util.function.Supplier;

/** Header alignment only; never fuzzy matching of row identities. */
public final class SchemaAlignAsset extends TableAsset {
  private final List<String> targets;
  private final double threshold;

  public SchemaAlignAsset(Map<String, ?> config, Supplier<List<Map<String, String>>> input) {
    super(config, input);
    Object t = config.get("targetColumns");
    if (!(t instanceof List<?> list) || list.isEmpty() || list.size() > 64)
      throw new IllegalArgumentException("targetColumns must contain 1–64 names");
    targets = list.stream().map(Object::toString).toList();
    if (targets.stream().anyMatch(column -> column.isBlank() || column.length() > 128))
      throw new IllegalArgumentException("Target columns need 1–128 characters");
    if (new HashSet<>(targets).size() != targets.size())
      throw new IllegalArgumentException("Duplicate target columns");
    threshold = Rows.number(Rows.text(config, "threshold", "0.8"));
    if (threshold < 0 || threshold > 1) throw new IllegalArgumentException("threshold must be 0–1");
  }

  protected String description() {
    return "Align column headers by normalized edit similarity; refuse ambiguous or duplicate"
        + " mappings";
  }

  protected List<Map<String, String>> execute(Map<String, String> p) {
    Rows.parameters(p);
    List<Map<String, String>> rows = input.get();
    Set<String> names = new LinkedHashSet<>();
    rows.forEach(r -> names.addAll(r.keySet()));
    Map<String, String> mapping = new LinkedHashMap<>();
    Set<String> used = new HashSet<>();
    for (String source : names) {
      double best = -1;
      String match = null;
      boolean tie = false;
      for (String target : targets) {
        double score = similarity(source, target);
        if (score > best) {
          best = score;
          match = target;
          tie = false;
        } else if (score == best) tie = true;
      }
      if (best < threshold || tie || !used.add(match))
        throw new IllegalArgumentException("Ambiguous or unmatched header: " + source);
      mapping.put(source, match);
    }
    return rows.stream()
        .map(
            row -> {
              Map<String, String> aligned = new LinkedHashMap<>();
              mapping.forEach(
                  (from, to) -> {
                    if (row.containsKey(from)) aligned.put(to, row.get(from));
                  });
              return aligned;
            })
        .toList();
  }

  static double similarity(String a, String b) {
    a = a.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    b = b.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    int[] previous = new int[b.length() + 1];
    for (int j = 0; j < previous.length; j++) previous[j] = j;
    for (int i = 1; i <= a.length(); i++) {
      int[] next = new int[b.length() + 1];
      next[0] = i;
      for (int j = 1; j < next.length; j++)
        next[j] =
            Math.min(
                Math.min(next[j - 1] + 1, previous[j] + 1),
                previous[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
      previous = next;
    }
    int length = Math.max(a.length(), b.length());
    return length == 0 ? 1 : 1 - previous[b.length()] / (double) length;
  }
}
