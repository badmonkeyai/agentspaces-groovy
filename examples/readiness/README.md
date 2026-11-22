# Logistics readiness: four notebooks, four peers

Written for: developers building a contained data-asset and ML-service example with AgentSpaces Groovy.

Operations shares synthetic shipments. Data merges carrier feeds, analyzes them, and offers an AssetCard-backed dataset. Tribuo queries that dataset, trains a classifier, and offers a callable ModelCard. Report consumes both cards to produce a dispatch brief and publishes that HTML snapshot as an AppCard. Each notebook owns its own peer. Cards advertise data/model services held by those peers; the cards do not create additional membership identities.

## Launch all four

Build the console, then launch it:

```bash
mvn -B -ntp -pl console -am package -DskipTests
console/bin/agentspaces-groovy-console
```

Click **Readiness notebooks** in the top menu. It opens Operations, Data, ML, and Report tabs with separate available loopback ports and matching group configuration, without executing them. Run **Operations**, then **Data**, then **ML**, then **Report**. Allow discovery/replication to settle between tabs. The operations tab contains two optional consumer cells disabled for Run notebook; click their individual Run buttons after the providers are active.

The notebook sources are also available directly:

```bash
console/bin/agentspaces-groovy-console examples/readiness/operations.agconsole.json
console/bin/agentspaces-groovy-console examples/readiness/data.agconsole.json
console/bin/agentspaces-groovy-console examples/readiness/ml.agconsole.json
console/bin/agentspaces-groovy-console examples/readiness/report.agconsole.json
```

Those files use matching YAML beside them and ports 7761–7764. The menu creates fresh port configurations instead. Save the generated YAML somewhere permanent before reusing saved menu-created notebooks across application restarts. For another machine, use reachable seed/bind/beacon addresses and the usual security profile and identities. The checked-in example explicitly uses local development TCP.

## What each notebook does

| Notebook | Data and service |
|---|---|
| Operations | Publishes 32 synthetic Shipment records in `shipments`, starts a signed beacon, discovers AssetCard/ModelCard advertisements, and contains correlated query/prediction clients. |
| Data | Reads shared shipments, uses FuzzyCSV to align two carrier feeds’ column headers, runs DuckDB SQL in memory and GINQ over space records, publishes a snapshot in `assets`, serves bounded AssetQuery/AssetResult requests on `data-requests`, and renders an XChart outcome chart. |
| ML | Discovers and queries the asset, splits 24 training / 8 holdout rows by shipment id modulo four, trains a Tribuo CART tree (depth 4, minimum child weight 1, seed 42), measures accuracy, serves PredictionRequest/PredictionResult on `models`, publishes a ModelCard, and renders an XChart accuracy chart. |
| Report | Discovers both providers, queries the 32-row asset through its card, remotely scores the eight lowest-slack shipments, charts risk counts, records card/issuer/latency provenance, and publishes an HTML dispatch brief as an AppCard. |

FuzzyCSV aligns a misspelled `shipmnt_id` column to `shipment_id`. It does not fuzzily merge shipment identities. The notebook verifies the merged schema and 32-row count. DuckDB creates an in-memory table with parameterized inserts and bounds returned rows to 200; no persistent database is created. The remote asset service answers a fixed snapshot query, while the SQL in the notebook is local editable code.

The Tribuo example uses normalized features `[utilization, distanceKm/1000, slackHours/48]`, with class 0 READY and class 1 AT_RISK. Feature data excludes the label. Held-out rows never enter training. A local test run measured 8/8 correct (1.0) on this small synthetic holdout; this measures the example, not operational model quality. Inspect the printed metrics each time. Changing the fixture/features/model should also change the demo version.

## Discoverable contracts

Both cards are signed with their serving peer’s identity, refreshed every 20 seconds, and leased for 60 seconds. Stop the publishing worker cell to close its agent and refresh scheduler. Previously cached cards can remain visible until TTL expiry. A client timeout does not cancel a remote request or trigger an automatic resend.

Shared Java records live in `ai.badmonkey.agentspaces.groovy.console.readiness.ReadinessProtocol` and are compiled into the console artifact. Another JVM agent can use that protocol class or reproduce the same fully qualified record definitions. The schema names in the cards identify those wire records. AssetCard.shape is `readiness.row.v1`: JSON rows contain `shipment_id` (string), `utilization`, `distance_km`, `slack_hours` (finite numbers), and `late` (0/1). Its access metadata also identifies the optional typed Shipment copies in the assets space.

| Service | Advertisement routing metadata | Request / result |
|---|---|---|
| `logistics-readiness` | AssetCard `access`: mode, space, requestType, responseType, asset | AssetQuery(requestId, asset) → AssetResult(requestId, asset, rowsJson) |
| `readiness-cart`, version `demo-v2` | ModelCard `limits`: features, normalization, space, requestType, responseType; engine `tribuo`, task `classify`, modality `tabular` | PredictionRequest(requestId, model, utilization, distanceKm, slackHours) → PredictionResult(requestId, model, version, late, label) |

Use the discovered card’s space and verify its request type before writing. Correlate replies on requestId and check returned model/version. Invalid non-finite, negative, or out-of-range utilization inputs return class -1 / INVALID_FEATURES. The classification service uses this typed tabular contract; chat clients need an adapter to it.

The dataset and trained model are in-memory snapshots. Rerun analysis/training and replace the publishing worker to update them. Entries have finite leases. There is no external-effect exactly-once promise or arbitrary remote SQL/model-file execution.

## Libraries and packaging

The console includes DuckDB JDBC 1.2.0, FuzzyCSV 1.9.1-groovy4 (its merge path tested with the console’s Groovy 6 runtime), Groovy 6 GINQ/SQL/JSON modules, and XChart 4.0.4. Older Groovy transitive runtimes are excluded. XChart backs the notebook’s category-bar renderer through the existing data-only chart result protocol, preserving headless workers and HTML export. Existing Java2D plot types remain available.

Tribuo 4.3.2 is Apache-2.0 licensed and bundled by default. The classification-tree module supplies a pure-Java CART classifier. Its added runtime dependencies use Apache or BSD licences, as recorded in [the ML dependency ledger](../../console/THIRD-PARTY-ML.md). The build rejects the retired SMILE dependency. No serialized model loading or native ML runtime is required.

## Verification

```bash
mvn -B -ntp -pl console -am verify \
  -Dtest=ReadinessSuiteTest \
  -Dsurefire.failIfNoSpecifiedTests=false
```

The test runs the actual four notebook sources in separate worker JVMs/peers over TCP, discovers the signed services remotely, queries the data, trains Tribuo, calls predictions, checks the version/result and held-out split, and stops the model worker. `console/target/readiness-validation.json` records measured metrics and a prediction. The manual **Logistics readiness notebooks** CI workflow runs this integration. A desktop test verifies that opening the suite starts no peer and allocates separate configurations. Default verification executes the data-library check and includes the complete four-peer card-composition round trip by default.

### Discovery during startup

ML cell 3 checks for Data's AssetCard and the 32 replicated `assets` rows before
sending a query. Missing discovery, incomplete replication, or a pending reply
returns a normal **not ready** result with the cell to rerun. A response read waits
at most one second per attempt. Repeated clicks reuse the pending request for its
30-second lease instead of creating a task on every retry. The training, serving,
and chart cells also return **not ready** until their upstream values exist.
Once the handoff returns **ready**, run the remaining cells or Run Notebook again.
The integration test runs the whole ML notebook before Data publishes, checks that
it skips safely, then reruns the handoff and completes training after Data starts.

The Operations provider-client cells retain their bounded discovery wait. Keep
Data's **Publish data snapshot and AssetCard** and Tribuo's **Serve predictions and
publish ModelCard** workers active with matching group identities and reachable
TCP seeds. Open a new readiness suite to load updated source and configuration.

### Notebook organization and results

All explicit imports now live in the first code cell, **Imports and shared wire
types**. Run setup first when executing cells individually. The console carries
imports across cells in the same notebook generation; Reset Context clears them.
The action cells use spaced code, comments, and explicit returned maps/lists/records.
Choose **Objects** beside Result to navigate returned values, or use the bottom
Objects tab for the latest result. The setup registers the same shared wire classes
plus `EvaluationResult` for the browsable ML holdout report.

Pane icons at the upper right independently toggle Project/Fleet, Space Details/Chat,
and execution output. Focus mode hides all three and restores the prior layout
on the next click. Saved notebook copies retain their original source; open a new
built-in readiness suite to load these organized examples.

### Inspecting ML results

The ML notebook defaults Space Details to **readiness / model-evaluation /
EvaluationResult**. Training publishes eight held-out prediction records with actual
and predicted classes, correctness, and the input features. They expire after ten
minutes. Rerunning training replaces this demo model's old report. All four peer
configurations include the report space, so collaborators can browse it too.
The `models` lane carries prediction requests/replies; an empty lane is normal
before requests. The Data peer's persistent input snapshot is in `assets` as
`Shipment` records. A matching local type must be selected to see those objects.

The training Result includes confusion counts, per-class support, AT_RISK precision
and recall, and a majority-class baseline chosen using training labels only. The
Objects tab exposes each held-out prediction. The XChart cell displays the four
confusion counts on a zero-to-eight axis instead of one oversized accuracy bar.
The deterministic synthetic labels can yield 100% accuracy on these eight rows;
that is measured behavior, not evidence of operational model quality.

Open a **new readiness suite** after updating the console: saved notebooks and
already-running peers keep their old source/configuration and lack the report space.

### Final Publish cells

Data and ML now end with cells whose role is `publish`, backed by the shared
[notebook publication API](../../docs/console-publications.md). The cards declare
revision-specific request tags; the example clients send those tags. Use the
Publications tab in Space Details to inspect the active revision and endpoint,
stop it, or navigate to its publishing cell. The notebooks also declare serving
prerequisites, so an exported `project.json` can run with `--serve-project`. Open
a new built-in suite to load this source and metadata; existing saved copies keep
their original code.

## Capstone: developing, publishing, consuming

Follow the four tabs from left to right. Data's final Publish cell turns its prepared
snapshot into an **AssetCard** with a typed query endpoint. ML consumes that contract,
trains locally, then its final Publish cell offers a **ModelCard** with inference wire
types. Report starts as a fresh fourth peer and composes those services through
`console.request`; it does not read `assets` directly or reuse another kernel's state.

Run Report after both providers are active. Its assembly Result/Objects shows eight
shipments ranked for review, the source card IDs and issuers, model version, source
row count and measured client latency. The chart shows predicted risk counts. The HTML embeds it alongside the model card’s advertised evaluation metrics, keeping model validation separate from this inference run. Its
final Publish cell creates the **readiness-dispatch-brief AppCard**; inspect it in
Fleet → Cards and use the URL returned by Publish to open the HTML brief. You can
also print all four notebook tabs into one four-chapter HTML presentation.

The queue selects the lowest slack before inference and never sends the `late`
target. These inference results are not a new accuracy score. A cold or pending
provider yields **not ready**; rerun assembly, then chart and Publish. Requests have
three-second response waits and 30-second leases. A retry sends new IDs; a timeout
does not cancel prior requests. No partial report is published. The HTML is an
escaped, immutable snapshot: refresh assembly and Publish to replace it. App URLs
use allocated loopback ports by default and are reachable on this machine only.
Stopping the publishing cell closes its HTTP server and stops AppCard renewal.
Open a fresh built-in suite to get the fourth tab; saved notebook copies retain
old source. Keep Operations, Data and ML running throughout the walkthrough.
