# Card services, agents and infrastructure examples

Written for: Groovy, Clojure and JVM developers building interoperable notebook services.

The console offers runnable Groovy and Clojure starters through **New**, **Load** and **Recipes**. Opening a starter writes source and configuration into a temporary project; it does not start peers or execute code. Run cells in order, inspect Fleet, and stop publisher cells to release their services.

## Find an example

- **New → New card service…** chooses a provider and language.
- **Load → More card examples · Groovy / Clojure** demonstrates JSON, validation, joins, rolling features, record matching, regression, anomaly detection, GINQ, HTML reports and paged CSV.
- **Load → LLM agents** publishes an offline gateway and a task-answering AgentCard.
- **Load → Checkpoint recovery** processes pages and replaces its worker while retaining progress.
- **Load → Managed deployment** installs a local workflow and activates it with the standard FlowManifest/FlowReconciler contracts.
- **Load → A2UI charts** publishes a chart surface feed, its AppCard and a separate browser preview.
- **Load → Large artifacts** publishes content-addressed bytes and a queryable manifest collection.
- **Recipes → Card Catalog** has provider starters in both languages; **Agents and Infrastructure** has the additional infrastructure blocks.

## Data services and optional packs

The base catalog supplies seventeen providers. `agentspaces-example-cards-ginq` adds an eighteenth through Java ServiceLoader and `CatalogProviderFactory`. A host can omit this pack; the console includes it. Existing SQL, chart and Tribuo dependencies remain in the base artifact.

`html-report` serves escaped, bounded HTML through DataQuery. Its example publishes that HTML as a separate static AppCard. `paged-csv` accepts a root-relative path, offset, limit and optional source version. Each page includes `_offset`, `_nextOffset` and `_sourceVersion`; pin the version on subsequent requests to detect source changes. Pages contain at most 200 rows and files are bounded to 64 MiB. Path traversal and symlink escape are rejected.

The GINQ pack compiles its query plans locally. Callers select `select`, `byRegion` or `highValue` and provide validated parameters; they never submit executable query source. Plans advertise saved-query AssetCards in addition to the base card. All use standard DataQuery clients.

## LLM task agents

`NotebookAgents.llm(group, configuration)` returns an ordinary bindable agent. Configuration supports `name`, `space`, `modelSpace`, `timeout`, `system`, `model`, `gatewayIssuer` and `maxTokens`. Submit `AgentProtocols.PromptTask`; read the correlated `PromptAnswer`.

The agent discovers a gateway, pins response issuers, and exchanges standard ModelRequest/ModelResponse records. Ambiguous gateways require an explicit issuer. A refusal becomes a final error answer. Model-requested tool calls are not executed. There are no provider credentials in notebook source.

The supplied mock is explicitly labeled **OFFLINE MOCK** and makes no model call. To use a real model, remove its publisher and join a properly configured gateway group with admission, routing, permissions and budgets. The example demonstrates the wire contract; it does not provision a provider or supply an autonomous tool loop.

## Recovery and deployment

`RecoverableBatches.worker(values, lane)` implements a bounded sum job over immutable numeric input. `fingerprint(values)` identifies that input. `resume(group, lane, job, hash, pageSize)` advances from the latest replicated checkpoint; re-run it until the final checkpoint is reached. Completion of a leased take writes its checkpoint atomically. The test suite replaces the originating peer while another replica retains the checkpoint.

A surviving replica and unexpired leases are required. This is an at-least-once, bounded batch example, not durable recovery after every peer is lost, nor exactly-once external side effects. It is not an unbounded event-time stream processor.

`WorkflowDeployment(group, definitions, authorizer)` registers installed code and attaches the core reconciler. `manifest(name, version, peers)` describes that installed definition; `activate(manifest)` publishes it and `retire(name, higherVersion)` withdraws bindings. Definitions must already be installed on each target host. Source and closures do not travel in manifests. The starter explicitly authorizes directives from its local peer; a production host must supply its own policy. The Clojure example submits work from Clojure while the managed definition installation cell uses Groovy.

## Surfaces and content

`NotebookSurfaceCharts.start(group, name, sourceAsset)` builds a real A2UI chart feed and a refresh-action binding. `console.publishSurfaceApp(...)` advertises that binding and its catalogs. An existing compatible A2UI host renders the feed; the console example inspects envelopes and also offers a separate ChartRenderApp browser preview.

`NotebookArtifacts.publish(group, bytes, name)` publishes up to 16 MiB using the content capability. `console.publishContentCollection(...)` advertises manifest summaries using the SDK collection provider. `NotebookArtifacts.verify(group, root)` fetches and verifies the bytes. Large payloads travel through content transfer, rather than being embedded in DataQuery rows. The starter uses memory storage and one-hour leases; configure durable content storage for longer retention.
