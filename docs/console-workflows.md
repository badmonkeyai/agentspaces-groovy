# Notebook Recipe Book

Written for: developers composing AgentSpaces patterns from the desktop notebook.

The **Recipe Book → AgentSpaces Features** section contains source examples of choreography through typed space entries. It follows the vocabulary in the workspace’s `AgenticWorkflow.md` and `srad/agentspaces-workflow-builder.md`, using the shipped Groovy API exercised by `AgentDslTest` and `AnnotationPassthroughTest`. It introduces no workflow scheduler or new wire protocol.

| Recipe | Pattern and observable result |
|---|---|
| Beacon / share a fleet | A managed BeaconServer publishes the current peer’s signed join document and prints its URL. |
| Work queue / competing workers | A leased take consumes Input and produces Result containing `processed:7`. Other peers can bind the same worker shape to share work. |
| Publish / subscribe | Notify produces `observed:7` while leaving Input readable; separate subscribers can react independently. |
| Two-stage pipeline | Input becomes Intermediate and then Result containing `stage-two:14`, without direct stage calls. |
| Filter / route | Two explicit predicates route values at least five to `high` and smaller values to `low`. |
| Fork / correlated join | Notify emits Left and Right with the same id. A leased join consumes matching branches and produces `joined:21`. |
| Running reduction | Tagged contributions 3 and 4 fold to Total 7 per correlation key. `Reductions.current` selects the current accumulator, whose idle lease is two minutes. |
| Request / correlated reply | A requester writes a unique id and waits up to ten seconds for the matching processed reply. |
| Typed spaces | Write a tagged typed record with a lease, then inspect entry metadata. |
| Subscriptions | Manage a notification subscription and write a sample event; Stop releases the subscription. |
| Discovery | List observed agent cards and capability providers. |
| Content | Publish/fetch bytes; requires `agentspaces.content.enabled: true`. |
| Voting | Propose and cast a ballot in a one-voter example; configure a `votes` space first. |
| Fleet aggregation | Start a push-sum epoch and inspect an estimate within one second. Other participants are needed for convergence. |
| Async read | Write a record, then wait on a bounded asynchronous read. |
| Semantic discovery | SemanticClient queries group providers with a five-second deadline; configure the local semantic-discovery capability first. |

Select a group and existing space in the explorer/tools, select a recipe, then insert. Before startup, the palette can use the default tutorial’s configured target. Recipes do not create spaces or change peer YAML. A blank notebook needs an explicit target before inserting a workflow. Beacon needs a running peer when executed; semantic discovery additionally needs `agentspaces.capabilities.semantic-discovery: true` followed by a peer restart.

Each core recipe inserts four cells: instructions, uniquely namespaced records, the managed worker, and a sample input/result check. Run the code in that order, or use Run notebook to execute all enabled code in document order. The sample writes real entries with fresh correlation ids. Rerunning it sends more work. Shared types are imported explicitly in dependent cells; after editing record definitions, Reset Context and rerun Types and the worker.

To distribute a recipe across peers, copy the inserted Types and Worker cells while preserving the record package, and configure the same group/space with the normal seeds or beacon URL. Independently inserting the recipe on another peer generates a new namespace and therefore a different protocol; copying the cells shares the protocol intentionally.

Workers bind to the explicit target group and are registered with `console.manage`, so Stop, replacement, Reset Context, and notebook close release their handles. Records are distinct between recipe insertions and do not consume the default shop’s orders or products. Entries expire under their leases; stopping workers does not erase prior entries.

A leased take or join can retry after a failure. External effects need application idempotency; these recipes do not promise exactly-once external work. A bounded reply wait is not cancellation. Reduction state expires after an idle lease and starts over on later input. Ordered coordination, human approval, saga compensation, and model execution need additional configuration or application-specific contracts; the initial palette does not invent those settings.

HTML export captures notebooks containing multiple recipes. Exporting one executable Groovy script still applies the exporter’s single-package checks; consolidate packages/imports or export an individual recipe when combining independently generated type packages.

The executable catalog test runs every core worker/sample against a real isolated notebook peer and checks the expected result, including both route branches, non-consuming notifications, correlated joins, and the current reduction. The existing beacon and semantic tests cover those integrations. Additional feature checks run content, voting, aggregation, discovery, subscription, and async APIs with their prerequisites enabled. The desktop test checks that selection is inert, insertion preserves the configured target, and the first editor becomes visible.

```bash
mvn -B -ntp -pl console -am verify -Dtest=WorkflowRecipesTest,WorkflowPaletteDesktopTest \
  -Dsurefire.failIfNoSpecifiedTests=false -Dconsole.desktop=true
```

Use a desktop display, or xvfb on Linux. `WorkflowRecipes` is the source catalog and `WorkflowPalette` is its desktop presentation; add a recipe with its runtime check so the displayed example and tested source remain identical.

## Other sections

**Data Recipes** contains Working with Data, map/enrich, filter, reduce, and stored HTML reports. These use real source/destination spaces, batch tags, leased records, and bounded local reads. See [Working with Data](console-data-recipes.md).

**Groovy Recipes** contains collections, closure composition, escaped CSV generation, and date parsing/validation. They run without a peer and perform no file writes. Insert them as notebook cells, or append them to Simple Groovy without replacing existing source.

**Connect** adds REST, REST-to-space import, OIDC metadata, and OAuth2 client credentials. **Charts**, the final category, adds native static line/bar/scatter/histogram/pie plots and a space-derived chart. See [Connect and charts](console-connect-charts.md) for the public demos, build checks, and rendering tradeoffs.

## Managed workflow AgentCards

The **Workflows** recipe category adds Groovy and Clojure definitions with named stages, version isolation, standard card dependencies and one Publish-cell lifecycle. See [Workflow APIs](workflow-api.md) for definitions, publishing, submission and architecture boundaries.
