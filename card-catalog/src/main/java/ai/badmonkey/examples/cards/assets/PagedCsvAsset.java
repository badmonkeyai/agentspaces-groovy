/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards.assets;

import ai.badmonkey.examples.cards.Rows;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.apache.commons.csv.CSVFormat;

/** Bounded-memory file pages; file access stays under a configured real root. */
public final class PagedCsvAsset extends TableAsset {
  private final Path root;

  public PagedCsvAsset(Map<String, ?> config) {
    super(config, null);
    try {
      root = Path.of(Rows.text(config, "root", "")).toRealPath();
      if (!Files.isDirectory(root)) throw new IllegalArgumentException("root must be a directory");
    } catch (java.io.IOException e) {
      throw new IllegalArgumentException("root is unavailable", e);
    }
  }

  protected String description() {
    return "Paged CSV; _nextOffset=-1 on the last page. Keep source unchanged while paging.";
  }

  protected Map<String, String> access() {
    return Map.of(
        "parameters",
        "path,offset,limit,version",
        "required",
        config.containsKey("path") ? "" : "path");
  }

  protected List<Map<String, String>> execute(Map<String, String> p) throws Exception {
    Rows.parameters(p, "path", "offset", "limit", "version");
    Path relative = Path.of(p.getOrDefault("path", Rows.text(config, "path", "")));
    if (relative.isAbsolute()) throw new IllegalArgumentException("Use a root-relative path");
    Path path = root.resolve(relative).toRealPath();
    if (!path.startsWith(root) || !Files.isRegularFile(path))
      throw new IllegalArgumentException("Path escapes root");
    if (Files.size(path) > 64L * 1024 * 1024)
      throw new IllegalArgumentException("Source exceeds 64 MiB");
    String version = digest(path);
    if (p.containsKey("version") && !p.get("version").equals(version))
      throw new IllegalArgumentException("Source version changed; restart with a new cursor");
    int offset = Integer.parseInt(p.getOrDefault("offset", "0")),
        limit = Integer.parseInt(p.getOrDefault("limit", "200"));
    if (offset < 0 || offset > 1000000 || limit < 1 || limit > 200)
      throw new IllegalArgumentException("offset 0..1000000 and limit 1..200 required");
    try (var reader = Files.newBufferedReader(path, StandardCharsets.UTF_8);
        var parser =
            CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).get().parse(reader)) {
      var columns = parser.getHeaderNames();
      if (columns.size() > 61
          || new HashSet<>(columns).size() != columns.size()
          || columns.contains("_offset")
          || columns.contains("_nextOffset")
          || columns.contains("_sourceVersion"))
        throw new IllegalArgumentException("Invalid or reserved columns");
      var iterator = parser.iterator();
      for (int i = 0; i < offset && iterator.hasNext(); i++) iterator.next();
      List<Map<String, String>> out = new ArrayList<>();
      while (out.size() < limit && iterator.hasNext()) {
        var record = iterator.next();
        if (!record.isConsistent()) throw new IllegalArgumentException("Inconsistent CSV row");
        Map<String, String> row = new LinkedHashMap<>(record.toMap());
        row.put("_offset", Integer.toString(offset + out.size()));
        out.add(row);
      }
      String next = iterator.hasNext() ? Integer.toString(offset + out.size()) : "-1";
      out.forEach(
          r -> {
            r.put("_nextOffset", next);
            r.put("_sourceVersion", version);
          });
      if (!digest(path).equals(version))
        throw new IllegalStateException("Source changed during read; retry from a stable file");
      return Rows.copy(out);
    }
  }

  private static String digest(Path path) throws Exception {
    var hash = java.security.MessageDigest.getInstance("SHA-256");
    try (var in = Files.newInputStream(path)) {
      byte[] b = new byte[8192];
      for (int n; (n = in.read(b)) >= 0; ) hash.update(b, 0, n);
    }
    return HexFormat.of().formatHex(hash.digest());
  }
}
