/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards;

import static org.assertj.core.api.Assertions.*;

import ai.badmonkey.examples.cards.apps.ChartRenderApp;
import ai.badmonkey.examples.cards.assets.*;
import ai.badmonkey.examples.cards.models.TribuoClassifierModel;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CatalogAlgorithmsTest {
  @TempDir Path root;

  private List<Map<String, String>> rows() {
    return Rows.copy(
        List.of(
            Map.of("region", "East", "amount", 42),
            Map.of("region", "East", "amount", 27),
            Map.of("region", "West", "amount", 10)));
  }

  @Test
  void transformsProfilesAndSqlHaveUsefulBoundedContracts() throws Exception {
    var transform = new TableTransformAsset(Map.of("name", "transform"), this::rows);
    assertThat(
            transform
                .query(
                    "transform", Map.of("operation", "sum", "field", "amount", "groupBy", "region"))
                .rows())
        .contains(Map.of("group", "East", "sum", "69.0"));
    assertThat(
            transform
                .query(
                    "transform", Map.of("operation", "filter", "field", "region", "value", "West"))
                .rows())
        .hasSize(1);
    assertThat(
            transform
                .query("transform", Map.of("operation", "project", "columns", "amount"))
                .rows()
                .getFirst())
        .containsOnlyKeys("amount");
    assertThat(transform.query("transform", Map.of("operation", "eval")).error()).isNotBlank();
    var profile = new DataProfileAsset(Map.of("name", "profile"), this::rows);
    assertThat(profile.query("profile", Map.of()).rows())
        .anySatisfy(
            row -> {
              assertThat(row.get("column")).isEqualTo("amount");
              assertThat(row.get("mean")).isEqualTo("26.333333333333332");
            });
    var sql =
        new DuckDbQueryAsset(
            Map.of(
                "name",
                "sql",
                "queries",
                Map.of(
                    "summary",
                    "select region, sum(cast(amount as double)) as total from input group by"
                        + " region")),
            this::rows);
    assertThat(sql.query("sql", Map.of("query", "summary")).rows())
        .contains(Map.of("region", "East", "total", "69.0"));
    assertThat(sql.query("sql", Map.of("query", "missing")).error()).contains("Unknown query");
    assertThatThrownBy(
            () ->
                new DuckDbQueryAsset(
                    Map.of("queries", Map.of("bad", "select * from read_csv('/etc/passwd')")),
                    this::rows))
        .isInstanceOf(IllegalArgumentException.class);
  }

  @Test
  void savedQueriesAdvertiseTheirOwnParametersAndBindValues() {
    var sql =
        new DuckDbQueryAsset(
            Map.of(
                "name",
                "sql",
                "queries",
                Map.of(
                    "region",
                    "select * from input where region=:region and ':ignored'=':ignored'")),
            this::rows);
    var cards =
        sql.describeAssets(
            new ai.badmonkey.agentspaces.common.id.GroupId("g"),
            new ai.badmonkey.agentspaces.common.id.PeerId("p"),
            java.time.Instant.EPOCH);
    var saved =
        cards.stream().filter(c -> c.shape().equals("query:region")).findFirst().orElseThrow();
    assertThat(saved.access())
        .containsEntry("query", "aspace:cap/data-query")
        .containsEntry("parameters", "region,limit")
        .containsEntry("required", "region");
    assertThat(sql.query(saved.asset(), Map.of("region", "East")).rows()).hasSize(2);
    assertThat(sql.query(saved.asset(), Map.of("region", "East", "limit", "1")).rows()).hasSize(1);
    for (String limit : List.of("0", "201", "no", "-1"))
      assertThat(sql.query(saved.asset(), Map.of("region", "East", "limit", limit)).error())
          .contains("1..200");
    assertThat(sql.query(saved.asset(), Map.of("region", "East' OR '1'='1")).rows()).isEmpty();
    assertThat(sql.query(saved.asset(), Map.of()).error()).contains("Required");
    assertThat(sql.query(saved.asset(), Map.of("region", "East", "unknown", "x")).error())
        .contains("Unknown");
  }

  @Test
  void csvHandlesQuotedRowsAndRefusesEscapesAndMalformedRows() throws Exception {
    Files.writeString(
        root.resolve("orders.csv"),
        "\uFEFFid,note,amount\n1,\"quoted, value\",42\n2,\"two\nlines\",7\n");
    var csv = new CsvAsset(Map.of("name", "csv", "root", root.toString()), null);
    assertThat(csv.query("csv", Map.of("path", "orders.csv")).rows())
        .hasSize(2)
        .first()
        .satisfies(row -> assertThat(row).containsEntry("note", "quoted, value"));
    assertThat(csv.query("csv", Map.of("path", "../secret.csv")).error()).isNotBlank();
    assertThat(csv.query("csv", Map.of("path", root.resolve("orders.csv").toString())).error())
        .contains("relative");
    Files.writeString(root.resolve("broken.csv"), "id,value\n1,2,3\n");
    assertThat(csv.query("csv", Map.of("path", "broken.csv")).error()).contains("Inconsistent");
    Path outside = Files.createTempFile("catalog-outside-", ".csv");
    try {
      Files.writeString(outside, "id\n1\n");
      Files.createSymbolicLink(root.resolve("link.csv"), outside);
      assertThat(csv.query("csv", Map.of("path", "link.csv")).error()).contains("escapes");
    } finally {
      Files.deleteIfExists(outside);
    }
  }

  @Test
  void alignmentRefusesAmbiguousHeadersAndDoesNotMatchRowIdentities() {
    var align =
        new SchemaAlignAsset(
            Map.of("name", "align", "targetColumns", List.of("shipment_id", "amount")),
            () -> Rows.copy(List.of(Map.of("shipmnt_id", "S1", "amount", 42))));
    assertThat(align.query("align", Map.of()).rows())
        .contains(Map.of("shipment_id", "S1", "amount", "42"));
    var ambiguous =
        new SchemaAlignAsset(
            Map.of("name", "ambiguous", "targetColumns", List.of("amount", "Amount")),
            () -> Rows.copy(List.of(Map.of("amount", 1))));
    assertThat(ambiguous.query("ambiguous", Map.of()).error()).contains("Ambiguous");
  }

  @Test
  void classifierAndChartRunHeadlesslyAndKeepTheirContracts() throws Exception {
    List<Map<String, Object>> training = new ArrayList<>();
    for (int i = 0; i < 24; i++)
      training.add(Map.of("x", i % 6, "label", i % 6 < 3 ? "LOW" : "HIGH"));
    var model =
        new TribuoClassifierModel(
            Map.of("name", "classifier", "features", List.of("x")), Rows.copy(training));
    assertThat(
            model
                .predict(
                    new TribuoClassifierModel.PredictionRequest(
                        "r", "classifier", Map.of("x", "5")))
                .label())
        .isEqualTo("HIGH");
    assertThat(model.evaluations).containsEntry("holdoutRows", "6");
    assertThatThrownBy(
            () ->
                model.predict(
                    new TribuoClassifierModel.PredictionRequest(
                        "r", "classifier", Map.of("x", "NaN"))))
        .isInstanceOf(IllegalArgumentException.class);
    assertThatThrownBy(
            () ->
                new TribuoClassifierModel(
                    Map.of("features", List.of("label")), Rows.copy(training)))
        .isInstanceOf(IllegalArgumentException.class);
    try (var app =
        new ChartRenderApp(Map.of("name", "chart", "x", "region", "y", "amount"), this::rows)) {
      assertThat(javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(app.png())).getWidth())
          .isEqualTo(760);
      app.start();
      assertThat(
              new String(
                  java.net.URI.create(app.url).toURL().openStream().readAllBytes(),
                  java.nio.charset.StandardCharsets.UTF_8))
          .contains("chart.png");
    }
  }
}
