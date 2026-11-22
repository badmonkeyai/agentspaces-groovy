# Groovy Console: Swing UX and performance review

Written for: console maintainers planning Swing responsiveness and UX improvements.

Implementation follow-up: [UI tuning and editor trial](console-ui-tuning.md) documents the first delivered rendering, refresh, and appearance changes. The assessment below records the original review.

Reviewed 2026-11-21. Recommendation: retain Swing, optimize notebook rendering and
refresh scheduling, then improve the editor and visual system. This is a source
review and technology assessment, not a measured performance benchmark. No runtime
or dependency changes form part of this review.

## Current baseline

The console already uses FlatLaf 3.7.2, a custom paper/mint/lavender theme, Groovy's
ConsoleTextEditor, isolated notebook worker JVMs, background runtime observations,
and bounded file previews. Keep those architectural investments. UI responsiveness,
script execution time, and process startup/memory are different performance problems;
a look-and-feel change primarily affects appearance.

## Findings in this implementation

| Priority | Evidence | Recommended change |
| --- | --- | --- |
| P0 | `WorkspaceWindow.groovy:320` schedules `fitCodeCells()` on every document change. That method scans every code cell's full text, sets sizes, and revalidates the stack. | Mark only the changed cell dirty; coalesce resize work once per event burst, cache measurements by document revision/width/font, and update geometry only when height changes. |
| P0 | `WorkspaceWindow.groovy:866–878` runs a document-wide type-change scan inside the per-card loop every 250 ms. Each dirty result can also trigger another full sizing pass. | Compute type-change state once; batch dirty outputs, append output deltas, then perform one sizing pass for affected cells. The nested scan is quadratic in cell count in its worst case. |
| P0 | `CollaborationPanel.groovy:275–281` applies incoming source by rebuilding the entire notebook. New editors replace existing editor instances. | Reconcile cells by stable ID. Update changed content only, retain unchanged documents/editors, undo history, selection and focus. Add/remove/move components for structural changes. Preserve conflict and no-auto-execution semantics. |
| P0 | `WorkspaceWindow.groovy:354–395` hides collapsed content but continues assigning expanded card heights. | Size collapsed cards to their headers, and skip hidden editor/result measurements. This also addresses the large blank collapsed-cell regions seen during article capture. |
| P1 | Each notebook starts a 250 ms timer and a one-second recovery timer. Each running tab may browse objects and fetch fleet/events snapshots every second, including inactive tabs. | Split active and background schedules. Keep outputs and worker events flowing; reduce hidden-pane observation and defer offscreen rendering. Keep subscriptions/leases and recovery guarantees independent from display visibility. |
| P1 | Collaboration uses one 500 ms tick for source publication, connection metadata, chat, presence, and edit reconciliation. | Separate source revisions, presence, and control metadata. Publish source on change plus lease renewal; cache connection metadata by runtime/config generation. Keep presence responsive without copying/rechecking the entire notebook each heartbeat. |
| P1 | `EditorPresenceView.groovy:16–39` removes/recreates highlights and revalidates every card at each render. Shared notebook lists are also cleared/repopulated each refresh. | Diff presence by issuer/notebook/cell/caret/selection/color. Repaint only affected regions; revalidate only when labels change geometry. Retain list models and update changed rows. |
| P1 | Changed space results replace the JTable model and sorter in `WorkspaceWindow.groovy:579–584`. There are already guards for unchanged results and unchanged fleet trees. | Extend those existing guards: retain table models, diff entries by identity, batch row events, and preserve sort/filter/selection and column widths. |
| P1 | `ProjectFileViews.source()` performs regex matching and styled-document writes when building the preview on the EDT. CSV filtering scans rows on every edit. | Prepare token spans or an unattached document off the EDT; apply results safely. Debounce filtering and version/cancel stale requests. Keep current size bounds. |
| P2 | Every notebook gets a child JVM once used. | Profile idle heap and startup separately. Keep lazy startup and hard-stop isolation. Consider an explicit suspend/stop-idle action; do not silently kill active workers or pool incompatible Groovy classloaders. |

The main opportunity is reducing unnecessary Swing work and allocations. Existing
background IO and isolated evaluation already protect the EDT from many network
and script workloads; replacing Swing would not remove the notebook's rebuild and
refresh patterns by itself.

## Swing options

| Option | UX improvement | Cost and recommendation |
| --- | --- | --- |
| Keep and refine FlatLaf | Consistent density, light/dark themes, HiDPI-aware controls, focus states and modern typography. | Already installed. Highest-value appearance path. Replace hard-coded light-only component colors with semantic theme tokens before promising dark-mode support. [Official features](https://www.formdev.com/flatlaf/). |
| RSyntaxTextArea | Syntax highlighting, folding, search/replace; its syntax constants include Groovy, Java, Clojure, JSON, Markdown and YAML. Add-on completion exists, but semantic Groovy completion needs separate work. | BSD-3-Clause. Prototype behind the existing editor adapter and benchmark against Groovy ConsoleTextEditor. Reuse in file previews if it wins on UX. No evidence yet that it is faster in our workload. [Project](https://github.com/bobbylight/RSyntaxTextArea), [language constants](https://github.com/bobbylight/RSyntaxTextArea/blob/master/RSyntaxTextArea/src/main/java/org/fife/ui/rsyntaxtextarea/SyntaxConstants.java). |
| MigLayout | More predictable alignment and responsive wrapping of cell headers, forms and toolbars than many nested FlowLayout/BoxLayout panels. | BSD option available. Introduce on compact controls/forms first, not as a full rewrite. Treat speed improvements as a hypothesis. [Project](https://www.miglayout.com/), [BSD license](https://github.com/mikaelgrev/miglayout/blob/master/src/site/resources/docs/license.txt). |
| ModernDocking | Draggable/detachable panels, split/tabbed docking, auto-hide and saved layouts; a UI extension integrates with FlatLaf. | MIT. Useful later for configurable Project / Spaces / Chat / Output panes. It adds lifecycle complexity and does not optimize notebook cells. [Project](https://github.com/andrewauclair/ModernDocking), [license](https://github.com/andrewauclair/ModernDocking/blob/main/LICENSE). |
| Swing HTML/Markdown | Richer notebook prose and report results within the current shell. | Keep escaped, offline content. Prefer a real Markdown parser when more syntax is needed; benchmark Swing HTML layout on large documents. Preserve native editing and script-free exports. |
| Embedded browser editor | Could provide a web-editor interaction model and HTML/CSS rendering. | A separate architecture experiment: browser runtime, packaging, focus, accessibility, clipboard, IPC and memory must be qualified. It is not a prerequisite for improving today's console. |

The editor migration should preserve per-cell text documents, line mappings,
selection execution, keyboard shortcuts, undo, remote cursor highlights and HTML
export. Lexical Groovy coloring is not compiler-aware Groovy 6 analysis. Test
records, GStrings, multiline strings and syntax errors before switching defaults.

## Visual direction

Keep the site-draft palette, but use neutral editor and table backgrounds with mint
reserved for primary actions and lavender for meaningful selection/presence. Define
semantic colors for code, output, errors, focus, surfaces and borders.

Use one compact application toolbar, a thin notebook command row, and a cell header
with title on the left and contextual actions on the right. Show a prominent Run
control; move duplicate/role/delete and secondary actions into overflow menus.
Retain accessible names and tooltips for icon actions. Offer comfortable/compact
density, focus mode, remembered split positions, and hide/show shortcuts for side
panes. Render results as readable text/table/chart components with progressive
expansion, rather than repeatedly replacing large text buffers.

Use persistent cell components and, only if profiling justifies it, lazy creation
of offscreen cell views. Keep source, execution state and export data in the model
so view virtualization never changes application behavior.

For macOS, assess native menu-bar integration, full-window content and title-bar
appearance using the documented platform properties. FlatLaf custom window
decorations are Windows/Linux features, not its macOS title-bar solution. The
current theme deliberately disables FlatLaf native libraries; revisit that choice
only for an identified platform feature and verify the packaged binaries. Enabling
native hooks alone is not an editor-performance optimization.
[macOS guidance](https://www.formdev.com/flatlaf/macos/),
[window decorations](https://www.formdev.com/flatlaf/window-decorations/),
[native distribution](https://www.formdev.com/flatlaf/native-libraries/).

## Measurement and delivery order

1. Establish a full-JDK desktop baseline with 10, 50 and 200 cells, large results,
   one versus several active notebooks, and two editing collaborators. Record JFR
   CPU/allocation samples for the desktop separately from child workers. Track
   typing-to-paint and EDT queue-delay percentiles, idle CPU, heap/RSS per process,
   source-update latency, and component/editor creation counts.
2. Fix collapsed sizing, coalesce dirty-cell measurement, compute derived state
   once, and stop recreating unchanged presence/list/table state.
3. Reconcile shared notebooks incrementally and make observation schedules respect
   visible panes. Verify lease renewal and worker lifecycles under inactive tabs.
4. Apply density/theme/toolbar improvements, then A/B the editor adapter with
   RSyntaxTextArea. Consider docking and lazy offscreen editors afterward.

Use JFR from a full JDK/source launch initially; the reduced app image may omit the
recording module or diagnostic tooling. Attach to the desktop PID rather than
setting one recording filename for every worker. Record identical workloads before
and after each change. [Oracle JFR guidance](https://docs.oracle.com/en/java/javase/25/jfapi/creating-and-recording-your-first-event.html).

Suggested acceptance targets, not measured results: ordinary editing stays under
50 ms at the 95th percentile on an agreed test machine; no routine EDT task exceeds
100 ms; typing in one cell resizes that cell rather than the whole notebook;
unchanged remote presence allocates no new highlights; a remote edit retains all
unaffected editor instances; inactive tabs add little idle rendering work. Report
actual baseline numbers before committing to a speedup percentage.

Functional checks must include cell insertion/move/delete, selection execution,
Groovy undo, IME input, accessibility, HiDPI, cursor/selection replication,
conflicting edits, retained drafts, output bursts, interrupt/restart, recovery and
HTML export. A performance change should not reduce collaboration correctness.
