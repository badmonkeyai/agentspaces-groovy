/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards.assets;

import ai.badmonkey.examples.cards.Rows;
import java.util.*;
import java.util.function.Supplier;

/**
 * Escaped, bounded HTML artifacts over standard DataQuery; no script or caller-supplied template
 * code.
 */
public final class HtmlReportAsset extends TableAsset {
  public HtmlReportAsset(Map<String, ?> config, Supplier<List<Map<String, String>>> input) {
    super(config, input);
  }

  protected String description() {
    return "Escaped HTML table report with row count and numeric totals";
  }

  protected Map<String, String> access() {
    return Map.of("parameters", "title,limit", "required", "");
  }

  protected List<Map<String, String>> execute(Map<String, String> params) {
    Rows.parameters(params, "title", "limit");
    int limit = Integer.parseInt(params.getOrDefault("limit", "200"));
    if (limit < 1 || limit > 200) throw new IllegalArgumentException("limit must be 1..200");
    var rows = Rows.copy(input.get());
    var visible = rows.subList(0, Math.min(limit, rows.size()));
    Set<String> columns = new LinkedHashSet<>();
    rows.forEach(r -> columns.addAll(r.keySet()));
    String title = params.getOrDefault("title", Rows.text(config, "title", "Data report"));
    if (title.length() > 256) throw new IllegalArgumentException("title exceeds 256 characters");
    StringBuilder html =
        new StringBuilder(
                "<!doctype html><html lang=\"en\"><meta charset=\"utf-8\"><meta name=\"viewport\""
                    + " content=\"width=device-width,initial-scale=1\"><title>")
            .append(Rows.escape(title))
            .append(
                "</title><style>body{font:16px"
                    + " system-ui;margin:40px;color:#292832;background:#f5f3ec}table{border-collapse:collapse;background:white}th,td{padding:10px"
                    + " 16px;border:1px solid"
                    + " #c9c3cf}th{background:#d8d0e6;text-align:left}caption{text-align:left;padding:12px"
                    + " 0}</style><h1>")
            .append(Rows.escape(title))
            .append("</h1><p>")
            .append(rows.size())
            .append(" rows; showing ")
            .append(visible.size())
            .append(".</p><table><caption>Source data</caption><thead><tr>");
    columns.forEach(c -> html.append("<th scope=\"col\">").append(Rows.escape(c)).append("</th>"));
    html.append("</tr></thead><tbody>");
    for (var row : visible) {
      html.append("<tr>");
      columns.forEach(
          c -> html.append("<td>").append(Rows.escape(row.getOrDefault(c, ""))).append("</td>"));
      html.append("</tr>");
    }
    html.append("</tbody></table></html>");
    if (html.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length > 32000)
      throw new IllegalArgumentException("HTML exceeds 32 KiB; lower limit or use paging");
    return List.of(
        Map.of(
            "html",
            html.toString(),
            "mediaType",
            "text/html",
            "rows",
            Integer.toString(rows.size()),
            "shown",
            Integer.toString(visible.size())));
  }
}
