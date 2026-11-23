/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards.models;

import ai.badmonkey.examples.cards.Rows;
import java.util.*;

abstract class NumericModel implements CatalogModel {
  protected final String name, version;
  protected final String[] names;
  private final List<String> fields;

  protected NumericModel(Map<String, ?> config) {
    name = Rows.text(config, "name", "model");
    version = Rows.text(config, "version", "1");
    if (!(config.get("features") instanceof List<?> list) || list.isEmpty() || list.size() > 32)
      throw new IllegalArgumentException("features needs 1–32 columns");
    fields = List.copyOf(list.stream().map(Object::toString).toList());
    if (new HashSet<>(fields).size() != fields.size())
      throw new IllegalArgumentException("Duplicate feature names");
    names = fields.toArray(String[]::new);
  }

  public String name() {
    return name;
  }

  public String version() {
    return version;
  }

  public List<String> features() {
    return fields;
  }

  protected double[] values(Map<String, String> row, boolean exact) {
    if (row == null || exact && !row.keySet().equals(Set.copyOf(fields)))
      throw new IllegalArgumentException("Expected exact feature set: " + fields);
    double[] values = new double[names.length];
    for (int i = 0; i < names.length; i++) values[i] = Rows.number(row.get(names[i]));
    return values;
  }
}
