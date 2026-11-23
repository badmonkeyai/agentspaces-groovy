/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards;

import static org.assertj.core.api.Assertions.*;

import ai.badmonkey.examples.cards.assets.RestJsonAsset;
import com.sun.net.httpserver.HttpServer;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import org.junit.jupiter.api.Test;

class RestJsonAssetTest {
  @Test
  void readsConfiguredJsonWithoutFollowingRedirectsAndBoundsSlowBodies() throws Exception {
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    var query = new AtomicReference<String>();
    var redirected = new AtomicInteger();
    var release = new CountDownLatch(1);
    var executor = Executors.newVirtualThreadPerTaskExecutor();
    server.setExecutor(executor);
    server.createContext(
        "/rows",
        exchange -> {
          query.set(exchange.getRequestURI().getRawQuery());
          byte[] body =
              "{\"records\":[{\"id\":1,\"nested\":{\"name\":\"Ada\"}}]}"
                  .getBytes(java.nio.charset.StandardCharsets.UTF_8);
          exchange.sendResponseHeaders(200, body.length);
          try (var out = exchange.getResponseBody()) {
            out.write(body);
          }
        });
    server.createContext(
        "/redirect",
        exchange -> {
          exchange.getResponseHeaders().set("Location", "/target");
          exchange.sendResponseHeaders(302, -1);
          exchange.close();
        });
    server.createContext(
        "/target",
        exchange -> {
          redirected.incrementAndGet();
          exchange.sendResponseHeaders(200, -1);
          exchange.close();
        });
    server.createContext(
        "/slow",
        exchange -> {
          try {
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().write('[');
            exchange.getResponseBody().flush();
            release.await(8, TimeUnit.SECONDS);
          } catch (Exception ignored) {
          } finally {
            exchange.close();
          }
        });
    server.start();
    try {
      String base = "http://127.0.0.1:" + server.getAddress().getPort();
      var asset =
          new RestJsonAsset(
              Map.of(
                  "name",
                  "rest",
                  "url",
                  base + "/rows",
                  "allowLocalHttp",
                  true,
                  "parameters",
                  List.of("city"),
                  "pointer",
                  "/records",
                  "fields",
                  Map.of("id", "/id", "name", "/nested/name")));
      var result = asset.query("rest", Map.of("city", "New York&admin=1"));
      assertThat(result.error()).isNull();
      assertThat(result.rows()).contains(Map.of("id", "1", "name", "Ada"));
      assertThat(query.get()).contains("New+York%26admin%3D1");
      assertThat(asset.query("rest", Map.of("url", "https://example.org")).error())
          .contains("Unsupported");
      var redirect =
          new RestJsonAsset(
              Map.of("name", "redirect", "url", base + "/redirect", "allowLocalHttp", true));
      assertThat(redirect.query("redirect", Map.of()).error()).contains("302");
      assertThat(redirected).hasValue(0);
      assertThatThrownBy(() -> new RestJsonAsset(Map.of("url", "http://example.org")))
          .isInstanceOf(IllegalArgumentException.class);
      var slow =
          new RestJsonAsset(Map.of("name", "slow", "url", base + "/slow", "allowLocalHttp", true));
      long start = System.nanoTime();
      assertThat(slow.query("slow", Map.of()).error()).isNotBlank();
      assertThat(TimeUnit.NANOSECONDS.toSeconds(System.nanoTime() - start)).isLessThan(6);
    } finally {
      release.countDown();
      server.stop(0);
      executor.close();
    }
  }
}
