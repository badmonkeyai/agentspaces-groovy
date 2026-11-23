/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards;

import static org.assertj.core.api.Assertions.*;

import ai.badmonkey.examples.cards.assets.*;
import ai.badmonkey.examples.cards.models.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NextCatalogAlgorithmsTest {
  @TempDir Path root;

  @Test
  void jsonValidationAndLookupPreserveMissingAndUnmatchedRows() throws Exception {
    Files.writeString(
        root.resolve("records.jsonl"),
        "{\"id\":\"1\",\"amount\":42,\"when\":\"2026-01-01\"}\n"
            + "{\"id\":\"2\",\"amount\":-1,\"when\":\"bad-date\"}\n"
            + "{\"id\":\"3\",\"amount\":null}\n");
    var json =
        new JsonFileAsset(Map.of("name", "json", "root", root.toString(), "path", "records.jsonl"));
    var rows = json.query("json", Map.of());
    assertThat(rows.error()).isNull();
    assertThat(rows.rows()).hasSize(3);
    assertThat(rows.rows().get(2)).doesNotContainKey("amount");
    assertThat(json.query("json", Map.of("path", "../outside.json")).error()).isNotBlank();
    Files.writeString(
        root.resolve("nested.json"), "{\"items\":[{\"nested\":{\"id\":1},\"name\":\"demo\"}]}");
    var mapped =
        new JsonFileAsset(
            Map.of(
                "name",
                "mapped",
                "root",
                root.toString(),
                "path",
                "nested.json",
                "pointer",
                "/items",
                "fields",
                Map.of("id", "/nested/id", "name", "/name")));
    assertThat(mapped.query("mapped", Map.of()).rows()).contains(Map.of("id", "1", "name", "demo"));
    var validation =
        new DataValidationAsset(
            Map.of(
                "name",
                "validation",
                "rules",
                Map.of(
                    "amount",
                    Map.of("type", "number", "required", true, "min", 0),
                    "when",
                    Map.of("type", "date", "required", true))),
            rows::rows);
    assertThat(validation.query("validation", Map.of("view", "valid")).rows()).hasSize(1);
    assertThat(validation.query("validation", Map.of("view", "invalid")).rows())
        .hasSize(2)
        .allSatisfy(row -> assertThat(row.get("_valid")).isEqualTo("false"));
    assertThatThrownBy(
            () ->
                new DataValidationAsset(
                    Map.of("rules", Map.of("amount", Map.of("type", "unknown"))), rows::rows))
        .isInstanceOf(IllegalArgumentException.class);
    var join =
        new LookupJoinAsset(
            Map.of("name", "join", "leftKey", "id"),
            rows::rows,
            () -> Rows.copy(List.of(Map.of("id", "1", "customer", "Ada"))));
    var joined = join.query("join", Map.of());
    assertThat(joined.rows()).hasSize(3);
    assertThat(joined.rows().get(0)).containsEntry("right_customer", "Ada");
    assertThat(joined.rows().get(1)).containsEntry("_matched", "false");
    var duplicate =
        new LookupJoinAsset(
            Map.of("name", "duplicate", "leftKey", "id"),
            rows::rows,
            () -> Rows.copy(List.of(Map.of("id", "1"), Map.of("id", "1"))));
    assertThat(duplicate.query("duplicate", Map.of()).error()).contains("Duplicate");
  }

  @Test
  void rollingFeaturesHaveNoFutureLeakAndMatchResultsAreCandidates() {
    var rows =
        Rows.copy(
            List.of(
                Map.of("symbol", "A", "day", 3, "price", 1000),
                Map.of("symbol", "A", "day", 1, "price", 10),
                Map.of("symbol", "A", "day", 2, "price", 20),
                Map.of("symbol", "B", "day", 1, "price", 5)));
    var rolling =
        new RollingFeaturesAsset(
            Map.of(
                "name", "rolling", "groupBy", "symbol", "time", "day", "value", "price", "window",
                2),
            () -> rows);
    var result = rolling.query("rolling", Map.of());
    assertThat(result.error()).isNull();
    assertThat(result.rows().get(1))
        .containsEntry("_rollingMean", "15.0")
        .containsEntry("_lag", "10.0");
    assertThat(result.rows().get(3)).doesNotContainKey("_lag");
    var nanos =
        new RollingFeaturesAsset(
            Map.of("name", "nanos", "time", "time", "timeType", "instant", "value", "value"),
            () ->
                Rows.copy(
                    List.of(
                        Map.of("time", "2026-01-01T00:00:00.000000001Z", "value", 1),
                        Map.of("time", "2026-01-01T00:00:00.000000002Z", "value", 2))));
    assertThat(nanos.query("nanos", Map.of()).error()).isNull();
    var match =
        new RecordMatchingAsset(
            Map.of("name", "match", "blockBy", "country", "threshold", 0.6),
            () -> Rows.copy(List.of(Map.of("id", "a", "name", "Acme Ltd", "country", "US"))),
            () ->
                Rows.copy(
                    List.of(
                        Map.of("id", "b", "name", "Acme Limited", "country", "US"),
                        Map.of("id", "c", "name", "Acme Ltd", "country", "UK"))));
    var pairs = match.query("match", Map.of());
    assertThat(pairs.rows())
        .hasSize(1)
        .first()
        .satisfies(
            row ->
                assertThat(row)
                    .containsEntry("leftId", "a")
                    .containsEntry("rightId", "b")
                    .containsEntry("scorer", "normalized-edit-v1"));
  }

  @Test
  void unicodeRecordNamesDoNotCollapseToEmptyMatches() {
    var matcher =
        new RecordMatchingAsset(
            Map.of("name", "unicode", "threshold", 0.9),
            () -> Rows.copy(List.of(Map.of("id", "a", "name", "東京"))),
            () ->
                Rows.copy(
                    List.of(Map.of("id", "b", "name", "大阪"), Map.of("id", "c", "name", "東京"))));
    assertThat(matcher.query("unicode", Map.of()).rows())
        .hasSize(1)
        .first()
        .satisfies(row -> assertThat(row).containsEntry("rightId", "c"));
  }

  @Test
  void tribuoRegressionAndAnomalyModelsExposeMeasuredResults() {
    List<Map<String, Object>> regressionRows = new ArrayList<>(), normalRows = new ArrayList<>();
    for (int i = 0; i < 48; i++) {
      regressionRows.add(Map.of("x", i, "target", i * 2 + 5));
      normalRows.add(Map.of("x", Math.cos(i) * 0.5, "y", Math.sin(i) * 0.5));
    }
    CatalogModel regression =
        new TribuoRegressorModel(
            Map.of("name", "regression", "features", List.of("x")), Rows.copy(regressionRows));
    double estimate = Double.parseDouble(regression.infer(Map.of("x", "20")).get("prediction"));
    assertThat(estimate).isBetween(35d, 50d);
    assertThat(Double.parseDouble(regression.evaluations().get("rmse")))
        .isLessThan(Double.parseDouble(regression.evaluations().get("meanBaselineRmse")));
    assertThatThrownBy(() -> regression.infer(Map.of("x", "NaN")))
        .isInstanceOf(IllegalArgumentException.class);
    CatalogModel anomaly =
        new TribuoAnomalyModel(
            Map.of("name", "anomaly", "features", List.of("x", "y")), Rows.copy(normalRows));
    var distant = anomaly.infer(Map.of("x", "100", "y", "100"));
    assertThat(distant).containsEntry("anomalous", "true");
    assertThat(Double.parseDouble(distant.get("score"))).isNegative();
    assertThat(anomaly.evaluations()).containsKeys("normalHoldoutFlagRate", "holdoutRows");
    assertThat(anomaly.infer(Map.of("x", "0", "y", "0"))).containsKey("score");
  }
}
