# AgentSpaces example card catalog

Written for: JVM developers embedding small reusable peer services.

This module builds `ai.badmonkey.agentspaces:agentspaces-example-cards`.
Packages under `ai.badmonkey.examples.cards.assets`, `.models` and `.apps` provide
CSV, table transforms, header alignment, profiling, named DuckDB queries, a Tribuo
classifier and ChartRenderApp, plus JSON/REST ingestion, validation, lookup joins,
rolling features, record matching, Tribuo regression and anomaly detection. `CatalogHost` owns standard ConnectorRuntime clients,
publication, typed model requests, HTTP resources and renewal.

It has no dependency on the notebook console, Groovy, Clojure or Spring.
Use its Java API in any SDK host, or use `console.publishCatalog` and the guided
Groovy/Clojure notebooks under Load in the console.

See [the catalog guide](../docs/console-card-catalog.md) for contracts, configuration,
limits, the AppCard/A2UI decision, plain Java usage and tests. The initial artifact
includes SQL, chart and ML dependencies; optional dependency packs are future work.

Build and test from the repository root:

```bash
mvn -pl card-catalog -am test -Dtest=CatalogAlgorithmsTest,NextCatalogAlgorithmsTest,RestJsonAssetTest -Dsurefire.failIfNoSpecifiedTests=false
```

Commons CSV is Apache-2.0; DuckDB is MIT; XChart and Tribuo are Apache-2.0.
The anomaly implementation also uses LibSVM (BSD-3-Clause).
Dependency artifacts retain their licenses/notices. No SMILE dependency is used.
