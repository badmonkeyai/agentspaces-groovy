/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards.assets;

import ai.badmonkey.examples.cards.Rows;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

public final class RestJsonAsset extends TableAsset implements AutoCloseable {
  private final URI endpoint;
  private final Set<String> parameters;
  private final HttpClient client;

  public RestJsonAsset(Map<String, ?> config) {
    super(config, List::of);
    endpoint = URI.create(Rows.text(config, "url", ""));
    if (endpoint.getHost() == null
        || endpoint.getUserInfo() != null
        || endpoint.getFragment() != null)
      throw new IllegalArgumentException("Configure an HTTP endpoint without credentials/fragment");
    boolean local = Set.of("localhost", "127.0.0.1", "[::1]", "::1").contains(endpoint.getHost());
    if (!"https".equals(endpoint.getScheme())
        && !("http".equals(endpoint.getScheme())
            && local
            && Boolean.TRUE.equals(config.get("allowLocalHttp"))))
      throw new IllegalArgumentException("HTTPS required; local HTTP needs allowLocalHttp");
    client =
        HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();
    parameters =
        config.get("parameters") instanceof List<?> list
            ? Set.copyOf(list.stream().map(Object::toString).toList())
            : Set.of();
  }

  protected String description() {
    return "GET JSON from a configured endpoint; declared query values only, no redirects or remote"
        + " URL override";
  }

  protected Map<String, String> access() {
    return Map.of("parameters", String.join(",", new TreeSet<>(parameters)));
  }

  protected List<Map<String, String>> execute(Map<String, String> p) throws Exception {
    if (!parameters.containsAll(p.keySet()))
      throw new IllegalArgumentException("Unsupported REST query parameters");
    String query =
        new TreeMap<>(p)
            .entrySet().stream()
                .map(
                    e ->
                        URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8)
                            + "="
                            + URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
                .collect(java.util.stream.Collectors.joining("&"));
    URI url =
        URI.create(
            endpoint.toASCIIString()
                + (query.isEmpty()
                    ? ""
                    : endpoint.getRawQuery() == null ? "?" + query : "&" + query));
    var request =
        HttpRequest.newBuilder(url)
            .timeout(Duration.ofSeconds(3))
            .header("Accept", "application/json");
    if (config.get("headers") instanceof Map<?, ?> headers)
      headers.forEach((k, v) -> request.header(k.toString(), v.toString()));
    var pending = client.sendAsync(request.GET().build(), info -> new BoundedBody());
    try {
      var response = pending.get(3, java.util.concurrent.TimeUnit.SECONDS);
      if (response.statusCode() < 200 || response.statusCode() >= 300)
        throw new IllegalArgumentException("REST HTTP " + response.statusCode());
      return JsonRows.decode(Rows.JSON.readTree(response.body()), config);
    } catch (Exception e) {
      pending.cancel(true);
      throw e;
    }
  }

  private static final class BoundedBody implements HttpResponse.BodySubscriber<byte[]> {
    final java.util.concurrent.CompletableFuture<byte[]> result =
        new java.util.concurrent.CompletableFuture<>();
    final java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
    java.util.concurrent.Flow.Subscription subscription;

    public java.util.concurrent.CompletionStage<byte[]> getBody() {
      return result;
    }

    public void onSubscribe(java.util.concurrent.Flow.Subscription value) {
      subscription = value;
      value.request(1);
    }

    public void onNext(List<java.nio.ByteBuffer> buffers) {
      try {
        for (var buffer : buffers) {
          if (bytes.size() + buffer.remaining() > 4 * 1024 * 1024)
            throw new IllegalArgumentException("REST JSON exceeds 4 MiB");
          byte[] chunk = new byte[buffer.remaining()];
          buffer.get(chunk);
          bytes.writeBytes(chunk);
        }
        subscription.request(1);
      } catch (RuntimeException e) {
        subscription.cancel();
        result.completeExceptionally(e);
      }
    }

    public void onError(Throwable e) {
      result.completeExceptionally(e);
    }

    public void onComplete() {
      result.complete(bytes.toByteArray());
    }
  }

  public void close() {
    client.close();
  }
}
