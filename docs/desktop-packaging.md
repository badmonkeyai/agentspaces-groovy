# Desktop packaging

Written for: contributors building distributable AgentSpaces Groovy desktop applications.

Use Python 3 and a full JDK 21 or newer with `jlink` and `jpackage` on PATH. Maven must be able to resolve the same AgentSpaces dependencies as the normal repository build. Build on the target operating system and architecture; jpackage does not cross-compile.

```bash
mvn -B -ntp -pl console -am verify
python3 console/tools/package-desktop.py --skip-build --smoke-test
```

Without `--skip-build`, the script runs Maven package with tests skipped. Verify first for a distributable candidate. The script stages dependencies, builds a Java runtime (including `bin/java` for notebook workers), and creates a native app image under `console/target/desktop/`. It also writes a platform/architecture zip and a SHA-256 checksum. The bundle includes Java, the application, licence, and notice; the destination machine does not need Maven or Java installed.

On macOS launch `AgentSpacesGroovy.app`; on Windows launch `AgentSpacesGroovy.exe` inside its directory; on Linux launch `AgentSpacesGroovy/bin/AgentSpacesGroovy`. Extract the complete archive before launching. Keep notebooks and peer configuration in a writable directory of your own.

For multiple consoles, **New window** creates an independent window and collaboration session. To launch a separate process on macOS, use `open -n console/target/desktop/AgentSpacesGroovy.app` from this repository. Opening the same `.app` normally activates its existing process. The application bundle ID identifies the installed app; session and dialog ownership are per window, and collaboration endpoints use dynamically allocated ports.

`--smoke-test` runs the packaged launcher’s help and a headless worker check. The latter starts the bundled child JVM, compiles a Groovy record, starts and closes the beacon HTTP server, evaluates the record, and closes the worker. This verifies the packaged classpath and Java compiler as well as the launcher; it does not replace interactive desktop qualification. The smoke lane also invokes the actual packaged launcher with `--check-share`: a second bundled JVM joins through the host beacon and verifies TCP membership, bidirectional chat, complete source publication, cell presence, accepted shared edits, and isolated local execution exchanging application data in the shared workspace.

Add `--installer` to also request a native dmg, msi, or deb. This needs the installer tooling required by the installed JDK on that platform (for example WiX on supported Windows JDKs). Images and installers are unsigned development artifacts. Release signing and macOS notarization require release credentials and remain release work.

The manual `Desktop notebook bundles` GitHub Actions workflow builds and smoke-tests native images on macOS, Windows, and Linux, then uploads the zip and checksum. Each runner needs the repository’s Maven dependencies available. Local qualification for this change covers macOS aarch64; the Windows and Linux recipes still need their native CI runs before release.

Apple requires a positive major bundle version. For a Maven `0.x.y` development version, the macOS bundle metadata uses `1.x.y`; the archive name retains the actual Maven version.

The default image bundles DuckDB, FuzzyCSV, GINQ, XChart, and Apache-2.0 Tribuo. All three readiness notebooks run in that bundle without a separate ML profile. The packaged worker check trains and predicts with Tribuo as well as exercising the data/rendering path. The build excludes SMILE and includes the ML dependency licence ledger in the archive.

The macOS image includes `NSLocalNetworkUsageDescription` and refreshes its development signature after setting that metadata. If a LAN join fails, check AgentSpacesGroovy in System Settings → Privacy & Security → Local Network. Apple documents this metadata for direct local-host connections as well as Bonjour: [local-network usage description](https://developer.apple.com/documentation/bundleresources/information-property-list/nslocalnetworkusagedescription). LAN access still depends on the user's OS permission and firewall; same-machine loopback qualification does not establish reachability between two physical computers.

The desktop launcher and each notebook-worker JVM create their own PID log under `~/.aspace/console/logs/`. The bundled logging provider writes runtime diagnostics to stderr, which is mirrored into that process's file. Finder launches with `/` or a bundle directory now select the opened notebook's folder, last chosen project, usable `PWD`, or home folder instead. The Project tab's Open folder control changes and remembers that default; a real terminal working directory and explicit `--project` retain precedence. Command-line launches can select the root explicitly with `--project directory` and can open/create multiple notebook or Groovy files.

The smoke checks also run `--check-editor` to construct the bundled FlatLaf/RSyntax trial editor and verify Groovy mode, folding, selection, and incremental source patches. The archive includes `THIRD-PARTY-UI.md` and UI dependency notices.
