/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards.assets;

import ai.badmonkey.examples.cards.Rows;
import java.nio.file.*;
import java.util.*;

public final class JsonFileAsset extends TableAsset {
  private final Path root;

  public JsonFileAsset(Map<String, ?> config) throws java.io.IOException {
    super(config, List::of);
    if (!config.containsKey("root")) throw new IllegalArgumentException("Configure JSON root");
    root = Path.of(config.get("root").toString()).toRealPath();
  }

  protected String description() {
    return "Bounded local JSON/JSONL records with optional JSON-pointer field mapping";
  }

  protected Map<String, String> access() {
    return Map.of(
        "parameters", "path", "required", Rows.text(config, "path", "").isBlank() ? "path" : "");
  }

  protected List<Map<String, String>> execute(Map<String, String> p) throws Exception {
    Rows.parameters(p, "path");
    String path = p.getOrDefault("path", Rows.text(config, "path", ""));
    if (path.isBlank() || Path.of(path).isAbsolute())
      throw new IllegalArgumentException("A relative path is required");
    Path file = root.resolve(path).toRealPath();
    if (!file.startsWith(root) || !Files.isRegularFile(file))
      throw new IllegalArgumentException("Path escapes JSON root");
    if (Files.size(file) > 4 * 1024 * 1024)
      throw new IllegalArgumentException("JSON exceeds 4 MiB");
    String text;
    try (var stream = Files.newInputStream(file)) {
      byte[] bytes = stream.readNBytes(4 * 1024 * 1024 + 1);
      if (bytes.length > 4 * 1024 * 1024) throw new IllegalArgumentException("JSON exceeds 4 MiB");
      text =
          java.nio.charset.StandardCharsets.UTF_8
              .newDecoder()
              .decode(java.nio.ByteBuffer.wrap(bytes))
              .toString()
              .replaceFirst("^\\uFEFF", "");
    }
    String format =
        Rows.text(
            config,
            "format",
            path.endsWith(".jsonl") || path.endsWith(".ndjson") ? "jsonl" : "json");
    if (format.equals("json")) return JsonRows.decode(Rows.JSON.readTree(text), config);
    if (!format.equals("jsonl")) throw new IllegalArgumentException("format must be json or jsonl");
    List<Map<String, String>> rows = new ArrayList<>();
    int lineNumber = 0;
    for (String line : text.lines().toList()) {
      lineNumber++;
      if (line.isBlank()) continue;
      try {
        rows.addAll(JsonRows.decode(Rows.JSON.readTree(line), config));
      } catch (Exception e) {
        throw new IllegalArgumentException("JSONL line " + lineNumber + ": " + e.getMessage());
      }
      if (rows.size() > 200) throw new IllegalArgumentException("JSONL exceeds 200 rows");
    }
    return rows;
  }
}
