# XIP-0034: API stability from 0.2.0

| Field | Value |
|---|---|
| XIP | 0034 |
| Title | API stability from 0.2.0 |
| Project | Kabuki |
| Author | Erik Pförtner |
| Status | Accepted |
| Target | 0.2.0 |
| Language level | none |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

From 0.2.0 on, every public or protected element of a published XINI module that carries no
`@ApiStatus.Experimental`, `@ApiStatus.Internal` or `@FeatureStage` mark is stable: later 0.x minor releases keep it
binary and source compatible, and the build fails when they do not. The japicmp gate that 0.1.0 configured but left
unarmed is armed against the newest release, 0.1.1 when 0.2.0 development began. The proposal also fixes the rule by
which experimental API becomes stable, and decides for each experimental area of 0.1.0 whether it is promoted in 0.2.0.

## Motivation

0.1.0 ships with a stability mark but without a promise behind it. The parent POM configures japicmp with
`breakBuildOnBinaryIncompatibleModifications` set to `false`, excludes `@ApiStatus.Experimental` and
`@ApiStatus.Internal`, and carries two profiles: `api-self-check`, which compares each jar with itself to prove the
configuration, and `api-compatibility`, "prepared for 0.2.0", which compares with `aether.api.baseline.version`
(`0.1.0`) and reports changes without failing. The surface of each published module is pinned in
`xini-architecture-tests/src/test/resources/api/surface/*.txt`, and `ExperimentalApiTest` checks that the marks match
the japicmp excludes.

The pins show how much is stable today, by type:

| Module | Stable types | Experimental types |
|---|---|---|
| `xini` (facade) | 61 | 14 |
| `xini-model` | 43 | 88 |
| `xini-syntax` | 12 | 151 |
| `xini-store` | 13 | 45 |
| `xini-runtime` | 2 | 89 |
| `xini-script` | 1 | 173 |
| `xini-format` | 1 | 7 |
| `xini-isolation` | 1 | 15 |
| `xini-cli` | 3 | 0 |
| `xini-lsp` | 0 | 3 |

Stable today are the facade's configuration API (`Xini`, `XiniLoader`, `XiniConfig`, `XiniSection`, the getters,
binding, schema and change events), the value model it returns (`XiniValue`, `XiniPath`, `XiniType`,
`XiniQuantity`), the options it takes (`XiniLimits`, `XiniSaveOptions`, `XiniExport`, `XiniProfile`) and the
diagnostic code enums. Experimental are the script host (`XiniFunction`, `XiniCallResult`,
`XiniLoader.Builder.scripts(ScriptPolicy)`), the document layer (`XiniConfig.document()`, `saveDocument`,
`store.document`), the audit (`Xini.audit`, the `audit` package), and the layer modules' tool-building API (lexer,
parser, syntax views, script checker, runtime, store planner).

A user of 0.1.0 cannot tell what 0.2.0 may break, because "stable" has no consequence yet. A Java developer expects
what Guava, JUnit and the JDK give: a mark, a rule, and a build that enforces it.

## Design

### What is stable

An element is **stable** from 0.2.0 when all of the following hold:

1. it is public or protected and lies in a published module (every module except `xini-architecture-tests`,
   `xini-conformance`, `xini-examples` and `xini-benchmarks`);
2. neither the element, nor an enclosing type, nor its package carries `@ApiStatus.Experimental` or
   `@ApiStatus.Internal`;
3. it carries no `@FeatureStage` of XIP-0003.

For a stable element, a 0.x minor release after 0.2.0 makes no binary-incompatible and no source-incompatible
change, as japicmp defines them. A patch release changes no API at all. A stable element is removed only in a major
release, 1.0.0 included, after it was deprecated in a minor release with `@Deprecated(forRemoval = true)`, a
`@deprecated` tag naming the replacement, and the deprecated stage of XIP-0003.

This is stronger than Semantic Versioning, whose rule 4 allows anything in 0.x. XINI gives the promise early because
its users embed it in applications that cannot follow breaking changes every few weeks.

### What else is promised

japicmp sees signatures. Four promises go beyond it and are checked by the existing tests:

- **Diagnostic codes** are never reused or renumbered (`DiagnosticCodeRegistryTest`). Message text is not API.
- **Enums and sealed types** of stable API may gain constants or permitted subtypes in a minor release only where
  their JavaDoc says so, as `XiniChange.Cause` does ("Constants may be added in later versions. A `switch` over a
  cause keeps a `default` branch"). A stable sealed type without that sentence is closed until the next major
  release. The surface pins record `permits` lists, so a new subtype is a visible change.
- **Behaviour** described in the JavaDoc of a stable element is API. A change of it is listed in the release notes
  and needs a proposal, as XIP-0032 does for `toTree()` of INI-level files.
- **The facade rule.** No stable signature of the configuration API names an Aether Nodes type
  (`FacadeSignatureTest`). The code enums, which implement the framework's `CodeDeclaration`, and the experimental
  `host` package remain the known exceptions.

### The gate

The `api-compatibility` profile becomes part of the gate (`mvn -B clean verify -Papi-compatibility`), of the build of
every pull request and of the release build:

- `oldVersion`: `${project.groupId}:${project.artifactId}:${aether.api.baseline.version}`, the newest release, `0.1.1`
  when the gate was armed;
- `breakBuildOnBinaryIncompatibleModifications` and `breakBuildOnSourceIncompatibleModifications`: `true`;
- the excludes stay: `@ApiStatus.Experimental` and `@ApiStatus.Internal`, and the `internal` packages are excluded by
  name as well. Elements with `@FeatureStage` also carry `@ApiStatus.Experimental` (XIP-0003), so they are excluded
  too;
- japicmp counts a new abstract method in an interface as source incompatible even when the interface is
  `@ApiStatus.NonExtendable`, as `XiniConfig` and `XiniSection` are. An addition to a stable interface therefore
  carries a default body;
- a module whose accessible API is all experimental keeps `japicmp.skip` until its first stable type
  (`xini-lsp` today); `ExperimentalApiTest` already enforces both directions;
- the build of every pull request runs the profile for every published module. A failure is a red gate like any other.

The baseline is resolved like any dependency, from the local Maven repository or from Maven Central. The rule that no
build asks a remote repository for an unpublished version holds: the baseline is always a published release. After
each release the baseline moves to it (`0.2.0` for 0.3.0), so every release is compared with the one before, and the
listings of that release replace those in `xini-architecture-tests/src/test/resources/api/baseline`, which
`PromotionRuleTest` reads. A module first released in the version being built has no baseline: it skips the comparison
and names that version in `aether.api.firstRelease`.

The surface pins (`ApiSurfaceGoldenTest`) stay. They show every change of the API, stable or experimental, as a
reviewed diff, and catch what japicmp does not: a new permitted subtype, a changed annotation, a changed constant.

### Promotion

An experimental element becomes stable by removing its mark in a minor release. The rule:

1. **It has been released unchanged once.** The element existed in the previous release with the same signature
   and contract. An element that a proposal of the same release changes is not promoted in it.
2. **It is complete.** Its JavaDoc is a specification with a compiled example (`xini-examples`), and its tests
   cover the contract.
3. **No open proposal changes it.** A Draft, Review or Accepted proposal that names the element blocks promotion.
4. **The owner approves it.** The promotion is listed in the release notes and in this proposal's successor table.

Elements with `@FeatureStage` follow XIP-0003 instead: they become stable when their feature graduates. Demotion does
not exist: a stable element can only be deprecated.

### Decisions for 0.2.0

| Area | Elements | 0.2.0 | Reason |
|---|---|---|---|
| configuration API | facade root, `bind`, `schema`, `event`, `diagnostic`; the stable types of `xini-model`, `xini-syntax`, `xini-store`, `xini-runtime` listed in the pins | stable, gate armed | already unmarked in 0.1.0 |
| script host | `XiniFunction`, `XiniCallResult`, `XiniSection.function`, `XiniScriptFailedException.failure()`, `XiniLoader.Builder.scripts(ScriptPolicy)` and `executor`, `runtime.host` | experimental; candidate for 0.3.0 | XIP-0031 changes it in 0.2.0 (rule 1) |
| document layer | `XiniConfig.document()`, `document(XiniFile)`, `saveDocument`, `store.document`, `XiniDocument` | experimental | no user outside XINI's own tools yet (rule 2: no evidence of a settled contract) |
| audit | `Xini.audit`, `XiniLoader.audit`, the `audit` package | experimental | XIP-0003 adds `features()` in 0.2.0 (rule 1) |
| write policy and host options | `XiniLoader.Builder.writePolicy`, `host`, `XiniHostOptions` | experimental | `host` names Aether Nodes types; the facade rule forbids promoting it as it is |
| formatter | `xini-format` root package (`XiniFormatter`, `XiniFormatOptions`, `XiniFormatResult`) | promoted | small, no proposal of 0.2.0 changes it, used by the command line and the language server |
| layer modules | `syntax.lex`, `parse`, `kind`, `view`; `script.*`; `runtime.compile`, `load`, `builtin`, `eval`, `value`, `backend`; `store.io`, `plan` | experimental | tool-building API that follows the framework; not for applications |
| isolation | `xini-isolation` root and `wire` | experimental | the protocol may still change with the worker |
| language server | `xini-lsp` | experimental | follows the framework's IDE layer |
| new API of 0.2.0 | XIP-0001, XIP-0029, XIP-0032 and others | as each proposal says; XIP-0029 and XIP-0032 add stable methods to stable types | additions to stable types are stable at once; new areas start experimental |

The formatter is the one promotion. If its review under rule 2 finds a gap, it stays experimental and the table is
corrected before release.

### Java API

No new types. The marks are the existing `@ApiStatus` annotations of `org.jetbrains.annotations` and XIP-0003's
`@FeatureStage`. Every promoted element loses `@ApiStatus.Experimental`; `experimental.txt` and the surface pins are
regenerated in the same change.

### Command line

None. The stability of command-line options is XIP-0003's lifecycle of options.

### Language server

None.

### Diagnostics

None: the gate is a build check, not a diagnostic.

## Versioning

No file can see the change: language level none. The promise starts with 0.2.0 and binds 0.3.0 and every later 0.x
minor release; 1.0.0 is the first release that may remove deprecated stable API.

## Compatibility

- **0.1.x to 0.2.0.** The gate compares 0.2.0 with 0.1.1, the newest release. Every change of stable API in the 0.2.0
  proposals is an addition (XIP-0029, XIP-0032, XIP-0001); XIP-0032's change of `toTree()` for INI-level files is
  behaviour, not signature, and is listed in the release notes as this proposal requires.
- **Applications** that used only unmarked API in 0.1.0 compile and link against every 0.x release from 0.2.0 on.
  Those that used experimental API may need changes, as the mark always said.
- **`INI-1`** is untouched: this proposal concerns Java signatures only.

## Security

- **Authority, secrets, limits.** None change.
- **A security fix** that cannot be made compatibly may break stable API in a minor release. It needs the owner's
  approval, a release note, and a japicmp exclusion for exactly the changed element in that release only. This is the
  one exception to the promise.
- **Supply chain.** None: japicmp is already configured and pinned in the parent POM.

## Conformance

The change is a build rule; it is specified by tests and the gate, not by conformance data:

| Test or check | Expectation |
|---|---|
| `api-compatibility` against 0.1.1 | passes for 0.2.0; removing a stable method, or adding an abstract one to a stable interface, in a probe fails it |
| `ExperimentalApiTest` | unchanged: marks equal `experimental.txt`, excludes present, skips only for all-experimental modules |
| `ApiSurfaceGoldenTest` | the promoted formatter types are listed as `stable` |
| `FacadeSignatureTest` | unchanged: no Aether Nodes type in a stable facade signature |
| `PromotionRuleTest` (new) | an element that loses its mark existed in the baseline with the same signature, and a promoted type keeps every released member (rule 1, checked against the listings of the baseline release in `api/baseline`) |

## Alternatives

- **Do nothing until 1.0.0.** Semantic Versioning allows it. Rejected: the gate is already configured, and users
  embed 0.x releases.
- **Promote everything that is not internal.** The layer modules and the script host would freeze while proposals of
  the same release change them. Rejected.
- **Use `@ApiStatus.Experimental` as the lifecycle mark.** XIP-0003 rejected it: it means "may evolve" without a
  time limit; `@FeatureStage` carries the lifecycle.
- **Report-only japicmp.** A report nobody reads does not protect users. Rejected for a failing gate.

## Prior art

- **JetBrains `@ApiStatus`** defines `Experimental`, `Internal`, `NonExtendable` and `ScheduledForRemoval`, and
  IntelliJ warns on their use. XINI takes the marks as they are. [java-annotations][jb]
- **Guava `@Beta`** marks API that may change; everything else is kept compatible and removed only after
  deprecation. XINI takes the same split and adds a build check. [Guava compatibility][guava]
- **japicmp** compares two jars and classifies changes as binary or source incompatible. XINI fails on both.
  [japicmp][japicmp]
- **Semantic Versioning** rule 4 makes 0.x unstable by definition. XINI promises more on purpose. [SemVer][semver]

[jb]: https://github.com/JetBrains/java-annotations
[guava]: https://github.com/google/guava/wiki/PhilosophyExplained#beta-apis
[japicmp]: https://siom79.github.io/japicmp/
[semver]: https://semver.org/#spec-item-4

## Open questions

None. The questions of the draft are settled:

- **Promote the formatter in 0.2.0.** Yes, subject to rule 2.
- **Script host in 0.3.0.** Promoted in 0.3.0 if XIP-0031 lands in 0.2.0 unchanged afterwards.
- **Sealed `XiniValue`.** `XiniValue`'s JavaDoc states in 0.2.0 that it may gain permitted subtypes in a minor release
  and that a `switch` keeps a `default` branch, before the gate freezes it; XIP-0001 may need a new value kind for a
  data-level `enum`.
- **Baseline after 0.2.0.** 0.2.0 is checked against 0.1.1. After 0.2.0 the baseline is always the previous minor
  release. Comparing with 0.1.1 forever would let a 0.3.0 addition be removed in 0.4.0 unnoticed.
- **Source incompatibility.** Breaks the build, as binary incompatibility does. A change such as a new checked
  exception on a stable method is as disruptive for users as a removed method.
