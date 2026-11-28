/* Copyright 2026 Bad Monkey, Inc. Apache-2.0. */
package ai.badmonkey.examples.cards;

import ai.badmonkey.agentspaces.api.ad.*;
import ai.badmonkey.agentspaces.api.space.*;
import ai.badmonkey.agentspaces.common.id.*;
import ai.badmonkey.agentspaces.connect.*;
import ai.badmonkey.agentspaces.discovery.DiscoveryService;
import ai.badmonkey.agentspaces.identity.*;
import ai.badmonkey.examples.cards.apps.ChartRenderApp;
import ai.badmonkey.examples.cards.assets.*;
import ai.badmonkey.examples.cards.models.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;

/** Runtime host independent of notebook, Groovy, Clojure, Spring and Swing. */
public final class CatalogHost {
  private static final List<String> BASE_TYPES =
      List.of(
          "csv",
          "transform",
          "align",
          "profile",
          "sql",
          "classifier",
          "chart-app",
          "json",
          "rest",
          "validate",
          "join",
          "rolling",
          "match",
          "regressor",
          "anomaly",
          "html-report",
          "paged-csv");
  private static final Map<String, ai.badmonkey.examples.cards.spi.CatalogProviderFactory> PACKS =
      packs();
  public static final List<String> TYPES =
      java.util.stream.Stream.concat(BASE_TYPES.stream(), PACKS.keySet().stream()).toList();

  private static Map<String, ai.badmonkey.examples.cards.spi.CatalogProviderFactory> packs() {
    Map<String, ai.badmonkey.examples.cards.spi.CatalogProviderFactory> result = new TreeMap<>();
    ServiceLoader.load(ai.badmonkey.examples.cards.spi.CatalogProviderFactory.class)
        .forEach(
            p -> {
              if (BASE_TYPES.contains(p.type()) || result.putIfAbsent(p.type(), p) != null)
                throw new IllegalStateException("Duplicate catalog pack: " + p.type());
            });
    return Map.copyOf(result);
  }

  private final String groupName;
  private final GroupId group;
  private final PeerIdentity identity;
  private final InstantSource clock;
  private final Space data;
  private final DiscoveryService discovery;
  private final Function<String, Space> spaces;

  public CatalogHost(
      String groupName,
      GroupId group,
      PeerIdentity identity,
      InstantSource clock,
      Space data,
      DiscoveryService discovery,
      Function<String, Space> spaces) {
    this.groupName = groupName;
    this.group = group;
    this.identity = identity;
    this.clock = clock;
    this.data = data;
    this.discovery = discovery;
    this.spaces = spaces;
  }

  public HostedCard start(String type, Map<String, ?> config) throws Exception {
    HostedCard handle = prepare(type, config);
    try {
      handle.start();
      return handle;
    } catch (Exception e) {
      handle.close();
      throw e;
    }
  }

  public HostedCard prepare(String type, Map<String, ?> config) throws Exception {
    if (!TYPES.contains(type)) throw new IllegalArgumentException("Unknown catalog type: " + type);
    String name = Rows.text(config, "name", type);
    if (!name.matches("[A-Za-z0-9._-]{1,80}"))
      throw new IllegalArgumentException("Invalid catalog name");
    if (!Set.of("csv", "json", "rest", "paged-csv").contains(type)
        && !config.containsKey("rows")
        && Rows.text(config, "sourceAsset", "").isBlank())
      throw new IllegalArgumentException("Configure rows or sourceAsset");
    String revision = UUID.randomUUID().toString();
    Map<String, Object> effective = new LinkedHashMap<>(config);
    effective.put("wireName", name + "@" + revision);
    Supplier<List<Map<String, String>>> input = source(effective, name);
    if (type.equals("chart-app"))
      return new HostedCard(
          name, "app", null, new ChartRenderApp(effective, input), null, revision, effective);
    if (Set.of("classifier", "regressor", "anomaly").contains(type)) {
      CatalogModel fitted =
          switch (type) {
            case "classifier" -> new TribuoClassifierModel(effective, input.get());
            case "regressor" -> new TribuoRegressorModel(effective, input.get());
            default -> new TribuoAnomalyModel(effective, input.get());
          };
      return new HostedCard(name, "model", null, null, fitted, revision, effective);
    }
    AssetProvider provider =
        switch (type) {
          case "csv" ->
              new CsvAsset(
                  effective,
                  config.containsKey("outputSpace")
                      ? spaces.apply(config.get("outputSpace").toString())
                      : null,
                  identity.peerId());
          case "json" -> new JsonFileAsset(effective);
          case "rest" -> new RestJsonAsset(effective);
          case "validate" -> new DataValidationAsset(effective, input);
          case "join" -> new LookupJoinAsset(effective, input, rightSource(effective, name));
          case "rolling" -> new RollingFeaturesAsset(effective, input);
          case "match" -> new RecordMatchingAsset(effective, input, rightSource(effective, name));
          case "transform" -> new TableTransformAsset(effective, input);
          case "profile" -> new DataProfileAsset(effective, input);
          case "align" -> new SchemaAlignAsset(effective, input);
          case "sql" -> new DuckDbQueryAsset(effective, input);
          case "html-report" -> new HtmlReportAsset(effective, input);
          case "paged-csv" -> new PagedCsvAsset(effective);
          default -> PACKS.get(type).create(effective, input);
        };
    return new HostedCard(name, "asset", provider, null, null, revision, effective);
  }

  private Supplier<List<Map<String, String>>> rightSource(Map<String, ?> config, String ownName) {
    Map<String, Object> right = new LinkedHashMap<>();
    if (config.containsKey("rightRows")) right.put("rows", config.get("rightRows"));
    else if (config.containsKey("rightAsset")) {
      right.put("sourceAsset", config.get("rightAsset"));
      if (config.containsKey("rightIssuer")) right.put("sourceIssuer", config.get("rightIssuer"));
      if (config.containsKey("rightParameters"))
        right.put("sourceParameters", config.get("rightParameters"));
    } else throw new IllegalArgumentException("Configure rightRows or rightAsset");
    return source(right, ownName);
  }

  private Supplier<List<Map<String, String>>> source(Map<String, ?> config, String ownName) {
    if (config.containsKey("rows")) {
      var frozen = Rows.copy(config.get("rows"));
      return () -> frozen;
    }
    String source = Rows.text(config, "sourceAsset", "");
    if (source.isBlank()) return List::of;
    if (source.equals(ownName))
      throw new IllegalArgumentException("A card cannot depend on itself");
    Map<String, String> params = new LinkedHashMap<>();
    Object raw = config.get("sourceParameters");
    if (raw instanceof Map<?, ?> m) m.forEach((k, v) -> params.put(k.toString(), v.toString()));
    return () -> {
      var cards =
          discovery.find(
              AssetCard.class,
              c ->
                  (c.asset().equals(source) || source.equals(c.access().get("logicalName")))
                      && (!config.containsKey("sourceIssuer")
                          || c.issuer().value().equals(config.get("sourceIssuer").toString())));
      var card =
          cards.stream()
              .max(Comparator.comparing(AssetCard::issued))
              .orElseThrow(
                  () -> new IllegalStateException("Source AssetCard not ready: " + source));
      String request = card.access().get("requestType");
      if (request != null && !request.equals(DataQueryEntries.DataQuery.class.getName()))
        throw new IllegalArgumentException("Source does not support DataQuery");
      var fetched =
          new DataQueryClient(data, "catalog:" + ownName, Set.of(card.issuer()))
              .fetch(card.asset(), params, Duration.ofSeconds(2))
              .orElseThrow(() -> new IllegalStateException("Source query timed out"));
      if (fetched.result().error() != null && !fetched.result().error().isBlank())
        throw new IllegalStateException(fetched.result().error());
      return Rows.copy(fetched.result().rows());
    };
  }

  public final class HostedCard implements AutoCloseable {
    public final String name, kind, revision;
    private final Map<String, ?> config;
    private final ChartRenderApp app;
    private final CatalogModel model;
    private final AssetProvider provider;
    private ConnectorRuntime connector;
    private Thread predictionThread;
    private ScheduledExecutorService renewal;
    private volatile boolean started, closed;
    private ai.badmonkey.agentspaces.discovery.AppCardPublisher appPublisher;
    private Advertisement issuedCard;
    private volatile String lastError;
    private Advertisement last;

    private HostedCard(
        String name,
        String kind,
        AssetProvider provider,
        ChartRenderApp app,
        CatalogModel model,
        String revision,
        Map<String, ?> config) {
      this.name = name;
      this.kind = kind;
      this.provider = provider;
      this.app = app;
      this.model = model;
      this.revision = revision;
      this.config = config;
    }

    private String id(String cardKind) {
      return "aspace://"
          + group.value()
          + "/"
          + cardKind
          + "/"
          + name
          + "/peer/"
          + identity.peerId().value();
    }

    private String route() {
      return identity.peerId().value() + ":" + revision;
    }

    public Advertisement primaryCard() {
      if (last != null) return last;
      Instant now = clock.instant();
      if (app != null)
        return new AppCard(
            id("app"),
            identity.peerId(),
            group,
            now,
            Duration.ofMinutes(1),
            name,
            "peer",
            "web",
            identity.peerId().value(),
            config.containsKey("sourceAsset") ? List.of(groupName + "/data") : List.of(),
            List.of(),
            "",
            app.url,
            "",
            Rows.text(config, "version", "1"),
            List.of(),
            null,
            new AppCard.Host(
                app.url,
                app.port(),
                identity.peerId().value(),
                "/",
                "none",
                identity.peerId().value(),
                now,
                "serving"),
            null,
            List.of("text/html", "image/png", "application/json"),
            null);
      if (model != null)
        return new ModelCard(
            id("model"),
            identity.peerId(),
            group,
            now,
            Duration.ofMinutes(1),
            name,
            model.version(),
            List.of(model.task()),
            "tabular",
            Map.of(
                "space",
                "data",
                "requestType",
                (model instanceof TribuoClassifierModel
                        ? TribuoClassifierModel.PredictionRequest.class
                        : CatalogModel.Input.class)
                    .getName(),
                "responseType",
                (model instanceof TribuoClassifierModel
                        ? TribuoClassifierModel.PredictionResult.class
                        : CatalogModel.Output.class)
                    .getName(),
                "requestTag",
                "catalog.provider",
                "requestTagValue",
                route(),
                "features",
                String.join(",", model.features()),
                "toolAsset",
                name + "-" + model.operation() + "@" + revision,
                "toolOperation",
                model.operation(),
                "preprocessing",
                model.preprocessing()),
            "Apache-2.0",
            Map.of("upstream", Rows.text(config, "sourceAsset", "supplied rows")),
            model.evaluations(),
            Map.of(),
            Map.of(),
            "tribuo",
            List.of(identity.peerId()));
      return provider.describeAssets(group, identity.peerId(), now).get(0);
    }

    public synchronized void start() {
      if (closed) throw new IllegalStateException("Catalog provider is closed");
      if (started) return;
      if (app != null) app.start();
      else if (model != null) {
        connector =
            new ConnectorRuntime(
                data,
                discovery,
                identity,
                "catalog:" + name,
                modelTool(),
                group,
                clock,
                Duration.ofSeconds(30));
        connector.start();
        predictionThread =
            Thread.ofVirtual().name("catalog-model-" + name).start(this::predictions);
      } else {
        connector =
            new ConnectorRuntime(
                data,
                discovery,
                identity,
                "catalog:" + name,
                provider,
                group,
                clock,
                Duration.ofSeconds(30));
        connector.start();
      }
      started = true;
      refresh();
      renewal = Executors.newSingleThreadScheduledExecutor(Thread.ofVirtual().factory());
      renewal.scheduleWithFixedDelay(
          () -> {
            try {
              refresh();
            } catch (RuntimeException error) {
              lastError = error.toString();
            }
          },
          20,
          20,
          TimeUnit.SECONDS);
    }

    private AssetProvider modelTool() {
      return new AssetProvider() {
        public List<AssetCard> describeAssets(GroupId g, PeerId issuer, Instant now) {
          Map<String, Object> properties = new LinkedHashMap<>();
          for (String f : model.features()) properties.put(f, Map.of("type", "string"));
          String schema;
          try {
            schema =
                Rows.JSON.writeValueAsString(
                    Map.of(
                        "type",
                        "object",
                        "properties",
                        properties,
                        "required",
                        model.features(),
                        "additionalProperties",
                        false));
          } catch (Exception e) {
            throw new IllegalArgumentException(e);
          }
          return List.of(
              new AssetCard(
                  id("asset"),
                  issuer,
                  g,
                  now,
                  Duration.ofMinutes(1),
                  name + "-" + model.operation() + "@" + revision,
                  "catalog:" + name,
                  model.operation() + " operation for " + name,
                  "operation:" + model.operation(),
                  "PT30S",
                  Map.of(),
                  Map.of(
                      "logicalName",
                      name + "-" + model.operation(),
                      "mode",
                      "invoke",
                      "space",
                      "data",
                      "protocol",
                      AssetInvocations.CAPABILITY,
                      "invoke",
                      AssetInvocations.CAPABILITY,
                      "invoke-ops",
                      model.operation(),
                      "effects." + model.operation(),
                      "reads",
                      "input-schema",
                      schema)));
        }

        public QueryResult query(String asset, Map<String, String> p) {
          return QueryResult.failed("Use " + model.operation() + " operation");
        }

        public InvokeResult invoke(
            String asset, String operation, Map<String, String> p, String invocation) {
          if (!asset.equals(name + "-" + model.operation() + "@" + revision)
              || !operation.equals(model.operation()))
            return InvokeResult.failed("unknown-operation", "catalog", "Unknown operation");
          try {
            p =
                ai.badmonkey.agentspaces.cards.AssetCalls.decode(Map.of("input-schema", "model"), p)
                    .strings();
            Map<String, String> result = new LinkedHashMap<>(model.infer(p));
            result.put("model", name);
            result.put("version", model.version());
            return InvokeResult.of(result);
          } catch (IllegalArgumentException e) {
            return InvokeResult.failed("bad-params", "catalog", e.getMessage());
          }
        }
      };
    }

    private void predictions() {
      if (!(model instanceof TribuoClassifierModel)) {
        genericPredictions();
        return;
      }
      TribuoClassifierModel classifier = (TribuoClassifierModel) model;
      var template =
          Template.of(TribuoClassifierModel.PredictionRequest.class)
              .where("model", Matchers.eq(name))
              .whereTag("catalog.provider", Matchers.eq(route()));
      while (!closed && !Thread.currentThread().isInterrupted()) {
        try {
          var taken = data.take(template, Lease.of(Duration.ofSeconds(30)), Duration.ofMillis(200));
          if (taken.isPresent()) {
            var request = taken.get();
            try {
              data.complete(
                  request, classifier.predict(request.entry()), Lease.of(Duration.ofSeconds(30)));
            } catch (IllegalArgumentException e) {
              data.complete(
                  request,
                  new TribuoClassifierModel.PredictionResult(
                      request.entry().requestId(), name, model.version(), "", e.getMessage()),
                  Lease.of(Duration.ofSeconds(30)));
            }
          }
        } catch (RuntimeException ignored) {
          if (closed) return;
          java.util.concurrent.locks.LockSupport.parkNanos(20_000_000);
        }
      }
    }

    private void genericPredictions() {
      var template =
          Template.of(CatalogModel.Input.class)
              .where("model", Matchers.eq(name))
              .whereTag("catalog.provider", Matchers.eq(route()));
      while (!closed && !Thread.currentThread().isInterrupted()) {
        try {
          var taken = data.take(template, Lease.of(Duration.ofSeconds(30)), Duration.ofMillis(200));
          if (taken.isPresent()) {
            var request = taken.get();
            CatalogModel.Output result;
            try {
              result = model.predict(request.entry());
            } catch (IllegalArgumentException e) {
              result =
                  new CatalogModel.Output(
                      request.entry().requestId(), name, model.version(), Map.of(), e.getMessage());
            }
            data.complete(request, result, Lease.of(Duration.ofSeconds(30)));
          }
        } catch (RuntimeException e) {
          if (closed) return;
          java.util.concurrent.locks.LockSupport.parkNanos(20_000_000);
        }
      }
    }

    /** The actual level-shaped card, distinct from the full authored app. */
    public Advertisement advertisedCard() {
      return issuedCard == null ? primaryCard() : issuedCard;
    }

    public synchronized void refresh() {
      if (closed) return;
      last = null;
      last = primaryCard();
      if (connector != null) connector.refreshCards();
      if (app != null) {
        if (appPublisher == null)
          appPublisher =
              new ai.badmonkey.agentspaces.discovery.AppCardPublisher(identity, discovery);
        issuedCard = appPublisher.publish((AppCard) last).join();
      } else if (model != null) discovery.publish(new AdvertisementSigner().sign(last, identity));
      lastError = null;
    }

    public synchronized Map<String, Object> snapshot() {
      Map<String, Object> result = new LinkedHashMap<>();
      result.put("name", name);
      result.put("kind", kind);
      result.put("revision", revision);
      result.put(
          "state",
          closed ? "stopped" : lastError != null ? "degraded" : started ? "active" : "prepared");
      result.put("card", advertisedCard());
      if (lastError != null) result.put("error", lastError);
      if (connector != null) {
        result.put("queriesExecuted", connector.executed());
        result.put("invocations", connector.invoked());
      }
      if (app != null) result.put("url", app.url);
      return result;
    }

    public synchronized void close() {
      if (closed) return;
      closed = true;
      if (appPublisher != null) {
        appPublisher.withdraw(id("app"));
        appPublisher.close();
      }
      if (renewal != null) renewal.shutdownNow();
      if (predictionThread != null) predictionThread.interrupt();
      if (connector != null) connector.close();
      if (provider instanceof AutoCloseable resource) {
        try {
          resource.close();
        } catch (Exception e) {
          throw new IllegalStateException("Provider cleanup failed", e);
        }
      }
      if (app != null) app.close();
    }
  }
}
