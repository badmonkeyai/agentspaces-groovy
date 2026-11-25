/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards.assets;

import ai.badmonkey.agentspaces.api.space.*;
import ai.badmonkey.agentspaces.connect.AssetInvocations;
import ai.badmonkey.examples.cards.Rows;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Duration;
import java.util.*;
import org.apache.commons.csv.*;

public final class CsvAsset extends TableAsset {
  private final Path root;
  private final Space output;
  private final String configuredPath;
  private final ai.badmonkey.agentspaces.common.id.PeerId owner;

  public CsvAsset(Map<String, ?> config, Space output) throws java.io.IOException {
    this(config, output, null);
  }

  public CsvAsset(
      Map<String, ?> config, Space output, ai.badmonkey.agentspaces.common.id.PeerId owner)
      throws java.io.IOException {
    super(config, List::of);
    if (!config.containsKey("root") || config.get("root").toString().isBlank())
      throw new IllegalArgumentException("Configure an explicit CSV root");
    if (Rows.text(config, "delimiter", ",").length() != 1)
      throw new IllegalArgumentException("delimiter must be one character");
    root = Path.of(Rows.text(config, "root", ".")).toRealPath();
    this.output = output;
    this.owner = owner;
    configuredPath = Rows.text(config, "path", "");
  }

  protected String description() {
    return "Read a bounded UTF-8 CSV under a configured root; ingest explicitly copies its"
        + " correlated result to the configured output space";
  }

  protected Map<String, String> access() {
    Map<String, String> a =
        new LinkedHashMap<>(
            Map.of(
                "mode",
                output == null ? "read-only" : "read-invoke",
                "parameters",
                "path",
                "input-schema",
                "{\"type\":\"object\",\"properties\":{\"path\":{\"type\":\"string\"}},\"additionalProperties\":false}"));
    a.put("required", configuredPath.isBlank() ? "path" : "");
    if (output != null) {
      a.put("invoke", "aspace:cap/asset-invoke");
      a.put("invoke-ops", "ingest");
      a.put("effects.ingest", "writes");
      a.put("outputSpace", Rows.text(config, "outputSpace", ""));
    }
    return a;
  }

  protected List<Map<String, String>> execute(Map<String, String> p) throws Exception {
    Rows.parameters(p, "path");
    String path = p.getOrDefault("path", configuredPath);
    if (path.isBlank()) throw new IllegalArgumentException("path is required");
    Path relative = Path.of(path);
    if (relative.isAbsolute()) throw new IllegalArgumentException("path must be relative");
    Path file = root.resolve(relative).toRealPath();
    if (!file.startsWith(root) || !Files.isRegularFile(file))
      throw new IllegalArgumentException("path escapes the configured root");
    if (Files.size(file) > 4 * 1024 * 1024) throw new IllegalArgumentException("CSV exceeds 4 MiB");
    String text = Files.readString(file, StandardCharsets.UTF_8);
    if (text.startsWith("\uFEFF")) text = text.substring(1);
    List<Map<String, String>> rows = new ArrayList<>();
    char delimiter = Rows.text(config, "delimiter", ",").charAt(0);
    try (CSVParser parser =
        CSVFormat.DEFAULT
            .builder()
            .setDelimiter(delimiter)
            .setHeader()
            .setSkipHeaderRecord(true)
            .setAllowDuplicateHeaderNames(false)
            .get()
            .parse(new java.io.StringReader(text))) {
      if (parser.getHeaderMap().isEmpty() || parser.getHeaderMap().size() > 64)
        throw new IllegalArgumentException("CSV needs 1–64 named columns");
      for (CSVRecord record : parser) {
        if (!record.isConsistent())
          throw new IllegalArgumentException("Inconsistent row " + record.getRecordNumber());
        if (rows.size() >= 200) throw new IllegalArgumentException("CSV exceeds 200 rows");
        rows.add(record.toMap());
      }
    }
    return rows;
  }

  @Override
  public InvokeResult invoke(
      String asset,
      String operation,
      Map<String, String> parameters,
      String id,
      ai.badmonkey.agentspaces.common.id.PeerId requester) {
    if (!wireName.equals(asset) || !"ingest".equals(operation) || output == null)
      return InvokeResult.failed(
          "unknown-operation", "catalog", "ingest requires a configured outputSpace");
    try {
      parameters = ai.badmonkey.agentspaces.cards.AssetCalls.decode(access(), parameters).strings();
      // A retry reuses the result already projected into the destination, including after connector
      // restart.
      var prior =
          output
              .readAllIssued(
                  Template.of(AssetInvocations.AssetInvocationResult.class)
                      .where("invocationId", Matchers.eq(id)),
                  200)
              .stream()
              .filter(
                  r ->
                      owner != null
                          && r.issuer().peer().equals(owner)
                          && r.entry().asset().equals(wireName))
              .findFirst();
      if (prior.isPresent()) return InvokeResult.of(prior.get().entry().result());
      var rows = Rows.copy(execute(parameters));
      String encoded = Rows.JSON.writeValueAsString(rows);
      if (encoded.getBytes(StandardCharsets.UTF_8).length > 32768)
        throw new IllegalArgumentException(
            "Ingest projection exceeds 32 KiB; use DataQuery for larger tables");
      Map<String, String> result =
          Map.of(
              "asset",
              wireName,
              "rows",
              String.valueOf(rows.size()),
              "rowsJson",
              encoded,
              "outputSpace",
              Rows.text(config, "outputSpace", ""));
      var invocation =
          new AssetInvocations.AssetInvocation(
              AssetInvocations.VERSION, wireName, "ingest", parameters, id);
      output.write(
          AssetInvocations.AssetInvocationResult.of(invocation, InvokeResult.of(result)),
          Lease.of(Duration.ofMinutes(10)));
      return InvokeResult.of(result);
    } catch (Exception e) {
      return InvokeResult.failed(
          "bad-params",
          "catalog",
          e.getMessage() == null ? "CSV ingestion failed" : e.getMessage());
    }
  }
}
