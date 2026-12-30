# XIP-0032: Export and tree views of computed and typed values

| Field | Value |
|---|---|
| XIP | 0032 |
| Title | Export and tree views of computed and typed values |
| Project | Kabuki |
| Author | Erik Pförtner |
| Status | Accepted |
| Target | 0.2.0 |
| Language level | none |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

The four ways to see a whole configuration from Java and the command line - `toMap()`, `toTree()`, JSON export and
flattened XINI export - are made to agree. An INI-level value is text in all four; a computed key can be left out of
`toMap` and `toTree` as it can of an export; a flattened export with script sources keeps the functions and blocks
those sources call, so it loads again; and `XiniValue.toString()` shows XINI literals instead of record dumps. Library
presets of XIP-0001 export as values with their origin.

## Motivation

Each item was probed against 0.1.0.

**One INI value, two types.** For `players = 50` in `a.ini`:

| View | Result |
|---|---|
| `entry("server.players").value()` | `Int[int 50]` |
| `toTree()` | `{server={players=50}}`, an `Integer` |
| JSON export | `{"server":{"players":"50"}}`, a string |
| flattened XINI export | `players: string = "50"` |

The exports are right: an INI-level file means a mapping from section and key to string, and that is the promise of
`INI-1`. The tree view classifies the text as a number, so an application that serialises `toTree()` itself gets
`50`, and one that exports gets `"50"`. In the same file with the extension `.xini` all four agree on the number.

**One computed key fails the whole tree.** In a file whose scripts are denied, `toTree()` and `toMap()` throw
`XINI5004` "computed key `s.d` cannot be read: scripts are not allowed for its file" if any listed key is computed.
The export has `XiniExport.Computed.OMIT` for this; the tree views have no option. Under script mode `text`,
`toTree()` returns `{s={base=2, d=ScriptText[mem:/a.xini:6:12, 23 chars]}}`, a Java object in a tree that promises
plain values.

**A flattened export that does not load.** With `XiniExport.flatXini().withComputed(Computed.SOURCE)`, this file

```xini
#xini 1
#scripts allow
[s]
base: int = 2
fn twice(x: int) -> int = x * 2
d: int = ${ self.twice(self.base) }
```

exports as

```xini
#xini 1
#scripts allow

[s]
base: int = 2
d: int = ${ self.twice(self.base) }
```

The function `twice` is gone; loading the export fails because `self.twice` does not exist. An export meant to be
read back is not.

**Record dumps.** `XiniValue.toString()` gives `Int[int 50]` and `toTree()` wraps an inline table as
`{$map={a=1}}`. The first is a debugging form that leaked into what users print; the second is documented and needed
(see below), but nothing tells a reader of the output why it is there.

**Presets.** XIP-0001 adds library presets (`#include 'xini:http_server'`). Its open question 12 asks whether an
export shows a preset value as a default or as a value, and leaves the default to this proposal.

## Design

### A. INI-level values are text in every view

For a key of an INI-level file that has no declared type, `toMap()`, `toTree()` and both exports give the string the
`INI-1` mapping gives. `toTree()` of `a.ini` above returns `{server={players="50"}}`. The typed getters are not
affected: `getInt("server.players")` still classifies the text on access and returns 50. `entry(path).value()` stays
the classified value, because it is the typed model's view; its JavaDoc says so and points to
`entry(path).value().text()` for the INI string.

A Java reader can think of the INI-level tree as `java.util.Properties`: strings in, strings out, conversions at the
getter.

### B. Computed keys in `toMap` and `toTree`

```java
// XiniSection
/**
 * Returns the flat map of this section, with computed keys handled as the option says.
 *
 * @param computed {@code EVALUATE} as {@link #toMap()}; {@code OMIT} leaves computed keys out without evaluating
 *                 them; {@code SOURCE} gives their script text as a {@code String} of the form {@code ${ ... }}
 * @return unmodifiable insertion-ordered map
 * @throws XiniScriptDeniedException with {@code XINI5004} for {@code EVALUATE} when a computed key is denied, and for
 *                                   {@code SOURCE} when its file runs under {@code deny}
 */
@NotNull
@Unmodifiable
Map<String, Object> toMap(@NotNull XiniExport.Computed computed);

/**
 * Returns the tree of this section, with computed keys handled as the option says.
 *
 * @param computed as for {@link #toMap(XiniExport.Computed)}
 * @return unmodifiable nested insertion-ordered map
 */
@NotNull
@Unmodifiable
Map<String, Object> toTree(@NotNull XiniExport.Computed computed);
```

`toMap()` and `toTree()` keep their 0.1.0 meaning: `EVALUATE`. Under script mode `text`, `toTree(SOURCE)` gives the
script text as a string; the no-argument form keeps returning the `ScriptText` object, as documented. A `secret`
computed key is `***` in every form, as today.

Both overloads are `default` methods, so the change stays additive for japicmp. The default answers `EVALUATE` with
the no-argument form and throws `UnsupportedOperationException` for `OMIT` and `SOURCE`; every section the library
returns overrides them. `SOURCE` under `allow` evaluates nothing either. `SOURCE` under `deny` fails with the same
aggregated `XINI5004` as `EVALUATE`, one diagnostic per denied computed key.

### C. A flattened export with sources loads again

With `Computed.SOURCE`, a flattened export keeps, in the order of the files, every item that a kept script can call
or read:

- every `fn`, `mut fn` and `check` key of the load,
- every `script { }` block,
- every `unit` declaration and, with XIP-0001, every `enum` and `type` declaration,
- the `#scripts` line with the highest mode the files request.

A kept script that names another module (`app.base::Env`) cannot be flattened into one file, because one file claims
at most one module. The export fails with the new error `XINI4106` naming the key and the module. The exporter
checks its own output: it parses the flattened text and resolves every name of every kept script; a name it cannot
resolve is a `BUG` (`XINI4106` is the expected failure, an unresolved name is not).

**Names keep their meaning.** In one load, a file may have its own `fn clamp` or `unit List`, while another file uses
the one of the prelude (XIP-0001). Where the written text declares a name of the prelude, each kept script and
annotation that means the built-in one is written with its path, `xini.prelude::clamp`. Two files that declare one name
for two things cannot share one text: the export is `XINI4106` and names both declarations. The check of the output
also compares what each name resolves to.

With `EVALUATE` and `OMIT`, functions, checks and blocks are left out as today: the output holds values only.

**As built in 0.2.0.** The flattened export does not carry items yet. A key whose script names a script item (`fn`,
`const`, `struct`, `enum`) is refused with `XINI4106`, because the written file would not load again; a key whose
script names only built-in functions, host functions and other keys is written. Carrying the items, as described
above, is left for a later release.

### D. `XiniValue.toString()`

`toString()` of every `XiniValue` returns the text the value would have in a XINI file: `50`, `"a"`, `[1, 2]`,
`{a = 1}`, `5s`, `64MiB`, `2026-12-17`. A secret is `***`, as today. A script value is
`${ <23 characters at a.xini:6:12> }`; it never shows source text, because the source of a `secret` computed key is
itself secret. The record accessors and `text()` are unchanged.

A value read from a file shows its source spelling, such as `0x32`. The text is bounded: after 256 UTF-16 units it
is cut, without splitting a surrogate pair, and ends with `...`, so a large value costs no more than its first units.

### E. The `$map` wrapper

`toTree()` keeps `{"$map": {...}}` for an inline-table value. Without it, `[s.limits]` as a section and
`limits = {a = 1}` as a value of `s` give the same tree, and the tree is no longer a faithful view. The JavaDoc gains
an example that shows both, and JSON export keeps writing an inline table as a plain object, because JSON readers
have no notion of a section.

### F. Library presets in export

A value that comes from a library preset is a value like any other: it appears in `toTree()` and in both exports.
With `XiniExport.withOrigins(true)` its origin is `xini:http_server@1.1`. A flattened export writes the values, not
the `#include` lines, and declares `#xini` with the highest version among the files of the load. This is the default
of XIP-0001's open question 12.

### Facade rule

`XiniExport` and its enums are types of `xini-store`, which the facade already exposes through
`XiniSnapshot.export(XiniExport)`. No new signature names an Aether Nodes type.

### Command line

`xini export --format xini` gains `--computed source`, the command-line form of part C, beside the existing
`--omit-computed`. It needs script mode `text`, and the command line never grants scripts (XIP-0041), so
`--computed source` reports `XINI4102` for every computed key, as the API does under `deny`.

The option is `--computed evaluate|source|omit`, default `evaluate`; `--computed omit` is `--omit-computed`, and the
two are not given together. JSON has no form for a script, so `--format json --computed source` is refused with
`XINI7111` before the run writes anything.

### Language server

None.

### Diagnostics

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI4106` | error | the script of `{path}` cannot be written as source: `{reason}` | "export with `Computed.EVALUATE` to write the values, with `Computed.OMIT` to leave the key out, or keep the file itself" |

`{reason}` names what the script takes from files that the export does not carry, for example the module it refers
to, or a name and the two files that declare it. `XINI4106` is declared in `XiniExportCodes` of `xini-store`, after
`XINI4105`.

## Versioning

No file can see the change: language level none. The API changes are in 0.2.0.

## Compatibility

Three outputs change; each change is listed for the release notes:

- **`toMap()` and `toTree()` of an INI-level file** return strings where 0.1.0 returned classified numbers and
  booleans. An application that cast an INI tree value to `Integer` gets a `String`. The typed getters are
  unaffected. This is the one change of stable behaviour; it makes the tree agree with the `INI-1` mapping and the
  exports.
- **`XiniValue.toString()`** changes its text. It was not specified beyond "a description" and is not parsed by
  XINI; an application that parsed it was relying on an accident.
- **A flattened export with `SOURCE`** contains more items, or fails with `XINI4106` where 0.1.0 produced a file that
  did not load.

Additions: two overloads on `XiniSection` (`@ApiStatus.NonExtendable`), which break no implementer. japicmp against
0.1.1 reports no incompatible change. `INI-1` is untouched: its mapping is the reference, and part A brings the tree
view in line with it. The conformance expectation `export/ini-file` already pins the string form.

## Security

- **Authority.** `OMIT` and `SOURCE` evaluate nothing. Part C adds no grant: `SOURCE` still needs script mode
  `text` or `allow`.
- **Secrets.** A secret value is `***` in every view. `XiniValue.toString()` of a script value never shows source
  text. A `secret` computed key in a flattened export follows the `Secrets` option as today: its value and source
  leave only through `Secrets.REVEAL`. The functions and blocks part C adds are written by the same rule: an item
  that reads a `secret` key is itself `secret` and is masked or omitted with it.
- **Limits.** Exports keep their output limit (`XINI4105`). The self-check of part C parses text the exporter just
  wrote, under the limits of a load.
- **Supply chain.** None.

## Conformance

| Group / case | Expectation |
|---|---|
| `export/ini-file` | unchanged: `{"top":"1","s":{"k":"v"}}` |
| `export/ini-tree` (new, API runner) | `toTree()` of the same input gives strings; `getValue` stays classified, so `top` shows as `1` |
| `export/computed-omit-tree` | under `deny`, `toTree(OMIT)` leaves out the computed key and evaluates nothing |
| `export/computed-source-tree` | under `text`, `toTree(SOURCE)` gives `"${ self.twice(self.base) }"` |
| `export/computed-source-reload` | the flattened `SOURCE` export of the file above contains `fn twice` and loads to the same values |
| `export/computed-source-module` | a script naming another module is `XINI4106` |
| `export/computed-source-names` | one file declares `fn clamp`, another calls the built-in: the text holds the function and `xini.prelude::clamp`, and loads to the same values; two files with different `fn clamp` are `XINI4106` |
| `export/value-text` | `toString()` of each value kind gives its XINI literal; a secret gives `***`; a script gives no source |
| `export/library-preset` (with XIP-0001) | a preset value appears with origin `xini:http_server@1.1` |

## Alternatives

- **Do nothing.** The views keep disagreeing, and a round trip through flattened XINI loses functions. Rejected.
- **Make the exports classify INI values.** The JSON of an INI file would turn `"007"` into `7`. Rejected: it
  breaks the meaning of `INI-1`.
- **Drop the `$map` wrapper.** The tree could no longer tell a value from a section. Rejected.
- **Flatten module references by renaming.** Rewriting `app.base::Env` into a local name changes the program the user
  wrote. Rejected for a clear error.
- **Evaluate in `toTree()` under `deny` and mask.** It would run scripts the host denied. Rejected.

## Prior art

- **Python `configparser`** returns strings for every value and converts at `getint`, the model of part A.
  [configparser][python]
- **Pkl** evaluates a module and renders it as JSON or YAML; functions are not rendered, and a module that is meant
  to be read again is written as Pkl. XINI takes the split between value output and source output. [Pkl CLI][pkl]
- **CUE `export`** refuses incomplete values instead of guessing, as `XINI4106` refuses a module reference.
  [cue export][cue]

[python]: https://docs.python.org/3/library/configparser.html#supported-datatypes
[pkl]: https://pkl-lang.org/main/current/pkl-cli/index.html
[cue]: https://cuelang.org/docs/reference/command/cue-help-export/

## Open questions

None. The questions of the draft are settled:

- **Part A in 0.1.x.** Changed in 0.2.0 with the release note, not in a patch release, because it changes the result
  of a stable method.
- **`entry(path).value()` of INI-level text.** Stays classified, documented. Returning `Text` would make the typed
  model less useful for hosts that inspect it.
- **The command-line grant for `--computed source`.** The command line grants no scripts (XIP-0041), so the option
  reports `XINI4102`.
- **Code number.** `XINI4106`.
