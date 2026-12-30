# XIP-0003: Feature lifecycle

| Field | Value |
|---|---|
| XIP | 0003 |
| Title | Feature lifecycle |
| Project | Samurai |
| Author | Erik Pförtner |
| Status | Accepted |
| Target | 0.2.0 |
| Language level | `#xini 1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

XINI 0.2.0 gives every language form, Java API element and command-line option one of the stages
experimental, preview, stable or deprecated, with the end states withdrawn and removed. A file uses an experimental or
preview feature only through a `#feature` line that names the feature and the one release line it was written for, and
only when the host also enables that feature; silence on either side means off, and a form of a feature that is off is
an error. Unfinished features report their own
diagnostics in `XINI8000`-`XINI8999`, so they spend neither language version numbers nor permanent codes.

## Motivation

XINI has one way to ship a new form today: put it into a language version. Once there, it is permanent. The language
promises that a file that declares a version keeps its meaning for ever, and XIP-0001 adds that a library member is
not removed, and an enum gains no variant, within a major version. A design that turns out to be wrong
can then only be fixed by a second member with a new name beside the first one.

The version marker is the only switch, and it moves in whole steps. Probed against the current build:

```xini
#xini 1.1

[a]
b = 1
```

This is `XINI0001` ("unsupported XINI version 1.1; this library supports up to 1"). To let users try a form, XINI
must publish version 1.1. From then on the form is frozen, whether it was ready or not, and the next attempt needs 1.2.
Each attempt also takes permanent diagnostic codes from its topic block, because codes are never reused.

A form can be held back by reserving its name. A reserved directive is an error that says so:

```xini
#xini 1
#strict

[a]
b = 1
```

```
error[XINI0221]: #strict is reserved and has no function in language version 1
 --> x.xini:2:1
  |
2 | #strict
  | ^^^^^^^
  |
  | = help: reserved for a later language version
```

A name that is not reserved is a comment. Probed: this file loads without a diagnostic, and so does the same file with
`#enable tables`.

```xini
#xini 1
#experimental tables

[a]
b = 1
```

So an opt-in written with an unreserved name is ignored by an older loader, silently. For this reason XINI 0.1.0
reserves `#feature`, `#preview` and `#unsafe`. In 0.1.0 each is `XINI0221` with its own text:

```
error[XINI0221]: the directive #feature is reserved for a later XINI version
 --> x.xini:2:1
  |
2 | #feature preview tables for 0.3
  | ^^^^^^^^
  |
  | = help: remove the line; this XINI version does not support it
```

The message names the directive without backticks, as every code argument of a XINI message renders; the help is
"remove the line; this XINI version does not support it" for all three names.

The Java API has a mark for change, but not a lifecycle. 226 main source files carry `@ApiStatus.Experimental`,
which in XINI means "may evolve, for example gain enum constants"; the compatibility check (japicmp) skips them. No
mark says that an element is unfinished and may be withdrawn. The file language, the standard library, the
diagnostic codes and the command line have no such state either. Users who want to try a new unit, a new
declaration or a new option have nowhere to do it without XINI promising it for ever.

A lifecycle fixes this. A feature can be tried for a release line or two, changed on the evidence, and then either
made stable in a language version or dropped, without a gap in the version numbers or the code table.

## Design

### Overview

- **Stages.** Every feature has one stage: experimental, preview, stable or deprecated, or one of the end states
  withdrawn and removed. Each stage makes one promise.
- **Feature table.** A table compiled into XINI lists every feature name XINI has ever had, with its stage. Names are
  never reused or forgotten.
- **Two consents.** A file requests an experimental or preview feature with a `#feature` line; the host enables it.
  Both are needed. Silence on either side means off, as for `#scripts`: a request the host does not grant is a
  warning and the load goes on with the feature off; a form of a feature that is off is an error.
- **Recognition, not semantics.** Without both consents a feature's forms are only recognised, by a bounded check on
  text the stable grammar already rejects, so that the error can name the feature. Its semantics never run.
- **Release binding.** A `#feature` line names the release line it was written for. On any other release line the
  line fails with a clear error. This takes the binding of Java preview features to one feature release; unlike Java,
  the binding is written in the file. A stage holds for a whole release line: a patch release changes no stage and no
  specification.
- **Lifetime limits.** A feature is experimental for at most two release lines and preview for at most three; then it
  is stable or withdrawn.
- **Codes.** Diagnostics that belong to an experimental or preview feature use `XINI8000`-`XINI8999`. When the feature
  becomes stable, its conditions get new permanent codes in their topic block, and the 8xxx numbers are retired.
- **Separate from `unsafe`.** Stage is about maturity and is temporary. XIP-0002 `unsafe` is about risk and is
  permanent. Neither implies the other.

This document says **release line** for the first two numbers of a XINI release: release 0.3.2 belongs to line
`0.3`, and so does `0.3.0-SNAPSHOT`. **Language version** keeps its meaning from XIP-0001: the number in
`#xini <major>[.<minor>]`. A release line ships one highest language version; several release lines may ship the
same one.

### Stages

| Stage | Promise |
|---|---|
| experimental | It may change incompatibly or disappear in the next release line, without replacement: try it, do not depend on it. |
| preview | It is complete and expected to become stable, but it may still change incompatibly in the next release line, and each change is listed in the release notes. |
| stable | It is part of a language version and keeps its meaning for every file that declares that version. |
| deprecated | It still works and warns, from the language version of the deprecation on. It is removed only in a new major version, and only for files that declare that major version. |
| withdrawn (end) | It was dropped before it became stable; naming it is an error that says when and why. |
| removed (end) | It was deprecated and is gone from the files that declare a new major version; naming it there is an error that says when and why. A file that declares an older major version keeps it, for as long as the release supports that major version. |

The allowed moves are:

```
experimental -> preview -> stable -> deprecated -> removed
experimental -> withdrawn
preview      -> withdrawn
preview      -> experimental      (once, when a preview needs a redesign)
```

A stage belongs to a release line, not to a release. A feature that enters experimental or preview in any release
of a line, for example in 0.3.2, has that stage for the whole line `0.3`: its `since` is `0.3`, a file requests it
`for 0.3`, and every later release of the line recognises it at that stage. A patch release never changes the stage
or the specification of an experimental or preview feature; it fixes defects in it. A change of specification or
stage waits for the next release line. So "one release line" is the unit of every promise above. A release of the
same line that is older than the feature's entry does not know the name and reports `XINI0223` for it.

Each unfinished stage has a lifetime limit, counted in release lines from the line in which the feature first
reached that stage, that line included: **experimental at most two release lines, preview at most three.** At the
end of the limit the feature is stable or withdrawn; it never stays unfinished longer. A move from preview back to
experimental does not reset the preview count. The limits apply to features in the table; a Java element that is
marked "may evolve" only (`@ApiStatus.Experimental`, see "Java API") belongs to no feature and has no limit.

### Features and the feature table

A **feature** is a named unit of the lifecycle: a set of language forms, library members, Java API elements or
command-line options that move between stages together.

```
feature-name = area "." word ;
area         = lower { lower | digit } ;
word         = lower { lower | digit | "_" } ;              (* at most 64 characters in all *)
```

Examples: `units.nautical`, `syntax.tables`, `stdlib.presets`, `cli.watch`. The area `test` is reserved for the
tables of XINI's own tests and never ships.

The **feature table** is compiled into `xini-syntax` as an internal constant. No file, class-path resource or public
API can add, change or remove an entry. Each entry holds:

| Field | Meaning |
|---|---|
| name | the feature name; never reused, never deleted |
| stage | the stage in this release |
| since | the release line in which the feature reached this stage |
| language version | for experimental and preview: the lowest `#xini` version a file must declare to enable it; for stable and deprecated: the version the feature is part of; none for Java API and command-line features |
| removed from | for removed: the major version from which files no longer see the feature; files that declare a lower major version see it as deprecated |
| codes | the 8xxx codes the feature raises, while it is experimental or preview; afterwards the permanent codes that replaced them |
| reason | for withdrawn, removed and deprecated: one sentence, and the successor feature if there is one |
| history | the stage and release line of each earlier step |

The **running release line** is committed code in `xini-syntax` (`ReleaseLine.current()`), compiled code, not a
resource. It is a method and not a `static final` constant, which the compiler would copy into every class that reads
it; the release lines of the other modules follow the same rule. A build test pins it to the first two numbers of the
project version; the loader, the checker, the command line and the language server read it from there. Each other XINI
module carries its own compiled release line. `XiniLoader.Builder.build()` compares them and throws
`IllegalStateException` naming the modules when they differ, so a class path that mixes two release lines (for example
after Maven version mediation) fails before any file is read.

The table of 0.2.0 holds the features that accepted XIPs bring in at a stage other than stable: `syntax.unsafe` of
XIP-0002 and `syntax.attributes` of XIP-0004, both at preview. When those are not ready, 0.2.0 ships the lifecycle with
an empty table: the directive, the API and `xini features` are there, and there is nothing to enable. XIP-0001 adds
stable members only (see "Features of other proposals"). Stable language forms of version 1.0 have no entries: the
table starts with this proposal and grows with every feature that passes through it. The examples below assume a later
release line `0.3` whose table holds `syntax.tables` at preview (language version 1.1) and `scripts.async` at
experimental (language version 1.1). These two names illustrate the mechanism; they are not proposed here.

### The `#feature` directive

```
feature-directive = "#feature" blank+ stage blank+ feature-name blank+ "for" blank+ release-line
                    { blank } [ comment ] ;
stage             = "preview" | "experimental" ;
release-line      = number "." number ;
number            = "0" | nonzero { digit } ;
```

```xini
#xini 1.1
#feature preview syntax.tables for 0.3
#feature experimental scripts.async for 0.3

[server]
port = 8080
```

- **Meaning.** The file requests the feature, at the stated stage, for the stated release line. The stage word is
  part of the request: the risk is visible on the line, and a file never moves from preview to experimental without
  its author writing it.
- **Placement.** Header only and unconditional, like `#scripts`: in the leading run of blank, comment and directive
  lines, so before the first section header, entry or `unit` declaration (`XINI0210`), and never inside a
  conditional group (`XINI0211`). A feature named twice in one file is `XINI0212`. A file has at most 32 `#feature`
  lines; each further line is `XINI0229` and requests nothing. Every `#feature` line of the header outside a
  conditional group counts, also a malformed line and a repeated name.
- **Comment.** A comment needs a blank before its `;` or `#`, as on every directive line. In `for 0.3;why` the sign is
  part of the fourth word, and the line is `XINI0220` for unexpected text after the release line.
- **Scope.** The set of features a file enables is fixed when its header ends, before the body is parsed. The header
  holds only directives and comments, so the set covers the whole body. A feature that adds a directive form may use
  it on any header line, also above its `#feature` line: the parser collects the `#feature` lines of the header
  first.
- **Per file.** A `#feature` line enables the feature for its own file only, as Java enables preview per class file.
  An included file and an including file each state their own lines.
- **Malformed lines** are `XINI0220` with one of these reasons: "expected `preview` or `experimental`", "expected a
  feature name such as `units.nautical`", "expected `for` and a release line such as `0.3`", "name the release line
  `0.3`, not the release `0.3.1`", "unexpected text after the release line".
- **Language level.** `#feature` is a directive of XINI level only. In an INI-level file a line `#feature ...` is a
  comment, as every `#` line is there (probed: `#preview foo` and `#strict` in a `.ini` file load without a
  diagnostic).
- **Language version.** `#feature` works at every language version from 1.0 on. Its name is reserved at 1.0 in
  0.1.0, so no file that loads in 0.1.0 contains one. A feature has its own lowest language version: a file that
  enables it and declares a lower one is `XINI0008` (as specified by XIP-0001) at the `#feature` line, with the help
  "raise the header to `#xini 1.1`".

**`#preview`** stays a reserved name without function. In 0.2.0 its `XINI0221` message stays "the directive
#preview is reserved for a later XINI version", and its help changes from "remove the line; this XINI version does
not support it" to "write `#feature preview <name> for <release line>`". **`#unsafe`** belongs to XIP-0002; this
proposal gives it no function.

**`#experimental`** is the most natural wrong spelling and is not reserved. In 0.2.0 it joins the aliases of the
near-miss lint `XINI0230` (`directive-near-miss`), for files at version 1.1 or later (see Versioning). It then
says "this line is a comment; did you mean the directive `#feature`?". The line stays a comment: a warning, not an
error. In a file at 1.0 the lint suggests what it suggests in 0.1.0, so `#experimental` has no diagnostic there.

### Checking a `#feature` line

The loader checks each `#feature` line in this order and reports the first failure only:

1. **Release line.** When the line's release line is not the running release line, the line is `XINI0224`, with
   one exception: when the line names an older release line and the name is not in the table, step 4 applies, because
   names are never forgotten and an unknown name in a newer release is a misspelling, not a newer file. The help of
   `XINI0224` depends on the direction and on what the running release knows about the name (examples for a file
   bound to `0.3`, and for one bound to `0.5`, read by XINI 0.4):

   | The line names | The feature in the running release | Help of `XINI0224` |
   |---|---|---|
   | an older line | at the same stage | "`syntax.tables` is still preview in XINI 0.4; read its changes in the release notes of 0.4, then write `for 0.4`" |
   | an older line | at the other unfinished stage | "`syntax.tables` is experimental in XINI 0.4; write `#feature experimental syntax.tables for 0.4` after reading its changes" |
   | an older line | stable or deprecated | "`syntax.tables` is stable since XINI 0.4 at `#xini 1.2`; remove this line and declare `#xini 1.2`" |
   | an older line | withdrawn or removed | "`syntax.tables` was withdrawn in XINI 0.4: {reason}" |
   | a newer line | known or unknown | "this file was written for XINI 0.5; load it with a release of line 0.5" |

2. **Withdrawn or removed.** `XINI0226`, with the release line and the reason, and the successor when there is one.
3. **Stable or deprecated.** `XINI0227`: the line is not needed, and a stable feature has no opt-in. The message names
   the release line in which the feature became stable, which the history holds for a deprecated or removed one.
4. **Unknown.** `XINI0223`, with "did you mean `{name}`?" when a name of the table is close.
5. **Stage.** When the written stage differs from the table's, `XINI0225`, with the corrected line as help.
6. **Language version.** `XINI0008` as above.
7. **Host consent.** When the host does not enable the feature, the warning `XINI0231`, and the feature is off for
   the file.

A line that passes all seven enables the feature for its file. Failures 1 to 6 are errors, and the file does not
load. Failure 7 is a warning, and the file loads with the feature off: a form of the feature in it is then
`XINI0228` (see "Using a feature"). This is the rule of `#scripts`, where a request that the host does not grant
lowers the mode and the load goes on.

```
error[XINI0224]: this `#feature` line is for XINI 0.3; this is XINI 0.4
 --> app.xini:2:1
  |
2 | #feature preview syntax.tables for 0.3
  | ^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^
  |
  | = help: `syntax.tables` is stable since XINI 0.4 at `#xini 1.2`; remove this line and declare `#xini 1.2`
```

```
error[XINI0226]: feature `scripts.async` was withdrawn in XINI 0.4: replaced by scripts.tasks
 --> app.xini:3:1
  |
3 | #feature experimental scripts.async for 0.4
  | ^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^^
  |
  | = help: the successor is `scripts.tasks`
```

### Host consent

The host enables features on the loader. The effective set of a file is the intersection of what the file requests and
what the host enables. A host that enables a feature no file requests changes nothing; in particular it never makes a
form available to a file without its `#feature` line.

```java
final XiniLoader loader = Xini.loader()
        .preview("syntax.tables")
        .experimental("scripts.async", "0.3")
        .build();
```

- **Preview.** `preview(names...)` and `preview(collection)` enable the named preview features; `previewAll()`
  enables every preview feature of the running release. None of them enables an experimental feature.
- **Experimental: the strong opt-in.** `experimental(name, releaseLine)` enables one experimental feature and names
  the release line it is meant for. There is no form that enables all experimental features. When the release line
  is not the running one, the call throws, so an upgrade of XINI stops a host that enabled an experimental feature
  at its first start, before any file is read.
- **Grants accumulate.** The builder's rule "the last call for an option wins" does not apply to grants, much as each
  `define` call adds a symbol. Every call adds to one set: `preview("a").preview("b")` enables both, `previewAll()`
  followed by `preview("x")` still enables every preview feature, and a second `experimental` call for another feature
  adds it. A call that repeats a grant changes nothing. No call removes a grant; a host that needs fewer grants starts
  from a new builder.
- **Warning on every use.** Every load in which a file enables an experimental feature carries the warning
  `XINI0232` for each such feature and file. It is not a lint and cannot be lowered. A preview feature has no such
  warning; the audit lists it.
- **Scope: per load.** A grant applies to one load, the load of the loader it was given to, and to every file of
  that load's graph alike. There is no grant per directory, per include or per file: whether a file may use a feature
  is decided by its own `#feature` line, and the host decides once for the load. A host that loads includes from
  places it does not trust should not enable features for that load; it can use a second loader without grants.
- **Isolation.** A load in an isolated worker runs under the loader's grants. The worker request gains the member
  `features` (the enabled names with their stages) and the member `releaseLine` (the host's), and the wire version
  rises from 1 to 2. A worker refuses a request whose release line is not its own, as it refuses a request of
  another wire version, so the host's release line governs and a worker never enables a feature under another
  line's meaning.

### Using a feature

- **XINI level only.** Features and their forms exist at XINI level only. An INI-level file has no directives and
  no feature forms; its text keeps the meaning of `INI-1` (probed: `[[servers]]` in a `.ini` file loads today, and it
  still does with every feature).
- **Only errors gain meaning.** An experimental or preview feature may only give meaning to text that is an error
  without it, at every language version from the feature's lowest version up to the highest version the release
  ships. A stable minor version can therefore never give the same text another meaning while the feature is
  unfinished, and a file that enables the feature at any of these versions means one thing. A file that does not
  enable the feature never sees a change: every form of the feature is an error there.
- **A clear error without the opt-in.** Where a form of a known experimental or preview feature appears in a file
  in which the feature is off, the loader reports `XINI0228` instead of the error the form would otherwise raise:

  ```
  error[XINI0228]: this table needs preview feature `syntax.tables`, which is not enabled for this file
   --> app.xini:5:1
    |
  5 | [[servers]]
    | ^^^^^^^^^^^
    |
    | = help: add `#feature preview syntax.tables for 0.3` to the header; a preview feature may still change in the next release line
  ```

  When the file has the line but the host did not grant it (`XINI0231` at the line), the help instead names the
  host's call: "the host enables it with `XiniLoader.Builder.preview(\"syntax.tables\")`; on the command line
  `--enable-preview=syntax.tables`". The form is an error without the feature, as the rule requires: in 0.1.0,
  `[[servers]]` is `XINI1211` ("arrays of sections are reserved; use named sub-sections"), probed.

- **Recognition is bounded.** Recognising a form of a feature that is off runs on every file, without any consent,
  so it is held to three rules. It looks only at a node that the stable grammar has already marked as an error or a
  reserved form, as the detector of `[[` that yields `XINI1211` does today. It reads at most the first 8 tokens of
  that node, with no backtracking and no allocation beyond the node.
  It only replaces the code, message and help of the stable error; the feature's parser, checker and runtime paths
  never run. A feature whose forms cannot be recognised under these rules keeps the stable error and the help of the
  feature's documentation.
- **The file that writes the form decides.** As for library members in XIP-0001: naming a member, writing a unit or
  writing a form of the feature needs the `#feature` line in the file that contains the text, and the host's grant. A
  file in which the feature is off may include a file in which it is on; it reads and overrides the included keys as
  usual, and the checks of the included file's types apply to its values. Its own text cannot name the feature's forms.
  A feature may state one exception in its XIP: when a form of the feature creates an obligation for every user of a
  member, the obligation binds a file in which the feature is off too, and it fails closed. `syntax.unsafe` of XIP-0002
  is such a feature: a file in which it is off cannot override a marked key, include a marked file or name a marked
  type, because it cannot write the opt-in; each such use is `XINI8001` there, with the help to raise the header and add
  the `#feature` line. A feature never uses the exception to give meaning to text of a file in which it is off; the
  exception only turns a use into an error. The modules of the standard library (`xini:`) are part of XINI, not files of
  a user: they declare unfinished members without a `#feature` line, and including a stable module needs nothing (see
  "Later: stages of library members and preset editions").
- **Inactive branches.** In an inactive branch every diagnostic of a feature's form, `XINI0228` included, is the
  warning `XINI1716`, as for every other line there.
- **Diagnostics of the feature.** Every condition that only a feature's forms can raise has a code in
  `XINI8000`-`XINI8999` (see Diagnostics). The text of such a diagnostic may change between release lines while the
  feature is unfinished.
- **No test in conditions.** A file cannot ask whether a feature is enabled: there is no symbol, no `#if` function and
  no script built-in for it. A file means one thing or fails.

### Features of other proposals

A XIP that adds a feature states, in its Versioning section, the feature name and the stage at which it enters. A XIP
that states nothing adds stable forms at the language version it names. For the two proposals older than this one:

- **XIP-0001.** Every member is stable at language version 1.1, as XIP-0001 specifies: `enum` and restricted `type`
  declarations, prefixed includes, the modules `xini:units`, `xini:temperature`, `xini:types` and `xini:checks`, and
  the presets `xini:http_server` and `xini:logging`, with their editions `@1.1`. None of them has a `#feature` line,
  and the rule of XIP-0001 that a member is not removed within a major version applies to all of them. A later edition
  of a preset may enter as preview under its own feature, by the rules of "Later: stages of library members and preset
  editions"; the name `stdlib.presets` in this document is an example of such a feature, not a proposal.
- **XIP-0002.** All its forms, Java API elements and command-line options form one feature, `syntax.unsafe`, which
  enters at **preview** in release line `0.2`, with the lowest language version 1.1. A file uses them only with
  `#feature preview syntax.unsafe for 0.2` and the host's grant `preview("syntax.unsafe")` or `previewAll()`. Its
  diagnostics are `XINI8000`-`XINI8008` while it is preview; XIP-0002 names the permanent codes they are meant to
  take at stabilization.

### Later: stages of library members and preset editions

This part is not in 0.2.0: that release has no preview or experimental member and no preview edition of a preset, and
it builds no gate for them. Of this design, 0.2.0 has only the code `XINI0009` for a deprecated element. The rest is
built with the first unfinished member, and its conformance cases come with it.

The member table of XIP-0001 gains two columns, `stage` and `feature`.

- A **stable** member has a language version, as in XIP-0001. A **preview** or **experimental** member has a feature
  name and no version of its own; the feature's entry gives the lowest language version.
- A file sees a preview or experimental member only when it enables the member's feature and the host enables it
  too. Naming it otherwise is `XINI0228`, labelled at the name. This covers every way XIP-0001 lists: an annotation, a
  call, a `use`, a unit literal, and an include of a module that is unfinished as a whole.
- **Unfinished members of a stable module.** A stable module of the standard library may declare unfinished
  members. Its text carries no `#feature` line; the member table gives each member its stage and feature. Including
  the module needs nothing beyond its own version gate. Only a file whose own text names an unfinished member needs
  the `#feature` line and the host's grant.
- **Units and variants.** A unit added to a stable type as part of a preview feature (say `nmi` for
  `xini.units::Length`, feature `units.nautical`) is usable only in a file that enables the feature; `5nmi` elsewhere
  is `XINI0228`, also in a file that includes `xini:units`. A preview enum may still gain or lose variants between
  release lines; the rule that variants are fixed applies from the stable stage on.
- **Preset editions.** A preview edition of a preset is chosen only by a file that enables its feature; every other
  file gets the newest stable edition at most its version, as in XIP-0001. When a preset has no stable edition at
  all, an include of it in a file in which the feature is off is `XINI0228`. A preview edition has the identity
  `xini:<id>@<feature name>`, for example `xini:http_server@stdlib.presets`. A feature name always contains a dot
  after a letter, and an edition of XIP-0001 is a language version of digits, so the two never collide and no
  release line enters the identity.
- **Graduation.** When a member's feature becomes stable, the member gets the language version of that release and
  the stage `stable`. From then on the rules of XIP-0001 apply to it unchanged.

```xini
#xini 1.1
#feature preview units.nautical for 0.3
#include 'xini:units'

[ship]
range: xini.units::Length = 120nmi
```

- **Version gate first.** For a library member, the checks of XIP-0001 that do not depend on the member come
  first: an include with the `xini:` prefix in a 1.0 file is still `XINI1417`, and a module or member above the file's
  version is still `XINI0008`. Only text that passes them meets the feature gate `XINI0228`.

| Group / case | Expectation |
|---|---|
| `lifecycle/members/preview-member` | with a test member table, a preview member named without the line is `XINI0228`; with line and grant it resolves |
| `lifecycle/members/stable-module` | a file includes a stable test module that declares a preview member and uses only its stable members: loads with no line and no grant |
| `lifecycle/members/preview-unit` | a preview unit of a stable type written without the line is `XINI0228`, also when the file includes the module |
| `lifecycle/members/version-first` | a `#xini 1` file naming a preview member of a 1.1 module is `XINI0008`, not `XINI0228` |
| `lifecycle/members/preview-edition` | a file with the line gets the preview edition; a file without it gets the stable one; with no stable edition, the include is `XINI0228` |

### Java API

**Stages of Java API.** `@ApiStatus.Experimental` keeps the meaning it has in XINI: the element may still grow,
for example an enum may gain constants, and japicmp does not check it. It says nothing about a lifecycle and has no
time limit; the 226 elements that carry it in 0.1.0 keep it as it is. The lifecycle of Java API has its own
annotation, `@FeatureStage`, which names the feature an element belongs to and the stage it has.

| Stage | Marking |
|---|---|
| experimental | `@FeatureStage(feature = "...", stage = Stage.EXPERIMENTAL, since = "...")` and `@ApiStatus.Experimental` |
| preview | `@FeatureStage(feature = "...", stage = Stage.PREVIEW, since = "...")` and `@ApiStatus.Experimental` |
| stable | no `@FeatureStage`; the mark is removed when the feature graduates. `@ApiStatus.Experimental` stays only where the element may still grow in the sense above |
| deprecated | `@FeatureStage(feature = "...", stage = Stage.DEPRECATED, since = "...", replacement = "...")`, `@Deprecated(since = "0.4.0", forRemoval = true)`, `@ApiStatus.ScheduledForRemoval(inVersion = "1.0.0")`, and the `@deprecated` tag naming the replacement |

```java
/**
 * Marks an element of the Java API that belongs to a feature which is experimental, preview or deprecated.
 *
 * <p>An experimental or preview element may change incompatibly or disappear in the next release line, as the stage
 * of its feature in {@code Xini.features()} promises. The mark is removed when the feature becomes stable or is
 * withdrawn; a stable element carries no mark. A deprecated element keeps working until a new major release.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Documented
@Retention(RetentionPolicy.CLASS)
@Target({ElementType.TYPE, ElementType.METHOD, ElementType.CONSTRUCTOR, ElementType.FIELD})
public @interface FeatureStage {

    /**
     * Returns the name of the feature the element belongs to.
     *
     * @return the feature name, for example {@code stdlib.units}
     */
    String feature();

    /**
     * Returns the stage of the feature in this release.
     *
     * @return the stage; equal to the stage the feature table gives the name
     */
    Stage stage();

    /**
     * Returns the release line in which the feature reached its stage.
     *
     * @return the release line, for example {@code 0.3}; equal to the feature table's entry
     */
    String since();

    /**
     * Returns the replacement of a deprecated element.
     *
     * @return the replacing element or feature, for example {@code XiniLoader.Builder#preview(String...)}; empty when
     *         there is none or the stage is not {@link Stage#DEPRECATED}
     */
    String replacement() default "";

    /**
     * The stages that carry a mark. Stable needs none.
     *
     * <p>Stages may be added in later versions. A {@code switch} over a stage keeps a {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    enum Stage {
        /**
         * The feature is experimental: try it, do not depend on it.
         */
        EXPERIMENTAL,
        /**
         * The feature is preview: complete, expected to become stable, and it may still change in the next release
         * line.
         */
        PREVIEW,
        /**
         * The feature is deprecated and is removed in a new major release.
         */
        DEPRECATED
    }
}
```

- **Place.** The annotation lives in the package `de.splatgames.aether.xini.syntax.lifecycle` of `xini-syntax`,
  because every module that has Java API (`xini-syntax`, `xini-model`, `xini-runtime`, the facade, `xini-cli`,
  `xini-lsp`) depends on `xini-syntax`, and a package below the facade's root package could not be imported by the
  modules below the facade. XINI has no package of API annotations yet; this is the first.
- **What must be marked.** Every public or protected type, method, constructor and field that belongs to an
  experimental, preview or deprecated feature, and nothing else. `replacement` is set only with `DEPRECATED`.
- **Checked by the build.** The retention is `CLASS`, because the check reads the sources. An architecture test reads
  them: every element with `@FeatureStage` names a feature the table holds, and its `stage` and `since` equal the
  table's entry; an `EXPERIMENTAL` or `PREVIEW` element also carries `@ApiStatus.Experimental`; a `DEPRECATED` element
  also carries `@Deprecated(forRemoval = true)`; `replacement` is empty unless the stage is `DEPRECATED`; no element
  names a stable, withdrawn or removed feature. The test applies to `@FeatureStage` only, not to
  `@ApiStatus.Experimental` alone.
- **Compatibility report.** japicmp keeps excluding `@ApiStatus.Experimental`, as today. A second japicmp execution
  in report mode, which does not fail the build, lists the changes of elements with `@FeatureStage` for the release
  notes.
- Java API has one consent: the host's author is both the one who asks and the one who grants. IntelliJ reports the
  use of `@ApiStatus.Experimental` API.
- Deprecated Java API is removed only in a new major release of XINI; 1.0.0 counts as one.
- **Members of the XINI language.** `@FeatureStage` marks Java elements only. A member of a `.xini` module of the
  standard library states its feature and stage in its own text with the stage attributes of XIP-0004
  (`#![stable(version = "1.1")]`, `#[preview(feature = "...", since = "...")]` and `#[experimental(...)]`), which only
  modules of the standard library may write. The member table of "Later: stages of library members and preset editions"
  is generated from those attributes when XINI is built, and the rules there hold unchanged.

**New API.**

1. Four methods on `XiniLoader.Builder` (`@ApiStatus.NonExtendable`, so adding them breaks no implementer). They
   follow the builder's naming. An option that sets one value is its noun and the last call wins (`scripts`,
   `limits`). A grant, which widens what a load may do and accumulates, names what it grants: `allow` and the noun
   where it grants access to a thing (`allowRoot`, and `allowUnsafe` of XIP-0002), and the stage word where it grants
   a stage of a feature (`preview`, `experimental`).

```java
/**
 * Enables preview features for every file of a load that requests them with a {@code #feature} line.
 *
 * <p>A file uses a preview feature only when it requests the feature and the loader enables it. Enabling a feature
 * that no file requests changes nothing. A name that is stable or deprecated in this release is accepted and has no
 * effect, so a grant does not stop a host after its feature became stable. Unlike other options, grants accumulate:
 * each call adds its names to the set of earlier calls, and no call removes one.
 *
 * @param features the feature names, for example {@code syntax.tables}
 * @return this builder
 * @throws NullPointerException if {@code features} or one of its elements is {@code null}
 * @throws IllegalArgumentException if this release has no feature of one of the names, or one is experimental,
 *                                  withdrawn or removed; the message names its stage and the reason
 * @since 0.2.0
 */
@NotNull
@Contract("_ -> this")
Builder preview(@NotNull final String... features);

/**
 * Enables preview features for every file of a load that requests them, as {@link #preview(String...)} does.
 *
 * @param features the feature names
 * @return this builder
 * @throws NullPointerException if {@code features} or one of its elements is {@code null}
 * @throws IllegalArgumentException as {@link #preview(String...)}
 * @since 0.2.0
 */
@NotNull
@Contract("_ -> this")
Builder preview(@NotNull final Collection<String> features);

/**
 * Enables every preview feature of this release for every file of a load that requests it.
 *
 * <p>Experimental features are not included; each needs {@link #experimental(String, String)}. The grant
 * accumulates with the other grants.
 *
 * @return this builder
 * @since 0.2.0
 */
@NotNull
@Contract("-> this")
Builder previewAll();

/**
 * Enables one experimental feature for one release line, for every file of a load that requests it.
 *
 * <p>Every load in which a file uses the feature reports the warning {@code XINI0232}. There is no way to enable all
 * experimental features at once. The grant accumulates with the other grants.
 *
 * @param feature the feature name, for example {@code scripts.async}
 * @param releaseLine the release line the host was written for, for example {@code 0.3}
 * @return this builder
 * @throws NullPointerException if an argument is {@code null}
 * @throws IllegalArgumentException if {@code releaseLine} is not the release line of this library, or this release
 *                                  has no experimental feature of that name; the message names the running release
 *                                  line, or the feature's stage and the reason
 * @since 0.2.0
 */
@NotNull
@Contract("_, _ -> this")
Builder experimental(@NotNull final String feature, @NotNull final String releaseLine);
```

2. Two types in the package `de.splatgames.aether.xini`, and one method on `Xini`. The lifecycle may still change in
0.2.0: `XiniFeature` and the feature table and release line behind it are `@ApiStatus.Experimental`.
`XiniFeatureStage` and the annotation `@FeatureStage` are stable. Their enums, `XiniFeatureStage` and
`FeatureStage.Stage`, are open: a later release may add a stage, and a `switch` over either keeps a `default`
branch.

```java
/**
 * The stage of a feature in its lifecycle.
 *
 * <p>Stages may be added in later versions. A {@code switch} over a stage keeps a {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public enum XiniFeatureStage {
    EXPERIMENTAL, PREVIEW, STABLE, DEPRECATED, WITHDRAWN, REMOVED
}

/**
 * One entry of the feature table of this release.
 *
 * @param name the feature name
 * @param stage the stage in this release
 * @param since the release line in which the feature reached {@code stage}, for example {@code 0.3}
 * @param languageVersion the lowest {@code #xini} version a file must declare to enable the feature, or for a stable
 *                        or deprecated feature the version it is part of; {@code null} for Java API and command-line
 *                        features
 * @param removedFrom for a removed language feature, the major version from which files no longer see it; otherwise
 *                    {@code 0}
 * @param codes the 8xxx codes of an unfinished feature, or the permanent codes that replaced them; may be empty
 * @param reason the reason for a deprecated, withdrawn or removed feature, otherwise {@code null}
 * @param successor the name of the feature that replaces it, or {@code null}
 * @param history the earlier steps, oldest first; empty for a feature that never changed its stage
 * @author Erik Pförtner
 * @since 0.2.0
 */
public record XiniFeature(@NotNull String name,
                          @NotNull XiniFeatureStage stage,
                          @NotNull String since,
                          @Nullable String languageVersion,
                          int removedFrom,
                          @NotNull @Unmodifiable List<String> codes,
                          @Nullable String reason,
                          @Nullable String successor,
                          @NotNull @Unmodifiable List<Step> history) {

    /**
     * One earlier step of a feature.
     *
     * @param stage the stage the feature had
     * @param since the release line in which it reached that stage
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Step(@NotNull XiniFeatureStage stage, @NotNull String since) {
    }
}
```

```java
/**
 * Returns every feature this release knows, in name order, with its stage.
 *
 * @return the feature table; never {@code null}
 * @since 0.2.0
 */
@NotNull
@Unmodifiable
public static List<XiniFeature> features();
```

3. Audit. `XiniFile` (`@ApiStatus.NonExtendable`) gains:

```java
/**
 * Returns the features this file enables: requested by a {@code #feature} line and enabled by the host.
 *
 * @return the feature names in the order of the file's lines; empty when there are none
 * @since 0.2.0
 */
@NotNull
@Contract(pure = true)
@Unmodifiable
List<String> features();
```

`XiniAudit` (`@ApiStatus.Experimental`) gains `List<FeatureRequest> features()`, one row per `#feature` line of an
active file, in file order then line order, also for a line that failed a check and for a file with errors:

```java
/**
 * One {@code #feature} line and its outcome.
 *
 * @param file the file of the line
 * @param name the feature name as written, or {@code null} when the line has no valid name
 * @param stage the stage as written, {@code EXPERIMENTAL} or {@code PREVIEW}, or {@code null} when the line has no
 *              valid stage word
 * @param releaseLine the release line as written, or {@code null} when the line has no valid release line
 * @param outcome what became of the request
 * @param line the one-based line
 * @param column the one-based column of the number sign
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
record FeatureRequest(@NotNull XiniFile file,
                      @Nullable String name,
                      @Nullable XiniFeatureStage stage,
                      @Nullable String releaseLine,
                      @NotNull Outcome outcome,
                      int line,
                      int column) {

    /**
     * The outcome of a {@code #feature} line.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    enum Outcome {
        /**
         * The line passed every check, and the feature is enabled for the file.
         */
        ENABLED,
        /**
         * The line is valid, but the host does not enable the feature ({@code XINI0231}).
         */
        NOT_GRANTED,
        /**
         * The line failed a check with an error, or it is beyond the limit ({@code XINI0229}).
         */
        REJECTED
    }
}
```

- The component order follows `UnsafeMark` and `UnsafeUse` of XIP-0002: file, the facts of the row, line and column
  last. `FeatureRequest` and `XiniAudit` keep `@ApiStatus.Experimental` in its present meaning; they are not a
  feature.
- The record validates as the existing rows do: `NullPointerException` for a null `file` or `outcome`;
  `IllegalArgumentException` for a line or column below one, for a `stage` other than `EXPERIMENTAL` or `PREVIEW`,
  for a `name` or `releaseLine` that does not match its grammar, and for `ENABLED` or `NOT_GRANTED` with a null
  `name`, `stage` or `releaseLine`.
- `render()` writes one line per row, for example `feature app.xini:2 preview syntax.tables for 0.3 enabled`; a
  missing component is written as `?`.

### Command line

- **Grants.** `xini check` takes `--enable-preview` (every preview feature), `--enable-preview=<feature>` (one;
  repeatable) and `--enable-experimental=<feature>@<release line>` (one; repeatable). They map onto `previewAll`,
  `preview` and `experimental`, and they accumulate as those do. A refused name is reported with the lifecycle code
  that fits (`XINI0223`, `XINI0224`, `XINI0225`, `XINI0226`), without a source label, and the command exits with
  status 2. Commands added later that load files (`migrate`, `export`) take the same options.
- **Formatting.** `xini format` takes no grant option. Formatting is syntactic: the formatter parses each file with
  the features its own `#feature` lines request, as if the host granted them, and runs no semantics, no release
  check and no grant check. A line that names a feature the running release cannot parse, or a form it cannot parse,
  stays an error node and is written back byte for byte.
- **Features of the command line itself.** An option that belongs to an experimental or preview feature is accepted
  only after an `--enable-...` option names its feature; otherwise it is `XINI7120` ("`--watch` needs preview feature
  `cli.watch`", help "add `--enable-preview=cli.watch` before it"). `xini --help` lists such options under the
  headings "Preview options" and "Experimental options".
- **Listing.** `xini features` prints the feature table: name, stage, since, language version, and the reason of an
  end state or a deprecation.
- **Explain.** `xini explain` explains every 8xxx code. For a retired 8xxx code it says when and why it was retired
  and names the permanent code that replaced it, if any.
- **Migration.** `xini migrate --to <version>` (XIP-0001) also removes `#feature` lines of features that are stable
  at or below `<version>`. Its proof compares the rewritten file with a load of the original in which, for those
  lines only, three checks of "Checking a `#feature` line" are waived: the release line (step 1), the stable feature
  that is still requested (step 3) and the host's grant (step 7, because the command line grants nothing). Both
  loads use the stable semantics of the running release. The proof is therefore stable against stable: it proves
  that the header rewrite changes nothing, not that the file means what it meant under the preview of an older
  release. The release notes list every change made at stabilization. The command never changes the release line of
  a `#feature` line: rebinding a preview to a new release line is the author's statement that the changes were read.

### Language server

- **Grants come from the settings.** The language server is strict: without settings it enables no preview or
  experimental feature, and no setting is on by default. It takes the grants from the workspace settings it already
  reads for `xini.symbols.*`: `xini.features.preview` (a list of names; default empty), `xini.features.experimental`
  (a list of `name@line`; default empty) and `xini.features.allowPreview` (a boolean; default off). They stand in for
  the host's grants: the two lists map onto `preview` and `experimental` as the command-line options do, and
  `allowPreview` maps onto `previewAll`, so it enables no experimental feature. The settings of the IntelliJ plugin
  have the switch "Allow preview features" for it, and VS Code has the same setting. A
  project whose settings state the grants its host gives sees the diagnostics its host reports; a project that
  states none sees `XINI0231` at every `#feature` line and `XINI0228` at each form, as a host without grants would.
- **Wrong entries.** An entry that the builder would refuse (an unknown, withdrawn or removed name, an experimental
  name in `xini.features.preview`, or a release line other than the running one in `xini.features.experimental`) is
  ignored: the server enables nothing for it and sends one `window/showMessage` of type warning that names the entry
  and the reason, with the running release line.
- **Completion.** After `#feature ` the server offers `preview` and `experimental`, then the names of that stage in
  this release, then `for` and the running release line.
- **Hover** over a `#feature` line or a feature's form shows the feature, its stage, the promise of the stage, the
  release line it reached the stage and its codes.
- **Quick fixes.** `XINI0228` offers "add `#feature <stage> <name> for <line>`". No quick fix writes a grant into the
  project settings: a grant is the project's decision, and the help of `XINI0231` names the setting. `XINI0227`, and
  `XINI0224` for a feature that is stable now, offer "remove the line and declare `#xini <v>`", with the edit and the
  proof of `xini migrate`, which waives the same three checks. `XINI0224` for a feature that is still preview offers
  "rebind to `<line>`", whose title says to read the changes first. `XINI0225` offers the corrected stage.

### Diagnostics

**Lifecycle codes.** They are stable and never move. Each lies in the block of its topic: the version block
`XINI0001`-`0099`, the directive block `XINI0200`-`0249` and the command-line block `XINI7100`-`7199`.

| Code | Severity | Raised by | Message | Help |
|---|---|---|---|---|
| `XINI0009` | warning (lint `deprecated-feature`) | model | `{name}` is deprecated since XINI {line}: {reason} | "use `{successor}`" when there is one |
| `XINI0223` | error | syntax | unknown feature `{name}` | "did you mean `{close}`?" when one is close; `xini features` lists all |
| `XINI0224` | error | syntax | this `#feature` line is for XINI {line}; this is XINI {release} | the table of "Checking a `#feature` line" |
| `XINI0225` | error | syntax | `{name}` is a {actual} feature in XINI {line}, not {written} | "write `#feature {actual} {name} for {line}`" |
| `XINI0226` | error | syntax | feature `{name}` was {withdrawn or removed} in XINI {line}: {reason} | "the successor is `{successor}`" when there is one |
| `XINI0227` | error | syntax | feature `{name}` is stable since XINI {line} and needs no `#feature` line | "remove this line and declare `#xini {v}`" |
| `XINI0228` | error | the layer that meets the form | {form} needs {stage} feature `{name}`, which is not enabled for this file | without the line: "add `#feature {stage} {name} for {line}` to the header", followed by the promise of the stage; with the line but no grant: "the host enables it with `XiniLoader.Builder.preview(\"{name}\")`" or `experimental("{name}", "{line}")`, and "on the command line `--enable-preview={name}`" or `--enable-experimental={name}@{line}`; when the feature's lowest version is above the file's, also "raise the header to `#xini {v}`" |
| `XINI0229` | error | syntax | more than 32 `#feature` lines in one file | "remove the lines of features this file does not use" |
| `XINI0231` | warning | model | the host does not enable {stage} feature `{name}`; it is off for this file | as the second help of `XINI0228` |
| `XINI0232` | warning | model | experimental feature `{name}` is enabled for `{file}`; it may change or disappear in the next release line | none |
| `XINI7120` | error | command line | `{option}` needs {stage} feature `{name}` | "add `--enable-preview={name}` before it", or `--enable-experimental={name}@{line}` |

`XINI0009` is declared in `XiniSyntaxCodes` of `xini-syntax`, the enum of its block, and raised by the model.
`XINI0223`-`XINI0229` are declared in `XiniDirectiveCodes` of `xini-syntax`, which every layer that meets a form can
reach. `XINI0231` and `XINI0232` are declared in `XiniHeaderCodes` of `xini-model`, because they need the host's
grant; they take free numbers of the directive block rather than joining the script-mode codes `XINI0240` and
`XINI0241`. `XINI7120` is declared in `XiniCliCodes` of `xini-cli`. The existing codes `XINI0210`, `XINI0211`,
`XINI0212`, `XINI0220` and `XINI0221` apply to `#feature` with their existing messages.

**The block `XINI8000`-`XINI8999`: unfinished features.** The code table of the conventions gains the row:

| Range | Topic | Enums (module) |
|---|---|---|
| `XINI8000`-`8999` | conditions of experimental and preview features | `Xini<Module>FeatureCodes` in the `diagnostic` package of the module that raises the code; for the facade `XiniFacadeFeatureCodes` in `de.splatgames.aether.xini.diagnostic` |

- Numbers are assigned in order, a feature at a time. Each feature's entry in the table lists its codes.
- A code keeps its condition for as long as its feature is unfinished. A changed condition takes a new number.
  Severity and text may change between release lines.
- When a feature becomes stable, each of its conditions gets a new code in the block of its topic, and its 8xxx codes
  are **retired**. When a feature is withdrawn, its codes are retired too. A retired number is never assigned again,
  and `xini explain` keeps its explanation with the note of retirement.
- `XINI9000`-`XINI9999` stay unallocated.

### Graduation and withdrawal

The maintainer decides each move, on a written report filed with the feature's issue. The report and the criteria:

- **Experimental to preview.** The feature has an accepted XIP that specifies it completely. Its conformance group
  covers every rule and every 8xxx code. Its new parser and checker paths are reached by the fuzz targets, and its
  recognition is reached by the fuzz targets that run with every feature off. Each 8xxx code has an explanation.
- **Preview to stable.** The feature was preview for at least one full release line, and its specification did not
  change in the last one. No defect against it is open. Its documentation is written. Its conditions have permanent
  codes in their topic blocks. `xini migrate` removes its `#feature` lines. It becomes part of the language version of
  the release that stabilizes it; a stabilizing release therefore ships a new language minor version, and that minor
  contains only stable features.
- **Lifetime limits.** Experimental at most two release lines, preview at most three, as "Stages" specifies. When a
  limit ends, the maintainer decides stable or withdrawn; there is no extension.
- **Withdrawal** records a reason and, if there is one, a successor. The name stays in the table for ever.
- **Deprecation** of a stable feature is proposed by a XIP. **Removal** happens only in a new major language version
  and only for the files that declare it (for language forms and library members), or in a new major release (for
  Java API and command-line options). A file that declares an older major version keeps the deprecated feature, with
  its warning, for as long as the release supports that major version. The name stays in the table.
- **Release notes** list, per release line: each feature that entered a stage, each incompatible change of a preview
  feature, each stabilization with its language version and new codes, each withdrawal with its reason.

### Maturity and `unsafe`

| | Stage (this proposal) | `unsafe` (XIP-0002) |
|---|---|---|
| Says | how finished a feature is | how risky a use is |
| Lasts | until the feature is stable or withdrawn | for ever |
| Stated | once per file, in the header | at each use |
| Consent | the file requests, the host enables the feature | as XIP-0002 specifies |
| Bound to a release line | yes, while unfinished | no, once stable; `syntax.unsafe` itself is preview and bound to its line until it is stable |

A feature can be both: an experimental feature whose forms are also `unsafe` needs its `#feature` line, the host's
`experimental` grant and every consent that XIP-0002 asks for. None of these implies another. The `#feature`
directive never accepts `unsafe` as a stage, and an `unsafe` marking never enables a feature.

## Versioning

- **Lints have a version.** Every lint, and every widening of one, has a language version. It applies only to files that
  declare this version or a later one. So a new release adds no warning to an unchanged file, and a build with
  `--werror` that passes keeps passing. A deprecation widens the lint `deprecated-feature`, so it has a version too. In
  an older file the editor may show a hint.
  The one exception is a lint that reports a secret that stands open, such as `XINI1306`: it applies to every version.
  The value leaks in an old file as well, and an author who takes it for masked learns it from nothing else.
- **The directive needs no new version.** `#feature` works at every language version from 1.0 on. Its name is an error
  at 1.0 in 0.1.0 (`XINI0221`), so giving it a function changes no file that 0.1.0 loads. This is the purpose of the
  reservation: the lifecycle arrives without spending a language version number.
- **The surface of version 1.0.** XIP-0001 says that `#xini 1` selects the surface of 0.1.0 in every later release.
  That holds unchanged for every file without a `#feature` line. A file with one is bound by its own text to one
  release line, and on that line it may use the requested features.
- **The cost of the binding in the file.** A configuration file is often read by several programs: the host, `xini
  check` in a build, the language server of an editor, the formatter, an isolated worker. A file with a `#feature`
  line loads only in those that run its release line; the others report `XINI0224`. The formatter is exempt, because
  it checks no release line. A library of host-prefix modules that uses an unfinished feature ties every consumer to
  its release line. This is the price of a file that states what it was written for; Alternatives weighs the binding
  in the host's grant.
- **What a file sees on another release.** An older release that knows `#feature` reports `XINI0224` ("this file
  was written for XINI 0.5"); release 0.1.0 reports `XINI0221`. A newer release reports `XINI0224` with a help that
  says what became of the feature. Nothing changes silently.
- **Features and language versions.** An experimental or preview feature has no language version of its own, only a
  lowest version for files that enable it. A stable feature belongs to the language version of the release that
  stabilized it; a file uses it by declaring that version, with no `#feature` line.
- **Removal and major versions.** A removed feature is gone only for files that declare the major version that
  removed it. A file of an older major version keeps it in every release that supports that version, with `XINI0009`
  from the version of the deprecation on.
- **Members added later.** Once members have stages (see "Later: stages of library members and preset editions"), a
  library member enters at preview or experimental with a feature name, or at stable with
  a language version (XIP-0001). Its gate is the feature or the version accordingly; the version gate is checked
  first.

## Compatibility

- **Files.** No file that loads in 0.1.0 changes meaning. Every new form is a `#feature` line, which is `XINI0221` in
  0.1.0, or a form of an unfinished feature, which is an error without the line. A file without `#feature` lines sees
  no feature form, because each is an error there.
- **The reservation must ship.** The guarantee above depends on 0.1.0 reporting `#feature`, `#preview` and `#unsafe`
  as `XINI0221`, with the message "the directive #feature is reserved for a later XINI version" and the help
  "remove the line; this XINI version does not support it". The reservation is implemented with its conformance
  cases; 0.1.0 must not ship without it.
- **`INI-1`.** Untouched. An INI-level file has no directives and no feature forms, so `#feature` is a comment there
  as every `#` line is (probed). No `INI-1` case and no frozen expectation changes.
- **Outputs in 0.2.0.** The help of `XINI0221` for `#preview` changes, and at version 1.1 `#experimental` gets
  the near-miss warning `XINI0230`. `xini explain` lists the new codes. Nothing else that 0.1.0 prints changes.
- **Outputs as policy, in every later release.** Two kinds of change follow from this design and are not breaking.
  A new unfinished feature turns the error of its forms into `XINI0228`: the text was an error and stays one, only
  its code, message and help change (for `[[servers]]` from `XINI1211` to `XINI0228`). A deprecation brings the warning
  `XINI0009` to files that declare its version and use the feature; it is a lint and can be lowered. Neither ever turns
  an error into success or a success into an error.
- **Java API.** Four methods on a builder callers cannot implement; one method on `XiniFile`, which is
  `@ApiStatus.NonExtendable`; one method and one record on the experimental `XiniAudit`; two new types, one
  annotation and one static method. No signature changes. One method changes behaviour: `XiniLoader.Builder.build()`
  throws `IllegalStateException` when the XINI modules on the class path come from different release lines, which
  0.1.0 does not support either. A host that enables nothing otherwise behaves as in 0.1.0.
- **Isolation.** The worker request gains two members and wire version 2. Host and worker ship together, so no
  supported pair speaks different versions.
- **Command line.** New options, the command `features` and the code `XINI7120`. Existing command lines keep their
  meaning.
- **Codes.** `XINI0009`, `XINI0223`-`XINI0229`, `XINI0231`, `XINI0232` and `XINI7120` are new numbers in existing
  blocks. `XINI8000`-`XINI8999` becomes allocated. No code changes meaning.
- **Saving.** A `#feature` line is a header line and is written back byte for byte. A file that requests features
  saves under the same rules as any file.

## Security

- **Authority.** None. Enabling a feature changes which forms and members a file may use. It opens no file, network,
  process, clock or environment, and it grants no script mode. A feature that needs authority still needs its own
  grant: `#scripts` with the host's ceiling, or what XIP-0002 asks for.
- **Two consents.** The file's request alone enables nothing, so a configuration file from an untrusted place cannot
  switch a feature's parser, checker or runtime paths on in a host that did not ask. The host's grant alone enables
  nothing, so a host cannot change the meaning of a file that did not ask.
- **Recognition runs without consent.** To name the feature in `XINI0228`, recognition of every known unfinished
  feature runs on every file, also in a host that enables nothing. It is held to the rules of "Recognition is
  bounded": it looks only at a node that the stable grammar has already rejected, reads at most its first 8 tokens,
  never backtracks, allocates nothing beyond that node, and only replaces the code and text of the stable error. The
  fuzz targets run with every feature off, to reach recognition, and with each feature on, to reach its paths.
- **Experimental code in release builds.** It ships in every release jar. Its semantics run only with the file's
  `#feature experimental` line and the host's `experimental` grant with the matching release line, and every load
  that runs them reports `XINI0232`.
- **Limits.** Forms of unfinished features count against the same limits as every form: parse limits, include
  budgets, script steps. A feature may not raise a limit. A file has at most 32 `#feature` lines (`XINI0229`).
- **Secrets.** Unchanged. 8xxx diagnostics follow the masking rules of every diagnostic; a feature whose forms can
  touch a `secret` key is not accepted for preview until its conformance group proves the masking.
- **Supply chain.** The feature table and the running release line are compiled constants, not resources, so no
  file, resource or jar placed before XINI on the class path can add a feature, change a stage or pretend another
  release line; a class path that mixes release lines fails at `build()`. The conformance suite selects its test
  table, `FeatureTable.conformance()`, a fixed constant marked `@ApiStatus.Internal`. It takes no input from a file
  or a resource, cannot be changed, and no public loading API installs it; host code that calls internal API
  already runs with full authority in its own process, so it gains nothing a file could use.
- **Includes.** A grant applies per load, to the whole load graph. An included file can use an enabled feature if
  it requests it. A host that includes files from untrusted places should enable no feature for that load; there is
  no grant per directory or per include.

## Conformance

The lifecycle cases run against a test feature table, the fixed internal constant `FeatureTable.conformance()` of
Security. It holds `test.preview`, `test.experimental`, `test.stable` (version 1.1), `test.deprecated`,
`test.withdrawn` (successor `test.preview`) and `test.removed` (removed from major version 2), a running release line
`9.9`, the 8xxx test code `XINI8999`, and a recognisable test form for `test.preview` that the stable
grammar rejects. The area `test` never appears in a shipped table.

| Group / case | Expectation |
|---|---|
| `lifecycle/directive/grammar` | each valid form loads; missing stage, bad name, missing `for`, `9.9.1`, trailing text are each `XINI0220` with the reason listed |
| `lifecycle/directive/placement` | after a section header, an entry or a `unit` declaration `XINI0210`; inside `#if` `XINI0211`; one feature twice `XINI0212`; the 33rd line `XINI0229` |
| `lifecycle/directive/scope` | a feature form in the body is enabled by a `#feature` line anywhere in the header |
| `lifecycle/directive/ini-level` | a `.ini` file with `#feature preview test.preview for 9.9` and the test form loads; the line is a comment and the form keeps its `INI-1` meaning |
| `lifecycle/directive/version` | `#xini 1` with a feature whose lowest version is 1.1 is `XINI0008` at the line |
| `lifecycle/directive/preview-reserved` | `#preview x` is `XINI0221` with the help "write `#feature preview <name> for <release line>`" |
| `lifecycle/directive/experimental-near-miss` | at 1.1, `#experimental x` is the warning `XINI0230` suggesting `#feature`, and the file loads; at 1.0 it has no diagnostic |
| `lifecycle/binding/other-line` | `for 9.8` is `XINI0224`; the help differs for same stage, other stage, stable, withdrawn |
| `lifecycle/binding/newer-line` | `for 9.10` is `XINI0224` with "written for XINI 9.10", for a known and for an unknown name |
| `lifecycle/binding/old-line-typo` | `test.previwe for 9.8` is `XINI0223`, not `XINI0224` |
| `lifecycle/binding/withdrawn` | `test.withdrawn` is `XINI0226` with reason and successor |
| `lifecycle/binding/stable` | `test.stable` is `XINI0227` with "declare `#xini 1.1`" |
| `lifecycle/binding/unknown` | `test.previwe` is `XINI0223` with "did you mean `test.preview`?" |
| `lifecycle/binding/stage` | `#feature experimental test.preview for 9.9` is `XINI0225` |
| `lifecycle/binding/order` | a line wrong in several ways reports only the first failure of the fixed order |
| `lifecycle/grant/silent-host` | a valid request without a grant is the warning `XINI0231` and the file loads; a form of the feature in it is `XINI0228` with the host help |
| `lifecycle/grant/host-only` | a grant without a request leaves the form at `XINI0228` with the `#feature` help |
| `lifecycle/grant/preview-all` | `previewAll()` enables `test.preview`, not `test.experimental` (`XINI0231`) |
| `lifecycle/grant/accumulate` | `preview("test.preview")` then `previewAll()`, and `previewAll()` then `preview("test.preview")`, both enable `test.preview` |
| `lifecycle/grant/experimental-warning` | request and grant of `test.experimental`: loads with `XINI0232` once per file |
| `lifecycle/forms/not-enabled` | the test form without the line is `XINI0228`, not the stable error |
| `lifecycle/forms/feature-codes` | an error of `test.preview`'s form is its 8xxx test code |
| `lifecycle/forms/inactive-branch` | the form in an inactive branch is the warning `XINI1716` |
| `lifecycle/forms/mixed-include` | a file without the line includes one with it and overrides its key; naming the form in the includer is `XINI0228` |
| `lifecycle/deprecated/warning` | a test member deprecated at 1.1 is `XINI0009` with its successor in a 1.1 file, and has no diagnostic in a 1.0 file |
| `lifecycle/deprecated/major` | `test.removed`, deprecated at 1.1 and removed at 2.0, is `XINI0009` in a `#xini 1.1` file, not an error |
| `lifecycle/audit/requests` | the audit lists every `#feature` line with stage, release line and outcome, including a malformed line with null components and a line beyond the limit as `REJECTED`; `XiniFile.features()` lists the enabled names |
| `lifecycle/migrate/graduated` | with `test.stable` requested `for 9.8`, `xini migrate --to 1.1` removes the line and its proof passes |

The `lifecycle/deprecated/*` cases come with the `deprecated` attribute of XIP-0004, which raises `XINI0009`.

Each real experimental or preview feature has its own group `preview/<feature>/`, with a `provisional.tsv` that marks
the cases whose expectation may change before the feature is stable. At stabilization the cases move to their topic
group, take the permanent codes and lose the mark. No `INI-1` case changes.

Outside the conformance suite: builder tests for every `IllegalArgumentException` (unknown, withdrawn and experimental
names in `preview`; a wrong release line in `experimental`) and for the mixed-release-line `IllegalStateException`;
record tests for the validation of `FeatureRequest`; command-line tests for the options, `xini features`, `xini explain`
of a retired code and `XINI7120`; formatter tests that a file with a `#feature` line of another release line formats
byte for byte; an isolation test that a worker refuses a request of another release line; language-server tests that no
feature is enabled without a setting and for a wrong `xini.features.experimental` entry, and that
`xini.features.allowPreview` enables every preview feature and no experimental one; an architecture test for
`@FeatureStage`; a build test that the table's names are unique, that every listed 8xxx code is declared, and that no
retired number is declared again; fuzz targets with every feature off and with each feature on.

## Alternatives

- **Do nothing.** Every new form takes a language minor and permanent codes the day it ships. Mistakes stay, beside
  their replacements.
- **Preview only, no experimental** (Rust and C# have one unfinished state). Simpler, but it either lets ideas in as
  preview, which then promises too much, or keeps them out of releases. The owner chose both stages.
- **Experimental only in development builds** (Swift, Rust nightly). XINI has no nightly channel; users would have to
  build XINI to try an idea. Experimental ships, behind the stronger opt-in.
- **Bind by name only** (`#feature preview syntax.tables`). The file's meaning would follow the library silently from
  release to release. Rejected: nothing in XINI changes silently.
- **Release line only in the host grant** (`#feature preview syntax.tables` in the file, `preview("syntax.tables",
  "0.3")` on the host). This is closer to Java, where the source names no release and the binding sits in the build
  flag and the class file. One file would then load in every tool on every release line, and a library of modules
  would not tie its consumers to one line. Rejected by the owner's decision that a file is bound to exactly one
  version: a XINI file has no compiled form that could carry the binding, so without it in the text a file would
  silently take the meaning of whatever release the host runs. The cost is stated under Versioning.
- **Bind to a feature revision** (`#feature preview syntax.tables@2`): a file breaks only when its feature changed.
  Kinder to long-lived files, but it needs a revision per feature, rules for what counts as a change, and the loader
  would have to keep old revisions. Rejected for the simpler Java model: every release line rebinds. The cost is that
  every upgrade touches each file that uses an unfinished feature.
- **Two directive names, `#preview x` and `#experimental x`.** `#experimental` is not reserved in 0.1.0, so 0.1.0
  would read it as a comment and ignore the request. One directive with the stage as a word needs only the reserved
  name `#feature`.
- **`#preview` as the directive** (Java's word). `#preview experimental x` reads wrong. `#preview` stays reserved and
  points to `#feature`.
- **All unfinished features at once** (C# `LangVersion preview`, Java `--enable-preview`). For files, rejected: a file
  must name what it uses, so that errors and the audit are exact. For hosts, kept for preview only (`previewAll()`).
- **A host switch only.** A file written for one host would load differently elsewhere. Rejected: the file says what
  it means.
- **A file request only.** An untrusted file could switch on untested paths. Rejected: two consents.
- **The editor enables requested preview features by default.** Convenient, but the editor would then accept files
  that the project's host rejects. Rejected: the language server takes its grants from the project configuration
  and enables nothing by itself.
- **Grants per directory or per include** (`previewBelow(Path, ...)` in the style of `scriptsBelow`). Finer, but a
  second axis of consent beside the file's own `#feature` line. Rejected: a grant applies per load.
- **Binding to the exact release** (`for 0.3.1`). Every patch release would force a rebind. Rejected: a stage holds
  for the whole release line, and a patch release changes nothing.
- **A request without a grant as an error.** Stricter, but unlike `#scripts`, and it would fail a file that requests a
  feature it does not use yet. Rejected: silence means off, and the form that needs the feature fails.
- **Last call wins for grants.** Consistent with the other options of the builder, but `preview("a").preview("b")`
  would then silently drop `a`. Rejected: grants accumulate.
- **A warning instead of an error when the feature has become stable** (Swift rejects the flag; a warning was also
  considered). Gentler for files that live for years, but the file would then run stable semantics it was never
  tested with. Rejected: it fails, with a quick fix and `xini migrate`.
- **A test in conditions** (Swift `hasFeature`, `#if feature(x)`). A file could adapt to what the host enables and hide
  a missing grant. Rejected.
- **Codes in the topic block from the start.** Every abandoned attempt would burn permanent numbers. Rejected for the
  8xxx block with retirement.
- **Full recognition without consent**, parsing a disabled feature's forms with its own parser to give exact errors.
  Rejected: it would run unfinished code on every untrusted file. Recognition stays bounded and token-level.
- **Kotlin's four stability levels** (Experimental, Alpha, Beta, Stable; three of them unfinished). The difference
  between Experimental and Alpha is intent, not what a user may rely on. Rejected: one promise per stage, and two
  unfinished stages.
- **Reusing `unsafe` for maturity**, or a stage for risk. They answer different questions and last for different
  times. Rejected.
- **`@ApiStatus.Experimental` as the lifecycle mark of Java API.** In XINI it already means "may evolve", for
  example on enums that may gain constants. Giving it time limits and withdrawal would force those elements into a
  lifecycle they are not in. Rejected for a separate annotation, `@FeatureStage`.
- **`@UnfinishedFeature("name")`.** The name does not fit `DEPRECATED`, so deprecated features would need a second
  mark. Rejected for `@FeatureStage`, one annotation for every stage that carries a mark.
- **Separate `@Preview` and `@Experimental` annotations.** Short, but `@Experimental` clashes with
  `@ApiStatus.Experimental`, which keeps its own meaning, and each stage would need its own type. Rejected.
- **`@Incubating`** (Gradle's term). It names no stage and means something else in Gradle; the JDK's
  `@PreviewFeature` is internal to the JDK. Rejected for a name built on this proposal's word "stage".

## Prior art

- **Java preview features** ([JEP 12](https://openjdk.org/jeps/12)): "fully specified, fully implemented, and yet
  impermanent", bound to one feature release by `--release N --enable-preview` and class-file minor version 65535
  (probed on JDK 25). XINI takes the binding to one release line; it moves the binding into the file. Incubator
  modules ([JEP 11](https://openjdk.org/jeps/11)) warn on use; XINI takes the warning, and avoids a stage without a
  deadline.
- **Rust feature gates** ([RFC 507](https://github.com/rust-lang/rfcs/blob/master/text/0507-release-channels.md),
  [feature gates](https://github.com/rust-lang/rustc-dev-guide/blob/master/src/feature-gates.md)): gates are data with
  a status, and a removed gate keeps its name
  ([E0557](https://github.com/rust-lang/rust/blob/master/compiler/rustc_error_codes/src/error_codes/E0557.md)). XINI
  takes the table, the permanent names and the separation from `unsafe`; it avoids a nightly channel.
- **Kotlin stability levels** ([components stability][components-stability], [opt-in][opt-in]): one sentence of promise
  per level. XINI takes that; it avoids two unfinished levels that differ only in intent.
- **Swift upcoming and experimental features** ([SE-0362][se-0362]): the flag is rejected once the language mode
  includes the feature. XINI takes that; it avoids `hasFeature`.
- **C# `LangVersion preview`** ([language versioning][language-versioning]): one switch for all previews. XINI keeps it
  for hosts only (`previewAll()`), never for files.
- **Python `__future__` and PEP 387** ([`__future__`][future], [PEP 387][pep-387]): no future entry is ever deleted.
  XINI takes the permanent entry.
- **TC39 stages** ([process document](https://tc39.es/process-document/)): a proposal may move back or be withdrawn.
  XINI takes both moves; it avoids stages that describe a committee process rather than a promise.
- **Gradle feature lifecycle** ([feature lifecycle][feature-lifecycle]) and the [JetBrains
  annotations][jetbrains-annotations]: incubating, public, deprecated. XINI takes `ScheduledForRemoval` and keeps
  `Experimental` for "may evolve".

[components-stability]: https://github.com/JetBrains/kotlin-web-site/blob/master/docs/topics/components-stability.md
[opt-in]: https://github.com/JetBrains/kotlin-web-site/blob/master/docs/topics/opt-in-requirements.md
[se-0362]: https://github.com/swiftlang/swift-evolution/blob/main/proposals/0362-piecemeal-future-features.md
[language-versioning]: https://github.com/dotnet/docs/blob/main/docs/csharp/language-reference/configure-language-version.md
[future]: https://github.com/python/cpython/blob/main/Doc/library/__future__.rst
[pep-387]: https://peps.python.org/pep-0387/
[feature-lifecycle]: https://github.com/gradle/gradle/blob/master/platforms/documentation/docs/src/docs/userguide/releases/feature_lifecycle.adoc
[jetbrains-annotations]: https://github.com/JetBrains/java-annotations

## Open questions

None. The questions of the draft are settled:

- **Marking inside the XINI language.** Answered by XIP-0004: stage attributes in the module texts, from which the
  member table is generated; `@FeatureStage` covers the Java side.
- **Recognition budget.** At most the first 8 tokens of a node the stable grammar rejected. A feature that needs more
  keeps the stable error until it is enabled.
- **Code numbers.** While `syntax.unsafe` is preview, XIP-0002 takes `XINI8000`-`XINI8008`; `XINI0222` is only the
  permanent number it intends at stabilization, and `XINI0230`, `XINI0240` and `XINI0241` are taken today. The numbers
  above are final, and `XINI8999` is the test code of the lifecycle cases.
