/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards.apps;

import ai.badmonkey.examples.cards.Rows;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.util.*;
import java.util.function.Supplier;
import org.knowm.xchart.*;

/** Real headless web app. No A2UI advertisement without a feed/rendering transport. */
public final class ChartRenderApp implements AutoCloseable {
  private final HttpServer server;
  private final Map<String, ?> config;
  private final Supplier<List<Map<String, String>>> input;
  public final String url;

  public ChartRenderApp(Map<String, ?> config, Supplier<List<Map<String, String>>> input)
      throws Exception {
    this.config = Map.copyOf(config);
    this.input = input;
    String bind = Rows.text(config, "bindHost", "127.0.0.1"),
        advertised = Rows.text(config, "advertisedHost", bind);
    if (advertised.equals("0.0.0.0") || advertised.equals("::"))
      throw new IllegalArgumentException("advertisedHost must be reachable");
    if (!Set.of("bar", "line").contains(Rows.text(config, "chart", "bar")))
      throw new IllegalArgumentException("chart must be bar or line");
    server = HttpServer.create(new InetSocketAddress(bind, 0), 0);
    url =
        new URI("http", null, advertised, server.getAddress().getPort(), "/", null, null)
            .toString();
    server.createContext(
        "/",
        exchange -> {
          try {
            if (!exchange.getRequestMethod().equals("GET")) {
              exchange.sendResponseHeaders(405, -1);
              return;
            }
            String path = exchange.getRequestURI().getPath();
            byte[] bytes;
            String type;
            if (path.equals("/chart.png")) {
              bytes = png();
              type = "image/png";
            } else if (path.equals("/chart.json")) {
              bytes = Rows.JSON.writeValueAsBytes(input.get());
              type = "application/json";
            } else if (path.equals("/")) {
              bytes =
                  ("<!doctype html><html><head><meta charset='utf-8'><meta name='viewport'"
                          + " content='width=device-width'><title>"
                          + Rows.escape(Rows.text(config, "name", "Chart"))
                          + "</title><style>body{font:16px system-ui;max-width:1000px;margin:40px"
                          + " auto;background:#fcfbf7;color:#203d35}img{max-width:100%;height:auto}a{color:#275c49}</style></head><body><h1>"
                          + Rows.escape(Rows.text(config, "title", "Catalog chart"))
                          + "</h1><p>Live data through a discovered AssetCard. <a"
                          + " href='/'>Refresh</a> · <a href='/chart.json'>Data</a></p><img"
                          + " src='/chart.png' alt='Data chart'></body></html>")
                      .getBytes(java.nio.charset.StandardCharsets.UTF_8);
              type = "text/html; charset=utf-8";
            } else {
              exchange.sendResponseHeaders(404, -1);
              return;
            }
            exchange.getResponseHeaders().set("Content-Type", type);
            exchange.getResponseHeaders().set("Cache-Control", "no-store");
            exchange
                .getResponseHeaders()
                .set(
                    "Content-Security-Policy",
                    "default-src 'none'; img-src 'self'; style-src 'unsafe-inline'; base-uri"
                        + " 'none'; form-action 'none'");
            exchange.sendResponseHeaders(200, bytes.length);
            try (var out = exchange.getResponseBody()) {
              out.write(bytes);
            }
          } catch (Exception error) {
            byte[] bytes =
                ("Chart unavailable: " + error.getMessage())
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
            try {
              exchange.getResponseHeaders().set("Content-Type", "text/plain; charset=utf-8");
              exchange.sendResponseHeaders(503, bytes.length);
              try (var out = exchange.getResponseBody()) {
                out.write(bytes);
              }
            } catch (Exception ignored) {
            }
          } finally {
            exchange.close();
          }
        });
  }

  public void start() {
    server.start();
  }

  public int port() {
    return server.getAddress().getPort();
  }

  public byte[] png() throws Exception {
    var rows = input.get();
    if (rows.isEmpty()) throw new IllegalArgumentException("No rows available");
    String x = Rows.text(config, "x", "category"),
        y = Rows.text(config, "y", "value"),
        title = Rows.text(config, "title", "Catalog chart");
    if (Rows.text(config, "chart", "bar").equals("line")) {
      var chart =
          new XYChartBuilder()
              .width(760)
              .height(440)
              .title(title)
              .xAxisTitle(x)
              .yAxisTitle(y)
              .build();
      chart.addSeries(
          "value",
          rows.stream().mapToDouble(r -> Rows.number(r.get(x))).toArray(),
          rows.stream().mapToDouble(r -> Rows.number(r.get(y))).toArray());
      return BitmapEncoder.getBitmapBytes(chart, BitmapEncoder.BitmapFormat.PNG);
    }
    var chart =
        new CategoryChartBuilder()
            .width(760)
            .height(440)
            .title(title)
            .xAxisTitle(x)
            .yAxisTitle(y)
            .build();
    chart.addSeries(
        "value",
        rows.stream().map(r -> Objects.requireNonNull(r.get(x), "Missing x column")).toList(),
        rows.stream().map(r -> Rows.number(r.get(y))).toList());
    return BitmapEncoder.getBitmapBytes(chart, BitmapEncoder.BitmapFormat.PNG);
  }

  public void close() {
    server.stop(0);
  }
}
