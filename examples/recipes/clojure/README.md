# Clojure console recipes

Written for: notebook users adding small Clojure patterns to AgentSpaces applications.

These `.clj` files are the canonical editable sources bundled in the console's
Recipes panel. They appear under **Clojure AgentSpaces**, **Clojure Data**,
**Clojure Recipes**, **Clojure Connect**, and **Clojure Charts**. Inserting a recipe
adds Markdown instructions and a Clojure code cell; it executes nothing. Clojure
single-file editors append the code to the existing input instead.

| Area | Files / patterns |
| --- | --- |
| AgentSpaces | `clj-space`: typed write/read; `clj-take`: leased task/completion; `clj-reply`: correlated request/reply; `clj-discovery`: AssetCard/ModelCard discovery; `clj-beacon`: managed join beacon |
| Data | `clj-data-map`, `clj-data-filter`, `clj-data-reduce`: read space entries, transform and publish typed output; `clj-data-report`: grouped report for Result/Objects and HTML export |
| Clojure | `clj-collections`: grouping/filtering/reduction; `clj-json`: Jackson JSON and explicit Java-map/keyword-map conversion |
| Connect | `clj-connect`: Java HttpClient REST request with connect/request timeouts and a truncated result display |
| Charts | `clj-chart`: native XChart bar chart, also available in HTML export |

Select the running peer's group/input space in Space Details. For Data recipes,
choose an existing **Output space** in the recipe panel. Palette insertion fills
those targets into the source. When opening a `.clj` file directly, edit its
`shop`, `orders`, and `results` targets to match your configuration. Source-only
recipes such as collections, JSON, and charts need no running peer.

Space/data examples use bundled Java `Item` and `Result` records from
`ClojureRecipeProtocol`, explicitly registered with the notebook. Replace these
with your application's wire records when adapting the pattern. Inputs are leased
for 60 seconds. The seed step checks known live ids before writing. Output writes
are explicit new entries, so repeated runs can produce repeated results until
their leases expire. The report returns a data-only map rather than embedding
unescaped user data into HTML.

The request/reply file shows both halves sequentially to make a self-contained
example. Move the provider half to another peer for distributed processing; the
matching request ID is the contract. For a continuously serving provider and
signed AssetCard/ModelCard examples, use the
[three Clojure market notebooks](../../market/README.md).

The REST example uses `https://httpbin.org/get` and includes no credentials. Edit
it for your endpoint. Tests replace the URL with a local fixture, so automated
verification has no external-service dependency. Timeouts bound waiting; the
example truncates the returned display after downloading the body. Use the
console's existing bounded connection helpers for large/untrusted responses.

`ClojureRecipesTest` executes every bundled recipe in the actual notebook worker,
checks typed results and the chart renderer, and stops managed resources.
