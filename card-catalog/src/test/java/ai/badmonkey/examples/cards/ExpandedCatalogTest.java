package ai.badmonkey.examples.cards;

import static org.assertj.core.api.Assertions.*;

import ai.badmonkey.examples.cards.assets.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ExpandedCatalogTest {
  @TempDir Path root;

  @Test
  void reportsEscapeDataAndPagesTraverseLargeSourcesWithoutReturningAllRows() throws Exception {
    var report =
        new HtmlReportAsset(
            Map.of("name", "report"),
            () -> List.of(Map.of("region", "<script>alert('x')</script>", "amount", "42")));
    String html = report.query("report", Map.of()).rows().getFirst().get("html");
    assertThat(html).contains("&lt;script&gt;").doesNotContain("<script>");
    assertThat(report.query("report", Map.of("limit", "0")).error()).isNotBlank();
    StringBuilder csv = new StringBuilder("id,amount\n");
    for (int i = 0; i < 520; i++) csv.append(i + "," + i + "\n");
    Files.writeString(root.resolve("rows.csv"), csv);
    var pages =
        new PagedCsvAsset(Map.of("name", "pages", "root", root.toString(), "path", "rows.csv"));
    var first = pages.query("pages", Map.of("limit", "200"));
    assertThat(first.rows()).hasSize(200);
    assertThat(first.rows().getLast()).containsEntry("_nextOffset", "200");
    var last = pages.query("pages", Map.of("offset", "400"));
    assertThat(last.rows()).hasSize(120);
    assertThat(last.rows().getLast()).containsEntry("_nextOffset", "-1");
    assertThat(pages.query("pages", Map.of("path", "../secret")).error()).isNotBlank();
    String version = first.rows().getFirst().get("_sourceVersion");
    Files.writeString(root.resolve("rows.csv"), "id,amount\nnew,99\n");
    assertThat(pages.query("pages", Map.of("version", version)).error()).isNotBlank();
  }
}
