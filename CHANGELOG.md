# agentspaces-groovy changelog

What changed in the Groovy library, the concurrent bridge and the console, newest first. The Java core's history is in `docs/dvit/CHANGELOG.md` of the AgentSpaces workspace.

## Unreleased: 0.7.0

Work since the 0.6.0 release, for 0.7.0. The build reads 0.7.0-SNAPSHOT; nothing is published.

- **`agentspaces-groovy-console`, a new optional desktop module.** A notebook for a fleet: Groovy blocks beside a fleet explorer, a typed space browser and a message composer, each tab with its own peer. It adds Markdown and Clojure cells, the Recipe Book, beacon join and serve, publish as a card, Add to space file sharing, export to a script or an HTML presentation, and a native bundle (unsigned). `docs/console.md` and the `docs/console-*.md` pages describe it.
- **Collaboration is a development share.** Share and Join share add chat, published source and presence. Traffic is not encrypted, any peer that can reach the share can join, and there is no invitation-only admission.
- **The Workflow API.** A workflow is a named set of agent bindings built from stages: map, filter, take, notify, ordered take, join and reduce. Groovy: `ai.badmonkey.agentspaces.groovy.workflow` (`Workflows`, `WorkflowDefinition`, `WorkflowRun`, `WorkflowContext`). Clojure: the `agentspaces.workflow` namespace in the same artifact. `docs/workflow-api.md` has the detail.
- **A renewal never shortens a lease (SPEC v0.1.35).** The GDK renewals on handles and subscriptions follow the core's rule: the new expiry is the later of the current one and now plus the extension.
- **Interop.** A file the console shares is read by Java and by Rust's `spacewalk`, and the other way round.
