# Card attributes in the notebook console

Written for: notebook authors publishing services and users inspecting group cards.

The attribute inventory is [cards SRAD Appendix B](../../docs/systems-engineering/srad/cards.md#appendix-b-the-four-cards-every-property).
The inspector derives field names and ordering from the four current Java records,
so it follows the actual wire schema rather than maintaining a shorter UI subset.

## Inspect a group card

Select a card in **Fleet → Cards**. The right pane opens **Space Details → Card
details → Properties**. Every top-level field is listed; expand maps, lists and
nested records to inspect values. Select a leaf to read longer text below. The
**Raw card** tab retains the captured JSON and group/issuer/binding summary.
Expansion and selection are retained when a card renews. Observation is local and
eventually consistent; inspecting a card executes none of its services.

The view includes identity/group/issue/TTL and the following kind-specific fields:

| Kind | Properties |
|---|---|
| AgentCard | agent, description, goals, consumes, produces, costHints, spaceBindings, agentPublicKey, actions, agentCertificate, ui, spill, threads |
| ModelCard | name, version, tasks, modality, limits, licence, provenance, evals, costHints, residency, engine, servers |
| AssetCard | asset, uri, description, shape, freshness, costHints, access |
| AppCard | name, kind, shape, owner, reads, actions, idpClient, url, pkg, version, views, ui, host, origin, formats, spill |

Nested values include CardAction.contract pre/post/cost/methods, UI components and
controls, AppCard host/origin, and spill root/size/parts. Unknown values in open maps
remain visible. Missing optional values say **Not declared**. Spilled values name
their parts-document root. **Load full details** fetches them explicitly through verified discovery, with the peer’s fetch size limit and an eight-second wait. A failed fetch retains the stub.
The existing bounded observation snapshot can truncate large values; truncation
markers and capture-limit status are shown instead of claiming a complete fetch.

## Publish supported attributes

All publishers derive id, issuer, group identity, issued and TTL from the running
peer. `group` selects a configured group; it is not an arbitrary GroupId override.
Identity, timing and spill overrides are rejected. The runtime owns renewal and
signing; declared metadata is not authorization or registry admission.

| Publisher | Author-supplied fields | Provider-derived fields and limits |
|---|---|---|
| `publishAsset` | uri, description, shape, freshness, costHints, access; snapshot and typed/protocol options | Actual wire asset identity, routes, mode, revision and row count. Conflicting route metadata is rejected. Standard snapshot freshness must be a positive ISO duration and controls the ConnectorRuntime result lease. Standard snapshots do not claim unsupported query parameters. |
| `publishModel` | name, version, tasks, modality, limits, licence, provenance, evals, metrics, costHints, residency, engine | Typed route and revision, serving peer and notebook hash. Metrics merge into evals. Extra limits/provenance fields are preserved. `admittedBy` cannot be asserted by a notebook; registry admission is separate. Servers must identify the actual local serving peer. |
| `publishAgent` | name/version for publication lifecycle; a running binding | Adopts the binding's complete AgentCard, including actions/contracts, UI, keys/certificate and spill when present. Configure those on the native agent before binding; conflicting post-binding overrides are rejected. Binding must belong to this notebook peer and group. |
| `publishApp` | name, version, owner, pkg, optional origin (Origin record or map), HTML and HTTP bind options | Actual URL and Host, including allocated port, host peer, publication time, `signOn=none`, `status=serving`. The provider is assembled/static and serves text/html. Live reads/actions/views, A2UI and identity-provider sign-on are rejected rather than advertised without implementation. |

String-map attributes accept scalar string/number/boolean values and encode them as
strings. Nested map values are rejected where Appendix B requires Map<String,String>.
The Java card constructors still validate the wire fields and their bounds.

For example, a classifier can declare `limits:[batch:'8']`,
`provenance:[upstream:'synthetic', weightHash:'sha256:...']`,
`evals:[accuracy:'0.7']`, `costHints:[latencyMs:12]`, and
`residency:[sites:'local']` alongside its typed prediction callback. These fields
appear in the discovered ModelCard and inspector; they do not change its task into
chat or make an unimplemented service available.

The existing static report publisher intentionally cannot generate every possible
AppCard connection type. The inspector can display peer/fed/gateway AppCards,
agent action contracts, attestation and UI metadata produced by other providers
without pretending that this notebook's static HTML server implements them.


## Use an observed capability

Fleet's context menu offers **Add operation to cell** for each advertised
`invoke-ops` operation, **Add action to cell** for invocable AgentCard actions,
and **Add chat thread to cell** for declared conversations. Action scaffolds
require a locally defined request record and response class before they send
anything. `console.invokeAgentAction(group, card, action, request, Response,
timeout)` checks the action's type pair and routing, correlates shared fields,
and accepts results only from the advertised issuer. It is for correlated
request/reply actions; thread-watching chat is a conversation instead.

**Open app** opens only an HTTP(S) host URL in the system browser. App sign-on
stays with its host. Card inspection displays expiry separately from local
service status and never asserts governed admission. The Fleet space filter
includes AgentCard thread spaces.
