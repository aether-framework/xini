# XIP-0037: Language server analysis settings

| Field | Value |
|---|---|
| XIP | 0037 |
| Title | Language server analysis settings |
| Project | Kanna |
| Author | Erik Pförtner |
| Status | Draft |
| Target | unscheduled |
| Language level | none |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

Two workspace settings let the editor analyse what it cannot see today: `xini.analysis.scripts` type-checks the
scripts of files that do not request `allow`, without running them, and `xini.host.*` describes the host
application's functions, capabilities and script ceiling, so that `XINI2610` to `XINI2613` can be shown. Without the
settings the editor behaves as in 0.1.0. The first needs a load option in `xini-model` that analyses without granting.

## Motivation

The editor load in `xini-lsp` (`XiniEditorLoad.open`) uses the script ceiling `allow`, so the file's own request
decides, and the model analyses scripts only when their effective mode is `allow`. A file that is still being
written with `#scripts text`, or without a `#scripts` line, gets no script check at all. This file loads with one
warning only:

```xini
#xini 1
#scripts text
[pool]
size: int = ${ "four" * 2 }
```

The load reports `XINI2015` "this file contains 1 script forms that will not run: the header requests `text`". With
`#scripts allow` the same line is `XINI2302` "`string` and `int` do not mix in `*`". The author learns of the type
error only when the file is switched to `allow`, possibly in production.

The second gap is the host. The editor drops `XINI1721` and `XINI2610` to `XINI2613` (`XiniDiagnostics.isHidden`),
because it does not know the symbols, host functions and grants of the application that will load the file. The
follow-ups stay. A library load of this file without a registered host function reports `XINI2611` "no host function
`region_of` is registered" on line 4 and `XINI2201` "cannot find `region_of` in this scope" on line 8; the editor
drops the first and keeps the second, so it shows the consequence without the cause:

```xini
#xini 1
#scripts allow
script {
    extern fn region_of(host: string) -> string;
}
[db]
host = "db1.internal"
region = ${ region_of(self.host) }
```

## Design

### Overview

Both settings are read from the workspace settings that the server already reads for `xini.symbols.*`
(`EditorSymbols`). Neither grants anything to any program: they describe, for the editor's analysis only, what a
host would grant. No script runs in either case.

### Scripts of files that do not request `allow`

`xini.analysis.scripts` takes `request` (default) or `always`.

- `request` is the 0.1.0 behaviour: the file's request decides.
- `always` runs the static script checks (parse, resolution, types, reads) on every script form, whatever the file
  requests. A finding in a file whose effective mode is not `allow` is demoted to a warning with the note "this script
  does not run: the file requests `text`" (or `deny`, or no `#scripts` line), the way the model demotes findings in
  inactive branches. `XINI2015` stays as it is.

This needs a load option in `xini-model`, an analysis ceiling separate from the execution ceiling:

```java
// xini-model, experimental API
public enum ScriptAnalysis { REQUESTED, ALWAYS }

public XiniLoadOptions withScriptAnalysis(@NotNull ScriptAnalysis analysis);
```

`ALWAYS` changes no value of the load: script forms of a file that does not request `allow` stay unevaluated, and the
facade never passes `ALWAYS`. Only the language server sets it.

### Host description

The settings below `xini.host.` describe one host:

| Setting | Value | Default |
|---|---|---|
| `xini.host.scripts` | `deny`, `text` or `allow`: the ceiling the host grants | not set |
| `xini.host.functions` | list of signatures, `name(type, ...) -> type` | not set |
| `xini.host.capabilities` | list of capability names the host grants, such as `clock` | not set |
| `xini.host.write` | list of key paths the host lets scripts write | not set |

When no `xini.host.*` setting is present, the editor hides `XINI2610` to `XINI2613` as in 0.1.0. When at least one is
present, the editor load uses the described ceiling, registers the described signatures as host functions without an
implementation, grants the listed capabilities and write paths for the checks, and shows `XINI2610` to `XINI2613`
judged against them. A setting entry that does not parse is ignored, and the server sends one `window/showMessage` of
type warning naming the entry, as XIP-0003 does for wrong feature entries.

`XINI1721`, the undefined symbol, stays hidden unless `xini.host.symbolsComplete` is `true`: then the symbols of
`xini.symbols.*` are the host's complete set, and a symbol outside it is reported.

### Syntax

None.

### Meaning

None for files. The settings change which diagnostics the editor publishes, never a value or a library load.

### Java API

`ScriptAnalysis` and `XiniLoadOptions.withScriptAnalysis` in `xini-model`, experimental. The facade API does not
change.

### Command line

None. `xini check` keeps scripts denied; XIP-0041 decides its script options.

### Language server

As above. Hover on a `#scripts` line shows the host ceiling when `xini.host.scripts` is set.

### Diagnostics

None new. Existing codes are shown or demoted as described.

## Versioning

No `#xini` level gates the settings. The analysis applies each file's own level.

## Compatibility

No file, library API or command-line output changes. A workspace without the settings sees exactly the 0.1.0
diagnostics. `INI-1` is untouched: an INI-level file has no scripts and no host checks.

## Security

- **Authority.** None granted. Described host functions have no implementation and are never called; no script
  runs under either setting.
- **Secrets.** Demoted script findings follow the secret summary rule of the check, as every other finding does.
  The settings hold signatures and names, never values.
- **Limits.** `always` adds the static checks of script forms that are skipped today; they run under the existing
  bounds of the editor load and its cancellation.
- **Supply chain.** None.

## Conformance

`tooling/analysis-scripts` (a `text` file with a type error: nothing under `request`, a demoted warning with the note
under `always`; a `deny` file; a file without `#scripts`), `tooling/host-description` (`XINI2611` shown with a
description that lacks the function and hidden without any; `XINI2612` for a different signature; `XINI2613` for an
ungranted capability; a malformed entry ignored with one message).

## Alternatives

- **Always analyse all scripts.** Rejected as a default: a file that will never run scripts would show warnings the
  library never reports.
- **A host description file in the workspace** (`xini-host.xini`) instead of settings. Kept as open question 1; it
  could be shared in the repository with the application.
- **Read the host from the application's Java code.** Rejected: the editor would have to compile and run the host.
- **Do nothing.** Type errors in not-yet-allowed scripts surface late; host findings stay half visible.

## Prior art

- **Pyright** ([configuration][pyright]): `typeCheckingMode` and per-file settings decide how much is analysed,
  without running code. XINI takes the opt-in level.
- **TypeScript** ([`checkJs`][ts-checkjs]): type-checks files that the build does not check by default. XINI takes the
  idea of checking what will not run yet, demoted.
- **Language Server Protocol 3.17** ([workspace configuration][lsp-config]): how settings reach the server.

[pyright]: https://microsoft.github.io/pyright/#/configuration
[ts-checkjs]: https://www.typescriptlang.org/tsconfig/#checkJs
[lsp-config]: https://microsoft.github.io/language-server-protocol/specifications/lsp/3.17/specification/#workspace_configuration

## Open questions

1. **Settings or a file.** Default: settings; a `xini-host.xini` file read by the server is a later option.
2. **Severity under `always`.** Default: warning with a note; an alternative is hint.
3. **Relation to XIP-0030.** The loader and limits configuration may define a host description format of its own.
   Default: the editor settings follow it once it exists.
4. **`XINI1721`.** Default: hidden unless `xini.host.symbolsComplete` is `true`.
