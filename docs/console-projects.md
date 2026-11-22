# Console projects and chapter exports

Written for: console users sharing a collection of notebooks, scripts, and data files.

The print icon immediately beside **Open notebook / script** exports every open
notebook into one self-contained HTML presentation. Tabs become chapters in their
left-to-right order; cells retain their order inside each chapter. For the readiness
suite this produces Operations, Data, then ML. Source highlighting, Markdown,
captured results, charts, output, and bounded local space observations use the same
presentation as single-notebook HTML export. Capturing is sequential and best-effort,
not a transaction across peers. Unstarted notebooks remain unstarted. HTML is a
static presentation; opening it does not execute notebook code.

Use **Project… → Save project** to write `project.json` into the current Project
Explorer folder. It contains the workspace location, complete current notebook
sources (including unsaved edits), their tab order and selected tab, notebook file
paths where applicable, peer configurations, file and Groovy script inventories,
panel visibility, nickname/color, beacon/join URL, host address, and retained chat
text. Notebook contents are embedded so unsaved notebooks travel with the project.
The project manifest is separate from individual notebook saves. Existing notebook
files are not rewritten by Save project.

**Open project…**, opening `project.json` through Project Explorer, or launching
`console/bin/agentspaces-groovy-console /path/to/project.json` restores the project
in a new window. Peer YAML configurations are materialized under `.console/peers/`.
Restoring source starts no worker, beacon, shared session, or script. The saved
beacon URL is available in Join Share; explicitly join when ready. Chat is a saved
local transcript, not a restored live connection. Runtime identity keys, executing
workers, distributed entries, and live notebook collaboration links are not runtime
checkpoints; start the notebooks and reconnect normally. On restore, `dev-local` peer configurations bound to localhost/127.0.0.1 receive
fresh ports, and seed references between those notebooks are remapped together.
Other endpoints and external service references retain their saved values.

**Export project ZIP…** packages a fresh manifest and the current workspace's asset
inventory. **Import project ZIP…** asks for an archive and a new destination folder,
extracts it, validates the manifest, then opens the imported project. Relative
workspace and file paths make the extracted project relocatable. External notebooks
and explicitly selected peer configurations travel embedded in the manifest; other
files outside the Project Explorer folder are not copied. Choose a focused project
folder before exporting.

The automatic inventory excludes hidden files/directories, `.git`, `.aspace`,
`.console`, `target`, `build`, `node_modules`, ZIP files, and `.pem`/`.key` files.
You can edit the manifest's `files` list to describe a deliberate asset set; opening
a project validates those paths, while UI export generates a fresh inventory.
Archives are limited to 10,000 asset files and 256 MiB of uncompressed content.
Imports reject path traversal, absolute paths, duplicate archive paths, and existing
destination folders. Symlink assets are not followed. Normal archive failures clean
up the temporary extraction folder and leave existing projects untouched.

### Naming and renaming project files

Project Explorer's **New file…** button and a folder's context menu offer Notebook,
Groovy script, Clojure script, and Markdown. Each action asks for a filename before
creating the file, appends the appropriate extension if needed, and opens it.
Creation never replaces an existing file.

Right-click a file in the directory tree or Working Files and choose **Rename…**.
The operation stays in that file's current folder and rejects an existing
destination. Files opened through Working Files can be renamed even when they
are outside the Project Explorer root; the explorer root does not change. Open notebook tabs keep their current source, unsaved edits, and
worker session; subsequent saves use the new filename. Preview windows reopen
under the new name. Unsaved Working Files entries offer **Save as…** instead, so
you can assign their initial filename. Rename changes the filesystem name, not
references embedded in source code or an older saved project manifest; save the
project again to capture its updated notebook paths.
