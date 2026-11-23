/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards.assets;

import ai.badmonkey.examples.cards.Rows;
import java.util.*;
import java.util.function.Supplier;

/** Candidate linkage only. No implicit identity merge or mutation. */
public final class RecordMatchingAsset extends TableAsset {
  private final Supplier<List<Map<String, String>>> right;
  private final String leftId, rightId, leftText, rightText, block;
  private final double threshold;

  public RecordMatchingAsset(
      Map<String, ?> config,
      Supplier<List<Map<String, String>>> left,
      Supplier<List<Map<String, String>>> right) {
    super(config, left);
    this.right = right;
    leftId = Rows.text(config, "leftId", "id");
    rightId = Rows.text(config, "rightId", leftId);
    leftText = Rows.text(config, "leftText", "name");
    rightText = Rows.text(config, "rightText", leftText);
    block = Rows.text(config, "blockBy", "");
    threshold = Rows.number(Rows.text(config, "threshold", "0.8"));
    if (threshold < 0 || threshold > 1) throw new IllegalArgumentException("threshold must be 0–1");
  }

  protected String description() {
    return "Candidate record pairs scored by normalized edit similarity with explicit blocking and"
        + " threshold; scores are not probabilities or identity claims";
  }

  protected List<Map<String, String>> execute(Map<String, String> p) {
    Rows.parameters(p);
    var left = input.get();
    var reference = right.get();
    validateIds(left, leftId);
    validateIds(reference, rightId);
    if (block.isEmpty() && (long) left.size() * reference.size() > 2000)
      throw new IllegalArgumentException("Configure blockBy to reduce candidate comparisons");
    int comparisons = 0;
    List<Map<String, String>> pairs = new ArrayList<>();
    for (var a : left) {
      String text = Objects.requireNonNull(a.get(leftText), "Missing match text");
      if (!text.matches("(?s).*\\p{L}.*|(?s).*\\p{N}.*") || text.length() > 256)
        throw new IllegalArgumentException(
            "Match text must contain letters or digits and at most 256 characters");
      for (var b : reference) {
        if (!block.isEmpty()
            && !Objects.requireNonNull(a.get(block), "Missing blocking column")
                .equals(Objects.requireNonNull(b.get(block), "Missing blocking column"))) continue;
        if (++comparisons > 2000)
          throw new IllegalArgumentException(
              "More than 2000 candidate comparisons; tighten blocking");
        String other = Objects.requireNonNull(b.get(rightText), "Missing reference text");
        if (!other.matches("(?s).*\\p{L}.*|(?s).*\\p{N}.*") || other.length() > 256)
          throw new IllegalArgumentException(
              "Match text must contain letters or digits and at most 256 characters");
        double score = SchemaAlignAsset.similarity(text, other);
        if (score >= threshold) {
          if (pairs.size() >= 200)
            throw new IllegalArgumentException(
                "More than 200 candidate pairs; tighten blocking/threshold");
          pairs.add(
              Map.of(
                  "leftId",
                  a.get(leftId),
                  "rightId",
                  b.get(rightId),
                  "score",
                  Double.toString(score),
                  "scorer",
                  "normalized-edit-v1"));
        }
      }
    }
    pairs.sort(
        Comparator.<Map<String, String>>comparingDouble(r -> Double.parseDouble(r.get("score")))
            .reversed()
            .thenComparing(r -> r.get("leftId"))
            .thenComparing(r -> r.get("rightId")));
    return pairs;
  }

  private static void validateIds(List<Map<String, String>> rows, String field) {
    Set<String> ids = new HashSet<>();
    for (var row : rows) {
      String id = row.get(field);
      if (id == null || id.isBlank() || !ids.add(id))
        throw new IllegalArgumentException("Missing or duplicate record id");
    }
  }
}
