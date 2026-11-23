# Reusable example card catalog

Written for: Groovy, Clojure and JVM developers starting small interoperable services.

The `agentspaces-example-cards` artifact in `card-catalog/` contains fifteen providers.
It depends on the standard SDK and selected data/ML/chart libraries, not the console,
Groovy, Clojure, Spring or a planning agent. Chart rendering uses headless Java2D.
This first artifact includes its SQL, chart and ML dependencies; separate optional
packs remain future work.

## Try it in the console

Choose **Load → Card catalog · Groovy** or **Card catalog · Clojure**. The loader
prepares a temporary folder with an orders CSV, a peer YAML and saved notebook
source. Opening starts no peer and executes no cells. Run Notebook to start seven
managed services and use their standard clients. The temporary folder is named in
the first Markdown block; Open folder in Project Explorer can show its files.

The guided example composes CSV → header alignment → table/profile/SQL → classifier
and chart. The same configuration and implementation work in both notebook languages. Clojure
publisher cells accept idiomatic keyword-keyed configuration maps, including nested
rows; the console normalizes them to the Java library’s string-keyed data contract.
After running:

- **Fleet → Cards** shows the advertised AssetCards, ModelCard and AppCard.
- Select a card for its full properties; right-click **Add to cell** for client code.
- Select the chart AppCard and choose **Open application** for the live web page.
- **Recipes → Card Catalog** contains thirty publisher starters: all fifteen services in both languages.
  The Load example remains a compact tour of the original seven providers.

The classifier also publishes a companion `predict` AssetCard. There are seven
providers and eight advertised cards. A cell's Stop closes its provider; stopping
the peer closes the full catalog. Cached cards and query results expire by lease.
Saved notebooks retain their configuration, including their CSV root: rebind that
root when moving a project to another machine.

## Providers and configuration

All require `name`, a configured `group` and a shared **data** space. Library hosts
receive the actual group context explicitly. Every new hosted incarnation has a
new wire asset name; discover by `access.logicalName`, then use `card.asset()`.
This prevents stale cache results being mistaken for a replacement's output.

| Type | Provider | Contract / configuration |
|---|---|---|
| `csv` | `assets.CsvAsset` | DataQuery `path`; explicit `ingest` operation when outputSpace is configured. Required root; optional default path and single-character delimiter. UTF-8, BOM, quoted fields/newlines. |
| `transform` | `assets.TableTransformAsset` | DataQuery parameters operation/columns/field/value/groupBy. Project, equality filter and grouped numeric sum. |
| `align` | `assets.SchemaAlignAsset` | Configured targetColumns and threshold (default 0.8). Header-only normalized edit similarity; ambiguous/duplicate mappings fail. No record-identity matching. |
| `profile` | `assets.DataProfileAsset` | Per-column row, missing/blank and distinct counts; finite numeric min/max/mean or text classification. |
| `sql` | `assets.DuckDbQueryAsset` | Configured named SELECT queries over the table `input`; callers supply only query ID. Explicit CAST for numeric columns. No requester-supplied SQL. |
| `classifier` | `models.TribuoClassifierModel` | Configured numeric features and label; at least eight supplied rows, two training classes. Tribuo CART with seed 42, depth 4 and an every-fourth-row holdout. ModelCard plus standard prediction tool. |
| `chart-app` | `apps.ChartRenderApp` | AppCard, browser page, PNG and JSON endpoints. Configured x/y columns, bar or numeric line chart, title, optional bindHost/advertisedHost. Dynamic port; loopback by default. |

| `json` | `assets.JsonFileAsset` | JSON/JSONL under a configured root. Optional path, format, root JSON pointer and output-column→JSON-pointer fields map. |
| `rest` | `assets.RestJsonAsset` | Configured REST GET URL, optional headers, allowed query parameter names, root pointer and fields map. HTTPS; loopback HTTP opt-in for fixtures. |
| `validate` | `assets.DataValidationAsset` | Rules for required values, number/string/date types, numeric bounds, enums and length. Query view=report/valid/invalid; adds `_valid` and `_errors`. |
| `join` | `assets.LookupJoinAsset` | leftKey/rightKey, left or inner join, rightPrefix. Unique reference keys required. Adds `_matched`; preserves unmatched left rows. |
| `rolling` | `assets.RollingFeaturesAsset` | groupBy, time, value, window (2–100), timeType=number/instant. Trailing mean/stddev, lag and fractional return; ordered within group. |
| `match` | `assets.RecordMatchingAsset` | leftId/rightId, leftText/rightText, optional exact blockBy, similarity threshold. Returns scored candidate pairs, never merges records. |
| `regressor` | `models.TribuoRegressorModel` | Numeric features and target; Tribuo CART regression with held-out RMSE/MAE and training-mean baseline. ModelCard plus predict AssetCard. |
| `anomaly` | `models.TribuoAnomalyModel` | Numeric features, normal-only training rows, optional nu. Tribuo one-class RBF SVM with training-only scaling. ModelCard plus score AssetCard. |

Table, alignment, profile, SQL, model and chart inputs can be local `rows` or a
`sourceAsset` with optional `sourceParameters`. `sourceIssuer` can pin source
selection to a specific peer. The host resolves the advertised card, rejects an
explicit incompatible request type, and uses issuer-pinned DataQueryClient with a
two-second source timeout. Publish source services first; a missing model training
source fails preparation and can be retried. Multi-card dependency orchestration
and cyclic pipelines are not implemented.

Data rows use non-null scalar values encoded as strings. The initial implementation
bounds tables to 200 rows, 64 columns, 128-character column names and 2 MiB. CSV and JSON
source files are additionally limited to 4 MiB. Ingestion's copied rowsJson result
is limited to 32 KiB; use DataQuery for larger bounded tables. Required values,
unsupported operations/parameters, invalid numbers and path escapes return errors.
CSV paths must be relative, and real-path checks prevent symlink escape from root.

Query freshness defaults to 30 seconds and accepts a positive ISO duration. Chained
services can reuse upstream snapshots within that freshness window; refresh does
not mean every HTTP request bypasses the query cache. SQL uses a fresh in-memory
DuckDB connection, disabled external access, a 64-MB memory limit and a three-second
query timeout. Query templates are trusted deployment configuration, not a general
SQL sandbox; remote parameters never become SQL source.

## CSV output and retry semantics

Reading through DataQuery is read-only. Only explicit AssetInvocation `ingest`
projects an AssetInvocationResult into the deployment-configured outputSpace. The
normal correlated reply still goes to **data**, where standard clients await it.
The projected result includes asset, row count, rowsJson and output-space name,
with a ten-minute lease. Retries with the same invocation ID reuse a result from
this provider incarnation, and destination lookup checks its authenticated writer.
This is not a distributed exactly-once promise across crashes or new incarnations.

## Model contract

The three ModelCards are non-LLM tabular services. Classifier keeps its existing
PredictionRequest/PredictionResult contract. Regression and anomaly use
`CatalogModel.Input(requestId, model, features)` and
`CatalogModel.Output(requestId, model, version, result, error)`. Discover the card's
limits for the request/reply classes, feature order, data space, revision routing
tag, companion tool asset and operation. Standard AssetInvocation takes the same
named numeric-string features; both paths call the same fitted model.

Regression advertises task `regress` and operation `predict`. Its result contains
prediction and target. Anomaly advertises task `anomaly-detection` and operation
`score`; its result contains label, anomalous and the signed SVM score. Negative
scores indicate anomalies; scores are **not probabilities**. These task tokens are
extensions supported by the open ModelCard task contract.

All models require at least eight rows and use an every-fourth-row holdout, seed
42. Regression reports RMSE, MAE and a training-mean baseline. Anomaly fits scaling
on the training partition, then reports normal-holdout flag rate. Without labelled
anomalies this is not anomaly accuracy or recall. Input row order controls the
split; these small demonstrations do not establish production model quality.
Invalid standard inputs produce bad-params; typed replies expose an error field.
Remote serialized model loading is not supported.

## Additional data recipes

JSON readers omit null/missing values and require explicit field mapping for nested
objects. JSONL errors name the offending line. Relative paths and real-path checks
keep JSON reads within the configured root, as with CSV.

REST is a configured GET adapter: callers cannot replace its URL or headers.
Allowed query parameter names are configured by the provider, and values are URL
encoded. Redirects are disabled; responses have a 4-MiB limit and a three-second
whole-response deadline. HTTPS is required except explicit loopback HTTP fixtures.
Keep credential headers provider-local; do not put secrets in shared notebooks.
Tests use an in-process HTTP fixture, with no third-party uptime or credentials.

Lookup joins and matching accept `rightRows` or `rightAsset`, with optional
`rightIssuer` and `rightParameters`. Validation and rolling features accept the
ordinary upstream source configuration. Rolling windows include the current row,
never future rows, reject duplicate times per group and omit unavailable first-row
lag/return. They are bounded batch features, not persistent streaming windows.
Matching uses normalized edit similarity, optional exact blocking, at most 2,000
comparisons and 200 returned pairs. Similarity scores are candidate-ranking hints,
not calibrated identity probabilities.

## ChartRenderApp and A2UI decision

ChartRenderApp is an AppCard because it owns a user-facing view, not just a bitmap
function. This implementation runs on the hosting member and declares
**kind=peer, shape=web**. Its reads list names the data space when an upstream
AssetCard supplies data. It serves `/`, `/chart.png` and `/chart.json`; unsupported
paths/methods are refused. URLs use the actual allocated port. Failures produce an
HTTP 503 rather than a fabricated chart. The page has a manual refresh link and
uses freshness-cached data; it is not a push stream.

The existing enterprise `bma-app-feed` implements the A2UI/view-feed path. A future
adapter should reuse that path to display the PNG through supported components and
add chart-selection/filter controls with declared actions. Setting AppCard.ui to
`a2ui` alone would not create its feed, surfaces or renderer. This standalone catalog
therefore leaves ui absent and does not depend on the enterprise feed/console. It
also avoids `assembled/static`, whose contract would contradict live dataset reads.
The current HTTP view has no identity-provider sign-on; its Host reports signOn=none.

## Instantiate without a notebook

All classes are under `ai.badmonkey.examples.cards`. Given a running SDK group:

```java
var host = new CatalogHost("analysis", g.id(), g.identity(), g.clock(),
    g.space("data"), g.discovery(), g::space);
try (var provider = host.start("profile", Map.of(
        "name", "sales-profile", "sourceAsset", "sales"))) {
    // Use the ordinary DataQuery client from another program.
    // provider.snapshot() exposes the card and lifecycle status.
}
```

`prepare` constructs and validates without advertising; `start` begins serving,
publication and renewal. Handles implement AutoCloseable. In the console,
`console.publishCatalog(config)` requires a Publish cell, stages the prepared
handle and commits it only after the cell succeeds, using existing publication
ownership. Preparing a model trains it explicitly; no agent prompt loop is involved.

Tests cover the algorithms and providers, path boundaries, quoted CSV,
ambiguous headers, SQL restrictions, standard query/operation clients over TCP,
typed model inference, output projection and retry, upstream composition, chart
HTTP/PNG output, Clojure hosting, guided notebooks, and resource closure.
