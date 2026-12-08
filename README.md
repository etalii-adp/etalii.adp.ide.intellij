# A Different Perspective (ADP)

[![Build](https://github.com/etalii-adp/etalii.adp.ide.intellij/actions/workflows/build.yml/badge.svg?branch=develop)](https://github.com/etalii-adp/etalii.adp.ide.intellij/actions/workflows/build.yml?query=branch%3Adevelop) [![JetBrains Marketplace](https://img.shields.io/jetbrains/plugin/v/36445?label=JetBrains%20Marketplace)](https://plugins.jetbrains.com/plugin/36445-adp-a-different-perspective)

ADP is an IntelliJ Platform plug-in that adds specialized tools for text-based files: diagrams, designers and editors (see the [ADP terminology](https://github.com/etalii-adp/etalii.adp/blob/develop/docs/terminology.md)). This plug-in brings two diagrams. Each tool opens in a real editor in the IDE: it is registered for its file type, uses the IDE's own undo and redo, has the usual modified state and save behaviour, and sits next to the IDE's text editor on the same document. The text is always the source of truth: the tool re-reads it after every change, and every visual edit changes only the text it has to.

![A draw.io activity diagram in ADP, with the ADP Toolbox on the right](docs/screenshots/drawio-activity.png)

Two file formats are supported. **FreeMind mind maps** (`.mm`):

- A FreeMind `.mm` file opens in the mind map. Other `.mm` files, such as Objective-C++ source, open with whatever editor would otherwise apply.
- The map is drawn around its root, with branches on their recorded side, folding, arrow links, icons, colours, fonts, links and notes.
- You can add, rename, delete, move, drag and fold nodes from the keyboard or the context menu. Every change is one named step in Edit > Undo, shared with the text editor.
- A file saved without edits is byte-identical. Edits leave everything else in the file as it was.
- The Structure tool window lists the node tree. **File > New > FreeMind Mind Map** creates a new map.

**draw.io diagrams** (`.drawio`, uncompressed):

- A `.drawio` file whose content is a draw.io diagram opens in the diagram: shapes, dashed, curved and orthogonal edges, arrowheads, labels and swimlanes. `.drawio.svg` and `.drawio.png` files are left alone.
- Add shapes from the toolbox, connect them, move, resize and delete them, and edit their fill colour, line style and labels. Everything the diagram does not show, such as other pages, groups and unknown shapes, is kept as it is.
- A compressed file opens in the text view, with an explanation of how to save it uncompressed from draw.io.

Every diagram shares two tool windows on the right:

- **ADP Toolbox** lists the element and connection types of the selected diagram. Drag an entry onto the canvas, or press Enter on it to add it in the middle.
- **ADP Properties** shows the properties of the selection and edits them, several items at once where they share a property. Double-click a text on the canvas, or press F2, to edit it in place.

The plug-in also gives `.atd` tool descriptions, written in ATD, the ADP tool language, their findings, completion, navigation, rename and formatting, in every IDE with the platform's language server support; elsewhere they open as plain text ([docs/atd.md](docs/atd.md)).

Both diagrams are built on the diagram framework in `core`. To build a diagram for a format of your own, follow the [diagram guide](docs/diagram-guide.md).
## Supported IDEs

Every IntelliJ Platform IDE from release 2026.2 (build 262) on. The build verifies the plug-in against IntelliJ IDEA, Rider, WebStorm, PyCharm, CLion, GoLand, PhpStorm and RubyMine. The plug-in makes no network access at runtime.

## Install

In the IDE, open **Settings > Plugins**, search the **Marketplace** tab for **ADP: A Different Perspective** and click **Install**. Its page on the [JetBrains Marketplace](https://plugins.jetbrains.com/plugin/36445-adp-a-different-perspective) shows what each version brings; the same notes are in [CHANGELOG.md](CHANGELOG.md).

### Install from disk

1. Download `etalii-adp-<version>.zip` from the [Releases page](https://github.com/etalii-adp/etalii.adp.ide.intellij/releases): either the newest versioned release, or the **Development build** pre-release, which is the plug-in from the current `develop` after it passed every check. Keep the zip as it is; do not unzip it.
2. In the IDE, open **Settings > Plugins**, click the gear icon, choose **Install Plugin from Disk...** and pick the zip.
3. Restart the IDE when asked.

To try a pull request before it is merged, open its **Build** run under **Actions**: the run offers that pull request's `etalii-adp-<version>.zip` for 90 days. You can also build the plug-in yourself (below).

## Build

You need a JDK to start Gradle; the Java toolchain the platform requires is downloaded when it is not installed. The first build also downloads the IntelliJ Platform, and the integration tests and verification download the IDEs they run against.

```sh
./gradlew build            # compiles, runs every test, verifies the plug-in, produces the zip
./gradlew test             # format layer and headless platform tests
./gradlew integrationTest  # the plug-in installed into real IDEs (slow)
./gradlew runIde           # a sandbox IntelliJ IDEA with the plug-in installed
./gradlew captureScreenshots  # retakes docs/screenshots/ in a real IntelliJ IDEA (see its readme)
```

The installable plug-in is `build/distributions/etalii-adp-<version>.zip`. On Windows use `gradlew.bat`.

Every pull request into `develop` and every change to `develop` is checked by the Build workflow (`.github/workflows/build.yml`): the build and headless tests in one job, the real-IDE tests in another. Each job's summary lists the tests that were skipped and why, and its test reports are kept with the run. When a download from JetBrains fails, the failing step's log names the URL; **Re-run failed jobs** on the run's page repeats the job without a push.

The layout:

| Path | What it is |
|---|---|
| `core` | The tool framework, including the diagram framework (definitions, mapping contract, canvas, toolbox, property panel, XML helpers). It knows no file format. |
| `freemind` | The FreeMind file format: parser, text edits, the mind map, actions. The vendored example maps are in `freemind/testdata/examples/`, each with its licence. |
| `drawio` | The draw.io diagram: definition, mapping and registration. The example diagrams in `drawio/testdata/examples/` are decompressed draw.io templates (CC-BY-4.0), each with its licence. |
| `fbl` | A generic implementation of FBL, the Format Binding Language. It imports nothing from the platform and no tool uses it yet (see below). Its test data is in `fbl/testdata/`. |
| `atd` | `.atd` tool descriptions: the file type and the language server support that runs `atd-lsp`, fetched at build time from the desktop host's release `atd-lsp.lock` names ([docs/atd.md](docs/atd.md)). |
| `testing` | `ToolDriver` and `DiagramDriver`, the test kit the tool tests use. |
| `src/integrationTest` | Tests that install the built zip into real IDEs. |

### The FBL implementation

The plug-in carries a generic implementation of [FBL](https://github.com/etalii-adp/etalii.adp/blob/develop/specifications/fbl/FBL-specification.md), the Format Binding Language, version 0.1: given an FBL document and the bytes of a body, it reads the body into elements, relations and findings, plans every change as splices that leave every other byte alone, and keeps a history with exact undo. It holds nothing specific to a tool type or to one binding. **No tool uses it yet**: nothing is registered, and FreeMind maps and draw.io diagrams are read and written as before. The tool that first uses it must join FBL's own history to the platform's undo and reconcile a body's mixed line endings with the platform's document.

- **What it claims**: FBL's *Host, declared* (section 15.1) for the families `yaml`, `json`, `xml`, `lines`, `blocks` and `grammar`, with two exceptions. Several readings sharing one open body (section 9) is not implemented, and the loader checks that need a DISL specification are not made. Folder subjects go as far as recognition and file selection; files are not watched. It contains no persistence plugin, only the host's side of that contract.
- **FBL 0.8's insert constant** ([etalii.adp spec 033](https://github.com/etalii-adp/etalii.adp/tree/develop/specs/033-fbl-insert-constant)): it also writes an insert's `constant`, without claiming the rest of FBL 0.2 to 0.8. Every new yaml or json entry is given the constant's keys and values as they are: one that `insert.keys` names is written at its place there, every other after the entry's other keys, in the constant's member order, each as its JSON type. Loading refuses a constant outside yaml and json, one beside `emit`, a value that is not a scalar, and a key that the same rule writes too. A new json object entry is written one member per line, indented as the entry beside it, when that entry is written so, as the constant's json fixture states; otherwise it is written on one line, as before.
- **Where it comes from**: it is a port, layer by layer, of the FBL library of [`etalii.adp.ide.standalone`](https://github.com/etalii-adp/etalii.adp.ide.standalone) at commit `25fc7b4a`, in Java with no third-party library but one: the `grammar` family parses with the Java port of EtAlii.Lark (`net.etalii:etalii-lark` on Maven Central), as ADP's rule for LALR(1) grammars asks. Its sentences (findings, refusals) are that library's, word for word.
- **Catching up with the current FBL** ([etalii.adp spec 108](https://github.com/etalii-adp/etalii.adp/tree/develop/specs/108-intellij-fbl-current)): a binding that declares a newer FBL than the library reads loads with a warning naming both versions, and every construct the library does not read yet is reported with its version and section (`Constructs.java`). `fbl/testdata/pending.json` lists every test that does not pass yet, with the construct it waits on: a listed test that fails is reported as skipped, a listed test that passes fails until its line is removed, so the list only shrinks.
- **What it is tested against**: `fbl/testdata/conformance/` holds FBL's example bindings, grammars, round-trip fixtures, refused bindings and registrations, and `fbl/testdata/definitions/` the bindings ADP's tool definitions name with their examples, each byte for byte from one commit (`scripts/sync-fbl-corpus.sh`, or `.ps1` on Windows, copies both again and with `--check` checks them); `fbl/testdata/real/` holds 41 real files and 32 registrations from `etalii.adp.ide.standalone` at `25fc7b4a`; and the repository's own mind maps under `freemind/testdata` are read through the mind map binding and compared with the FreeMind module's parser. Each folder's `README.md` records its source and licence (Apache-2.0). `fbl/testdata/baseline/fbl-test-inventory.md` maps each of standalone's 86 FBL tests to its counterpart here, and `fbl/testdata/divergences.json` lists the known disagreements between a binding and a real file, each with its reason.

`./gradlew :fbl:test` runs all of it, with no network.

### Integration test settings

These environment variables are optional:

| Variable | Effect |
|---|---|
| `ADP_IT_PRODUCTS` | A comma-separated list of products to run, for example `IntelliJ IDEA,Rider`. All run when it is not set. |
| `ADP_IDE_HOME_<CODE>` | Use an installed IDE instead of downloading it, for example `ADP_IDE_HOME_IU`. |
| `ADP_IDEA_LICENSE` | An IntelliJ IDEA Ultimate licence key, or a path to one. Without it the licensed run is skipped. |
| `ADP_IDE_TESTS_HOME` | Where the tests keep the IDEs they download and the folders they run in (also the Gradle property `adpIdeTestsHome`). |

The downloaded IDEs take about 30 GB. They are kept in one per-user folder that every clone and worktree shares: `%LOCALAPPDATA%\etalii-adp\ide-tests-home` on Windows, `$XDG_CACHE_HOME/etalii-adp/ide-tests-home` (or `~/.cache/...`) elsewhere. Older checkouts kept them in `out/ide-tests` inside the repository; that folder can be deleted.

### Trying the plug-in in a sandbox IDE

`./gradlew runIde` starts IntelliJ IDEA with the plug-in installed and opens `example-project`, a folder with copies of the example maps and diagrams. The copies are refreshed on every run; other files you put there are kept. Edits never touch the vendored examples.

The sandbox lives in `.intellijPlatform/sandbox/EtAlii.Adp.IntelliJ/<platform>/`: `config_runIde` (settings), `system_runIde` (indexes), `plugins_runIde`, `log_runIde` and `example-project`. `log_runIde` holds `idea.log`, freeze reports, and any heap dump (`java_pid*.hprof`) or crash log (`hs_err_pid*.log`). Delete the folder to reset the sandbox.

The build excludes `out`, `.intellijPlatform` and `.claude/worktrees` from the IDE project, so opening this repository in an IDE does not index sandboxes, downloads or nested worktrees.

## Releasing

For maintainers. The version is `pluginVersion` in `gradle.properties`. The plug-in's page on the JetBrains Marketplace is its `<description>` in `src/main/resources/META-INF/plugin.xml`, written for someone using the IDE rather than about how the plug-in is built; its "What's New" is the version's section of `CHANGELOG.md`, which the build copies into the plug-in.

1. Every pull request that changes what a user sees adds a line to the `Unreleased` section of `CHANGELOG.md`.
2. Before a release, a pull request turns `Unreleased` into `## [<version>] - <date>` and starts a new, empty `Unreleased`. A version is not released without its section.
3. To release, push the tag `v<that version>` on a commit of `develop`, for example `git tag v0.1.0 <commit>` and `git push origin v0.1.0`.
4. The Build run for the tag checks that commit like any other and then publishes the release on GitHub, with the version's section of `CHANGELOG.md` and the pull requests merged since the previous release as its notes. Its `marketplace` job then publishes the same version on the JetBrains Marketplace, where JetBrains reviews it before it is shown.
5. A tag that does not match the version, marks a commit that is not on `develop`, has no section in `CHANGELOG.md`, or whose checks fail publishes nothing; the run says why. A published release is never replaced. When only the Marketplace upload failed, **Re-run failed jobs** repeats it.
6. Right after a release, raise `pluginVersion` in a pull request, so the development builds carry the next version.

The `marketplace` job needs the repository secret `JETBRAINS_MARKETPLACE_TOKEN`, a token from the [Marketplace's token page](https://plugins.jetbrains.com/author/me/tokens) of an account that may upload the plug-in. Without it the job publishes nothing and says so in its summary. When the secrets `JETBRAINS_CERTIFICATE_CHAIN`, `JETBRAINS_PRIVATE_KEY` and `JETBRAINS_PRIVATE_KEY_PASSWORD` are set, the plug-in is also signed with the vendor's own certificate (see JetBrains' [plugin signing](https://plugins.jetbrains.com/docs/intellij/plugin-signing.html)); without them the Marketplace's own signature is the only one.

## Check compatibility with FreeMind 1.0.1

FreeMind is GPL, so it cannot be a build dependency. Its check is opt-in: point `FREEMIND_HOME` at a FreeMind 1.0.1 installation, the folder that holds `lib/freemind.jar`, and run the test.

```sh
FREEMIND_HOME=/opt/freemind ./gradlew :freemind:test --tests '*FreeMindCompatibilityTest'
```

Each example map is edited and saved, then loaded with FreeMind's own reader in a separate JVM. The test then compares the tree and text with what the mind map showed. Without `FREEMIND_HOME` the test is skipped.

## How work is done here

Every change starts as a specification, using GitHub Spec Kit in [etalii.adp](https://github.com/etalii-adp/etalii.adp), where this repository's features are kept under [`specs/etalii.adp.ide.intellij/`](https://github.com/etalii-adp/etalii.adp/tree/develop/specs/etalii.adp.ide.intellij). See `CLAUDE.md`.

## Licence

Apache License, Version 2.0. See `LICENSE`. The example maps and diagrams keep their own licences, recorded in the `.LICENSE` file beside each one.

The build checks that every third-party library the plug-in ships has an Apache-2.0-compatible licence (`./gradlew verifyDependencyLicences`, part of `check`, against `gradle/allowed-licences.properties`). Today it ships none.

The plug-in zip contains only this project's code. The build and test dependencies, checked for compatibility with Apache-2.0:

| Dependency | Used for | Licence | Compatible |
|---|---|---|---|
| Gradle and the Gradle wrapper | Build | Apache-2.0 | Yes |
| IntelliJ Platform Gradle Plugin | Build, plug-in verification | Apache-2.0 | Yes |
| Foojay toolchain resolver | Build, provisions the JDK | Apache-2.0 | Yes |
| IntelliJ Platform (intellij-community) | Compiled against, not bundled | Apache-2.0 | Yes |
| IntelliJ Plugin Verifier | Build verification | Apache-2.0 | Yes |
| IntelliJ Platform test framework, Starter and Driver | Tests | Apache-2.0 | Yes |
| IntelliJ Platform IDEs (IDEA, Rider, WebStorm, PyCharm and others) | Downloaded to test and verify against, not bundled or redistributed | JetBrains product licences | Yes, not distributed |
| Kotlin standard library | Integration tests | Apache-2.0 | Yes |
| kotlinx.coroutines | Integration tests | Apache-2.0 | Yes |
| TeamCity service messages | Integration tests | Apache-2.0 | Yes |
| JUnit Jupiter and JUnit Platform 5.13 | Tests | EPL-2.0 | Yes, test-only, not distributed |
| JUnit 4.13 | Tests | EPL-1.0 | Yes, test-only, not distributed |
| Hamcrest 1.3 (through JUnit 4) | Tests | BSD-3-Clause | Yes |
