# Console UI tuning and editor trial

Written for: notebook users comparing editors and maintainers measuring UI responsiveness.

The console keeps Swing and FlatLaf. A compact control density, consistent rounded
controls, alternating table rows, and the existing paper/mint palette refine the
appearance. **Console preferences** (the gear in the top bar, also available when
all tabs are closed) offers compact/comfortable controls and a choice of editor
for new cells and notebooks. Preferences are scoped to the current application
process; changing editors preserves existing documents and undo history.

## Try RSyntaxTextArea

Choose **RSyntaxTextArea (trial)** in Console preferences, then open a new notebook
or add a code cell. The trial provides a Groovy lexer, code-folding gutter, line
numbers, undo/redo and notebook keyboard commands. Selection execution, shared
cursor/selection decorations and HTML export use the same document adapter.
Existing cells continue using their current editor, so one notebook may contain
both backends during a comparison. The default remains Groovy Console.

To start every new editor with the trial from a terminal:

```bash
AGCONSOLE_EDITOR=rsyntax console/bin/agentspaces-groovy-console
```

Alternatively set `-Dagentspaces.console.editor=rsyntax` on the desktop JVM.
`-Dagentspaces.console.compact=false` requests comfortable density at startup.
These are UI choices; notebook source files do not acquire editor-specific content.
The trial uses RSyntaxTextArea 4.0.1 (BSD-3-Clause). Lexical highlighting/folding
should not be confused with compiler-backed Groovy 6 completion or diagnostics.

## Rendering and refresh changes

- Local edits coalesce layout work on a short timer. Only the changed cell becomes
  dirty; geometry caches include width, source/result revision, font and fold state.
  Source height uses document line metadata rather than rescanning every cell's text.
- Collapsed cells use header height and skip source/output measurements.
- Cell insertion, movement and shared-source reconciliation retain existing editors
  by cell ID. Remote text updates replace only the changed range, preserving
  unchanged documents, local selections and undo managers. Structural edits adjust
  the stack without rebuilding unaffected editors. Conflict drafts and explicit
  local Run behavior remain in place.
- A single pass computes type-change status. Output updates append new text when
  possible and schedule one dirty-cell measurement rather than repeated full fits.
- Inactive tabs use a slower maintenance timer and skip their UI rendering and
  periodic space/fleet observations. Visible panes determine automatic observation
  work. Worker execution, bounded output capture, recovery, and observation lease
  renewal continue independently of display visibility. Selecting a tab resumes
  rendering of its current state.
- Unchanged presence retains highlight objects; changed presence updates affected
  cells. Shared lists and transcripts retain their state when data is unchanged.
- Published source snapshots cache by notebook revision, connection descriptors by
  session/runtime generation, and complete received sources by publication revision.
  Presence and source leases still refresh. Guest CAS checks retain source hashes
  until a document revision changes.
- Space tables retain models, sorters, column widths and sort keys. They emit row
  updates instead of replacing the table model for each changed observation.
- File preview loading prepares source styling off the EDT. Large CSV filters
  debounce and calculate matches off the EDT; a revision token rejects stale
  results. Small tables retain immediate filtering.

Each notebook still owns an isolated, lazily started worker JVM. This work does
not pool Groovy classloaders or automatically stop idle application workers.
Existing Stop/Force stop controls remain explicit. Docking, full view virtualization,
dark-theme support and semantic completion remain separate work.

## Verify and measure

Run the full desktop checks from `agentspaces-groovy`:

```bash
mvn -pl console -am verify -Dconsole.desktop=true
```

Run the UI/collaboration matrix with the trial:

```bash
mvn -pl console -am test \
  -Dtest=ConsoleRenderingDesktopTest,ConsoleEditorTrialTest,ConsoleDesktopTest,SharedEditingDesktopTest,CollaborationDesktopTest,NotebookPresentationTest \
  -Dconsole.desktop=true -Dagentspaces.console.editor=rsyntax \
  -Dsurefire.failIfNoSpecifiedTests=false
```

`console/target/console-rendering-profile.json` records the backend, 50-cell
workload, 12 edits, actual cell-measurement count and a controlled EDT
mutation-plus-layout percentile. The regression requires 12 measurements for those
12 edits and checks compact collapse sizing, editor/document retention, undo,
selection, unchanged presence allocation and table state. This is an operation-count
check and a small in-process timing sample, not a before/after speedup claim or an
end-to-end typing-to-paint measurement. Compare identical workloads on the same
machine before using timings to select an editor default.

For JFR, use a full JDK and profile the desktop/test JVM separately from child
execution workers. Example test-JVM recording:

```bash
mvn -pl console -am test \
  -Dtest=ConsoleRenderingDesktopTest,ConsoleEditorTrialTest \
  -Dconsole.desktop=true -Dagentspaces.console.editor=rsyntax \
  -DargLine='-XX:StartFlightRecording=filename=/tmp/console-ui.jfr,settings=profile,dumponexit=true' \
  -Dsurefire.failIfNoSpecifiedTests=false
```

Inspect EDT CPU/allocation samples, queue delays, idle CPU and per-process RSS.
Startup/test initialization appear in this recording too; isolate a steady-state
workload before drawing user-facing latency conclusions. The reduced application
runtime may omit JFR tooling, so start with the full-JDK launcher or test JVM.
