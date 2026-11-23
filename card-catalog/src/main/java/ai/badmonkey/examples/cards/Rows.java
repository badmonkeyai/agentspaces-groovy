/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;

public final class Rows {
  public static final int MAX_ROWS = 200, MAX_COLUMNS = 64;
  public static final ObjectMapper JSON = new ObjectMapper();

  private Rows() {}

  public static List<Map<String, String>> copy(Object raw) {
    if (!(raw instanceof List<?> list) || list.size() > MAX_ROWS)
      throw new IllegalArgumentException("rows must contain at most 200 objects");
    List<Map<String, String>> result = new ArrayList<>();
    for (Object value : list) {
      if (!(value instanceof Map<?, ?> map) || map.size() > MAX_COLUMNS)
        throw new IllegalArgumentException("row must be an object with at most 64 columns");
      Map<String, String> row = new LinkedHashMap<>();
      map.forEach(
          (k, v) -> {
            if (!(k instanceof String)
                || ((String) k).isBlank()
                || ((String) k).length() > 128
                || v == null
                || !(v instanceof String || v instanceof Number || v instanceof Boolean))
              throw new IllegalArgumentException(
                  "columns require string keys and non-null scalar values");
            row.put((String) k, v.toString());
          });
      result.add(Collections.unmodifiableMap(row));
    }
    try {
      if (JSON.writeValueAsBytes(result).length > 2 * 1024 * 1024)
        throw new IllegalArgumentException("rows exceed 2 MiB");
    } catch (java.io.IOException e) {
      throw new IllegalArgumentException(e);
    }
    return List.copyOf(result);
  }

  public static String text(Map<String, ?> config, String key, String fallback) {
    Object value = config.get(key);
    return value == null ? fallback : value.toString();
  }

  public static void parameters(Map<String, String> params, String... names) {
    Set<String> allowed = Set.of(names);
    if (!allowed.containsAll(params.keySet()))
      throw new IllegalArgumentException("Expected parameters: " + allowed);
  }

  public static double number(String value) {
    if (value == null || value.isBlank())
      throw new IllegalArgumentException("Expected finite number");
    double n = Double.parseDouble(value);
    if (!Double.isFinite(n)) throw new IllegalArgumentException("Expected finite number");
    return n;
  }

  public static String escape(Object value) {
    return String.valueOf(value)
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;");
  }
}
