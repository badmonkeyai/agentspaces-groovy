# Notebook publications

Written for: notebook authors turning prepared data, models and workers into discoverable peer services.

A notebook worker is the peer. Its final **Publish** cell owns one or more running
providers and the cards describing them. Notebook roles are hints stored in
`document.publication`; the executable publisher determines the real contract.
The ready-made Data and ML notebooks in both Readiness and Clojure Market now end
with Publish cells and include primary-role and serving-profile metadata.

Each block notebook has a card-path selector and a role badge on its editor tab.
Unassigned notebooks offer **AssetCard** and **ModelCard** as the recommended paths:
prepare/validate/publish data, or prepare features/train/evaluate/publish inference.
**Advanced paths** contains AgentCard (custom task handlers and actions) and
AppCard (application/report construction and serving code). The console supports
those roles, but their implementation generally requires more notebook code.
Choose the path to change the saved authoring intent; it does not rewrite existing
cells, activate a service, or stop previously published exports. Live state is
shown separately in Publications. Simple script editors retain a Script badge.

Use the notebook toolbar's **Publish…** menu or the publisher entries in Recipes.
Insertion starts nothing. For manually written code, set **Cell actions → Cell
role → publish**. Run earlier preparation cells first, then explicitly run Publish.
The publisher starters are Groovy cells and work in mixed-language block notebooks;
Clojure calls the same map-based methods directly.

## Asset publication

```groovy
console.publishAsset {
    name 'prepared-orders'
    version '1'
    group 'shop'
    space 'orders'
    description 'Validated rows prepared by this notebook'
    shape 'orders.rows.v1'
    snapshot(dataRows)
    freshness 'snapshot'
}
```

The API snapshots rows as JSON before activation, computes a SHA-256 digest,
registers a typed DatasetQuery/DatasetReply worker, and publishes a signed AssetCard.
The default Java wire records live in `publication.PublicationProtocol`. A request
has `requestId` and `asset`; its reply has `requestId`, `asset`, `revision` and
`rowsJson`. The card's access binding describes the actual space, wire types,
correlation field, revision routing tag, snapshot digest, row count and version.

Use `schema: SomeRecord` to validate every row's class, or `shape: 'your.schema.v1'`
for a map-based dataset. Clojure keyword map keys become JSON names without the
leading colon. Cycles, duplicate normalized keys, non-data objects, excessive
nesting/items and non-finite numbers are rejected rather than truncated. Custom `requestType`/`responseType` records require a
`reply` callback receiving `(request, frozenRowsJson)`. Both records need a String
`requestId`, and the returned response must have the same ID. `entrySpace` and
`entryType` can describe an additional browsable snapshot location. The API does
not write that second snapshot automatically.

This first implementation serves a bounded full snapshot: at most 200 rows and
2 MiB of serialized data. It does not infer arbitrary SQL/paging semantics, upload
large datasets automatically, or turn closures into portable wire schemas. Large
content should use explicit content-swarm references and an application contract.

The Clojure equivalent uses keyword or string keys:

```clojure
(.publishAsset console
  {:name "prepared-orders" :version "1" :group "shop" :space "orders"
   :shape "orders.rows.v1" :snapshot [{:id "A" :amount 42}]})
```

## Model, Agent and App publications

`console.publishModel(spec)` requires a request record, response record, request
space and `predict` callback. Its ModelCard carries task/modality, engine, licence,
provenance, evaluation metrics and the derived endpoint. The callback can be a
Groovy closure or a Clojure function. Capture the prepared trained model in a local
value before constructing the callback; publication cannot freeze arbitrary live
objects or prevent closures from reading mutable notebook globals. The readiness
and market examples train actual Apache-2.0 Tribuo models before publishing.
The Model starter expects prepared state from the Groovy readiness ML notebook and
returns not-ready rather than advertising an untrained placeholder.

`console.publishAgent([name: ..., group: ..., binding: boundAgent])` adopts a running
binding. The existing agent binder supplies the actual AgentCard, identities,
actions and schemas. The publication owns its cleanup and reports its lifecycle.
Native AgentCards retain native action invocation and renewal semantics; they do
not use the Asset/Model request helper below. Binding itself already advertises
its AgentCard, so it is not an unpublished staging step.

`console.publishApp([name: ..., group: ..., html: presentation])` starts an HTTP
server for a self-contained HTML artifact and advertises `kind=assembled`,
`shape=static`, and `formats=[text/html]`. The descriptor includes the artifact
hash and actual URL. This is a hosted snapshot, not a live editor or interactive
A2UI renderer. It serves loopback by default; use a reachable `host`, or separate
`host` and `advertisedHost`, for other machines. HTML is limited to 16 MiB and the
server applies a script-free content security policy. Stop closes its HTTP server.
The static server has no HTTP authentication: card discovery follows group
visibility, while HTTP access follows the bound address.

All four methods accept Groovy map arguments; the Groovy closure DSL also supports
single-value properties. Asset DSL additionally supports `snapshot rows, schema:
YourRecord` and `query YourRequest, returns: YourReply, space: 'requests'`, with a
separate `reply` callback for custom wire records.

## Invocation and lifecycle

```groovy
import ai.badmonkey.agentspaces.groovy.console.publication.PublicationProtocol.*
def card = group('shop').discovery().find(AssetCard) { it.asset() == 'prepared-orders' }.find()
def reply = console.request('shop', card,
    new DatasetQuery(UUID.randomUUID().toString(), card.asset()),
    DatasetReply, Duration.ofSeconds(3))
```

Discover a card first; check for absence while peers assemble. `console.request`
validates group and wire types, writes a leased request with the advertised
revision tag, and returns an Optional correlated response. A timeout is not an
automatic resend. Generic model clients must use the declared typed contract;
a classify ModelCard does not imply compatibility with a chat/ModelRequest API.

A Publish cell prepares new providers under unique routing tags, then activates
its Asset/Model/App advertisements after the complete cell succeeds. Preparation
or evaluation failure closes the new resources and leaves the prior scope running.
Successful activation fences the prior revision's renewal and closes the prior
scope. A not-ready Publish cell with no replacement keeps its previous scope.
Card IDs include issuer identity, so different peers can publish the same name.
Bump the declared version when changing your public protocol.

This is not a distributed transaction across multiple advertisements. A failure
while activating several exports can leave briefly cached new cards until TTL
expiry. Binding cleanup can also fail; the console reports that failure rather
than promising a clean cutover. Requests already addressed to an old revision can
time out during replacement; rediscover and decide explicitly whether to retry.
Native Agent bindings follow the binder lifecycle described above.

Cards have a 60-second TTL and renew every 20 seconds. Renewal errors mark a
publication degraded and are retried on later ticks. A stopped provider cannot
renew. Stop, Reset Context, peer restart and notebook closure release resources;
old cached cards age out by TTL rather than being treated as instantly withdrawn.
A returned publication descriptor is inert data; it contains card, source and
notebook hashes, revision, contract, state and timestamps rather than live objects.
Stopped history is bounded as new publications are prepared.

Space Details' **Publications** tab shows descriptors, marks source edits as
**changes pending**, and offers navigation to the publishing cell and Stop.
Running peer snapshots and HTML exports include publication descriptors. Projects
retain source, roles and serve profiles; opening a project never republishes.

## Serving without the editor

```sh
console/bin/agentspaces-groovy-console --serve notebook.agconsole.json --yaml peer.yaml
console/bin/agentspaces-groovy-console --serve-project project.json
```

Both paths work with `java.awt.headless=true`. They explicitly execute notebook
source in isolated workers and remain running to serve requests. A single notebook
uses `--yaml` or its saved configRef. A project restores configurations and runs
notebooks in manifest/tab order; seed-only notebooks may have no publication, but
the complete project must finish with at least one active publication. Failure
closes all workers. Shutdown closes their providers. A worker exit terminates
serving rather than leaving a false ready parent process.

By default serving runs enabled setup cells, waits for declared prerequisites,
then runs other enabled code cells in order. It does not repeatedly execute cells.
`layout.serve.cells` can name a subset of distinct enabled code cell IDs. Define
`layout.serve.waitFor` with group plus asset/model name, or space/type/minCount;
waits default to 20 seconds and use already registered local record types. Setup
must register those types. The supplied suites declare their input requirements.
The launcher prints a `PUBLICATIONS` JSON line after activation. Runtime models
are recreated by source; this is not a saved heap, model-weight checkpoint, or
container orchestrator.

Tests cover remote service calls, failed and successful replacement, independent
same-named assets, the starter cells, headless CLI serving, full headless market
project startup, and publication status/pending edits in Swing.
