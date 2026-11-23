/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards.assets;

import ai.badmonkey.examples.cards.Rows;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;

/** JSON scalar columns; null/missing fields are omitted, never silently stringified objects. */
final class JsonRows {
  static List<Map<String, String>> decode(JsonNode root, Map<String, ?> config) {
    String pointer = Rows.text(config, "pointer", "");
    if (!pointer.isEmpty()) root = root.at(pointer);
    if (root == null || root.isMissingNode())
      throw new IllegalArgumentException("JSON pointer did not resolve");
    List<JsonNode> records = new ArrayList<>();
    if (root.isArray()) root.forEach(records::add);
    else records.add(root);
    if (records.size() > 200) throw new IllegalArgumentException("JSON exceeds 200 rows");
    List<Map<String, String>> rows = new ArrayList<>();
    for (JsonNode record : records) {
      if (!record.isObject()) throw new IllegalArgumentException("JSON records must be objects");
      Map<String, String> row = new LinkedHashMap<>();
      if (config.get("fields") instanceof Map<?, ?> fields) {
        fields.forEach((k, v) -> put(row, k.toString(), record.at(v.toString())));
      } else record.fields().forEachRemaining(field -> put(row, field.getKey(), field.getValue()));
      rows.add(row);
    }
    return Rows.copy(rows);
  }

  private static void put(Map<String, String> row, String key, JsonNode value) {
    if (value == null || value.isNull() || value.isMissingNode()) return;
    if (value.isContainerNode())
      throw new IllegalArgumentException(
          "Configure fields JSON pointers for nested column: " + key);
    row.put(key, value.asText());
  }
}
