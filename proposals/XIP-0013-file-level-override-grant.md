# XIP-0013: File-level override grant

| Field | Value |
|---|---|
| XIP | 0013 |
| Title | File-level override grant |
| Project | Kanji |
| Author | Erik Pförtner |
| Status | Draft |
| Target | unscheduled |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

The reserved directive `#open` gets a meaning: `#open(app.prod)` in a base file is the same as writing
`open(app.prod)` before every definition of the file, and `#open` alone the same as writing `open`. Entry and section
modifiers still decide for their own lines. The narrowed form serves base files that only one deployment file may
override; the wide form is defined for completeness and is linted.

## Motivation

Overriding across files follows per-definition grants. Data definitions are open by default, script definitions are
closed, `open` permits every higher file, and `open(target, ...)` permits only the listed files, which also narrows
the default openness of data. A grant is written before an entry or before a section header; "version 1 has no
file-level grant directive: `#open` is a reserved name". The help of `XINI0221` for it says "there is no file-level
grant in language version 1; put `open` before a section header" (conformance case
`header/catalogue/reserved-help-open`).

A base file that wants only the production file to override it writes the grant on every top-level header, and on
each key of the root section:

```xini
#xini 1
#module app.base

open(app.prod) log_level = "info"

open(app.prod) [server]
port = 8080
workers = 4

open(app.prod) [db]
pool = 8
timeout = 5s
```

Every new section needs the same prefix, and a forgotten one silently gives every higher file the default openness
of data. The intent "this file is overridden by `app.prod` only" is a property of the file, and the file has no place
to say it.

## Design

### Syntax

```
open-directive = "#open" [ "(" { ws } target { { ws } "," { ws } target } { ws } ")" ] { blank }
                 [ trailing-comment ] line-end ;
target         = module-name | string | raw-string ;
```

`#open` is header-only and unconditional, like `#scripts`, and at most once per file (`XINI0210`, `XINI0211`,
`XINI0212`). A malformed target list is `XINI0220`. A target follows the rules of the entry modifier `open(...)`: a
module name, or a quoted path with the path codes of grants (`XINI1401`, `XINI1404`, the warning `XINI1605`).

### Meaning

- **Equivalence.** `#open(T)` in file F is the same as writing `open(T)` before every definition of F that has no
  grant of its own at entry or section level; `#open` alone is the same as writing `open`. The override rules O1 to
  O13 apply unchanged to the result.
- **Precedence.** The narrowest written grant wins: an entry-level `open`, `open(...)` or `final` replaces a
  section-level grant for that entry, which replaces the file-level grant below that section.
- **What it reaches.** Definitions of F only, as a section grant does. It says nothing about definitions of other
  files, and nothing about files that F includes.
- **Script definitions.** A file-level `open` reaches script definitions too: they become replaceable by higher
  files, which still write `override` for every script-involved override (`XINI1602`). Because this opens code that
  is closed by default, the wide form `#open` without targets gets the lint `XINI8130` when the file has a script
  definition that it reaches.
- **Not on**: `required` declarations keep their own rules; `local` entries are not overridable and a file-level grant
  does not reach them; a `#open` in a file at INI level is a comment.

```xini
#xini 1.1
#feature preview overrides.file_grant for 0.4
#module app.base
#open(app.prod)

log_level = "info"

[server]
port = 8080

final [db]
pool = 8
```

`app.prod` may override `log_level` and `server.port`; every other file that tries is `XINI1603`. `db.pool` is
`final` for everybody.

### Java API

None, because the directive is a line of a file and its effect is that of entry modifiers that exist.

### Command line

None, because `check` reports the override codes through the model.

### Language server

Hover over a definition shows its effective grant and where it comes from (entry, section or file). `XINI1600` and
`XINI1603` name the `#open` line as a secondary label when the grant comes from it.

### Diagnostics

While `overrides.file_grant` is unfinished, its own conditions have codes in the block `XINI8000`-`XINI8999`, as
XIP-0003 requires. **The numbers are provisional**: this proposal uses `XINI8130`-`XINI8139`, and the numbers are
assigned in order when the feature is built. At stabilization each condition takes the next free number of the
override block `XINI1600`-`XINI1619`.

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI8130` | lint `wide-file-grant`, warn | `#open` lets every higher file replace the {n} script definitions of this file | "name the files: `#open(app.prod)`, or grant per entry" |
| `XINI8131` | lint `restated-grant`, allow | `{modifier}` restates the file-level grant | "remove it" |

In a release that ships the feature, `#open` in a file that does not enable it is `XINI0228`, which replaces the
`XINI0221` of 0.1.0 there and names the feature.

## Versioning

- **Feature.** `overrides.file_grant` enters at preview in the release line that schedules it, with the lowest
  language version 1.1.
- **What an older file sees.** 0.1.0 reports `#open` as `XINI0221`. A release that ships the feature reports
  `XINI0228` in a file without the `#feature` line.
- **Stabilization.** The directive joins the reserved set with function of the language version of its release, 1.2
  or later. The reserved set is bound to the file's version, so a file of an older version still gets an error, with
  the help to raise the header.

## Compatibility

- `#open` is an error in every 0.1.0 file at XINI level; no file that loads today changes meaning.
- **`INI-1` is untouched.** At INI level a `#open` line is a comment.
- **Override results** of every file without the directive are unchanged; the decision table is not edited, only fed
  with the grants the directive stands for.

## Security

- **Authority.** The narrowed form only narrows: data definitions are open to every file by default, and
  `#open(app.prod)` closes them to all files but one. The wide form opens script definitions to replacement by
  higher files; replacing a script still needs `override` there and runs under the overriding file's own script
  mode, so no file gains a script mode it was not granted. The lint makes the wide form visible.
- **Secrets.** `secret` is sticky and is not a grant; an override never makes a secret path readable.
- **Limits.** None, because the grant is evaluated per definition as today.
- **Supply chain.** None, because no dependency is added.

## Conformance

- `override/file-grant/narrow`: `#open(app.prod)` admits `app.prod` and refuses another file (`XINI1603`).
- `override/file-grant/wide-data`: `#open` restates the default for data.
- `override/file-grant/wide-script`: a script definition is replaceable with `override`; without it `XINI1602`; the
  lint `XINI8130` is raised.
- `override/file-grant/entry-wins`, `override/file-grant/section-wins`, `override/file-grant/final-section`.
- `override/file-grant/local-unreached`, `override/file-grant/not-included-files`.
- `override/file-grant/twice` (`XINI0212`), `override/file-grant/conditional` (`XINI0211`).
- `header/catalogue/reserved-help-open` stays for `#xini 1`; a new case pins `XINI0228`.

## Alternatives

- **Do nothing.** Authors write the grant on every top-level header and root key. This stays correct and explicit;
  it is the default until a user asks.
- **Only the narrowed form.** Possible, and safer: `#open` without targets would stay an error. Kept as open
  question 1.
- **A default grant chosen by the host.** Rejected: who may override a file is part of the file's meaning and must
  be visible where the file is read.
- **`open [*]`** as a section form for "every section". Rejected: it looks like a path and is not one, and the root
  section's keys are not below any header.

## Prior art

- **Java** has `open module`, which opens every package of a module for deep reflection instead of naming each with
  `opens` ([JLS 7.7][jls]). XINI takes the file-wide form beside the per-element form; it keeps targets, as
  `opens p to m` has them.
- **Kotlin** classes are final by default and the all-open compiler plugin opens every class with a chosen
  annotation ([docs][allopen]). XINI takes the lesson that a wide opener is useful and needs to be visible.
- **C#** has `sealed` per class and no file-wide switch ([docs][sealed]). XINI keeps per-entry decisions as the
  default and adds the file form as an opt-in.

[jls]: https://docs.oracle.com/javase/specs/jls/se25/html/jls-7.html#jls-7.7
[allopen]: https://kotlinlang.org/docs/all-open-plugin.html
[sealed]: https://learn.microsoft.com/en-us/dotnet/csharp/language-reference/keywords/sealed

## Open questions

1. **Allow `#open` without targets?** Default: yes, with the lint `XINI8130` at warn. The alternative permits only
   `#open(...)`, the form that narrows.
2. **Does the grant reach script definitions?** Default: yes, as `open` before each would. The alternative limits the
   file-level grant to data definitions, which would make `#open` without targets a no-op.
3. **Feature name.** Default: `overrides.file_grant`.
4. **Code numbers.** Default: the provisional numbers above; a number that is taken when the feature is built moves to
   the next free number of the block.
