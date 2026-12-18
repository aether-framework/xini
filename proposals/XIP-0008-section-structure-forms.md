# XIP-0008: Section structure forms

| Field | Value |
|---|---|
| XIP | 0008 |
| Title | Section structure forms |
| Project | Kanji |
| Author | Erik Pförtner |
| Status | Draft |
| Target | unscheduled |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

Three section header forms that XINI 0.1.0 reserves get a meaning: relative headers `[.sub]`, arrays of sections
`[[servers]]` and a block after a header `[a] { ... }`. Each is a separate preview feature, each is sugar over the one
path namespace that sections already form, and each saves back as written. At INI level all three stay ordinary
`INI-1` text.

## Motivation

A XINI file describes a tree with absolute headers only. A deep tree repeats its prefix on every header, and a
collection of similar sections needs names that the author invents. This file loads in 0.1.0:

```xini
#xini 1

[cluster.region_eu.pool]
size = 4
[cluster.region_eu.pool.tls]
enabled = true
[cluster.region_eu.pool.limits]
max_idle = 30s

[upstreams.a]
host = "10.0.0.1"
port = 8080
[upstreams.b]
host = "10.0.0.2"
port = 8080
```

- **Repeated prefixes.** `cluster.region_eu.pool` is written three times. Renaming `region_eu` means editing every
  header, and a missed one silently creates a second section.
- **Invented names.** `upstreams.a` and `upstreams.b` exist only to make paths unique. A Java host binds them with a
  `Map<String, Upstream>` record component, because a record component of type `List<R>` has no sections to bind.
- **No visible nesting.** Readers coming from HCL, nginx or HOCON expect a nested block; XINI shows the tree only
  through dots.

0.1.0 already reserves all three spellings so that they can gain a meaning without changing a valid file. The
conformance group `core/reserved` pins them: `[.sub]` is `XINI1210` ("relative sections are reserved; write the full
path"), `[[servers]]` is `XINI1211` ("arrays of sections are reserved; use named sub-sections") and `[a] {` is
`XINI1212` ("section blocks are reserved"). A header that is one of these forms opens no section, and the entries
below it define nothing.

## Design

### Overview

Each form is translated into ordinary absolute paths when the model reads the file. After that step nothing in the
model, the override rules, the script language or the Java API knows that a form was used: a key defined below
`[.tls]` is the same path as one below the absolute header. The forms only change how a file spells paths, with
one exception, the array rule of "Arrays of sections" below, which states how an array merges across layers.

The three forms are three features, because each is independent and one may be wanted long before the others:

| Form | Feature |
|---|---|
| `[.sub]` | `syntax.relative_sections` |
| `[[name]]` | `syntax.section_arrays` |
| `[a] {` ... `}` | `syntax.section_blocks` |

### Relative headers

```
section-line   = { modifier } "[" { ws } ( path | relative-path ) { ws } "]" { ws } [ comment ] eol ;
relative-path  = "." { ws } path ;
```

- **Base.** A relative header names a path below its **base**: the path of the nearest absolute header above it in
  the text of the same file. `[.tls]` below `[cluster.region_eu.pool]` is `[cluster.region_eu.pool.tls]`. A relative
  header is never a base itself, so `[.tls]` followed by `[.limits]` gives two siblings, not a chain.
- **Text order, not activity.** The base is found in the text, whether or not the absolute header lies in an active
  branch of `#if`. A relative header therefore means the same path whatever the symbols are, and an editor can show
  the full path without evaluating conditions.
- **No base.** A relative header before the first absolute header of the file has no base. It is the error
  `XINI8080`, and the header opens no section, as a reserved form does today. The root section is never a base,
  because `[]` is not a header (`XINI1200`).
- **Modifiers.** Modifiers before a relative header apply to its full path, as for an absolute header.
- **Several dots.** `[..x]` is not a parent reference. It stays `XINI1200` (empty segment).

```xini
#xini 1.1
#feature preview syntax.relative_sections for 0.4

[cluster.region_eu.pool]
size = 4
[.tls]
enabled = true
[.limits]
max_idle = 30s
```

defines `cluster.region_eu.pool.size`, `cluster.region_eu.pool.tls.enabled` and
`cluster.region_eu.pool.limits.max_idle`. The release line `0.4` in the examples stands for whichever line
schedules the feature.

### Arrays of sections

```
array-header = { modifier } "[[" { ws } path { ws } "]]" { ws } [ comment ] eol ;
```

- **Elements are numbered sections.** The *n*-th `[[name]]` header of a file for one path opens the section
  `name.<n-1>`. The segment is the decimal index without leading zeros, `0`, `1`, `2`: a segment that 0.1.0 already
  allows (`[1.2]` is a valid header). The entries below the header, and relative headers below it, belong to that
  element. An element is therefore a section with typed keys, modifiers, sub-sections and scripts, not a map value.
- **One array per file and path.** In one file, a path is either an array or written with ordinary headers. A file
  that writes `[[upstreams]]` and also `[upstreams]`, `[upstreams.0]` or a key below `upstreams` from another header
  is the error `XINI8081` at the second form, with the first as a secondary label.
- **Across layers the array is one unit.** When a file writes an array, the elements of every lower layer below the
  same path are removed before its elements are added. This is the rule lists already follow: a higher layer replaces
  the whole value of a path, and lists are never merged element by element. The removal is an override of each
  removed path and needs what the override rules require of it: a removed `final` path is `XINI1600`, a path below a
  `final [section]` of a lower file is `XINI1604`. A higher file that writes `[upstreams.1]` with ordinary headers
  overrides keys of element 1 one by one, as for every other path.
- **Limit.** The index segment counts towards the existing limits on path depth and file size; no new limit is
  added.

```xini
#xini 1.1
#feature preview syntax.section_arrays for 0.4

[[upstreams]]
host = "10.0.0.1"
port = 8080

[[upstreams]]
host = "10.0.0.2"
port = 8081
```

defines `upstreams.0.host`, `upstreams.0.port`, `upstreams.1.host` and `upstreams.1.port`.

For a Java reader: the array plays the part of `List<Upstream>` where `Upstream` is a record. Each element is a
section, as a nested record component binds a sub-section today.

### Section blocks

```
block-header = section-line-without-eol { ws } "{" { ws } [ comment ] eol ;
block-end    = { ws } "}" { ws } [ comment ] eol ;
```

- **Meaning.** `[a] {` opens the section `a` as a header does, and the entries up to the matching `}` belong to it.
  Inside a block, an absolute header is the error `XINI8082`: a block holds entries, relative headers and nested
  blocks only. A relative header inside a block takes the block's path as its base.
- **After the block.** When the matching `}` closes a block, the current section is the one that was current before
  its header: the enclosing block's section, or, for an outermost block, the section of the nearest header above it
  outside every block, or the root section. An entry after an outermost block therefore belongs where it would have
  belonged without the block.
- **Nesting.** `[.tls] {` inside `[server] {` opens `server.tls`. Blocks nest to the existing depth limit of paths.
- **Unclosed.** A block without its `}` is `XINI8083` at the `{`; the block runs to the end of the file. A `}` line
  outside every block is `XINI8084`.
- **Conditional groups.** A block opens and closes in the same conditional branch, as a `#region` does; otherwise it
  is `XINI8085`.
- **Arrays.** `[[upstreams]] {` opens one element as a block.

```xini
#xini 1.1
#feature preview syntax.section_blocks for 0.4
#feature preview syntax.relative_sections for 0.4

[server] {
    port = 8080
    [.tls] {
        enabled = true
    }
}
```

### Saving

The store keeps every form as written; the lossless save of an unchanged file is byte for byte, as today. A new key
is written into the section where it belongs, which may be the body of a relative header, an array element or a
block, with the indentation of its neighbours. A new section that the API creates is written as an absolute header at
the end of the file. Removing the last key of an array element keeps the empty `[[name]]` header, so that the indices
of the later elements stay. `xini format` keeps the forms and indents a block's body by four blanks.

### Java API

- `XiniSection.bind` gains one component rule: a record component of type `List<R>`, where `R` is a record, binds the
  child sections whose names are `0`, `1`, ... without a gap, in index order. A gap or another child name is
  `XINI5050`, the existing binding error, with the reason "a list of records binds sections `0` to `n-1`". The rule
  applies to every section with such children, whatever spelled them.
- No other change: `section("upstreams").sections()` already lists the elements.

### Command line

None, because the forms are syntax of the file and `xini check`, `format` and `export` handle them through the model.

### Language server

The hover over a relative header shows its full path, and the document outline shows the full paths. An array
header shows its index in an inlay where inlay hints exist. Folding covers a block from its `{` to its `}`.

### Diagnostics

While a feature is unfinished its own conditions have codes in the block `XINI8000`-`XINI8999`, as XIP-0003
requires. **The numbers are provisional**: this proposal uses `XINI8080`-`XINI8089`, and the numbers are assigned in
order when a feature is built. At stabilization each condition takes the next free number of the block
`XINI1200`-`XINI1299` (sections and paths).

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI8080` | error | relative section `{header}` has no base | "a relative header follows an absolute header such as `[server]`" |
| `XINI8081` | error | `{path}` is an array of sections in this file and cannot also be written as a section | "write every element as `[[{path}]]`" |
| `XINI8082` | error | an absolute header cannot stand inside a section block | "write `[.{rest}]`, or close the block first" |
| `XINI8083` | error | section block is not closed | "add `}` on its own line" |
| `XINI8084` | error | `}` closes no section block | "remove the line" |
| `XINI8085` | error | a section block crosses a conditional branch | "open and close the block in the same branch" |

## Versioning

- **Features.** `syntax.relative_sections`, `syntax.section_arrays` and `syntax.section_blocks` enter at preview in
  the release line that schedules them, each with the lowest language version 1.1. A file enables each with its own
  `#feature preview` line, and the host grants it with `XiniLoader.Builder.preview(name)` or `previewAll()`.
- **What an older file sees.** In 0.1.0 every form is `XINI1210`, `XINI1211` or `XINI1212`. In the release that
  ships a feature, a form in a file that does not enable it is `XINI0228` naming the feature. The recognition is the
  one that raises the reserved codes today: it looks at the first tokens of the header only.
- **Stabilization.** A stable form joins the language version of its release, 1.2 or later, and its codes move to
  the section block.

## Compatibility

- Every form is an error in 0.1.0 at XINI level, so no file that loads today contains one; no loaded file changes
  meaning.
- **`INI-1` is untouched.** At INI level `[.sub]`, `[[servers]]` and `[a] {` keep the meaning the `INI-1` table gives
  them; nothing in this proposal applies at INI level.
- **Indices are ordinary segments.** `upstreams.0` is a path that a 0.1.0 file can already write. A file that
  includes a file with an array sees ordinary paths and needs no feature.
- **Binding.** The new `List<R>` rule applies only to a component type that fails to bind today, so no working
  binding changes.

## Security

- **Authority.** None is added: the forms spell paths and run nothing.
- **Secrets.** Modifiers apply to the full path, so `secret [.db]` is as secret as `secret [app.db]`. Removing lower
  elements of an array removes no secrecy: secrecy of a path is sticky and only grows, as for every override.
- **Limits.** Indices and blocks count against the existing limits on path depth and file size. The block matcher is
  linear in the lines of the file.
- **Supply chain.** None, because no dependency is added.

## Conformance

- `sections/relative/basic`: `[.tls]` below `[a.b]` defines `a.b.tls.k`.
- `sections/relative/siblings`: two relative headers after one absolute header are siblings.
- `sections/relative/no-base`: a relative header before every absolute header is `XINI8080`.
- `sections/relative/conditional-base`: the base is found in the text, also in an inactive branch.
- `sections/arrays/numbering`: three `[[s]]` headers give `s.0`, `s.1`, `s.2`.
- `sections/arrays/mixed`: `[[s]]` and `[s.0]` in one file are `XINI8081`.
- `sections/arrays/replace-lower`: a higher file's array removes all lower elements.
- `sections/arrays/final-lower`: removing a `final` lower element is `XINI1600`.
- `sections/blocks/nested`, `sections/blocks/after-block`, `sections/blocks/unclosed`, `sections/blocks/stray-close`,
  `sections/blocks/absolute-inside`, `sections/blocks/crosses-branch`.
- `sections/*/feature-off`: each form without the `#feature` line is `XINI0228`.
- `ini-1`: the existing cases of the three spellings at INI level stay as they are.
- `save/sections/*`: each form round-trips byte for byte; a new key lands inside the right element or block.

## Alternatives

- **Do nothing.** The reserved errors stay. Absolute headers remain correct and complete; the cost is repetition and
  invented names. This is the default until a user asks.
- **Relative to the previous header, chained.** `[.a]` then `[.b]` would give `a.b`. Rejected: moving one header
  changes the meaning of every later one.
- **Arrays as a list value of maps.** `[[s]]` could build a `List<Map<string, V>>`. Rejected: maps hold one value
  type, have no modifiers and are not addressed by path, so an element could hold neither a `host` string beside a
  `port` integer nor a `secret` key.
- **Arrays merged element by element across layers.** Rejected: lists are replaced whole, and an element merge would
  make index 1 of a lower file silently combine with index 1 of a higher one.
- **Indentation instead of braces.** Rejected: XINI is not indentation-sensitive anywhere, and the formatter would
  change meaning.

## Prior art

- **TOML 1.0** has arrays of tables, `[[products]]`, each header appending a table to an array
  ([spec][toml-aot]). XINI takes the spelling and the "each header is one element" rule; it avoids TOML's
  restriction that later dotted keys may not extend an element, because XINI elements are plain paths.
- **git config** writes sections with subsections, `[remote "origin"]` ([docs][git]). It shows the demand for
  prefixes without repetition; XINI keeps its own quoted form.
- **HCL** nests blocks with braces, `server { tls { ... } }` ([spec][hcl]). XINI takes visible nesting and keeps the
  header as the block's head, so that a block reads as a section.
- **HOCON** merges objects across files and replaces arrays ([spec][hocon]). XINI takes "arrays are replaced whole".

[toml-aot]: https://toml.io/en/v1.0.0#array-of-tables
[git]: https://git-scm.com/docs/git-config#_syntax
[hcl]: https://github.com/hashicorp/hcl/blob/main/hclsyntax/spec.md
[hocon]: https://github.com/lightbend/config/blob/main/HOCON.md#array-and-object-concatenation

## Open questions

1. **Base in inactive branches.** Default: the base is the nearest absolute header in the text, active or not, so
   that the meaning does not depend on symbols. The alternative is the nearest active header.
2. **Array index spelling.** Default: decimal indices `0`, `1`, ... as segments. A one-based numbering would match
   human counting but not Java lists.
3. **Should an array header accept modifiers per element?** Default: yes, as every header does; `secret [[keys]]`
   makes that element secret only. A modifier for the whole array is written once on `[keys]` in a lower file or on
   each element.
4. **One XIP or three.** Default: one proposal with three features, because the forms share the header grammar and
   the save rules. If one is scheduled far earlier, it can be split out without changing its design.
5. **Code numbers.** Default: the provisional numbers above; a number that is taken when the feature is built moves
   to the next free number of the block.
