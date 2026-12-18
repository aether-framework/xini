# XIP-0011: Include options and aliases

| Field | Value |
|---|---|
| XIP | 0011 |
| Title | Include options and aliases |
| Project | Kanji |
| Author | Erik Pförtner |
| Status | Draft |
| Target | unscheduled |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

The words after an include path, all reserved in XINI 0.1.0, are given a meaning one by one: `as db.primary` mounts
the included file under a prefix, `scripts=deny` lets an includer lower the script mode of what it includes, and a
`*` in the last path segment includes every matching file of a directory in name order. `if` stays reserved with a
help that points to `#if`, `with` is left to the macro proposal and `sha256` to the integrity proposal.

## Motivation

An include line takes a path and nothing else. The conformance case `include/reserved-option` pins
`#include 'a.xini' as x` as `XINI1402` ("unexpected `as` after the include path; include options are reserved"), and
the include chapter reserves `as`, `with`, `scripts`, `sha256` and `if` in that position. Globs are reserved too:
`*`, `?`, `[`, `]`, `{` and `}` in a request are `XINI1401`. Three needs run into this today.

**Reusing one file at two places.** A pool definition written once cannot serve two databases. This loads today, and
the second pool is a copy:

```xini
#xini 1

[db.primary]
size = 8
timeout = 5s

[db.replica]
size = 8
timeout = 5s
```

**Including a vendor file without trusting its scripts.** The script mode belongs to the file that defines a script,
and "no includer can raise or lower the mode of a file it includes in version 1". An application that grants `allow`
for its own file and includes a third-party file runs that file's scripts too, if the file requests `allow`. The
host can cap by directory or module (`scriptsBelow`, `scriptsForModule`), but the includer, who knows the file, cannot.

**Drop-in directories.** A service that reads `conf.d/*.xini` lists every file by hand, and a new file is ignored
until someone edits the list.

## Design

### Overview

```
include-directive = ( "#include" | "#include?" ) blank+ string { blank+ include-option } { blank }
                    [ trailing-comment ] ;
include-option    = "as" blank+ path
                  | "scripts=" ( "deny" | "text" | "allow" ) ;
```

Options stand after the path in any order, each at most once (`XINI8110`). Each option and the glob form is its own
feature: `include.aliases`, `include.script_caps`, `include.globs`. The remaining reserved words keep `XINI1402`:

| Word | Decision |
|---|---|
| `as` | mount under a prefix (this proposal) |
| `scripts=` | cap the script mode (this proposal) |
| `if` | stays reserved; the help becomes "wrap the line in `#if ...` and `#endif`" |
| `with` | reserved for macro arguments (XIP-0014) |
| `sha256=` | reserved for integrity pins (XIP-0012) |

### Mounting with `as`

- **Meaning.** `#include 'pool.xini' as db.primary` merges every definition of `pool.xini`, and of every file it
  includes, with the prefix `db.primary` in front of its path. A file mounted twice under two prefixes contributes
  twice; it is parsed once.
- **Rank.** A mounted inclusion takes the place in the rank order that the include line gives it, as today. The pair
  of file and prefix is what is ranked, so two mounts of one file are two layers.
- **What the mounted file sees.** Its own paths, as if no prefix existed. In its scripts `root` names the mount
  point, `self` and `super` are unchanged, and nothing outside the mount is reachable, which is what the include rule
  already says: an included file sees nothing of its includers.
- **Modifiers and grants.** Section modifiers move with the paths: `final [server]` in a file mounted at `db` seals
  `db.server`. Grants `open(app.prod)` name files and are unchanged.
- **Named files.** A file with `#module` reached under two different mounts is `XINI8111`, because its `m::` paths
  would name two places. A named file under one mount is reached by `m::` with paths relative to its mount.
- **Prefix rules.** The prefix is a path of the header grammar; an empty or malformed prefix is `XINI1200`.

```xini
#xini 1.1
#feature preview include.aliases for 0.4
#include 'pool.xini' as db.primary
#include 'pool.xini' as db.replica

[db.replica]
size = 4
```

`db.primary.size` is 8 and `db.replica.size` is 4. For a Java reader, a mount is the same record type used for two
components: `record Db(Pool primary, Pool replica)`.

### Capping the script mode with `scripts=`

- **Meaning.** `#include 'vendor.xini' scripts=deny` caps the effective mode of `vendor.xini` and of every file it
  includes at `deny`. The effective mode of a file is the smallest of its own request, the host's ceiling and every
  cap on every include line through which the load reaches it.
- **Only lower.** A cap can never raise a mode. `scripts=allow` caps nothing and gets the lint `XINI8112`
  ("this cap lowers nothing").
- **Diamond.** A file reached through two include lines with different caps is loaded once and takes the smallest
  cap. This fails safe: a cap of one includer may lower the mode that another includer sees, never raise it.
- **Report.** An effective mode below the request is the information `XINI0241` today; it names the include line of
  the cap as a secondary label.

### Globs

- **Form.** `*` and `?` in the **last** segment of the path: `#include 'conf.d/*.xini'`. `*` matches any run of
  characters without a separator, `?` one character. `[`, `]`, `{`, `}`, and `*` or `?` in another segment, stay
  `XINI1401`.
- **Order.** Matches are included in ascending `String.compareTo` order of their names, which is the order that
  `ResourceResolver.list` of Aether Nodes guarantees, as if the include lines were written in that order. A later
  match ranks higher.
- **Which names.** Names that start with `.` are skipped. A match that is a directory is skipped.
- **None.** `#include` that matches no file is `XINI8113`; `#include?` that matches none includes nothing.
- **Limits.** At most 256 matches per line (`XINI8114` beyond); every match counts against the include budgets.
- **Sources.** A resolver that cannot list a directory, such as the class-path resolver for a jar, answers "denied";
  the line is `XINI8115` with the resolver's reason.
- **With options.** `as` and `scripts=` apply to every match.

### Saving

The store keeps the include line as written. Writes go to the file that owns the winning definition; a write into a
mounted file writes the unprefixed path into that file.

### Java API

None, because the forms are lines of a file. The load graph of `XiniLoadResult` shows the prefix and the cap on each
edge, and the origin of a value names the file and its mount.

### Command line

None, because `check` and `export` see the forms through the model. `xini export` shows mounted values at their full
paths.

### Language server

Go to definition from a mounted key opens the mounted file. Hover over a glob include lists its matches in order.
Hover over `scripts=` shows the effective mode of the included file.

### Diagnostics

While a feature is unfinished its own conditions have codes in the block `XINI8000`-`XINI8999`, as XIP-0003
requires. **The numbers are provisional**: this proposal uses `XINI8110`-`XINI8119`, and the numbers are assigned in
order when a feature is built. At stabilization each condition takes the next free number of the include block
`XINI1400`-`XINI1449`.

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI8110` | error | include option `{option}` is given twice | "remove one" |
| `XINI8111` | error | named file `{module}` is mounted at `{first}` and at `{second}` | "mount a named file at one place" |
| `XINI8112` | lint `useless-script-cap`, warn | `scripts={mode}` lowers nothing | "remove the option" |
| `XINI8113` | error | no file matches `{pattern}` | "use `#include?` if the directory may be empty" |
| `XINI8114` | error | `{pattern}` matches more than 256 files | "split the directory" |
| `XINI8115` | error | `{pattern}` cannot be listed: {reason} | "include the files by name" |

## Versioning

- **Features.** `include.aliases`, `include.script_caps` and `include.globs` enter at preview in the release line
  that schedules them, each with the lowest language version 1.1.
- **What an older file sees.** 0.1.0 reports `as` and `scripts` as `XINI1402` and a glob as `XINI1401`. A release
  that ships a feature reports `XINI0228` for its form in a file without the `#feature` line; the recognition reads
  the word after the path, or the glob characters of the path, which the stable rules already reject.
- **Stabilization.** A stable form joins the language version of its release, 1.2 or later.

## Compatibility

- Every form is an error in every 0.1.0 file at XINI level; no file that loads today changes meaning.
- **`INI-1` is untouched.** At INI level an `#include` line is a comment, with or without options.
- **The include rule "an includer cannot lower a mode"** is relaxed for files that use `scripts=`; files without it
  keep today's modes exactly.
- **API.** No signature changes.

## Security

- **Authority.** `scripts=` only lowers. Mounting moves paths, not authority: scripts of a mounted file still run
  under that file's effective mode. Globs read only through the resolvers and roots the host chose, with the jail and
  the path rules of includes.
- **Secrets.** Secrecy is sticky on the mounted path. A mount never makes a secret path reachable by another name:
  the mounted file's paths exist only under the prefix.
- **Limits.** Glob matches are capped at 256 per line and count against the include depth, file count and size
  budgets; listing uses the resolver's own listing limit.
- **Supply chain.** A glob includes every file a directory holds, so a file dropped into it is configuration. This is
  the purpose of a drop-in directory; the host decides the roots, and `scripts=deny` on the glob line keeps dropped
  files from running scripts.

## Conformance

- `include/aliases/mount`, `include/aliases/twice`, `include/aliases/root-is-mount`, `include/aliases/final-section`,
  `include/aliases/named-twice` (`XINI8111`), `include/aliases/empty-prefix` (`XINI1200`).
- `include/caps/deny`, `include/caps/diamond-smallest`, `include/caps/useless` (`XINI8112`),
  `include/caps/report` (`XINI0241` with the cap's line).
- `include/globs/order`, `include/globs/dot-files`, `include/globs/none` (`XINI8113`), `include/globs/optional-none`,
  `include/globs/limit` (`XINI8114`), `include/globs/classpath` (`XINI8115`), `include/globs/other-segment`
  (`XINI1401`).
- `include/reserved-option` stays for `#xini 1`; new cases pin `XINI0228`, the help of `if` and the `XINI1402` of
  `with` and `sha256=`.

## Alternatives

- **Do nothing.** Copies, host-side caps and hand-written include lists remain.
- **`if` on the include line.** Rejected: `#if` groups already make an include conditional, and two forms for one
  thing are a source of disagreement.
- **Caps that may also raise a mode.** Rejected: no file may raise another file's mode; that is a hard rule of script
  authority.
- **Globs in every segment and `**`.** Rejected: recursive includes make the rank order hard to read and the budget
  hard to predict.
- **Mounts that let the mounted file see its includer.** Rejected: an included file sees nothing of its includers, and
  that keeps each file checkable alone.

## Prior art

- **Kotlin** renames an import with `import a.B as C` ([docs][kotlin]); **Sass** loads a module under a namespace with
  `@use "x" as y` ([docs][sass]). XINI takes `as`, and gives it the meaning of a mount point, because XINI files
  define paths rather than names.
- **Terraform** places a module's resources under `module.<name>`, and one module source can be called twice
  ([docs][tf]). XINI takes the "one file, several mounts" model.
- **nginx** `include` accepts masks and includes the matches ([docs][nginx]); **systemd** reads drop-in files of a
  `.d` directory in lexicographic order ([systemd.unit][systemd]). XINI takes the sorted drop-in order.

[kotlin]: https://kotlinlang.org/docs/packages.html#imports
[sass]: https://sass-lang.com/documentation/at-rules/use/
[tf]: https://developer.hashicorp.com/terraform/language/modules/syntax
[nginx]: https://nginx.org/en/docs/ngx_core_module.html#include
[systemd]: https://www.freedesktop.org/software/systemd/man/latest/systemd.unit.html

## Open questions

1. **`root` inside a mounted file.** Default: the mount point, so that a file means the same wherever it is mounted.
   The alternative keeps `root` as the true root, which would let a mounted file read outside its mount.
2. **Diamond caps.** Default: the smallest cap over all include lines that reach the file. The alternative loads the
   file once per distinct cap, as mounts do.
3. **Glob order.** Default: `String.compareTo` of the names, the order the framework's listing guarantees. A natural
   number order (`2` before `10`) would read better but differs between systems.
4. **One XIP or three.** Default: one proposal with three features; each can be scheduled alone.
5. **Code numbers.** Default: the provisional numbers above; a number that is taken when the feature is built moves to
   the next free number of the block.
