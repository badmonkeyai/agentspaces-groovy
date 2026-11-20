# Logistics readiness: three notebooks, three peers

Written for: developers building a contained data-asset and ML-service example with AgentSpaces Groovy.

Operations shares synthetic shipments. Data merges carrier feeds, analyzes them, and offers an AssetCard-backed dataset. Tribuo queries that dataset, trains a classifier, and offers a callable ModelCard. Each notebook owns its own peer. Cards advertise data/model services held by those peers; the cards do not create additional membership identities.

## Launch all three

Build the console, then launch it:

```bash
mvn -B -ntp -pl console -am package -DskipTests
console/bin/agentspaces-groovy-console
```

Click **Readiness notebooks** in the top menu. It opens Operations, Data, and ML tabs with separate available loopback ports and matching group configuration, without executing them. Run **Operations**, then **Data**, then **ML**. Allow discovery/replication to settle between tabs. The operations tab contains two optional consumer cells disabled for Run notebook; click their individual Run buttons after the providers are active.

The notebook sources are also available directly:

```bash
console/bin/agentspaces-groovy-console examples/readiness/operations.agconsole.json
console/bin/agentspaces-groovy-console examples/readiness/data.agconsole.json
console/bin/agentspaces-groovy-console examples/readiness/ml.agconsole.json
```

Those files use matching YAML beside them and ports 7761–7763. The menu creates fresh port configurations instead. Save the generated YAML somewhere permanent before reusing saved menu-created notebooks across application restarts. For another machine, use reachable seed/bind/beacon addresses and the usual security profile and identities. The checked-in example explicitly uses local development TCP.

## What each notebook does

| Notebook | Data and service |
|---|---|
| Operations | Publishes 32 synthetic Shipment records in `shipments`, starts a signed beacon, discovers AssetCard/ModelCard advertisements, and contains correlated query/prediction clients. |
| Data | Reads shared shipments, uses FuzzyCSV to align two carrier feeds’ column headers, runs DuckDB SQL in memory and GINQ over space records, publishes a snapshot in `assets`, serves bounded AssetQuery/AssetResult requests on `data-requests`, and renders an XChart outcome chart. |
| ML | Discovers and queries the asset, splits 24 training / 8 holdout rows by shipment id modulo four, trains a Tribuo CART tree (depth 4, minimum child weight 1, seed 42), measures accuracy, serves PredictionRequest/PredictionResult on `models`, publishes a ModelCard, and renders an XChart accuracy chart. |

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

The test runs the actual three notebook sources in separate worker JVMs/peers over TCP, discovers the signed services remotely, queries the data, trains Tribuo, calls predictions, checks the version/result and held-out split, and stops the model worker. `console/target/readiness-validation.json` records measured metrics and a prediction. The manual **Logistics readiness notebooks** CI workflow runs this integration. A desktop test verifies that opening the suite starts no peer and allocates separate configurations. Default verification executes the data-library check and includes the complete three-peer ML round trip by default.
