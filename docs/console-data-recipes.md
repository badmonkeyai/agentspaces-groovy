# Working with Data

Written for: developers using the notebook Recipe Book to explore data integration through AgentSpaces.

Expand **Data Recipes** on the left. Select **Working with Data** to start with heterogeneous records, or choose map/enrich, filter, reduce, or HTML reporting. Selection is read-only. Insert recipe adds instructions, Types, Seed sample data, and Transform/inspect cells. Configure/start the peer, then run them in order. Run notebook runs all enabled cells and their sample writes.

The selected notebook group/space is the input. **Output space** names an existing destination in that group. If left blank, the recipe chooses another known space or uses the input when no alternative is known. In the default notebook, catalogue → orders works immediately. The generated instructions and code state the chosen targets; insertion does not create spaces or change YAML.

| Recipe | Reads from input | Writes to output | Sample result |
|---|---|---|---|
| Working with Data | Customer, SalesOrder, Inventory | Seed cells write different typed objects into the input | Two customers, three orders, one stock item; includes strings, booleans, integers, doubles, and decimal amounts. |
| Map / enrich orders | Orders and customer reference objects | EnrichedOrder | Three orders carrying customer names and regions. |
| Filter / eligible orders | Orders | EligibleOrder | Only open orders worth at least 100: order o1. |
| Reduce / revenue by customer | Orders | Revenue | c1: two orders totaling 170; c2: one order totaling 80. |
| Generate an HTML report | Orders and customer names | Report | A self-contained HTML sales table with three rows and total 250; source values are HTML-escaped. |

Each insertion uses distinct record types. Seed creates a fresh batch id and applies it as an entry tag, keeping prior runs separate. The batch id lives in the shared binding for subsequent cells. Source reads select that tag and are capped at 200 entries per type. Transforms leave input objects readable and write output under the same batch tag with ten-minute leases. Rerunning Transform writes additional output entries; these are explicit batch examples, not exactly-once ETL jobs. Reseed to work with a new batch. Use the running reduction in AgentSpaces Features for continuously arriving contributions.

Reads observe this peer’s replica and are not a transactional snapshot across types or spaces. Larger datasets need explicit batching, correlation, and a completion contract. Money uses BigDecimal. The report body is stored as a typed object and printed as text, with no automatic file write or browser launch. Select its generated Report type in Space tools to inspect the body or copy it for presentation. Notebook HTML export also captures readable report entries within its normal bounds.

To distribute a data recipe, copy the generated Types and code preserving their package names, and configure the peers to join the same group. Independently inserting the recipe creates new types to isolate examples. After editing type definitions, Reset Context and rerun Types before the dependent cells.

The live data test executes all five recipes against separate catalogue/input and orders/output spaces. It checks retained source objects, enriched names, filter predicates, exact decimal totals, output types, and escaped report content. Groovy examples and the additional feature catalog have executable checks too.

```bash
mvn -B -ntp -pl console -am verify -Dtest=DataRecipeBookTest,WorkflowPaletteDesktopTest \
  -Dsurefire.failIfNoSpecifiedTests=false -Dconsole.desktop=true
```
