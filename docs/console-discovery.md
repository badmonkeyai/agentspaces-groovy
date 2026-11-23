# Viewing advertised group cards

Written for: console users discovering the data, models, agents and applications offered by peers.

The primary discovery view is **left panel → Fleet → Cards**. It groups the
selected notebook peer's locally observed cards by P2P group, with **AssetCards**
and **ModelCards** first and automatically expanded when they appear. AgentCards
and AppCards remain available beneath them. The Fleet tab includes the current
card count. When a peer starts while Project is selected, the console opens Fleet;
periodic updates do not keep switching your chosen tab.

Cards are advertised to a **group**. Their bindings name the spaces they serve,
consume, produce, or read; they are not ordinary entries stored inside each of
those spaces. The **All spaces** filter narrows the card list by those declared
bindings. An AssetCard can declare a request space and a separate data snapshot
space. A ModelCard can declare an inference request space. Cards with no declared
space binding remain visible in All spaces.

Select a card to inspect its issuer, group, bindings and card metadata in
**Space Details → Card details**. Inspecting metadata works even in a blank peer
that has not registered the service's request/response record classes. The console
does not load a class or execute notebook source from a remote type name.

**Browse bound space** selects the asset's declared data-entry space where one is
available, otherwise its request/read space. Object browsing still requires a
matching locally registered wire type. If that type is absent, the console says
which type to register rather than attempting to deserialize arbitrary classes.
A request/reply space can be empty while its card is available.

The view refreshes from local discovery observations and retains selection and
expanded branches as cards renew. Filtered or disappeared cards are marked as
outside the current view in the details panel. Discovery is eventually consistent:
new peers/cards can take time to appear, and a stopped provider's cached card may
remain until its TTL expires. The view includes local and remote issuers. It shows
up to 200 cards per group, prioritizes assets/models at that bound, reports omitted
cards, and bounds captured metadata across the snapshot.

**Fleet → Topology** retains the original group/space/peer/advertisement tree,
including capability-service context menus. **Space Details → Publications** is
separate: it shows publications owned by the selected notebook, their revisions
and lifecycle controls. Use Fleet Cards to discover what the group offers; use
Publications to manage what this notebook publishes.

## Use a card in a cell

Right-click a card in **Fleet → Cards** and choose **Add to cell**. This adds an
editable cell in the selected code cell’s language (or the notebook default),
scrolls to it, and executes nothing. Simple Groovy appends the snippet to its editor.
The snippet resolves the exact card ID and issuer from live group discovery and
returns a not-ready result when it is unavailable.

Asset/Model cards declaring a typed space endpoint include a bounded
`console.request` skeleton. The standard DatasetQuery/DatasetReply contract gets
a concrete request; custom contracts get explicit request and response-class
placeholders. Register compatible wire records locally and review the contract,
including requestId correlation, before running. Remote class names are never
loaded automatically. Agent/App cards start with discovery and contract inspection;
their advertised actions/UI must be implemented explicitly rather than inventing
a generic invocation.

The default **Properties** tab now lists every Appendix B field and expands nested
values for all four kinds. **Raw card** retains the JSON snapshot. See
[Card attributes](console-card-attributes.md) for supported publication inputs,
runtime-owned fields, static app limits and spill/capture behavior.
