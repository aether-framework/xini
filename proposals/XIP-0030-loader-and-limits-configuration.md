# XIP-0030: Loader and limits configuration

| Field | Value |
|---|---|
| XIP | 0030 |
| Title | Loader and limits configuration |
| Project | Kabuki |
| Author | Erik Pförtner |
| Status | Draft |
| Target | unscheduled |
| Language level | none |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

Five small options of the Java loader that 0.1.0 decided against and nobody has asked for since: a defaults layer
below the root file, a configurable load budget for scripts, lint levels set from Java, a case-insensitive key lookup
for the `windows` profile, and a script grant for a module that may raise the ceiling when it is bound to a file.
Each is independent and additive. They are collected here so that they are on record when an application needs one.

## Motivation

Each item is a refusal of 0.1.0 with a workaround that works but is clumsy:

- **Defaults.** An application that ships defaults in its jar writes `#include` of a class-path resource into every
  user file, or loads two configurations and merges in Java. Lightbend Config has `withFallback`, Spring Boot has
  `setDefaultProperties`.
- **Load budget.** Constants and checks run at load under a fixed total of `max(10,000,000, maxSteps)` steps; only
  the per-evaluation budget is configurable (`XiniLimits.withMaxScriptSteps`). A host with many checks cannot raise the
  load total, and a host that loads untrusted files cannot lower it.
- **Lint levels.** The command line takes `--allow`, `--warn` and `--deny` with lint names such as
  `comment-like-value` or `number-like-text`; the Java loader has no counterpart. A Java host that wants
  `number-like-text` as an error filters diagnostics itself.
- **Case under `windows`.** The `windows` profile reads the first spelling of a key. Java finds it only by that
  spelling: with `Port = 80` in the file, `getInt("s.port")` is `XINI5000` "key `s.port` does not exist". Windows
  INI functions ignore case.
- **A module grant that raises.** `scriptsForModule("app.main", ScriptMode.ALLOW)` can lower the ceiling of
  `scripts(...)` but never raise it (its JavaDoc: "can lower, but never raise"). A host that wants scripts in its
  own main file and nowhere else sets the ceiling to `allow` and then lowers every other location.

## Design

### Overview

All five are methods of `XiniLoader.Builder` or `XiniLimits`, both `@ApiStatus.NonExtendable` or final, so the
additions break no implementer. No signature names an Aether Nodes type.

### A. Defaults layer

```java
// XiniLoader.Builder
/**
 * Adds a source that lies below the root file, as if the root file included it first.
 *
 * <p>Its keys rank below every file of the load. It is read with the rules of an include: the same level, limits
 * and script grants. It is never written by a save. At most 16 sources; later ones rank above earlier ones.
 */
@NotNull
Builder defaults(@NotNull XiniSource source);
```

```java
XiniConfig config = Xini.loader()
        .defaults(XiniSource.resource(App.class, "defaults.xini"))
        .load(Path.of("config/app.xini"));
```

The audit lists a defaults source with the origin `defaults`. An override of a key that is not `open` in the defaults
follows the override rules of includes, `XINI1600` and its neighbours included.

### B. Load budget

```java
// XiniLimits
@NotNull
public XiniLimits withLoadScriptSteps(@Range(from = 1, to = Long.MAX_VALUE) long steps);
```

The default stays `max(10,000,000, maxSteps)`. An exhausted load budget is the existing step-limit trap of the load
phase.

### C. Lint levels

```java
public enum XiniLintLevel { ALLOW, WARN, DENY, FORBID }

// XiniLoader.Builder
@NotNull
Builder lint(@NotNull String name, @NotNull XiniLintLevel level);
```

`name` is a lint name as the command line takes it; an unknown name is `IllegalArgumentException` that lists the close
names. The level applies to every file of the load, below an `#[allow(...)]` of XIP-0004 in the file. `XiniLintLevel`
is a XINI enum, so the facade exposes no framework type. `FORBID` is `-F`: an error that no later level for the same
lint lowers. The enum is open: a later release may add a level, and a `switch` over it keeps a `default` branch.

### D. Case-insensitive lookup

```java
// XiniLoader.Builder
@NotNull
Builder caseInsensitiveLookup();
```

With it, a path given to a getter matches a key whose spelling differs only in case (`Locale.ROOT` folding). It is
allowed with every profile and is meant for `windows`. When two keys of the load differ only in case, which can happen
across files, a lookup that matches both is the new error `XINI5012` naming both. The file's spellings, saves and
exports are not affected.

### E. A module grant bound to a file

```java
// XiniLoader.Builder
/**
 * Grants a mode to the file that claims a module name, above the ceiling, if that file is the given one.
 */
@NotNull
Builder scriptsForModule(@NotNull String module, @NotNull ScriptMode mode, @NotNull Path file);
```

The grant applies only when exactly one file of the load claims the name and that file is `file`, compared after
symbolic links are resolved. Otherwise the module gets `DENY`, as a name claimed twice does today. The existing
two-argument form keeps its "lower only" rule.

### Command line

None. The command line has its own lint options; it never grants `text` or `allow`.

### Language server

None.

### Diagnostics

The number is provisional.

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI5012` | error | `{path}` matches the keys `{a}` and `{b}`, which differ only in case | "write the exact spelling, or rename one key" |

## Versioning

No file can see the change: language level none. Each method enters as `@ApiStatus.Experimental` under XIP-0003 and
XIP-0034 when it is built.

## Compatibility

Additions only. A loader that calls none of the new methods behaves as in 0.1.0. `INI-1` is untouched: the defaults
layer is an include, case-insensitive lookup changes no mapping, and an INI-level file runs no scripts.

## Security

- **Authority.** Part E raises a grant only for a file the host names by path; a file cannot obtain it by claiming the
  module name, because the name is the file's own claim. Parts A to D grant nothing.
- **Secrets.** `XINI5012` names paths, never values. A defaults source is masked like any file.
- **Limits.** Part B lets a host raise the load budget; the per-evaluation budget, the deadline and the call depth
  still bound every evaluation. At most 16 defaults sources.
- **Supply chain.** None.

## Conformance

Facade tests: `DefaultsLayerTest` (ranking, save never writes it, override rules), `LoadBudgetTest`, `LintLevelTest`
(an unknown name is refused; `DENY` turns a warning into an error), `CaseInsensitiveLookupTest` (`XINI5012` for two
spellings across files), `ModuleGrantTest` (raise for the named file, `DENY` for an impostor claiming the name). One
conformance group: `profile-windows/case-lookup` pins that the mapping of the `windows` profile is unchanged.

## Alternatives

- **Do nothing.** Every item has a workaround. Acceptable until a user asks; this proposal keeps the design ready.
- **Defaults through `#include` only.** Requires every user file to name the resource. Kept as the documented way
  until A is built.
- **Case-insensitive lookup implied by the `windows` profile.** Changes reads of existing hosts silently. Rejected
  for an explicit call.
- **A raise by module name alone.** Any file could claim `app.main`. Rejected.

## Prior art

- **Lightbend Config** merges trees with `withFallback`, the model of part A. [Merging][lightbend]
- **Python `configparser`** lowercases option names by default (`optionxform`), the model of part D.
  [configparser][python]
- **rustc** sets lint levels with `-A`, `-W`, `-D`, which the XINI command line already copies; part C gives Java the
  same. [Lint levels][rustc]

[lightbend]: https://github.com/lightbend/config#merging-config-trees
[python]: https://docs.python.org/3/library/configparser.html#configparser.ConfigParser.optionxform
[rustc]: https://doc.rust-lang.org/rustc/lints/levels.html

## Open questions

1. **Defaults below or beside includes.** Default: below everything, as if included first by the root.
2. **Case folding.** Default: `Locale.ROOT` lower case. Windows uses its own case table; the difference matters only
   outside ASCII.
3. **Lint levels per file.** Default: per load only; a file narrows them with `#[allow(...)]`.
4. **Code number.** Default: `XINI5012`; a number taken when this is built moves to the next free one of the access
   range.
