# XIP-0005: Documentation comments

| Field | Value |
|---|---|
| XIP | 0005 |
| Title | Documentation comments |
| Project | Bonsai |
| Author | Erik Pförtner |
| Status | Accepted |
| Target | 0.2.0 |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

XINI gains documentation comments: `///` lines document the declaration that follows them and `//!` lines in the
header document the file, at the data level as in script code, in Markdown with a few checked tags, links to other
declarations and examples that must load. The language server shows them, `xini doc` turns a module or a library into
a static HTML site, the Java API returns them, and the standard library is documented this way. They are part of
language version 1.1, change no value of any file, and at the data level give meaning only to lines that are
errors at version 1.0.

## Motivation

A `.xini` file can explain itself only in plain comments, and no tool reads them. Probed on the current build:

```xini
#xini 1
#module acme.net
; Network helpers shared by the services.

; A data rate.
pub unit Rate {
    ; bits per second
    bps = 1,
}

[server]
; plain comment, value hunter22
secret token = "hunter22"
```

The file loads without a diagnostic. Hover on `token` shows its type, `***` as its value, its modifiers and where it
is defined; the comment above it, with the secret's value in it, is shown nowhere and checked by nothing. `XiniEntry`,
`XiniSection` and `XiniFile` have no method that returns a description. A host that builds a settings screen from a
loaded configuration has no text to show beside a field, and a user who hovers over `Rate` in another file sees the
name only.

The script language has had a documentation comment since 0.1.0, and nothing reads it either:

```xini
#xini 1
#scripts allow

script {
    //! inner doc
    /// Returns twice `x`.
    ///
    /// See [Ticks].
    pub fn twice(x: int) -> int {
        /// inside a body
        x * 2
    }
}

[a]
n = ${ twice(2) }
```

With scripts allowed, this file loads with the one warning `XINI2812` (`pub` without `#module`), and `a.n` reads as
`4`. The link `[Ticks]` names nothing, the `///` inside the body documents nothing, and both pass in silence. The
script chapter promises that `///` is "shown by the language server"; it is not.

At the data level there is no documentation form at all. `/// Port` before a key is an error today (with
`XINI0023` for the rest of the line):

```
error[XINI0029]: invalid character `/` in a name; quote the segment
  ╭▸ c.xini:5:1
  │
5 │ /// Port
  │ ━━━
  │
  │ = help: comments outside scripts start with `#` or `;`
  ╰╴
```

XIP-0001 depends on documentation. It declares every built-in function in the prelude with `///` text - what it
does, the traps it raises, its cost and an example - so that "go to definition" on `find(...)` lands on a
declaration that explains itself, and it says that the documentation site is generated from that text. Without a
specified structure, those comments are prose that no tool can check: an example can stop loading, a code named as a
trap can be renumbered, and nothing notices.

Real documentation is what every high-level language has: Javadoc, rustdoc, KDoc, Python docstrings, Go doc, and in
configuration languages Pkl's doc comments and Pkldoc. XINI is for configuration that many people read and few
write; the reader most needs to know what a key means, which values it takes and what its units are.

## Design

### Overview

- **Two line forms, one for the whole language.** `///` documents the declaration on the next line; `//!` documents
  the file and stands in its header. Script code has used `///` since 0.1.0; the data level gains both forms at
  version 1.1. At the data level a file at version 1.0 that holds such a line does not load, so no valid file
  changes its meaning.
- **Every declaration can be documented.** Keys, sections, quantity types and their units, data enums and their
  variants, restricted types and their facets, entry-form functions and checks, script items, methods, fields and
  variants, declared attributes, symbols, and the file or module. The intrinsics of the prelude are script items
  and are documented the same way.
- **Markdown with tags.** A doc comment is CommonMark with pipe tables. Its first paragraph is the summary. Six block
  tags - `@param`, `@return`, `@trap`, `@see`, `@since`, `@author` - state what the declaration cannot. What the
  declaration states - type, unit, default value, modifiers, deprecation, stage, signature - is never written in the
  doc: tools read it from the declaration and show it beside the text.
- **Links and examples are checked.** `[Ticks]`, `[xini.units::Ratio]` and `[server.port]` are links resolved by the
  rules of the language. A fenced `xini` block is an example: a complete file that must load. Both are checked by the
  documentation check of `xini check`, `xini doc` and the language server.
- **Documentation never changes a load.** A doc comment changes no value, no type, no include and no script mode.
  A host load reports only where a data-level doc comment stands wrongly, a syntax error as before; it never resolves
  a link, never loads an example and never runs anything for documentation, unless the host asks for the check.
- **Secrets stay masked.** No tool ever writes a value into documentation, the default of a `secret` key shows as
  `***`, and a doc text that contains the value of a `secret` key is an error of the documentation check and is
  hidden in every view.

This document says **doc comment** for a run of `///` lines, **file doc** for the `//!` lines of a file, **target**
for the declaration a doc comment documents, and **documentation check** for the checks of links, tags, examples,
secrets and missing docs.

### Syntax

```
doc-line       = { ws } "///" [ doc-first { any character except a line terminator } ] eol ;
inner-doc-line = { ws } "//!" { any character except a line terminator } eol ;
doc-first      = any character except "/" and a line terminator ;
```

`ws` and `eol` are the productions of the language chapters. The **text** of a line is what follows the marker,
without one leading blank (space or tab) when there is one. The text of a doc comment is the texts of its lines,
joined with U+000A. A line `///` alone is an empty line of the text.

- **Exactly three slashes.** `////` and longer runs are no doc line. In script code they stay ordinary comments, as
  in 0.1.0. At the data level they stay `XINI0029`, as `//` does: the data level gains these two forms and no
  `//` comment.
- **Full lines only.** A doc line holds nothing but blanks before the marker and its text. After a value on the same
  line, `///` keeps its 0.1.0 meaning: `b = 8080 /// note` has the text value `8080 /// note`, and `port: u16 =
  8080 /// note` is the type error it is today. XINI has no trailing doc comment.
- **Where the data level recognises them.** At XINI level, from version 1.1, in key position (in the header, before
  and between keys and section headers, before declarations) and inside the body of a `unit`, `enum` or `type`
  declaration. Inside a multi-line list or map value a doc line is `XINI0100` (see Placement). Inside a string or a
  text block it is text. Inside script code the script lexer reads `///` as in 0.1.0 and `//!` as an ordinary comment.
- **The lexer.** At version 1.1 and later the XINI-level lexer produces the trivia kinds `DOC_LINE` and
  `INNER_DOC_LINE` for these lines. At version 1.0 it produces what it produces in 0.1.0. The script lexer's
  `DOC_COMMENT` is unchanged.
- **Characters.** The text is source text: control characters are `XINI0011` and bidirectional controls `XINI0013`, as
  in every comment.

### Targets

| Target | Form | Where the doc lines stand |
|---|---|---|
| a key definition: entry, typed declaration, computed key | `///` | before the entry line |
| a section | `///` | before the section header |
| an entry-form `fn` or `mut fn`, a `check` | `///` | before its first line |
| a `unit` declaration (a quantity type), an `enum`, a `type`, an `attribute` declaration | `///` | before its head |
| one unit, one variant, one facet | `///` | inside the body, on the lines before it |
| a symbol | `///` | before its `#define` line, in the header |
| a `fn`, `struct`, `enum`, `const`, `type` or `extern` item of a `script { }` block | `///` | before the item |
| a method, an associated function or constant of an `impl` block, a field of a `struct`, a variant of a script `enum` | `///` | before it |
| the file, and with it the module that `#module` names | `//!` | in the header |

The prelude and the capability modules of XIP-0001 are files of script items; their intrinsics are documented by
`///` lines like any item, and their files by `//!` lines. Of a library module with several parts, the file doc of
`module.xini` documents the module, and the file doc of another part introduces the declarations of that part.

```xini
#xini 1.1
#module acme.net
//! Network settings shared by the services of Acme.
//!
//! Include it with `#include 'acme:net.xini'` and override [server.port] per service.

/// A data rate.
pub unit Rate {
    /// One bit per second, the base unit.
    bps = 1,
    /// 1000 bits per second.
    kbps = 1000bps,
}

/// How much a service logs.
pub enum Verbosity {
    /// Errors only.
    Quiet,
    /// Errors, warnings and requests.
    Normal,
}

/// The public listener.
[server]
/// Port the service listens on.
///
/// Ports below 1024 need privileges on most systems.
///
/// ```xini
/// #xini 1.1
/// #include 'net.xini'
///
/// [server]
/// port = 8443
/// ```
port: u16 = 8080
/// Upper bound of the outgoing rate.
limit: Rate = 10kbps
/// How much the listener logs.
verbosity: Verbosity = Normal
```

The host registers the prefix `acme` for the module files, as XIP-0001 describes.

### Placement

A doc comment documents the declaration that starts on the next line. Plain comment lines and attribute lines
(XIP-0004) may stand between them, and doc lines may stand between attribute lines; a blank line may not. All doc
lines of the leading block of a declaration - the run of comment, doc and attribute lines directly above it - form
its doc comment, in the order written.

- **At the data level a doc comment that documents nothing is an error,** `XINI0100`, with a help per case: a blank
  line before the declaration ("remove the blank line between the doc comment and its declaration"); a directive
  other than `#define` after it ("a directive takes no doc comment"); the end of the file or of a body; a line inside
  a multi-line list or map value ("an element of a value takes no doc comment; document the key that holds it"); a
  `///` before `#module` or another header line ("document the file with `//!`"). Each such line is an error at
  version 1.0 as well, so no file that loads in 0.1.0 meets this code (a bare `///` line in a list is read by the
  parser and rejected by the load with `XINI1011`).
- **One member per line.** A unit, a variant or a facet that has a doc comment stands alone on the line after it,
  with its trailing comma. A second member on that line is `XINI0102` with the help "put `{name}` on its own line
  after the doc comment". A doc comment never applies to one of several names without saying which.
- **The file doc stands in the header,** the leading run of blank, comment, directive, inner attribute and `//!` lines
  that XIP-0003 calls the header; a `//!` line does not end that run. Several runs of `//!` lines in one header form
  one file doc, in order. A `//!` line after the header is `XINI0101` with the help "move the `//!` lines above the
  first section or declaration". The documentation of the file stands before every other documentation: a `//!` line
  behind a `///` line, whatever stands between them, is `XINI0101` as well, with the help "move the `//!` lines to the
  top of the file, before any `///` line", and the `///` line still documents its declaration. What a file is does not
  depend on a condition, so a `//!` line inside `#if` to `#endif` is `XINI0101` with the help "move the `//!` lines
  out of the condition to the top of the file"; in an inactive branch it is the warning `XINI1716`. Only a `//!`
  line before the first declaration, outside every condition and ahead of every `///` line is a file doc, so the
  editor never has to place a new first key between two parts of a file doc.
- **In script code** `///` before a statement, inside an expression, before an `impl` block, a `use` item or the end
  of a block, and `//!` anywhere in script code, are valid comments at version 1.0. From version 1.1 they are the
  lint `XINI0103` (`dangling-doc-comment`, warning), with the help "`///` documents an item, a method, a field or a
  variant" or "file documentation is written `//!` in the header". They never become errors.
- **Conditional groups.** A doc comment inside `#if` to `#endif` documents its declaration in the same branch. In an
  inactive branch every diagnostic of a doc comment is the warning `XINI1716`, as for every line there.
- **Indentation** is free. The formatter indents doc lines like their target.
- **INI level** has no doc comments. At INI level a `///` or `//!` line is a key without a value, as `INI-1`
  specifies; nothing in this proposal changes that.

### Structure of a doc comment

#### Markdown

The text is CommonMark 0.31.2 with GitHub pipe tables, with three restrictions that keep generated pages safe:

- **Raw HTML is text.** An HTML block or inline HTML is shown as the characters written.
- **Images are not loaded.** `![alt](url)` is shown as its alt text.
- **Link destinations** are an absolute URL with the scheme `https`, `http` or `mailto`, or a doc target (see Links).
  Any other destination - a relative path, `javascript:`, `file:` - is `XINI0120` and is shown as text.

The summary is the first paragraph of the description; it is empty when the description begins with anything else.
Tools show the summary in lists, completion and search, and the whole text in hover and on the page.

#### Tags

A **tag line** starts, after optional blanks, with `@` and a tag name, outside a fenced code block. The description
ends at the first tag line. Every later line belongs to the tag above it, blank lines included, until the next tag
line. Tags may come in any order.

| Tag | Form | Applies to | Checked |
|---|---|---|---|
| `@param` | `@param name text` | an entry-form `fn`, a script `fn`, a method, an associated function, an `extern fn`, an `attribute` declaration | `name` is a parameter of the target, given once |
| `@return` | `@return text` | a function or method with a return type | the target has a return type; given once |
| `@trap` | `@trap XINInnnn text` | a function, a method, a computed key, a check | the code is a code of XINI; one tag per code |
| `@see` | `@see target-or-URL [text]` | every target | the target resolves as a link |
| `@since` | `@since text` | every target, except in the standard library | at most 64 Unicode scalar values; given once |
| `@author` | `@author name` or `@author name <URL>` | every target | the name is not empty; the URL is an `https` or `http` URL; one tag per person |

- An unknown tag is `XINI0123` (`unknown-doc-tag`), with "did you mean" when one is close (`@returns`, `@params`).
- A tag that breaks its rule in the last column is `XINI0124` (`invalid-doc-tag`). A fenced code block inside the
  text of a tag is `XINI0124` as well, with the help "an example stands in the description, before the first tag".
- `@param` is not required for every parameter, as in Rust and Pkl; a missing parameter is not reported.
- In the standard library `@since` is not written: the stage attributes of XIP-0004 and the member table give the
  version and the stage of every member, and a build test fails on the tag there.
- `@author` gives credit to a person. The name is free text in any script, and each person has a tag of their own,
  shown in the order written. Who changes a file or a declaration may add their name; a change never replaces or
  removes the name of another person.
- In the standard library the text of an `@author` ends at an empty line or a fenced code block. What follows is no
  part of the name, and the library check reports it. Two tags naming one person, whatever the form of the letters,
  are reported once as a duplicate. A line that starts with `@` and a name that is no tag, such as `@Author`, is
  reported with the closest tag.
- A declaration without `@author` says nothing about its author, and no view fills the gap from the file doc.
- A name and its URL are public text: every view of the documentation shows them, and they go wherever the file goes.
  Name a person only with their consent.

#### What the declaration says

Some facts belong to the declaration, and the doc does not repeat them. Tools read them and show them with the text:

| Fact | Read from |
|---|---|
| signature | the head of a function, method, `attribute` declaration or `extern` item, as written |
| type and unit | the type annotation; for a quantity type its base unit, for a unit its factor and its count in base units |
| default | the value of the lowest definition of the key as written; `***` for a `secret` key; "computed by a script" for a computed key |
| modifiers | `required`, `read-only`, `secret`, `volatile` and the other modifiers in effect |
| deprecation | the modifier `deprecated("m")` and the attribute `#[deprecated(...)]` of XIP-0004, with `note`, `replacement` and `since` |
| stage and version | in the standard library, the stage attributes and the member table of XIP-0003 and XIP-0004 |
| members | the units of a quantity type, the variants of an enum, the base and facets of a restricted type, the fields of a struct |

So there is no `@type`, `@unit`, `@default`, `@deprecated` or `@example` tag. Each is `XINI0123` with a help that
says where the fact lives: "the type annotation states it", "the default is the value of the key", "deprecate with
`deprecated(\"...\")` or `#[deprecated(...)]`", "write an example as a fenced `xini` block". Deprecation in a comment
would be a deprecation that no checker sees; Kotlin refuses `@deprecated` in KDoc for the same reason.

The stage of a standard-library member and the annotation `@FeatureStage` of XIP-0003 come from one model: the
generated page of a preview member shows "Preview: `units.nautical`, since 0.3", the same feature, stage and release
line that `@FeatureStage(feature = "units.nautical", stage = Stage.PREVIEW, since = "0.3")` carries on the Java side.
A deprecated member shows the note, the replacement and the release line of its deprecation.

#### Links

A link to a declaration is written like a Markdown reference link whose label is a **doc target**: `[Ticks]`,
`` [`Ticks`] ``, `[the tick type][Ticks]`, `[Ticks][]` or `[text](Ticks)`. A link reference definition in the
text (`[x]: https://...`) wins over a doc target of the same label, as CommonMark specifies.

```
doc-target  = [ target-kind "@" ] target-name [ "()" ] ;
target-kind = "key" | "section" | "type" | "unit" | "variant" | "facet" | "fn" | "method" | "field" | "const"
            | "attribute" | "symbol" | "module" ;
target-name = module-name "::" member-path | member-path | key-path ;
member-path = identifier { "::" identifier } ;
```

`module-name`, `identifier` and `key-path` (a section path, quoted segments included) are the productions of the
language chapters.

- **Recognition.** A label is a link only when it matches `doc-target`, optionally inside one pair of backticks. Any
  other bracketed text is text without a diagnostic: `[0, 1]` and `[a b]` are prose.
- **Resolution** follows the name rules of the language, from the file of the doc comment:
  - `module::Member` and `module::Member::part` name a `pub` member of a module in the load, `xini.units::Ratio`
    included; `module::Type::unit`, `::Variant`, `::facet` and `::field` name a part of it.
  - A `member-path` without a module names a declaration of the same file or of the prelude: `Ticks`, `Length::km`,
    `LogLevel::INFO`, `max()`, `List::find` (a method of the prelude's `impl` block for `List`), `List` and `int` (types
    of the prelude), a symbol `FAST`, a declared attribute `audited`. A declaration of the file comes before one of the
    prelude, by the rank of names of XIP-0001, and is no ambiguity. `xini.prelude::List` always names the built-in.
  - A `key-path` such as `server.port` names a key or a section of the load by its absolute path.
  - A `module-name` alone names a module of the load; `module@` selects that reading.
- **Ambiguity.** When a target names declarations of more than one kind - a type and a root-level key `Ticks`, a
  module `app.db` and a section `[app.db]` - the link is `XINI0121` (`ambiguous-doc-link`) with the help
  "write `{kind}@{target}`", and it links to nothing. `()` selects functions and methods.
- **Broken links.** A target that names nothing is `XINI0120` (`broken-doc-link`), with "did you mean" when a name is
  close. A `pub` member's doc that links to a member another file cannot see is `XINI0122` (`private-doc-link`):
  the reader of the generated page cannot follow it.
- **What a link shows.** The language server turns a resolved link into a link to its target's declaration; the
  generator into a link to the target's anchor. The text shown is the label without its `kind@` prefix.

#### Examples

A fenced code block in the description whose info string is `xini`, `xini` followed by options, or empty is an
**example**. Any other info string (`text`, `java`, `json`) marks a block that is shown and not checked.

```
info-string = [ "xini" { "," option } ] ;
option      = "ignore" | "fails=" code ;
```

- **An example is a complete file.** Its first line is a `#xini` marker; an example without one is `XINI0125` with the
  help "an example is a file; begin it with `#xini 1.1`". There are no hidden lines and no implicit header: what the
  page shows is what is checked, and a reader can copy it.
- **How it is checked.** The example is loaded as an in-memory file in the directory of the documented file, with
  that file's include root, prefixes and resolution; an example in a module of the standard library resolves the
  library only. It is analysed the way the language server analyses a file: its own `#scripts` request decides
  whether its script code is parsed, resolved and type-checked, no script is evaluated, no check runs and no computed
  value is read. Its includes count against the include budgets of its own load.
- **Outcome.** An example passes when its load reports no error. With `fails=XINInnnn` it passes when the load
  reports an error with that code and fails otherwise. With `ignore` it is not loaded. An example that does not pass
  is `XINI0125` (`broken-doc-example`), labelled at the line of the example that the first error names, with the
  example's diagnostics as notes; lines and columns map onto the doc lines, so an editor underlines the doc text.
  Warnings of an example are not reported.
- **Unknown options** (`xini,run`, `xini,fails=1143`) are `XINI0123`.
- An empty info string checks the block as XINI, as Rust does for its language, because an example nobody checks
  goes stale; a block that is not XINI says so with `text`.

A restricted type of XIP-0001, documented with an example and an example that must fail:

```xini
#xini 1.1
#module acme.types
//! Types shared by the services of Acme.

/// A TCP or UDP port that a service may listen on.
///
/// ```xini
/// #xini 1.1
/// #include 'types.xini'
///
/// [server]
/// port: acme.types::Port = 8443
/// ```
///
/// ```xini,fails=XINI1143
/// #xini 1.1
/// #include 'types.xini'
///
/// [server]
/// port: acme.types::Port = 0
/// ```
pub type Port: u16 {
    /// Port 0 asks the system for any free port, which a configuration cannot mean.
    min = 1,
}
```

### Documentation across files

- **Keys.** Each definition of a key may carry a doc comment. The documentation of a key is the doc comment of its
  lowest-ranked definition that has one: the file that declares the key states what it means, and an override that
  changes the value does not change the meaning. The docs of higher definitions are shown after it, each with its
  file, as notes about that override. A key whose definitions have no doc comment has none.
- **Sections.** As for keys, over the headers of the section's path in every file, lowest-ranked header first.
- **Members of a module** have one declaration and one doc comment. A file that uses `xini.units::Length` sees the
  doc of `Length` in the part `measure/length` of `xini:units`.
- **The prelude** documents every built-in name. A file at any version that calls `max` or `list.find(p)` shows the
  doc of the prelude declaration on hover. A name that the file declares or imports shows the doc of its own
  declaration.

### Secrets

- **No value enters documentation.** Tools write the default of a `secret` key, and of every key below a `secret`
  section, as `***`. An example is author text and is shown as written; no tool evaluates it or inserts a value into
  it.
- **A secret's value in a doc text is an error.** The documentation check compares every doc text of a load with the
  literal value, as written and as read, of every `secret` key of that load whose value has at least 4 Unicode scalar
  values. The two are compared in their letters and digits of one case, and a match begins and ends at a word boundary
  of the doc text, where a word is a run of letters and digits: blanks and separators inside a value change nothing,
  and the value `test` is not found in `latest`, nor `1_234` in `12345`. A match is `XINI0127`, an error that no lint
  level lowers, labelled at the doc line. The message names the
  key's path, never the value, and the excerpt shows the matched characters as `***`. Shorter values are not compared:
  a secret `on` would match every doc that says "on". A computed value is not compared; the file does not hold it.
- **The generated site and the Java views mask.** They show no doc text that repeats a secret value, whether or not the
  check ran. A match is found by the visible text and not by one spelling: the doc text and the value are compared in
  letters and digits of one case, so emphasis, character references, separators such as `1_234_567`, blanks and the
  case of hexadecimal digits change nothing, and a number also matches in its plain decimal form. `xini doc` writes no
  site while `XINI0127` is reported.
- **The editor hides nothing.** It shows the open file anyway, so hover, completion and signature help show every doc
  text as written.
- **Diagnostics stay masked.** The masking of a `secret` key's value in diagnostics is unchanged, and every diagnostic
  of the documentation check masks a matched secret in its excerpt.

### Relation to attributes

- **Doc comments are not attributes.** Rust treats `///` as `#[doc = "..."]`. XINI does not: attributes are inert
  data with typed arguments, limited to 16 per target and 200 characters per string, and in 0.2.0 they are the
  preview feature `syntax.attributes`. Documentation must work in every 1.1 file without a `#feature` line, and a
  page of text is not an attribute argument. `XiniFile.attributes()` and the other views of XIP-0004 list no doc
  comment.
- **`doc` stays reserved.** XIP-0004 reserves the name `doc` for attribute declarations. This proposal adds no
  attribute `#[doc(...)]` in 0.2.0. A `#[doc(...)]` line is `XINI8010` (unknown attribute) as XIP-0004 specifies,
  with the added help "write documentation as `///` lines before the declaration, or `//!` lines in the header".
- **The leading block.** Doc lines join the leading block of XIP-0004: the run of comment, doc and attribute lines
  directly above a declaration. Doc lines and attribute lines may interleave; the formatter keeps their order, and
  `xini format` writes neither order for the user. The recommended order is doc lines first, then attributes.
- **Deprecation, lint suppression and stages are attributes.** The doc shows them and never states them. The lints of
  this proposal are lints in the sense of XIP-0004: `#[allow("missing-docs")]` before a member, or `-A missing-docs`
  on the command line, lowers them.

### The documentation check

The documentation check reads every doc comment and file doc of a load at version 1.1 or later and reports
`XINI0103` and `XINI0120` to `XINI0128`. It resolves links, checks tags, loads examples, compares secrets and, when
the lint is enabled, reports missing docs.

- **Who runs it.** `xini check` and `xini doc` for every file they load, the language server for the open documents,
  and a host load that asks with `XiniLoader.Builder.checkDocumentation(true)`. A host load without that call runs
  no part of it: no link is resolved, no example is loaded, no file is read for documentation.
- **Script items.** Documentation of a script item exists where the item exists: in a file whose scripts are
  analysed. The check analyses script items as the language server does, with the file's own `#scripts` request
  deciding; it never evaluates anything.
- **Version 1.0.** A file at version 1.0 is not checked. Its `///` comments on script items are shown by the
  language server and the generator as written, with the structure above, because 0.1.0 already documents them as
  documentation; no diagnostic is reported for them.
- **Lint levels.** `XINI0103`, `XINI0120` to `XINI0125` warn by default; `XINI0128` (`missing-docs`) is allowed by
  default. `-W`, `-A` and `-D` set them on the command line, and `#[allow(...)]` lowers them on a target.

**Missing docs.** `XINI0128` (`missing-docs`), when enabled, reports in a named module (a file with `#module`):

- the module itself when it has no file doc;
- every `pub` member without a doc comment: a `unit`, `enum`, `type` and `attribute` declaration, a script `fn`,
  `struct`, `enum`, `const`, `type` and `extern` item;
- every unit, variant, facet, field and method of a `pub` member without one.

Keys and sections are not reported: a module is not required to document every key it sets.

**What the check does today.** The check is built in steps, and these cover the text of the comments, their examples
and the lint levels:

- `xini check` runs it on every file it checks, and a host load runs it when it asks with `checkDocumentation(true)`.
  It runs after the language checks and only when they report no error, since a load with errors has no model that
  links could resolve against. The language server runs it on the same terms on every open document, on the analysis
  that follows typing, at the default lint levels; a broken link with a close name carries the change to that name as a
  quick fix.
- Tags, example options, the `#xini` marker of an example, the limits and secret values are checked as above.
  `xini check` and a host load load every example that has a marker and no `ignore`, as a file beside the documented
  one with scripts checked and never run, at most 1,024 per check, and no further one once the examples have read
  16 MiB; `XINI0126` says so once. The example is loaded as `doc-example.xini` in memory, so a real file of that name
  beside the documented one is not read. The outcomes are those of the table below; the errors of the example are
  listed as help lines, with secret values masked. The language server loads no example, so there `XINI0125` reports
  only an example without a marker.
- A link resolves when it names a key, a section or a module of the load: `[server.port]`, `[key@server.port]`,
  `[module@app.db]`. A dotted target that names none of them is `XINI0120`, and one that names more than one is
  `XINI0121`. A link to a member of script code, such as `[Ticks]` or `[xini.units::Ratio]`, is not resolved yet and
  reports nothing, except that a `pub` member's doc linking by a bare name to a member of the same file that is not
  `pub` is `XINI0122`.
- `XINI0103` is reported for a `///` line of script code that documents nothing, also when a blank line separates it
  from what follows, and for every `//!` line of script code.
- `-W`, `-A`, `-D` and `-F` of `xini check` set the levels of these lints, so `-W missing-docs` turns on `XINI0128`;
  a host sets them with `lint(name, level)` on the loader builder. `XINI0128` reports a module without a file doc and
  the `pub` members of script code and their parts without a doc comment; a method of a `pub` type is as visible as
  its type. `#[allow(...)]` does not lower these lints
  yet.

### Java API

Docs are read through the views a host already has. `XiniDoc` lives in `de.splatgames.aether.xini.model`, beside
`XiniOrigin` and `XiniFile`, and exposes no Aether Nodes type.

```java
/**
 * The documentation of one declaration: its Markdown text, its summary and its block tags.
 *
 * <p>The text is the doc comment as written, without its {@code ///} or {@code //!} markers, joined with U+000A and
 * without the tag lines. A text that repeats the value of a {@code secret} key of the load is not returned; the
 * line "This documentation is hidden because it repeats a secret value." takes its place. Facts that the declaration states - type, default, modifiers, deprecation, stage - are not part of a
 * {@code XiniDoc}; the views that describe the declaration return them.
 *
 * @param markdown   the description in CommonMark, examples included; may be empty
 * @param summary    the first paragraph of the description, or the empty string
 * @param parameters the text of each {@code @param} tag by parameter name, in the order written
 * @param returns    the text of the {@code @return} tag, or {@code null}
 * @param traps      the text of each {@code @trap} tag by code, in the order written
 * @param see        the target or URL of each {@code @see} tag with its text, in the order written
 * @param since      the text of the {@code @since} tag, or {@code null}
 * @param authors    the text of each {@code @author} tag, in the order written
 * @param origin     the first line of the doc comment
 * @author Erik Pförtner
 * @since 0.2.0
 */
public record XiniDoc(@NotNull String markdown, @NotNull String summary,
                      @NotNull @Unmodifiable SequencedMap<String, String> parameters,
                      @Nullable String returns,
                      @NotNull @Unmodifiable SequencedMap<String, String> traps,
                      @NotNull @Unmodifiable List<String> see,
                      @Nullable String since,
                      @NotNull @Unmodifiable List<String> authors,
                      @NotNull XiniOrigin origin) {
    // compact constructor: copies the collections; NullPointerException for a null component, key or element,
    // IllegalArgumentException when a parameter name is not an identifier or a trap key is not XINI and four digits
}
```

| Method | Returns |
|---|---|
| `List<XiniDoc> XiniEntry.documentation()` | the doc comments of every definition of the key, lowest definition first; empty when there is none |
| `List<XiniDoc> XiniSection.documentation()` | the doc comments of every header of the section's path, lowest-ranked header first; empty for the root |
| `XiniDoc XiniFile.documentation()` | the file doc, or `null` |
| `XiniDoc XiniConfig.documentation(String target)` | the doc of the declaration a doc target names, resolved from the root file; for a key or a section the lowest one; `null` when the target names nothing or has no doc |
| `Builder XiniLoader.Builder.checkDocumentation(boolean check)` | this builder; with `true` the load runs the documentation check and its diagnostics join the result |

- The list methods are `@NotNull @Contract(pure = true) @Unmodifiable`; `XiniFile.documentation()` and
  `XiniConfig.documentation(String)` are `@Nullable @Contract(pure = true)`. `XiniConfig.documentation` throws
  `NullPointerException` for `null` and `IllegalArgumentException` for a malformed target and for an ambiguous one,
  with the candidates in the message. The default of `checkDocumentation` is `false`.
- All five types are `@ApiStatus.NonExtendable`, so the methods break no implementor. A file at version 1.0 has no
  data-level docs; its views return empty lists and `null`, except `XiniConfig.documentation` for a documented
  script item.
- The text is read from the syntax tree when a view is first asked; a host that never asks pays nothing.

```java
final XiniConfig config = Xini.loader().includePrefix("acme", AcmeDefaults.class).build().load(Path.of("app.xini"));
final String help = config.entry("server.port").documentation().stream()
        .findFirst().map(XiniDoc::summary).orElse("");
final XiniDoc normal = config.documentation("variant@acme.net::Verbosity::Normal");
```

**The document editor.** `XiniDocumentEditor` (`xini-store`, `@ApiStatus.Experimental`) gains one method:

```java
/**
 * Replaces the doc comment of the selected key definition.
 *
 * <p>Each element is one line of text without the {@code ///} marker or a line terminator; an empty element writes
 * an empty doc line. The lines are written as one run of {@code ///} lines, indented like the entry, directly above
 * its first attribute line, or above the entry when it has none; the doc lines it had before are removed wherever
 * they stood in its leading block. An empty list removes the doc comment.
 *
 * @param path  absolute key path
 * @param lines doc text lines in order
 * @throws NullPointerException if an argument or line is {@code null}
 * @throws IllegalArgumentException if a line contains CR, LF or a character the document lexer rejects
 * @throws IllegalStateException if the file is not at XINI level version 1.1 or later, the editor is unavailable or
 *                               the selected site is scheduled for removal
 * @since 0.2.0
 */
void setDocumentation(@NotNull final String path, @NotNull final List<String> lines);
```

- `setComment` replaces the plain comment lines of the leading block only; doc lines are never part of the comment
  block, as attribute lines are not in XIP-0004. It writes `# text` or `; text`, so it can never write a doc line.
- Removing a key definition removes its doc lines under every `CommentPolicy`, so no doc comment is left to document
  the next declaration or nothing.
- Adding a definition adds no doc comment. Every other line is written back byte for byte.

### Command line

- **`xini check`** runs the documentation check for every file at version 1.1 or later and reports it with the other
  diagnostics. The lints take `-W`, `-A` and `-D`; `-W missing-docs` turns on the missing-docs lint. `--werror`
  makes the warnings errors, as for every warning.
- **`xini doc`** writes the documentation site (see The documentation generator).
- **`xini format`** indents doc lines like their target and changes nothing else in them.
- **`xini export`** writes values only; doc comments are not exported, as comments are not.
- **`xini migrate`** is unchanged: documentation changes no value, so `--to 1.1` of XIP-0001 has nothing to compare
  for it.
- **`xini explain`** explains every new code.

### The documentation generator

```
xini doc -o <dir> [--private] [--root <dir>] [-W|-A|-D <lint>] [--werror] <files or directories>
xini doc -o <dir> --stdlib
```

- **Inputs.** The same files that `xini check` selects. Each file is loaded as `check` loads it, with scripts denied
  and the documentation check on. The site documents every file of these loads: a file with `#module` under its
  module name, any other under its path relative to `--root`. Every standard-library module that the loads reach,
  and the prelude always, is documented in the same site, so a link to `xini.units::Ratio` works offline.
- **`--stdlib`** documents every module of the standard library compiled into the running XINI and takes no input.
  The reference of the standard library is produced this way when XINI is built, and the build fails when the
  documentation check reports anything for a library module, with every lint of this proposal denied.
- **What a page holds.** For a module: its file doc, then its members by kind - quantity types with their unit
  tables, enums with their variants, restricted types with their bases and facets, declared attributes, functions
  and other script items, checks, symbols - then its sections and keys. For each target: its head or signature, the
  facts of "What the declaration says", the summary and the text, the tags as lists, the examples, and the file and
  line it is defined at. In a named module only `pub` members are shown, unless `--private` is given; in a file
  without `#module` every member is shown. Keys and sections are always shown.
- **A module of several parts** has one page. Its members are grouped by folder and part, each group headed by the
  file doc of its part, and the page begins with a list of the groups.
- **Members of `Any`.** The page of a type ends with the block "From `Any`": a link to the root of every type (XIP-0001)
  and to each of its members that the type does not replace, as Javadoc lists the methods inherited from `Object`.
- **Pages and anchors.** `index.html` lists the modules and files with their summaries. A module's page is
  `m/<module-name>.html`, any other file's `f/<relative-path>.html`. Anchors are stable: `#section.server`,
  `#key.server.port`, `#type.Length`, `#unit.Length.km`, `#variant.Verbosity.Normal`, `#facet.Port.min`, `#fn.area`,
  `#method.List.find`, `#field.Point.x`, `#const.LIMIT`, `#attribute.audited`, `#symbol.FAST`, `#check.positive`.
  Links between pages use these anchors.
- **Search.** A search index and the script that reads it are written beside the pages, from resources in the jar.
  The site works from a file system and from any static web server.
- **Nothing remote.** The site loads no font, script, style sheet or image from any other host, and makes no request
  of its own. Raw HTML in the text is escaped; link destinations are limited as in Markdown above, and external
  links carry `rel="noopener noreferrer"`.
- **Reproducible.** The same inputs give the same bytes: no time stamp, no absolute path, members in declaration
  order, files in path order.
- **The output directory** follows the rules of `xini export`: the command writes below `-o` only, never follows a
  link out of it, records what it wrote and removes what an earlier run recorded and this run no longer writes. A
  non-empty directory that no earlier `xini doc` wrote is `XINI7172`, and nothing is written.
- **Failure.** A file with a load error, or a documentation check with an error (`XINI0127`, or a warning under
  `--werror` or `-D`), stops the run with `XINI7170`; nothing is written. An input at INI level is the warning
  `XINI7171` and is left out.
- **Exit status.** 0 written, 1 refused (`XINI7170`, `XINI7172`), 2 usage, 3 a file cannot be read or written,
  4 internal error, 130 cancelled.

The HTML and the style of the pages are not part of the contract; the paths, the anchors and the rule that no value
of a `secret` key appears are.

### Language server

- **Hover** returns Markdown (`MarkupKind.MARKDOWN`): the head or signature in a code block, the facts of "What the
  declaration says", the doc text and its tags, and for a key the docs of its overrides with their files. Links
  resolve to the declaration of their target. On a type it ends with the line "Root: `Any`", a link. It covers every
  target, the prelude's built-ins at every version, and
  a doc target under the caret inside a doc comment. The masking of secrets applies.
- **Completion detail.** Each completion item for a declaration carries its summary as documentation and its
  signature or type as detail. Inside a doc comment, after `[` the language server offers the doc targets in scope,
  after `@` the tags that apply to the target.
- **Signature help** inside the argument list of a call shows the signature, the summary and the `@param` text of the
  active parameter.
- **Go to definition** goes from a doc link to its target, and from the name in `@param name` to the parameter.
  References of a declaration include the doc links to it.
- **Semantic tokens.** Doc lines are `comment` tokens with the modifier `documentation`; a resolved link target
  gets the token kind of its target.
- **Diagnostics** of the documentation check are published live for the open document and its load; those of an
  example appear on its doc lines.
- **Quick fixes.** `XINI0100` offers to remove the blank line; `XINI0120` the close name; `XINI0121` the `kind@`
  forms; `XINI0123` the close tag; `XINI0128` inserts a doc comment with one `@param` line per parameter.

Completion and signature help need provider slots that the IDE layer of Aether Nodes does not have yet; its
`LanguageFeatures.Builder` offers hover, definition, references, links, symbols, folding, highlighting and
formatting. XIP-0001 needs completion as well. The slots are a change of Aether Nodes, made there by its own rules;
until then the language server ships hover, definition, references and semantic tokens of this proposal.

### The standard library

- Every module of the standard library carries a file doc, every part of a module too, and every member a doc comment
  with a summary. The intrinsics of the prelude carry `@param` for each parameter, `@return` when they return a value,
  one `@trap` per trap of their own, and at least one example each. The limits that stop any script are stated once, in
  the file doc of the prelude.
- The examples of the prelude state the value of each computed key in a comment, and a build test of XIP-0001 evaluates
  them. This is a test of XINI's own build: the documentation check of a user's file evaluates nothing.
- The "Cost:" line that XIP-0001 writes in each intrinsic's doc is a paragraph of the description; the build test
  of XIP-0001 reads it there.
- A build test runs the documentation check over every module with every lint of this proposal denied, `missing-docs`
  included, and fails on any `@since` tag in the library.
- Every file doc of the library names the author of the file with `@author`. A member carries the tag only when another
  person wrote it. Views show the version of a module from its stage attribute, such as "Since XINI 1.0" for
  `#![stable(version = "1.0")]`; a part of a module takes the attribute of the module's main file.

### Limits

| Quantity | Bound | Beyond it |
|---|---|---|
| doc text of one target | 16,384 Unicode scalar values | views show the text cut there with `…`; the warning `XINI0126` |
| examples of one target | 16 | the rest are shown and not loaded; `XINI0126` |
| examples of one documentation check | 1,024 | the rest are not loaded; `XINI0126` once |
| links of one target | 256 | the rest are text; `XINI0126` |
| tags of one target | 64 | the rest are text; `XINI0126` |
| nesting of Markdown lists and quotes | 16 levels | deeper blocks are text |

Each example is a load with the limits of the tool that checks it. Doc lines count against the parse limits of their
file like every line.

### Diagnostics

The code table of the conventions gains the block `XINI0100`-`0199` for documentation; it lies between the lexical
block and the directive block, which the table leaves unallocated so far, and accepting this proposal is the
maintainer's approval of the row:

| Range | Topic | Enums (module) |
| --- | --- | --- |
| `XINI0100`-`0199` | documentation comments | `XiniDocSyntaxCodes` (`xini-syntax`) for the placement of doc lines; `XiniDocCodes` (`xini-model`) for the documentation check |

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI0100` | error | this doc comment documents nothing | per case: "remove the blank line between the doc comment and its declaration"; "a directive takes no doc comment"; "an element of a value takes no doc comment; document the key that holds it"; "document the file with `//!` in the header"; "a doc comment stands before a declaration" |
| `XINI0101` | error | a file doc stands in the header | "move the `//!` lines above the first section or declaration"; behind a `///` line "move the `//!` lines to the top of the file, before any `///` line"; in a condition "move the `//!` lines out of the condition to the top of the file" |
| `XINI0102` | error | a doc comment documents one member, and `{name}` shares its line | "put `{name}` on its own line after the doc comment" |
| `XINI0103` | lint `dangling-doc-comment`, warn | this doc comment in script code documents nothing | "`///` documents an item, a method, a field or a variant"; for `//!`: "file documentation is written `//!` in the header" |
| `XINI0120` | lint `broken-doc-link`, warn | unresolved link `{target}` | "did you mean `{close}`?"; for a destination that is not a target: "a link goes to a declaration or to an `https`, `http` or `mailto` URL" |
| `XINI0121` | lint `ambiguous-doc-link`, warn | `{target}` names {kinds} | "write `{kind}@{target}`" for each kind |
| `XINI0122` | lint `private-doc-link`, warn | the doc of `pub` member `{member}` links to `{target}`, which other files cannot see | "make `{target}` `pub`, or remove the link" |
| `XINI0123` | lint `unknown-doc-tag`, warn | unknown tag `@{tag}`; or: unknown example option `{option}` | "did you mean `@{close}`?"; for `@type`, `@unit`, `@default`, `@deprecated`, `@example` the place the fact lives (see Tags); the options `ignore` and `fails=XINInnnn` |
| `XINI0124` | lint `invalid-doc-tag`, warn | `@{tag}` {detail} | the detail is one of "`{name}` is no parameter of `{target}`", "is given twice", "names `{name}` twice", "`{target}` has no return type", "applies to {kinds}", "`{code}` is no XINI code", "names no code", "holds at most 64 characters", "has no name", "gives its address as an `https` or `http` URL in angle brackets", "names one person twice", "holds an example"; for the last the help "an example stands in the description, before the first tag" |
| `XINI0125` | lint `broken-doc-example`, warn | example {n} of `{target}` {detail} | per detail: "does not load" with its diagnostics as notes; "loads, but `fails={code}` expects an error"; "fails with {codes}, not {code}"; "an example is a file; begin it with `#xini 1.1`" |
| `XINI0126` | warning | the documentation of `{target}` exceeds {limit} | "split the text, or move examples to the module's file doc" |
| `XINI0127` | error | the documentation contains the value of secret key `{path}` | "remove the value; documentation shows a secret as `***`" |
| `XINI0128` | lint `missing-docs`, allow | `{member}` has no documentation, for a module its name | "add `///` lines before it"; for a module: "add `//!` lines to the header" |
| `XINI7170` | error | documentation was not written: {n} errors | "run `xini check` on the files named above" |
| `XINI7171` | warning | `{file}` is read at INI level and has no documentation | "convert it with `xini migrate {file}`" |
| `XINI7172` | error | `{dir}` was not written by `xini doc` | "choose an empty directory, or one an earlier `xini doc` wrote" |

- `XINI0100` to `XINI0103` are declared by `XiniDocSyntaxCodes` in `xini-syntax`: the parser raises `XINI0100` to
  `XINI0102` in every load at version 1.1 or later, and the documentation check reports `XINI0103` through that
  declaration. `XINI0120` to `XINI0128` are declared by `XiniDocCodes` in `xini-model`, which holds the check.
  `XINI7170` to `XINI7172` are declared by `XiniCliCodes` in `xini-cli`, beside `XINI7160` to `XINI7163` of XIP-0001.
- Numbers `XINI0104`-`0119` and `XINI0129`-`0199` stay reserved for documentation.
- The codes do not collide with XIP-0001 to XIP-0004: those use `XINI0001`-`0052`, `XINI0200`-`0249`,
  `XINI1100`-`1144`, `XINI1300`-`1335`, `XINI1417`-`1422`, `XINI7120`, `XINI7160`-`7163` and `XINI8000`-`8020`.
  `XINI8016` (reserved to the standard library) and `XINI1422` (`prelude-include`) keep their meaning; nothing here
  raises them.
- Every diagnostic labels a doc line, a tag, a link or an example line, never a value, and masks a matched secret.

## Versioning

- **Version 1.1.** Doc comments at the data level, file docs, and the documentation check are part of language
  version 1.1, which XIP-0001 introduces. They are not a preview feature: they change no value, no type and no load
  outcome, the standard library needs them from its first day, and the parts most likely to grow - tags, lints, the
  generator - change tools and never a load.
- **What an older file sees.** A `///` or `//!` line at the data level of a `#xini 1` file is the error it is in
  0.1.0: `XINI0029` in key position, `XINI1011` as an element of a list, `XINI0031` or `XINI1010` in a map, and
  `XINI1120` in a unit body. `XINI0029` gains a second help, "documentation comments need `#xini 1.1`"; the other
  codes stay as they are, since their lines stand inside a value or a body. Nothing changes silently. `///` in script
  code is valid at 1.0 and stays so; the language server shows it, and the documentation check does not run.
- **The contract of minor versions holds.** Every line that is valid at version 1.0 keeps its meaning at 1.1. The
  data-level forms give meaning only to lines that are errors at 1.0. The one valid 1.0 form this proposal touches is
  `///` in script code: at 1.1 a misplaced one is a warning of the documentation check, never an error, and its text
  documents what it always claimed to document.
- **A file read by 0.1.0.** `#xini 1.1` is `XINI0001` in 0.1.0, so no 0.1.0 load sees a doc comment at the data level.
- **Tags and options added later** arrive with a language version. A file at a lower version gets `XINI0123` for
  them, with the help "`@{tag}` needs `#xini {n}`". Lints added later apply from their version on
  (XIP-0003); they never change a load.

## Compatibility

- **Files.** No file that loads in 0.1.0 changes its values, types, diagnostics or effects. At the data level every
  doc line is an error at version 1.0 in every position where it documents something (probed: in the header, before
  a section header, before a key, before a `#define`, after a blank line, inside a unit body, inside a list and a
  map). In a list the parser accepts the line as bare text, and the load rejects it with `XINI1011`; `"/// text"` in
  quotes is an element at every version. After a bare value on the same line, `///` stays part of the value at every
  version.
- **`INI-1`.** Untouched. At INI level a `///` or `//!` line is a key without a value (`XINI0022`), as `INI-1` rule 24
  specifies (probed: `//! file`, `[server]`, `/// Port`, `port = 1` gives the keys `"//! file"`, `server."/// Port"`
  and `server.port`). Doc comments exist at XINI level only, and no `INI-1` case changes.
- **Script code.** The lexer's `DOC_COMMENT` is unchanged. A file at version 1.0 gains no diagnostic.
- **Host loads.** A host load reports only `XINI0100` to `XINI0102`, in files at version 1.1, which 0.1.0 cannot
  load. The documentation check runs only when the host asks for it.
- **Outputs.** `XINI0029` gains a second help, "documentation comments need `#xini 1.1`", when the offending line
  starts with `///` or `//!`. The code, the severity, the position and the first help stay.
- **Tools.** Hover becomes Markdown for every file and shows prelude docs at every version. `xini check` reports doc
  lints for files at version 1.1; a 1.1 file that passed `xini check --werror` before its docs were written can fail
  it after. `xini format` indents doc lines.
- **Java API.** One new record, four methods on `@ApiStatus.NonExtendable` interfaces, one builder method and one
  editor method. No signature changes; a host that reads no documentation behaves as before.
- **Saving.** Doc lines are lines of the file and are written back byte for byte. The editor keeps them with their
  declaration and removes them with it.
- **XIP-0001.** Its `///` texts on the intrinsics follow this structure; its "Cost:" line stays a paragraph. Its
  `xini migrate --to` is unaffected.
- **XIP-0003.** The header gains `//!` lines; they do not end it. The stage of a library member comes from its model,
  and the generator shows it.
- **XIP-0004.** The leading block gains doc lines; the editor rules for attributes apply to them. `doc` stays
  reserved, `#[doc(...)]` stays `XINI8010` with one more help line. Its open question on documentation is answered:
  `///` at the data level, no attribute.

## Security

- **Authority.** A doc comment reads nothing and runs nothing. The documentation check loads examples, whose includes
  resolve through the documented file's root, prefixes and resolver: an example reaches exactly what its file can
  reach, under the same confinement and budgets. A host load without `checkDocumentation(true)` reads no file for
  documentation.
- **Scripts.** No script runs for documentation. Examples are analysed, never evaluated; no check runs, no computed
  value is read, no capability is used. The language server already analyses script code this way.
- **Secrets.** No tool puts a value into documentation; a `secret` default shows as `***`. A doc text that contains
  the value of a `secret` key of the load is an error of the check, masked in every view and every excerpt, and
  `xini doc` refuses to write while it stands. Values shorter than 4 characters and computed values are not compared;
  the author remains responsible for them, as for any other text of the file.
- **Generated pages.** Raw HTML is escaped, images are not loaded, link destinations are limited to `https`, `http`,
  `mailto` and doc targets, the site loads nothing from other hosts and makes no request of its own, and the command
  writes only below its output directory.
- **Misleading text.** Bidirectional controls are `XINI0013` in doc lines as in every comment, so a doc comment cannot
  reorder what an editor shows.
- **Limits.** 16,384 characters, 16 examples, 256 links and 64 tags per target, 1,024 examples per check, 16 levels
  of Markdown nesting; each example under the tool's load limits. Every doc line counts against its file's parse
  limits.
- **Supply chain.** No dependency is added. The Markdown parser and the HTML writer are written in XINI; the search
  script and style sheet are resources of the jar.

## Conformance

The cases live in `core/docs/`, `script/docs/`, `tooling/docs/` and `ini-1/inert/`. Two snapshot kinds are added:
`doc-view`, the documentation of every target of the case (target, summary, tags, origin), and `doc-check`, the
diagnostics of the documentation check in the form of `diagnostics`.

| Group / case | Expectation |
|---|---|
| `core/docs/syntax/forms` | `///`, `/// text`, `///text` and `//!` lines give the texts written, without one blank; `////` at the data level is `XINI0029` |
| `core/docs/syntax/v10` | at version 1.0 each data-level position is the 0.1.0 error, `XINI0029` with the added help; `b = 8080 /// note` reads the text `8080 /// note` at 1.0 and 1.1 |
| `core/docs/targets/data` | a doc comment before a key, a typed declaration, a computed key, a section header, an entry `fn`, a `check`, a `unit`, an `enum`, a `type` and an `attribute` declaration attaches to it |
| `core/docs/targets/members` | a doc comment before a unit, a variant and a facet alone on the next line attaches to it; a second member on that line is `XINI0102` |
| `core/docs/targets/symbol` | a doc comment before `#define FAST 1` documents `FAST`; before `#include` it is `XINI0100` |
| `core/docs/file` | `//!` lines anywhere in the header, also among directives and inner attributes, form one file doc; a `#feature` line after them stays in the header; `//!` after the first section, behind a `///` line or inside a condition is `XINI0101` |
| `core/docs/placement` | a blank line, the end of the file and the end of a body after a doc comment, and a doc line inside a multi-line list and map, are each `XINI0100` with their help |
| `core/docs/leading-block` | doc lines, plain comments and attribute lines interleaved above a key form its doc in order; attributes are unaffected |
| `core/docs/conditional` | a doc comment in an active branch attaches; a misplaced one in an inactive branch is the warning `XINI1716` |
| `core/docs/overrides` | a key documented in a base file and overridden with and without a doc in two other files: `documentation()` lists the docs lowest first; hover shows the base doc first |
| `core/docs/markdown` | raw HTML stays text, an image shows its alt text, a pipe table and a fenced block survive in `markdown`; the summary is the first paragraph |
| `core/docs/tags` | `@param`, `@return`, `@trap`, `@see`, `@since` and a repeated `@author`, with and without a URL, fill the view; each detail of `XINI0124`; `@returns` and each fact tag are `XINI0123` with their help |
| `core/docs/links` | `[Ticks]`, `` [`Ticks`] ``, `[t][Ticks]`, `[Ticks][]`, `[t](Ticks)`, `[Length::km]`, `[xini.units::Ratio]`, `[server.port]`, `[max()]`, `[List::find]` resolve; `[0, 1]` is text without a diagnostic |
| `core/docs/links-broken` | an unknown target is `XINI0120` with "did you mean"; `javascript:x` and a relative path are `XINI0120` |
| `core/docs/links-ambiguous` | a type and a root key `Ticks` make `[Ticks]` `XINI0121`; `[type@Ticks]` and `[key@Ticks]` resolve |
| `core/docs/links-private` | a `pub` type's doc linking to a private type of its module is `XINI0122` |
| `core/docs/examples` | a passing example, a failing one (`XINI0125` with notes on the doc lines), `fails=XINI1143` that fails with `XINI1143`, `fails=XINI1143` that loads, an example without a marker, `ignore`, `text` and an empty info string |
| `core/docs/examples-scripts` | an example with `#scripts allow` and a type error in its script is `XINI0125`; an example with a `check` that would fail passes, because nothing is evaluated |
| `core/docs/examples-includes` | an example includes its documented module by a relative path and by a prefix; an include outside the root fails as it would in the documented file |
| `core/docs/secrets` | a doc that contains the literal of a `secret` key of the same and of another file is `XINI0127`, masked in the excerpt and in `doc-view`; a 3-character secret is not compared; the default of a secret key shows `***` |
| `core/docs/missing` | with `-W missing-docs`, each kind of `pub` member and part without a doc, and a module without a file doc, is `XINI0128`; keys are not reported; `#[allow("missing-docs")]` lowers it |
| `core/docs/limits` | 16,385 characters, 17 examples, 257 links and 65 tags each give `XINI0126` and the documented cut |
| `core/docs/host-load` | a host load without `checkDocumentation` reports none of `XINI0103` and `XINI0120` to `XINI0128` for a file full of broken links and examples, and loads no example; with it, the check's diagnostics join the result |
| `script/docs/items` | `///` before a `fn`, `struct`, `enum`, `const`, `type`, `extern` item, a method, an associated constant, a field and a variant attaches; `@param` names are checked against the item |
| `script/docs/dangling` | `///` inside a body and before an `impl` block, `//!` in script code: `XINI0103` at 1.1; at 1.0 no diagnostic |
| `script/docs/prelude` | a `#xini 1` file calling `max` and `list.find(p)`: hover shows the prelude doc |
| `script/docs/own-name` | at 1.1, a file with its own `fn max`: hover and the link `[max()]` lead to it, `[xini.prelude::max()]` to the built-in |
| `tooling/docs/format` | doc lines are indented like their target and saved byte for byte when unchanged |
| `tooling/docs/editor` | `setDocumentation` writes, replaces and removes a run of `///` lines above the attribute lines; `setComment` keeps them; removal under each `CommentPolicy` removes them; a 1.0 file throws `IllegalStateException` |
| `tooling/docs/generator` | `xini doc` over a module writes the pages and anchors above with the same bytes twice; a secret default shows `***`; `XINI0127` stops the run with `XINI7170`; a foreign directory is `XINI7172`; an `.ini` input is `XINI7171` |
| `ini-1/inert/doc-comments` | an `.ini` file with `//!`, `///` and `##` lines loads with keys `"//! file"` and `server."/// Port"`, the `##` line a comment, and empty `effects` |

Outside the conformance suite: record tests for `XiniDoc`; facade tests for the five methods; parser tests for the
Markdown subset against the CommonMark examples it supports; tests that every anchor form of the generator is unique;
the build test of the standard library; language-server tests for hover, definition from links, semantic tokens and
the quick fixes; fuzz targets for the doc-line lexer, the Markdown parser and the link grammar.

## Alternatives

- **Do nothing.** Comments stay invisible to tools, the prelude's `///` texts stay unchecked prose, and a host has no
  description to show.
- **`##` lines** (`#` doubled, as `///` doubles `//`). A comment to every INI tool, but a valid comment at version
  1.0: giving it meaning at 1.1 breaks the contract of minor versions, and existing `## Title` banners would become
  documentation. Rejected.
- **`;;` lines.** Same objection, and `;;` is a habit of real files: `php.ini-production` has 28 lines that start
  with `;;`. Rejected.
- **`#:` lines** (Sphinx's attribute comments). Valid comments at 1.0, unknown to most readers. Rejected.
- **A `/** ... */` block form** (Javadoc, Nix RFC 145). The data level has no block comments, and a `*/` inside
  Markdown ends the block, as Rust's reference notes for its block form. Rejected; one line form.
- **Doc comments as attributes** (Rust's `#[doc = "..."]`). One model, but attributes are preview, limited to 16 per
  target and 200 characters per string, and would list every doc line as an attribute. Rejected: doc comments are
  their own construct, and `doc` stays a reserved attribute name.
- **Documentation as data** (Terraform's `description`, JSON Schema's `description`, Python docstrings): keys such as
  `port.description = "..."`. Values would appear in exports, bindings and `keys()`, and a description would be
  overridable. Rejected: documentation is not configuration.
- **Trailing doc comments** (Doxygen's `///<` after a member). After a value, `///` is value text at version 1.0.
  Rejected.
- **Markdown section headings for parameters and examples** (Rust's `# Examples`). Not checkable against a signature,
  and a heading inside `///` reads as `/// # Examples`. Rejected for tags.
- **No tags at all** (Go, Pkl). Simple, but parameters and traps could not be checked against the declaration.
  Rejected; six tags.
- **Tags for facts the declaration states** (`@type`, `@default`, `@unit`, `@deprecated`). Two sources for one fact,
  and a deprecation no checker sees. Rejected; tools show the facts.
- **The nearest definition documents a key** (Javadoc's override replaces). An override changes a value, not what the
  key means; the declaring file's text would be hidden behind "changed for production". Rejected; lowest first, all
  listed.
- **Hidden example lines or an implicit header** (rustdoc's `# ` lines, its `fn main` wrapper). Shorter examples, but
  the page would show a file that does not load when copied. Rejected; an example is a complete file.
- **Running examples** (rustdoc runs doctests). Would let examples assert results, but would run scripts that the
  documented file's host may not grant. Rejected for 0.2.0; examples are analysed only.
- **Checking documentation in every host load.** Every load would resolve links and load examples, which costs time
  and reads files a host did not ask about. Rejected; the host opts in.
- **Doc problems as load errors.** Would make documentation part of a file's meaning and fail production loads for a
  typo in a link. Rejected; only the placement of a doc line, which is syntax, is an error.
- **Errors for misplaced `///` in script code.** Consistent with the data level, but such a line is valid at 1.0.
  Rejected; a lint.
- **A Markdown library.** Would be a new dependency. Rejected; the subset is small enough to write.
- **Raw HTML and images in docs.** Script injection into generated pages and requests to other hosts. Rejected.
- **`#[doc(hidden = true)]`.** Hides technical `pub` members, but `#[allow("missing-docs")]` covers the lint and
  `--private` the pages. Left for later; `doc` stays reserved.

## Prior art

- **Rust** ([comments][rust-comments], [links][rust-links], [doctests][rust-doctests], [lints][rust-lints]): `///` and
  `//!`, intra-doc links with `kind@` disambiguators, checked examples with `ignore` and `compile_fail`,
  `missing_docs` allowed by default. XINI takes the markers, the link rules, the options and the lint levels; it
  avoids desugaring to attributes and hidden example lines.
- **Java** ([JEP 467][jep-467], [javadoc][javadoc]): `///` with CommonMark, pipe tables, block tags and reference
  links `[java.util.List]`; doclint on by default. XINI takes Markdown plus tags and reference-style links.
- **Kotlin** ([KDoc][kdoc]): Markdown with Javadoc tags, links `[foo]`; no `@deprecated` tag, deprecation is an
  annotation. XINI takes the refusal.
- **Pkl** ([doc comments and member links][pkl]): a configuration language with `///` in CommonMark and tables, the
  first paragraph as summary, member links resolved by the language's name rules, a generator and a Java API. XINI
  takes all four; it adds tags and checked examples.
- **Go** ([doc comments][go-doc]): no tags, doc links `[Name]`, `[pkg.Name]`. XINI takes the bracket links.
- **Python** ([PEP 257][pep-257]): a summary line, then the body; docstrings are values. XINI takes the summary; it
  keeps documentation out of the values.
- **Nix** ([RFC 145][nix-rfc-145]): chooses a doc form that is distinct from ordinary comments so tools can rely on
  it. XINI takes the reason, and adds that the form must be an error before it gains meaning.
- **Terraform** ([input variables][terraform]) and **JSON Schema** ([meta-data][json-schema]): `description`,
  `default`, `examples` and `sensitive` or `writeOnly` as data. XINI takes "show the description, the default and
  examples together, never a secret"; it avoids documentation as values.

[rust-comments]: https://github.com/rust-lang/reference/blob/master/src/comments.md
[rust-links]: https://github.com/rust-lang/rust/blob/master/src/doc/rustdoc/src/write-documentation/linking-to-items-by-name.md
[rust-doctests]: https://github.com/rust-lang/rust/blob/master/src/doc/rustdoc/src/write-documentation/documentation-tests.md
[rust-lints]: https://github.com/rust-lang/rust/blob/master/src/doc/rustdoc/src/lints.md
[jep-467]: https://openjdk.org/jeps/467
[javadoc]: https://github.com/openjdk/jdk/blob/master/src/jdk.javadoc/share/man/javadoc.md
[kdoc]: https://github.com/JetBrains/kotlin-web-site/blob/master/docs/topics/kotlin-doc.md
[pkl]: https://github.com/apple/pkl/blob/main/docs/modules/language-reference/pages/index.adoc
[go-doc]: https://github.com/golang/website/blob/master/_content/doc/comment.md
[pep-257]: https://github.com/python/peps/blob/main/peps/pep-0257.rst
[nix-rfc-145]: https://github.com/NixOS/rfcs/blob/master/rfcs/0145-doc-strings.md
[terraform]: https://github.com/hashicorp/web-unified-docs/blob/main/content/terraform/v1.12.x/docs/language/values/variables.mdx
[json-schema]: https://github.com/json-schema-org/json-schema-spec/blob/main/specs/jsonschema-validation.md

## Open questions

None. The questions of the draft are settled:

- **The marker** is `///` and `//!`. Both are errors at version 1.0 and the form scripts already have; `##` and `;;` are
  valid comments there.
- **Running examples** is not part of 0.2.0: examples are analysed. Only XINI's own build evaluates the examples of
  the prelude. An option such as `xini doc --test` can follow without changing a doc text.
- **The lowest definition that has a doc documents a key,** and every other is listed after it.
- **Hiding members.** There is no `#[doc(hidden = true)]` and no tag `@hidden`; `doc` stays reserved.
- **Costs** are the "Cost:" paragraph of XIP-0001. There is no `@cost` tag, because only the intrinsics have a cost row.
- **`missing-docs`** does not report keys and sections.
- **Failures** of a `check` or a facet do not show the doc summary; hover shows it.
- **The generator** lives in `xini-cli` and the Markdown parser in `xini-model`. There is no module `xini-doc`.
