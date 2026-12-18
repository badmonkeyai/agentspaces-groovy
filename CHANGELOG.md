# agentspaces-groovy changelog

What changed in the Groovy library, the concurrent bridge and the console, newest first. The Java core's history is in `docs/dvit/CHANGELOG.md` of the AgentSpaces workspace.

## Unreleased: 0.8.0

- **Version bump only: `agentspaces-card-contract`, `agentspaces-example-cards` and `agentspaces-example-cards-ginq`.** No functional changes since 0.7.0; they move to 0.8.0 with the rest of the project.

- **Fix: no space read with an empty group or space while a notebook joins (2026-12-17).** Opening **Load → Personal Workspaces** sometimes logged "no space named '' in group 'home'" or "no authorizer for group ''". Refilling the group and space lists fired the browse timer with an empty selection, and since a harness group registers its record types at start, a type was already chosen, so nothing stopped the read. `WorkspaceWindow.browseRefusal` now refuses a read without a group, a space, and a registered type (`SpaceBrowserRefusalTest`; `SpaceBrowserGuardDesktopTest` failed before the fix).
- **Fix: published notebook assets after the core signer change (2026-12-10).** Core now calls `AssetProvider.invoke` with the signing agent and its key (7 arguments). A notebook's map-coerced provider routes every `invoke` overload to one closure, so invocations failed with "No signature of method". The closure now takes the two extra arguments as optional.
- **Console: work in the coding agents' spaces (2026-12-10).** A notebook that joins a personal workspace now opens `harness-tasks`, `harness-notes` and `harness-spaces` beside `files` and `data`. `data` replaces the unused `notebook` space a PWS notebook used to open: it is the space the recipes and card-catalog notebooks write to, and the PWS holds it (2026-12-11). The console names the harness records `aspace:harness/Name@1`, as the Rust resident and the PWS do. A peer in such a group has `Task`, `Progress`, `Result`, `Note`, `SpaceInfo` and the other harness records registered from the start, so no Types cell is needed (`HarnessTypes`).
  - Fleet → Spaces shows what each agent-created `team-…` space is for and who created it, read from `harness-spaces`. A space the PWS has not opened yet is marked "not opened yet".
  - Each space lists the record types it carries, so a browsing notebook on a `team-…` space opens with read cells.
  - Advertised schema names now match local types. The original names are kept under `schemas`.
  - New **Harness** recipes: publish a task the agents can claim (with a random `task.key`), list open tasks and results, read the results of this peer's tasks (`task.publisher`), and write a note. A selected `team-…` space is used in place of the defaults.
  - **Release note:** the console now depends on `ai.badmonkey.agentspaces:agentspaces-harness-records`, which is not yet on Maven Central. Publish it first, from `agentspaces-harness` with `mvn -Pcentral-publish -pl records -am clean deploy`, then release this console.

- Console: **Load → Personal Workspaces** verifies the PWS beacon and joins its group in a dedicated notebook peer. Fleet browsing now includes advertised spaces, type hints and policy metadata; context menus create separate browsing notebooks and generate bounded read, metadata, summary, tag-filter and managed watch cells. Existing notebook peers keep running.

- **Streaming:** `Models.stream(onText:, onThinking:, onRestart:) { .. }` streams a call through any fleet model server, starting over when another server takes the request, and cancels at the timeout.

- **The fleet model service and session log, in Groovy's idiom** (`ai.badmonkey.agentspaces.groovy.models`; srad/agentspaces-springai-agent.md §10.15). `Models.over(fleet).chat { user '..'; assistant earlierReply }` calls any Spring AI or LangChain4j model server and answers a `Reply` with its text, reasoning (provider signature included), tool calls and usage; `Sessions.over(fleet)['id']` keeps a conversation in the shared session log (`<<`, `messages`, `chat(models) { .. }`, `delete()`) under the Java stores' lock. No model framework: the module gains `agentspaces-model-wire` only (GR-B-03 holds).
- **Fix: the test sources compile again.** `MessagePartsInteropTest` imported LangChain4j, which GR-B-03 keeps off this project; it now tests the wrappers against a scripted model server.

- Bootstrap parity: global/per-group bootstrap configuration uses the shared framework-free chain, with custom locator/factory/DNS injection and core-managed recovery. Groovy YAML, DSL, and notebooks retain their locator configuration.

- Configure peer's **Request to join…** asks a personal workspace to admit the peer to one of its invite groups: it shows the verification code the owner compares, waits for them, and puts the credential in the group's `join-credential` (`JoinRequest`).
- Expanded the example catalog to eighteen providers: bounded HTML reports, version-pinned paged CSV, and a separately packaged, compiled GINQ provider with saved-query cards.
- Added New/Load/Recipe starters in Groovy and Clojure for the extended catalog, model-wire LLM task agents, replicated batch checkpoints, FlowManifest deployment, A2UI chart feeds and content manifest collections. Starters open as source without executing.
- Added gateway-issuer checks, replacement-peer recovery and deployment lifecycle tests. The LLM starter defaults to an explicitly labeled offline mock; real gateways remain separately provisioned.
- Documented the infrastructure APIs and their recovery, deployment and rendering boundaries in `docs/console-infrastructure.md`.

## 0.7.0 (released 2026-11-28)

Released to Maven Central on 2026-11-28. Work since the 0.6.0 release; the build reads 0.7.0.

- **The PWS is pinned (2026-11-27).**
  - Configure peer trusts a `pws.json` only when you own it and no one else can write it, and requires the beacon to be signed by its PeerID (re-asks too) and the home group to be its id.
  - It accepts only literal loopback seeds, and allows plain HTTP only on loopback unless the PWS is pinned.
  - It gives each notebook its own port and identity.
- **Invite groups (2026-11-26).** When the PWS's home group admits by invite, Configure peer fills in a join credential the PWS's local invite signs for this console's identity (kept in `~/.agentspaces-groovy-console/pws-keys`), so the notebook joins with no approval.
- **Configure peer joins your personal workspace (2026-11-26).** A new peer's form starts filled in to join the home group of the personal workspace (`agentspaces-pws`) when one answers: the join reference and loopback seed from its verified beacon document, the beacon URL in the bootstrap chain, and file sharing on. `AGENTSPACES_PWS=off` turns it off.
- **`agentspaces-groovy-console`, a new optional desktop module.** A notebook for a fleet: Groovy blocks beside a fleet explorer, a typed space browser and a message composer, each tab with its own peer. It adds Markdown and Clojure cells, the Recipe Book, beacon join and serve, publish as a card, Add to space file sharing, export to a script or an HTML presentation, and a native bundle (unsigned). `docs/console.md` and the `docs/console-*.md` pages describe it.
- **Collaboration is a development share.** Share and Join share add chat, published source and presence. Traffic is not encrypted, any peer that can reach the share can join, and there is no invitation-only admission.
- **The Workflow API.** A workflow is a named set of agent bindings built from stages: map, filter, take, notify, ordered take, join and reduce. Groovy: `ai.badmonkey.agentspaces.groovy.workflow` (`Workflows`, `WorkflowDefinition`, `WorkflowRun`, `WorkflowContext`). Clojure: the `agentspaces.workflow` namespace in the same artifact. `docs/workflow-api.md` has the detail.
- **A renewal never shortens a lease (SPEC v0.1.35).** The GDK renewals on handles and subscriptions follow the core's rule: the new expiry is the later of the current one and now plus the extension.
- **Interop.** A file the console shares is read by Java and by Rust's `spacewalk`, and the other way round.
