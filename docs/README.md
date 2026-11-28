# agentspaces-groovy documents

Written for: anyone who read the README and wants the rest of the story.

The README is short by design: what this is, the quick start, and how to add it to a build. Everything else lives here, one topic per document.

| Document | Written for | What it holds |
|---|---|---|
| [About agentspaces-groovy](about.md) | Groovy developers who build with agentspaces-groovy | What AgentSpaces is, and what this project adds to it. |
| [How to use AI with AgentSpaces](how-to-use-ai.md) | Groovy developers who build with agentspaces-groovy | Tested walk-throughs that build an agent, hand it work from another peer, and survive a crash. |
| [A one-file peer](a-one-file-peer.md) | Groovy developers who build with agentspaces-groovy | fleet { bind '127.0.0.1:7591' // agentspaces.bind security { profile 'dev-local' } // agentspaces.security.profile group('research-fleet') { //. |
| [The class form](the-class-form.md) | Groovy developers who build with agentspaces-groovy | @Ballot(space = 'votes') String judge(VoteCapability.Proposal p) { p.question().contains('ship') ? |
| [The Space API, in Groovy](space-api.md) | Groovy developers who build with agentspaces-groovy | space << entry // write under the space's default lease (10m; space.defaultLease = '2h') space.write(entry, '10m') // or lease: '10m'. |
| [Async](async.md) | Groovy developers who build with agentspaces-groovy | Every blocking verb and client wait has a twin returning a `CompletableFuture` on a virtual thread, which Groovy 6's `await` takes unchanged. |
| [The fleet DSL](the-fleet-dsl.md) | Groovy developers who build with agentspaces-groovy | Every keyword is the camel-case name of a starter property under `agentspaces.*`; a block is a nested group; a repeated keyword appends to a list. |
| [UI tuning and editor trial](console-ui-tuning.md) | Notebook users and UI maintainers | Compact controls, opt-in RSyntaxTextArea, incremental rendering, refresh scheduling, and measurement. |
| [Clojure recipes](../examples/recipes/clojure/README.md) | Clojure notebook users | AgentSpaces, data processing, collection/JSON, REST, beacon, and chart snippets. |
| [Clojure cells](console-clojure.md) | Clojure notebook users | `.clj` files, per-cell language selection, isolated namespaces, and Java space interop. |
| [Group card discovery](console-discovery.md) | Peer-service users | Card-first Fleet browsing, space binding filters, remote card metadata, and topology. |
| [Card attributes](console-card-attributes.md) | Notebook authors and group users | Appendix B metadata, full property inspection, and truthful publication fields. |
| [Reusable card catalog](console-card-catalog.md) | Notebook and JVM developers | Seven reusable providers, guided notebooks, standard clients and ChartRenderApp. |
| [Notebook publications](console-publications.md) | Notebook service authors | Managed Asset/Model/Agent/App cards, final Publish cells, revision routing, and headless serving. |
| [Console projects](console-projects.md) | Notebook collaborators | Project manifests, ZIP import/export, and a single HTML presentation with notebook chapters. |
| [The desktop console](console.md) | Groovy developers building P2P scripts | Multi-block editing, managed workers, fleet/space browsing, typed messages, recovery, and export. |
| [Clojure market suite](../examples/market/README.md) | Developers building financial data/model peers | Three offline Clojure notebooks with space-based data/tasks and Apache-2.0 Tribuo. |
| [Logistics readiness suite](../examples/readiness/README.md) | Developers building data/model peers | Three notebooks using DuckDB, FuzzyCSV, GINQ, XChart, and Tribuo with callable AssetCard/ModelCard contracts. |
| [Connect and charts](console-connect-charts.md) | Developers calling services and plotting data | REST, public OAuth/OIDC demos, deterministic fixtures, native charts, and HTML export. |
| [Working with Data](console-data-recipes.md) | Developers exploring enterprise data integration | Typed objects, space-to-space map/filter/reduce, and stored HTML reports. |
| [Visual workflow designer](workflow-designer.md) | Console workflow authors | Canvas, restricted JSON, catalog/live cards and notebook generation. |
| [Workflow APIs](workflow-api.md) | Groovy and Clojure developers | Managed workflow AgentCards, card dependencies, submission and lifecycle. |
| [Notebook workflow recipes](console-workflows.md) | Developers composing P2P scripts | Insertable source recipes, expected results, ownership, and prerequisites. |
| [Desktop packaging](desktop-packaging.md) | Desktop release contributors | Bundled Java images, native packaging, smoke tests, and release limits. |
| [The shell](the-shell.md) | Groovy developers who build with agentspaces-groovy | `fleet`, `spaces`, `space(name)`, `group(name)`, `agent(name) { }`, and `bind(agent)` are bound. |
| [Groovy constructs that meet the binder](groovy-constructs.md) | Groovy developers who build with agentspaces-groovy | Groovy constructs that meet the binder |
| [Building](building.md) | contributors who build this repository | Maven with `gmavenplus-plugin` 5.1.0 compiles the Groovy sources; JUnit Jupiter runs the tests (no Spock build exists for Groovy 6). |

- [Swing UX and performance review](console-swing-ux-review.md): implementation findings, component options, and a profiling plan.

- [Card services, agents and infrastructure examples](console-infrastructure.md)
