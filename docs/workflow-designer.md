# Visual workflow notebook designer

Written for: console users composing card-backed Groovy or Clojure workflows.

Choose **New → Workflow designer…**. The designer is a local, code-generating
wizard: arrange nodes, configure them, validate the pipeline, then generate a
notebook containing the protocol, provider publishers, workflow AgentCard publisher
and a sample client. Opening the editor and generating source execute no workflow
or provider code. Local-demo generation writes its configuration and sample files;
the peer starts only when you run the notebook.

## Build a pipeline

1. Set the workflow name, existing group/working space and output language.
2. Drag a stage or card from the left palette onto the canvas. Double-click also
   adds a node. Drag a canvas node to reposition it.
3. Select a node and edit its settings on the right. **Apply node settings** saves
   them; valid edits also carry across node selections and view changes.
4. Drag the right-hand output dot onto another box’s left-hand input dot. A
   preview line follows the pointer. You can also drag from an input dot back to
   its source output. Release on empty canvas to cancel. The
   **Connect** button remains an alternative: click source, then destination.
   Occupied ports, wrong directions and cycles are rejected with corrective help.
   **Disconnect** removes a selected node’s connections; **Delete** removes the node.
5. Use **Validate**, then **Generate notebook**. Review and save the new notebook.
6. With **Prepare a local demo peer** checked, click **Run notebook** in the
   generated tab. Its peer, working space and data space are already configured.
   For live-card workflows, configure the generated peer to join the original
   group, then run it.

For a first run, choose **Working example**, leave **Prepare a local demo peer**
checked, then **Generate notebook → Run notebook**. The sample returns value 14.
The local demo uses a fresh TCP listener, a separate development identity/group
founding, and the required working/data spaces. It does not copy another notebook’s
listener or identity. CSV/JSON catalog starters without root/path overrides receive
small sample files. The demo notebook and peer.yaml are saved together with a relative configuration
reference, so reopening the demo resolves its own configuration. Demo assets live
in that temporary directory; copy
file assets into your project and adjust provider.root for long-term use.

Live service nodes switch the editor out of local-demo mode. They need their
existing group configuration and cannot be used in a newly founded isolated demo.
Unresolved `<field>` parameters and missing CSV/JSON files are reported before a
notebook tab is created, with instructions to fix the responsible node.

The canvas starts with Input → Map → Output. For guided insertion, select a palette
stage and a canvas node, then choose **Insert after selected**. The editor rewires
the existing connection through that stage. A reduction can only be inserted just
before Output. You can also disconnect and reconnect manually.
The first version supports one connected linear pipeline, including one optional
terminal reduction. It rejects ambiguous branches, merges, disconnected nodes and
cycles. Fork/join and custom-function nodes need explicit semantics and are future
extensions.

## Cards and catalog starters

The palette distinguishes two sources:

- **Live** cards come from the active notebook's observed Fleet cards. Start/join
  the peer and use **Refresh live cards**. The imported dependency is pinned to
  its issuer; its group must match the designer's group. The workflow re-resolves
  the advertised card at runtime using the normal dependency resolver.
- **Catalog** starters instantiate services in the generated notebook. They produce
  separate managed Publish cells before the workflow Publish cell. Edit a node's
  `provider` object to override the starter's settings, such as CSV root/path,
  supplied rows, validation rules or model features. Provider type/name/group are
  managed by the designer. Review the generated provider cells before execution.

Callable live AssetCards must advertise DataQuery or AssetInvocation. Models can
be used through their companion standard invocation AssetCards. Generic AgentCard
protocols, AppCards, arbitrary model protocols and ChartRenderApp are not offered
as executable nodes in this version. The Fleet browser still displays their full
contracts. Card discovery is not a health guarantee.

Live invocation nodes use the first advertised operation initially; edit operation
and parameters to select another supported operation. Available input-schema fields
are prefilled with `<field>` placeholders when that hint can be read. Replace those
placeholders with literals or supported input bindings before running.

## Payload and stage semantics

The first generator deliberately uses one small, explicit payload shape, represented
by a distinct JVM record type at each processing stage:

```groovy
record Input(String runId, String key, double value, String rowsJson) {}
```

The generated protocol-definition cell is Groovy for both output languages; Clojure
stages consume these same interoperable JVM records. `runId` correlates the workflow
and reduction. `key` is available to card parameter mappings; it is not an implicit
second reduction key. A new sample submission uses a fresh runId and numeric value 7.

| Node | Settings and generated behavior |
|---|---|
| Input | Entry point; no worker is generated for the marker. |
| Map | `factor`: multiply the numeric value; preserve the other fields. |
| Filter | `minimum`: retain values greater than or equal to the threshold; consume rejected inputs without output. |
| Query | `logicalName`, optional `issuer`, `parameters`: query an AssetCard; put its row count in value and serialize rows into rowsJson. |
| Invoke | `logicalName`, optional `issuer`, `operation`, `parameters`, optional `resultField`: invoke the standard operation and store its result JSON. Select a numeric result field, such as prediction or score, or leave resultField empty to preserve value. |
| Reduce | Sum values per runId using the existing leased accumulator, with a ten-minute idle lease. Must be the last processing stage. |
| Output | Marks the result type; generates no consuming worker, preserving a terminal accumulator. |

Query/invoke parameter values are strings. The exact strings `$value`, `$runId`
and `$key` bind to the input payload; other strings remain literals. A selected
numeric invocation result field must exist and parse as a finite number through
the normal downstream numeric operations. Provider errors retain ordinary workflow
lease/retry behavior.

This version does not infer arbitrary schema conversions or emit custom function
bodies. It is useful for small data/count/score pipelines; general row-level mapping
and custom local function references remain extensions. Use the regular workflow
API in generated source for richer transformations.

## Graphical and description views

**Description · JSON** edits the same restricted model as the canvas: metadata,
nodes, whitelisted node settings, positions and explicit connections. Switching back
to Canvas applies the description. Invalid JSON or unsupported fields retain the
text view with an error message. Validate checks the complete pipeline; partial
canvas configurations can remain disconnected while being edited.

The description accepts no Groovy/Clojure source, expressions or remote class names.
Identifiers and the generated protocol namespace are validated, and source literals
are escaped by the existing language generators. Limits are 40 nodes/connections
and 256 KiB of description data. Provider configuration remains deployment data;
execution happens only when the user runs the generated Publish cells.

## Save, reopen and edit generated code

The generated notebook stores its design under `layout.workflowDesigner`. Saving a
normal `.agconsole.json` notebook, or including it in a project export, retains the
design. Reopen that notebook and choose **New → Workflow designer…** to edit it.
The editor uses a copy, so Cancel/closing it does not change the notebook.

Generation creates a new notebook tab. It does not overwrite hand edits to an
existing Publish cell. Arbitrary edits to generated code are ordinary source edits
and do not round-trip into the graph. To preserve a change across regeneration,
make it in the structured design when its schema supports that setting.

The graph is persisted notebook metadata in this first release, rather than a new
executable cell kind. A persistent workflow cell can reuse this model/editor later.
The generated cells use the existing [workflow APIs](workflow-api.md) and publish a
real binder-owned AgentCard. This tool introduces no scheduler, transport, authority
grant or remote code execution mechanism. Spaces and required capabilities still
come from the peer configuration; catalog services require the shared data space.

Before submitting work, the generated sample client checks dependency readiness.
Missing providers return a waiting-for-dependencies result with next steps and no
input submission. Start/join the providers, allow discovery to settle, then rerun
that cell. Readiness is not a guarantee against a later provider failure.

Sample clients use bounded waits. A terminal reduction client waits for its first
available snapshot; that snapshot can be partial and is not a finite-job completion
barrier. A filtered-out input can produce no output or accumulator. Timeout stops
waiting, not the work.

## Verification

`WorkflowBlueprintTest` checks restricted descriptions, deterministic source,
invalid graphs, both languages, catalog-backed queries, map/filter/reduce and model
parameter binding. `WorkflowDesignerTest` exercises node settings, the graphical/text
round trip and source generation on the Swing event thread, and renders the editor
for visual inspection.

```bash
mvn -pl console -am test \
  -Dtest=WorkflowBlueprintTest,WorkflowDesignerTest \
  -Dsurefire.failIfNoSpecifiedTests=false
```

## Matched example-suite designs

The Readiness and Clojure Market loaders now include a fifth **Workflow** notebook.
Run Operations, Data and ML, then Workflow. Its saved graph also appears under
**Suite designs** in the designer. Both use real suite AssetCards and prediction
tools, plus a packaged DataValidationAsset. They require the existing suite group;
the isolated local-demo checkbox stays off. See the [readiness example](../examples/readiness/README.md)
and [market example](../examples/market/README.md) for contracts and expected results.

**Select** chooses a row from the upstream rowsJson array using a numeric sort
column, ascending/descending order and a stable key-column tie-break. Configure
sortBy, descending, keyColumn and valueColumn. It preserves runId, places the
selected row identifier in key, its chosen numeric field in value, and the full
selected row object in rowsJson. It rejects empty/oversized tables and missing or
non-finite selection fields.

Invocation parameters can use `$row.fieldName` to read a scalar from that selected
row. These bindings are literal field lookups, not executable expressions. Numeric
features still pass through the provider's own validation. Model output replaces
rowsJson with the prediction result; the selected key remains available.
