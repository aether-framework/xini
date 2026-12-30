# XIP-0004: Attributes

| Field | Value |
|---|---|
| XIP | 0004 |
| Title | Attributes |
| Project | Samurai |
| Author | Erik Pförtner |
| Status | Accepted |
| Target | 0.2.0 |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

XINI gains attributes: inert, typed data on a declaration, written `#[name(args)]` on the line before it and
`#![name(args)]` in the header for the whole file. A fixed set of built-in attributes covers deprecation, lint
suppression and, in the standard library only, the lifecycle stage of each member; users declare further attributes
of their own with `attribute name(params)`, and an attribute that is neither built in nor declared is an error.
Attributes never run code, change no value, and enter as the preview feature `syntax.attributes`.

## Motivation

A `.xini` file can say little about its own declarations. Four gaps, probed on the current build:

**A user library cannot retire a type.** A key has the modifier `deprecated("message")`, but a quantity type, a data
enum or a restricted type has no modifier slot:

```xini
#xini 1
deprecated("use Distance") unit Length { m = 1 }
```

```
error[XINI1304]: `deprecated` cannot be applied to a unit declaration
  ╭▸ length.xini:2:1
  │
2 │ deprecated("use Distance") unit Length { m = 1 }
  │ ━
  ╰╴
```

**Nothing can be said about one unit of a type or one variant of an enum.** Inside the braces of a declaration there
is no modifier position at all. A line that looks like a mark is silently a comment, because `#` starts a comment
inside a body:

```xini
#xini 1
unit Length {
    m = 1,
    #[deprecated("use m")]
    ft = 3m,
}

[ship]
range: Length = 5ft
```

Without the reservation that 0.1.0 adds (see Compatibility), this file loads without a diagnostic: the reader
believes `ft` is deprecated, and XINI does not. The same holds for a `#[...]` line before a section header or a key,
and inside a list or a map. The reservation turns each such line into the error `XINI0052`, which keeps the reader
from being misled but still gives no way to say it.

**The stage of a library member is invisible in its text.** XIP-0003 gives every member of the standard library a
stage, and XIP-0003's own example is a preview unit `nmi` added to the stable `xini.units::Length`. Without a form in
the text, the stage lives in a member table beside the module files. A reader of `xini/units.xini` cannot see that
`nmi` is preview, and the text and the table can disagree.

**One idea has three spellings, and one of them does nothing.** A key is deprecated with the modifier
`deprecated("m")`, a script item with the attribute `@deprecated("m")`, and XIP-0002 adds marks for risk. The script
attributes `@deprecated` and `@allow` are parsed in 0.1.0, but nothing reads them: the documented warning at each use
of a deprecated script item and the suppression of a lint by `@allow` do not happen. Only `@volatile` has an effect.

Without one mechanism, every new piece of metadata grows its own syntax in each layer, stages stay in a table that
user libraries do not have, and a typo in a mark goes unnoticed.

## Design

### Overview

- **Attributes are data.** An attribute is a name and a list of literal arguments, attached to one declaration. It
  runs nothing, expands to nothing, and never changes a value, a type, an include or a script mode. Tools read it:
  the checker (deprecation warnings, lint suppression, stage gates of XIP-0003), the language server, the formatter,
  the documentation and the host program through the Java API. XINI has no attribute that transforms its target.
- **Rust's form.** `#[name(args)]` on its own line before a declaration is an **outer attribute**; `#![name(args)]`
  in the header is an **inner attribute** of the file. At INI level both lines stay comments.
- **A fixed set plus declared attributes.** The built-in attributes are `deprecated`, `allow` and `volatile` for every
  file, and `experimental`, `preview`, `stable` and `intrinsic` for the modules of the standard library only. A file
  declares its own attributes with `attribute name(params)`; other files use a `pub` one by its qualified name. A name
  that is neither is an error, so a typo is caught.
- **The stage lives in the text.** The modules of the standard library state the stage of every member with
  attributes. The member table of XIP-0001 and XIP-0003 is generated from them when XINI is built.
- **`unsafe` stays a modifier.** Risk is not an attribute: XIP-0002's forms stay modifiers and directives, and
  `#[unsafe]` is an error.
- **Script attributes move to `#[...]`.** In script code `#[name]` replaces `@name`. The old spelling keeps working at
  every version 1.x; from version 1.1 on it has the meaning that 0.1.0 documents.

This document says **target** for the declaration an attribute is attached to, and **declared attribute** for an
attribute that a file declares with `attribute`.

### Syntax

```
outer-attribute = { ws } "#[" attribute-body "]" { ws } [ comment ] eol ;
inner-attribute = { ws } "#![" attribute-body "]" { ws } [ comment ] eol ;
attribute-body  = { ws } attribute-path [ argument-list ] { ws } ;
attribute-path  = [ module-name "::" ] identifier ;
argument-list   = "(" { ws } [ argument { { ws } "," { ws } argument } [ { ws } "," ] ] { ws } ")" ;
argument        = [ identifier { ws } "=" { ws } ] argument-value ;
argument-value  = string | raw-string | integer | "true" | "false" | string-list ;
string-list     = "[" { ws } [ list-string { { ws } "," { ws } list-string } [ { ws } "," ] ] { ws } "]" ;
list-string     = string | raw-string ;
```

`module-name`, `identifier`, `string`, `raw-string` and `integer` are the productions of the language chapters.
`integer` keeps its optional sign, its radix prefixes `0x`, `0o` and `0b` and its `_` separators, and takes no type
suffix; its value must lie in the range of a `long`, otherwise it is `XINI8013`. As for every modifier with
arguments, the argument list opens directly after the name, without a blank.

- **One attribute per line.** The line holds the attribute and nothing else but blanks and one trailing comment.
  `#[a, b]` and `#[a] #[b]` on one line are `XINI8009`. Several attributes on one target stand on consecutive lines.
- **Arguments are literals.** No computed value `${ }`, no symbol reference, no key path that is read, no expression.
  Positional arguments come first and bind the parameters in their declared order; named arguments follow. A
  positional argument after a named one, a name given twice, an unknown name, a missing required parameter and a value
  of the wrong kind are `XINI8013`.
- **Bounds.** At most 16 attributes on one target (`XINI8014`) and 16 arguments in one attribute (`XINI8013`). A
  string argument is 1 to 200 Unicode scalar values after trimming blanks, with no control character (`U+0000` to
  `U+001F`, `U+007F` to `U+009F`) and no bidirectional formatting character (`U+061C`, `U+200E`, `U+200F`, `U+202A` to
  `U+202E`, `U+2066` to `U+2069`), the bounds that XIP-0002 sets for reasons (`XINI8013`). A string list has at most 32
  elements. An integer argument is a `long`.
- **Recognition.** At XINI level, in a file that enables the feature, a line whose first character after optional
  blanks is `#` followed directly by `[`, or by `![`, is an attribute line. It is committed: when the rest is
  malformed it is `XINI8009`, never a comment. A `#` followed by a blank (`# [old]`) is a comment as before. Inside a
  multi-line list or map value such a line is no attribute line: it stays the reserved line `XINI0052` of 0.1.0 at
  every version and with the feature on (see Placement). Inside a string or a text block, and after a value on the
  same line, `#[` is text or a comment as in 0.1.0.
- **Line 1.** A line 1 that starts with `#![` is not the `#!` line that moves the marker to line 2; this is already so
  in 0.1.0 with the reservation. The file therefore has no marker on line 1, and the `#![` line is judged by the
  version rules: a file without a marker cannot enable the feature, so the line is `XINI0228` naming
  `syntax.attributes` (see Versioning), and a `#xini` line behind it is outside marker position (`XINI0003`). Every
  other `#!` line 1 keeps its meaning.

### Placement

An **outer attribute** applies to the declaration that starts on the next line. Comment lines may stand between
them; a blank line may not. An attribute that no declaration follows - a blank line, a directive, the end of the file,
the end of a body or another attribute's malformed line comes next - is `XINI8012` ("this attribute is attached to
nothing").

| Target | Where the attribute line stands |
|---|---|
| a data key definition (entry, typed declaration, computed key) | before the entry line |
| an entry-form `fn` or `mut fn` | before its head |
| a `check` | before it; only `allow` applies |
| a section header | before the `[`; the attribute belongs to that header |
| a `unit` declaration (a quantity type), an `enum`, `type` or `attribute` declaration | before its head |
| one unit of a `unit` declaration, one variant of an `enum` declaration | inside the body, on the line before the unit or variant |
| a `fn`, `struct`, `enum`, `const`, `type` or `extern` item in a `script { }` block, a method or an associated function of an `impl` block | before the item, inside the block |
| a `script { }` block, a `use` item, an `impl` block | before it; only `allow` applies, and before an `impl` block of the standard library a stage attribute |
| the file | `#![...]` in the header |

- **Inside a body.** A unit or a variant that carries an attribute stands alone on the line after it: the line holds
  that one unit or variant and its trailing comma. A second unit or variant on that line is `XINI8012` with the help
  "put `{name}` on its own line after the attribute", so an attribute never applies to one of several names on a line
  without saying which. A facet of a restricted type takes no attribute (`XINI8011`).
- **Not inside a value.** A list or a map value has no target. A `#[` or `#![` line inside a multi-line list or map
  value is the reserved line `XINI0052` of 0.1.0, at every version and also in a file that enables the feature, with
  the help "an attribute cannot stand inside a value; write the comment as `# [...]`". A map entry is not a
  declaration; its key is described by the key that holds the map.
- **Not before a directive.** A directive is no target: an attribute line followed by `#include`, `#if` or another
  directive is `XINI8012`. A file is retired with an inner `#![deprecated(...)]`, which warns at each include of it.
- **The header.** An inner attribute stands in the leading run of blank, comment and directive lines that XIP-0003
  calls the header, and it does not end that run: a `#feature` line may follow it. Elsewhere it is `XINI8012` with the
  help "an inner attribute `#![...]` stands in the header".
- **No attribute depends on a symbol.** An attribute inside a conditional group (`#if` to `#endif`) is `XINI8015`, also
  in an active branch, and so is an `attribute` declaration there. A defined symbol cannot switch a deprecation, a lint
  suppression or a stage on or off. In an inactive branch, every diagnostic of an attribute, `XINI8015` included, is
  the warning `XINI1716`, as for every line there.
- **Indentation** is free. The formatter indents an attribute like its target.
- **INI-level layers** have no attributes; a key defined only in an INI-level file has none.

```xini
#xini 1.1
#feature preview syntax.attributes for 0.2
#![allow("comment-like-value")]

#[deprecated(note = "the old listener", replacement = "server")]
[legacy]
port = 8080

[server]
; the public port
#[allow("comment-like-value")]
port = 9090
```

### Built-in attributes

The built-in set is part of the language surface: a language version or a feature adds a built-in attribute, and a
file sees the built-ins of the version it declares and the features it enables. Each built-in is written here as if
it were declared; `T?` marks an optional parameter.

| Attribute | Parameters | Targets | Who may write it |
|---|---|---|---|
| `deprecated` | `note: string`, `replacement: string?`, `since: string?`; in the standard library also `feature: string` | every target but a `check`, a `script { }` block, a `use` item, an `impl` block and the file of a preset | every file |
| `allow` | `lints: List<string>`, written as one or more positional strings | every target | every file |
| `volatile` | none | an `extern fn` item | every file |
| `experimental` | `feature: string`, `since: string` | the file, a `unit`, `enum` or `type` declaration, a unit, a variant, a `pub fn`, `pub enum` or `pub type` item, an `impl` block, a method or an associated constant of one | modules of the standard library |
| `preview` | `feature: string`, `since: string` | as `experimental` | modules of the standard library |
| `stable` | `version: string` | as `experimental` | modules of the standard library |
| `intrinsic` | none | a `fn`, `const`, `enum` or `type` item, a method or an associated constant of an `impl` block | the prelude and the capability modules of XIP-0001 |

**`deprecated`.** The target still works and warns at each use.

- On a data key, an entry-form `fn` or a section header, `#[deprecated(note = "m")]` means what the modifier
  `deprecated("m")` means there: sticky across definitions, reaching every path below a section, the warning
  `XINI1312` at each override in another file and at each script reference. When several definitions of one key are
  deprecated, by attribute or by modifier, the warning takes `note`, `replacement` and `since` together from the one
  definition whose message the modifier's rule picks, the innermost included file; fields of different definitions
  are never mixed. The modifier stays valid at every version. Writing both on one definition is `XINI8014`. Two
  differences remain, both by design: the modifier may stand inside a conditional group and the attribute may not
  (`XINI8015`), and the Java view lists the attribute but not the modifier (see Java API).
- On every other target, each use in a file other than the declaring file is the warning `XINI1313` (lint
  `deprecated-member`), labelled at the use. A use is what XIP-0001 lists for library members - a type annotation, a
  unit literal, a variant, a call, a `use` - plus an include of a deprecated file and the use of a deprecated declared
  attribute.
- **Which files are warned.** While `syntax.attributes` is not stable, `XINI1313`, and `XINI1312` for a key deprecated
  by `#[deprecated]`, are reported only in a file that enables the feature; a file in which it is off sees no
  attribute and no effect of one, as XIP-0003 requires. Once the feature is stable, they are reported in every file
  at the language version that contains it. The modifier `deprecated("m")` keeps warning in every file, as in 0.1.0.
- **Deprecation is not inherited.** A deprecation belongs to its target alone, with one exception that the modifier
  already has: a deprecated section reaches every path below it. A deprecated file does not deprecate its members, and
  a deprecated `unit` or `enum` declaration does not deprecate its units or variants. A unit literal and a variant
  name their declaration, though, so a use of `5ft` of a deprecated `Length` is a use of `Length` and warns once,
  naming `Length`.
- `replacement` names the successor in the form its target is written in: a key path (`server.port`), a qualified type
  (`acme.types::HttpsUrl`), a unit name, a variant name, a function path, a module name for a file. It is checked as
  syntax only, against the form of its target's kind (`XINI8013`); it is not resolved, so naming it reads no file and
  asks no resolver. The help of the warning shows it, and the language server offers it as a quick fix.
- `since` is free text for a user library (at most 64 characters). In a module of the standard library, `feature` and
  `since` are required, `since` is a release line, and the warning is XIP-0003's `XINI0009`, which names the feature.

**`allow`.** `allow` has one parameter, `lints: List<string>`, and is written with one or more positional strings,
`#[allow("comment-like-value", "unused-unsafe")]`, which together form that list; the named form and an empty list are
`XINI8013`. Each string is the name of a lint, as `-A` takes it. A code (`XINI0028`) is not a lint name. The named
lints are not reported inside the text of the target: the definition's lines for a key, a function or a check; the
header and every line up to the next section header of the same file for a section; the head and body of a
declaration, item or block; the whole file for an inner attribute. A name that is no lint, a code included, is the
warning `XINI1314` (lint `unknown-lint`), with "did you mean" when a lint name is close, and lowers nothing. `allow`
lowers lints only. It never touches an error, a warning that is not a lint (`XINI0231`, `XINI0232`), or a lint whose
level the host or the command line set explicitly: there the stricter level wins.

**`volatile`.** On an `extern fn`, what `@volatile` means today: the host function may answer differently at each call.

**Stage attributes.** `experimental`, `preview` and `stable` belong to the modules of the standard library, which alone
can keep the promise of a stage: XINI's feature table, release notes and lifetime limits stand behind them. A user
library cannot promise that its own preview will graduate or be withdrawn in time, so in any other file each of the
three is `XINI8016`, with the help "a library retires a member with `#[deprecated(...)]`; for other marks, declare an
attribute". A file is a module of the standard library only when it is resolved through the `xini:` prefix from the
library compiled into XINI; a `#module xini.something` line does not make it one.

**`intrinsic`.** It says that XINI supplies the body of a declaration. XIP-0001 specifies it: which modules write it,
the declaration without a body that it belongs to, and the reviewed list that the declarations must equal. In any other
file it is `XINI8016` with the help "only the prelude of XINI declares intrinsics".

### Stages in the standard library

- **Each member has one stage**, the stage attribute on it or, failing that, on its nearest enclosing target: a unit or
  a variant takes its declaration's, a method or an associated constant takes its `impl` block's, and a declaration or
  an `impl` block without one its file's. A module of several parts (XIP-0001, Files of a library module) carries its
  inner stage attribute in `module.xini`; a part without one of its own takes the module's. So every member has a stage,
  and a build test fails on a module without one.
- **No member is more mature than its enclosure.** A `stable` unit of a `preview` type, or a `preview` type in an
  `experimental` file, fails the build test. Among stable members, a member's `version` is at least its enclosure's:
  a unit `stable(version = "1.1")` in a type `stable(version = "1.2")` fails the build test.
- **Deprecation is not a stage.** `deprecated` is no stage attribute: it is not inherited (see `deprecated`), and a
  member keeps its stage when it is deprecated. It combines with `stable` only, because a preview or experimental
  member is withdrawn, not deprecated. A member that is `stable` and `deprecated` is valid and has one row.
- **Arguments.** `feature` follows the feature-name grammar of XIP-0003. On a stage attribute it names an entry of the
  feature table at the same stage; on `deprecated` it names an entry at the stage deprecated. `since` is a release
  line equal to that entry's; `version` is a language version (`1.1`) at most the module's `#xini` version. The build
  test checks each against the feature table.
- **The member table is generated.** When XINI is built, the module texts are parsed and the member table of XIP-0001
  and XIP-0003 is produced from the attributes. Each row holds the module or member, its language version, its stage
  and the stage's feature, as there, and one more column, `deprecated`: empty, or the deprecation's feature, `since`
  and `replacement`. No hand-written table exists. The language version of a module, which the include gate of
  XIP-0001 reads, is the `version` of its inner `stable` attribute, or the `#xini` version of a module that is not
  stable; a member stable at version `v` is usable from a file at version `v` or later. At load, the checks of
  XIP-0001 and XIP-0003 read this table as specified there: a file that names a preview member without its `#feature`
  line is `XINI0228`, a use of a member with a `deprecated` entry is `XINI0009`. The gate for preview and experimental
  members, and the case `attributes/stdlib/stages`, come later with the first such member (XIP-0003).
- **Neither consent nor feature for the library.** The modules of the standard library are part of XINI. XIP-0001
  parses a module text at each load that includes it, so its attribute lines are read at load too. A file with the
  origin `OriginKind.LIBRARY` is parsed with the attribute forms on, whatever its header and the host grant: its
  `#xini` line needs no `#feature` line for them, and no `XINI0228` or `XINI0231` arises. The include resolution of
  `xini-runtime`, which alone gives a text that origin after its hash check, passes the switch to the parser and the
  model; no other origin can set it. A user library file that writes attributes needs its own `#feature` line, like
  every file. The library's attributes reach a load only through the generated table and through `XINI0009`; the
  Java views do not list them (see Java API).
- **Java.** Java API keeps `@FeatureStage(feature, stage, since, replacement)` of XIP-0003. The marks correspond:
  `#[experimental(feature, since)]` to `@FeatureStage` with the same `feature` and `since` and
  `stage = Stage.EXPERIMENTAL`, `#[preview(...)]` to `Stage.PREVIEW`, and a standard-library
  `#[deprecated(feature, since, replacement)]` to `Stage.DEPRECATED` with `replacement`. `#[stable(version)]` has no
  Java counterpart, because a stable Java element carries no `@FeatureStage`, and `@FeatureStage` has no language
  version. The language server, the documentation and the release notes read one model for both.

```xini
#xini 1.1
#module xini.units
#![stable(version = "1.1")]

pub unit Length {
    nm = 1, um = 1000nm, mm = 1000um, cm = 10mm, m = 1000mm, km = 1000m,
    inch = 25400000nm, ft = 12inch, yd = 3ft, mi = 1760yd,
    #[preview(feature = "units.nautical", since = "0.3")]
    nmi = 1852m,
}
```

`Length` and its first ten units are stable at version 1.1; `nmi` is preview, feature `units.nautical`, since release
line `0.3`. A file writes `5nmi` only with `#feature preview units.nautical for 0.3` and the host's grant, as XIP-0003
specifies; neither the module nor its includers need `syntax.attributes`.

### Declared attributes

```
attribute-decl  = { ws } [ "pub" ws { ws } ] "attribute" ws { ws } identifier { ws } [ parameter-list ]
                  [ { ws } "on" ws { ws } target-kind { { ws } "," { ws } target-kind } ] { ws } [ comment ] eol ;
parameter-list  = "(" { ws } [ parameter { { ws } "," { ws } parameter } [ { ws } "," ] ] { ws } ")" ;
parameter       = identifier { ws } ":" { ws } parameter-type [ { ws } "=" { ws } argument-value ] ;
parameter-type  = ( "string" | "bool" | "long" | "List<string>" ) [ "?" ] ;
target-kind     = "file" | "section" | "key" | "fn" | "check" | "quantity" | "quantity-unit" | "enum" | "variant"
                | "type" | "attribute" | "item" ;
```

```xini
#xini 1.1
#feature preview syntax.attributes for 0.2
#module acme.meta

pub attribute audited(reason: string, ticket: string?) on key, section
pub attribute owner(team: string)
```

- **Recognition.** In key position, at version 1.1 in a file that enables the feature, a line is an attribute
  declaration when it matches A1 `attribute _ IDENT` or A2 `pub _ attribute _ IDENT`, followed after optional blanks by
  `(`, the word `on`, a comment or the end of the line. This is the mechanism of the `unit`, `enum` and `type`
  declarations. A matched line is committed: when the rest is malformed it is `XINI8017`, never an entry. Every other
  use of the word is a name: `attribute = x`, `attribute: string = x` and `[attribute]` stay an entry, an entry and a
  section. A line that matches today is `XINI1300` first in 0.1.0 (two bare words before nothing a key can be),
  followed by `XINI0024` and `XINI1101` for the rest of the line.
- **Placement and scope.** As for an enum declaration: before the first section header (`XINI8019`), file scope, read
  in every script mode, outside every conditional group (`XINI8015`). It takes attributes of its own (target kind
  `attribute`), so a declared attribute can be deprecated.
- **Names.** An identifier, unique among the attribute declarations of the file, and not the name of a built-in
  attribute of this proposal, nor `on`, `unsafe`, `doc`, `cfg`, `derive`, `test` or `must_use` (`XINI8017`). So
  `attribute on` and `attribute on on key` are `XINI8017`. The names of attributes form their own namespace; an
  attribute `owner` and a key `owner` do not collide.
- **Parameters.** At most 16, each name once. A parameter with a default or of an optional type `T?` may be omitted; a
  default must be a literal of the parameter's type. A parameter is optional by `?` or by a default, not both:
  `x: string? = "a"` is `XINI8017`. Optional and defaulted parameters follow the required ones. An attribute without
  parameters is written `#[name]`; `#[name()]` is the same.
- **Targets.** `on` restricts the attribute to the listed kinds; without it the attribute applies to every target.
  `quantity` is a `unit` declaration (a quantity type), `quantity-unit` one unit of it, `item` a script item, a
  method or an associated function, `fn` an entry-form function.
- **Visibility.** Private unless `pub`. A `pub` attribute of a named file is used by other files as
  `module::name` (`#[acme.meta::audited("public port")]`), when the declaring file is part of the load; otherwise
  `XINI8010`. A private one used from another file is `XINI8020`, the condition that `XINI1132` reports for a type.
  Inside the declaring file the bare name is used.
- **Limits.** At most 256 attribute declarations in one file (`XINI8017`).
- **Meaning.** None for XINI. A declared attribute is checked - declared, applicable, well-typed - and recorded. The
  host, the language server and the documentation read it. XINI never derives a value, a check or a permission from
  it.

The host registers the prefix `acme` for the module files, as XIP-0001 describes.

```xini
#xini 1.1
#feature preview syntax.attributes for 0.2
#module app.main
#include 'acme:meta.xini'

#[acme.meta::audited("exposed to the internet", ticket = "SEC-12")]
[server]
port = 8443

#[acme.meta::owner("platform")]
timeout = 30s
```

### Across files

- **Keys.** An attribute on a key belongs to the definition it stands before. `deprecated` is sticky across
  definitions, as the modifier is. Every other attribute is recorded per definition, and the view of a key lists the
  attributes of all its definitions, lowest definition first, each with its origin. An override may add attributes;
  it removes none.
- **Sections.** The attributes of a section header belong to that header. The view of a section lists those of every
  header of its path, in every file, lowest-ranked header first, as for a key.
- **The file that writes the use decides.** As for library members, the deprecation warnings `XINI1312` and
  `XINI1313` are reported in the file that contains the use or the override, and only when that file enables
  `syntax.attributes` while the feature is not stable (see `deprecated`).
- **What crosses a file.** An attribute reaches another file in two ways only: the deprecation warnings above, and the
  Java views of keys and sections, which list the attributes of every definition. Lint suppression, the checks of
  declared attributes and every other effect stay inside the file that writes the attribute.

### Script attributes

**`#[...]` in script code.** In a `script { }` block, an outer attribute stands on the line before an item, a method or
an associated function, as on the data level. In 0.1.0 the character `#` in script mode is `XINI2004`, so the form is
free. `#` remains `XINI2004` everywhere else in script code: in expressions, in computed values and in function
bodies.

```xini
#xini 1.1
#feature preview syntax.attributes for 0.2
#module acme.net
#scripts allow

script {
    #[deprecated(note = "resolves without a timeout", replacement = "acme.net::resolve")]
    pub fn lookup(host: string) -> string { host }

    pub fn resolve(host: string) -> string { host }

    #[volatile]
    extern fn clock_millis() -> long;
}
```

The `extern fn` loads only when the host registers `clock_millis` for the module; without the registration it is
`XINI2611`, as for every `extern` item.

**`@name` in script code.** The 0.1.0 spelling stays valid at every version 1.x, with this meaning:

| 0.1.0 form | At version 1.0 | At version 1.1 and later | In a file that enables `syntax.attributes` |
|---|---|---|---|
| `@volatile` | unchanged | unchanged | the lint `XINI8018` (`legacy-attribute-syntax`) with the quick fix to `#[volatile]` |
| `@deprecated("m")` | unchanged: parsed, no effect | `#[deprecated("m")]`: each use in another file at version 1.1 or later is `XINI1313` | the lint `XINI8018` with the quick fix |
| `@allow("lint")` | unchanged: parsed, no effect | `#[allow("lint")]`, with `XINI1314` for a name that is no lint | the lint `XINI8018` with the quick fix |
| `@` with any other name | `XINI2116`, unchanged | `XINI2116`, unchanged | unchanged; for `@unsafe` the help that XIP-0002 gives |

- **The documented meaning arrives with version 1.1.** `@deprecated` and `@allow` get, in a file at version 1.1 or
  later, the meaning that 0.1.0 documents and does not deliver. This is part of language version 1.1 itself, not of
  the preview feature, so `XINI1313` and `XINI1314` are permanent codes. A file at version 1.0 is unchanged: its `@`
  attributes stay inert, it gets no `XINI1313` for a use of a deprecated item, and its outputs are those of 0.1.0. An
  `@deprecated` in a 1.0 file deprecates nothing, also for a 1.1 file that uses the item.
- **One spelling per item.** An item with both `@deprecated` and `#[deprecated]` is `XINI8014`.
- **The end of `@` in scripts.** `@` attributes are removed in language version 2. There, `@` in script code is
  reserved, as `@` at the data level is today.
- **The data level keeps `XINI0050`.** A line that starts with `@` stays reserved. In a file that enables the feature,
  its help names the attribute form: "write the attribute as `#[name(...)]` on the line before the declaration".

### Relation to `unsafe`

`unsafe` is risk, stated where the declaration is written and checked at every use; it is never an attribute. Every
form of XIP-0002 stays a modifier or a directive: `unsafe` and `unsafe(v1, v2)` on a key, `unsafe("reason")` before a
data declaration, `#unsafe "reason"` in the header, and on a script item the same prefix as on a data declaration,
`unsafe("reason") pub fn raw_host(...)`. XIP-0002 gives the grammar of that prefix: it stands on the item's head,
before `pub`, after any attribute lines, and applies to the items and methods that XIP-0002 lists. No form of
`unsafe` starts with `@` or `#[`; `@unsafe("r")` stays `XINI2116`. `#[unsafe("r")]` and `#[unsafe]` are `XINI8010`
with the help "`unsafe` is a modifier: write `unsafe(\"reason\")` before the declaration".

Directives and inner attributes differ by what they do: a directive changes how the file is read (`#xini`, `#include`,
`#scripts`, `#feature`, `#unsafe`); an inner attribute is data about the file and changes nothing.

### Java API

Attributes are read through the views a host already has. All new elements carry
`@FeatureStage(feature = "syntax.attributes", stage = Stage.PREVIEW, since = "0.2")` and `@ApiStatus.Experimental`, as
XIP-0003 requires for a preview feature.

```java
/**
 * One attribute on a key, a section or a file: its name and its arguments.
 *
 * <p>An attribute is inert data that the file's author wrote; XINI derives no value, check or permission from it.
 * Arguments are literals: a parameter of type {@code string} is an {@link XiniValue.Text}, {@code bool} an
 * {@link XiniValue.Bool}, {@code long} an {@link XiniValue.Int} and {@code List<string>} an
 * {@link XiniValue.ListValue}. The map holds every parameter that has a value, given or by default, in the order of
 * the declaration's parameters; an omitted optional parameter is absent. The built-in {@code allow} has the single
 * parameter {@code lints}, whose value is a {@link XiniValue.ListValue} of the lint names in the order written.
 *
 * @param name        the attribute name, for example {@code audited}
 * @param module      the module that declares it, or {@code null} for a built-in attribute and for one declared in a
 *                    file without {@code #module}
 * @param declaration the {@code attribute} declaration line, or {@code null} for a built-in attribute; it tells
 *                    apart two attributes of one name declared in two files without {@code #module}
 * @param arguments   the arguments by parameter name
 * @param origin      the attribute line
 * @author Erik Pförtner
 * @since 0.2.0
 */
public record XiniAttribute(@NotNull String name, @Nullable String module, @Nullable XiniOrigin declaration,
                            @NotNull @Unmodifiable SequencedMap<String, XiniValue> arguments,
                            @NotNull XiniOrigin origin) {
    // compact constructor: copies arguments; NullPointerException for a null component or entry,
    // IllegalArgumentException when name or a parameter name is not an identifier
}
```

`XiniAttribute` lives in `de.splatgames.aether.xini.model`, beside `XiniOrigin`; it exposes no Aether Nodes type.

| Method | Returns |
|---|---|
| `List<XiniAttribute> XiniEntry.attributes()` | the attributes of every definition of the key, lowest definition first; empty when there are none |
| `List<XiniAttribute> XiniSection.attributes()` | the attributes of every header of the section's path, lowest-ranked header first |
| `List<XiniAttribute> XiniFile.attributes()` | the inner attributes of the file, in the order written |

Each returns an unmodifiable list, never `null`, and is `@NotNull @Contract(pure = true) @Unmodifiable`. All three
types are `@ApiStatus.NonExtendable`, so adding the methods breaks no implementor. `deprecated` and `allow` are
listed like declared attributes. `volatile` stands only on script items, which these views do not cover. The views
list the attributes of user files only: a module of the standard library (origin `OriginKind.LIBRARY`) contributes
none, so `XiniFile.attributes()` of such a file is empty, and its stage attributes and deprecations reach a host
through the generated member table and `XINI0009`, never as `XiniAttribute`. The modifier `deprecated("m")` is not an
attribute and is not listed; a host reads it, as in 0.1.0, from the diagnostics it produces. A file whose `#feature`
line the host does not grant fails at its first attribute (`XINI0228`), so a loaded configuration never hides
attributes that its text holds.

```java
final XiniConfig config = Xini.loader().preview("syntax.attributes").build().load(Path.of("app.xini"));
final boolean audited = config.section("server").attributes().stream()
        .anyMatch(attribute -> "acme.meta".equals(attribute.module()) && "audited".equals(attribute.name()));
```

**The document editor.** The attribute lines of a declaration and the comment lines among and above them form its
**leading block**: the run of comment and attribute lines directly above the declaration, without a blank line. The
editor treats the attribute lines and their declaration as one unit:

- **Insertion.** Where the editor inserts a new key before the next section header, or at the start of the body
  before the first header, it inserts before the whole leading block of that header, and before the blank lines and
  comments that precede the block, as it does today for comments. In
  `[server]` / `port = 9090` / `#[deprecated("x")]` / `; legacy listener` / `[legacy]`, `set("server.timeout", ...)`
  writes the new line after `port = 9090`, so the attribute stays on `[legacy]`.
- **Comments.** The comment block of a declaration is the comment lines of its leading block; attribute lines are
  never part of it. `setComment(path, lines)` replaces those comment lines and writes the new ones directly above the
  first attribute line, or above the declaration when it has none; the attribute lines keep their order and stay
  directly above the declaration.
- **Removal.** Removing a key definition or a section header removes its attribute lines under every comment policy,
  so the edit never leaves an attribute attached to nothing or moves it to the next declaration. `CommentPolicy`
  `ATTACHED` also removes the comment lines of the leading block; `NONE` keeps them.
- Adding a definition adds no attribute. Every other line, attribute lines included, is written back byte for byte.

**Syntax views.** `xini-syntax` gains the view `OuterAttributeView` for both data-level and script-level attribute
lines, with `InnerAttributeView` and `AttributeDeclView`; the script view `AttributeView` of 0.1.0 stays for the `@`
form. These views carry the tokens; the model resolves names, targets and arguments.

### Command line

- `xini check --enable-preview=syntax.attributes` enables the feature (XIP-0003). The new diagnostics appear in every
  output format; the lints `deprecated-member`, `unknown-lint` and `legacy-attribute-syntax` take `-A`, `-W` and `-D`.
- `xini format` writes `#[name(a, k = v)]` with no blank inside the brackets or after `(`, one blank after each comma
  and around `=`, and indents the line like its target. It keeps the order of stacked attributes as written. It never
  rewrites `@name` to `#[name]` or the modifier `deprecated("m")` to an attribute: either would add a form the file may
  not have enabled.
- `xini export` writes values only. The flattened XINI export and the JSON export carry no attribute line, as they
  carry no comment.
- `xini check --werror` turns the new warnings into errors, as for every warning. A file at version 1.1 that uses a
  deprecated member or an `@allow` with an unknown name fails under it; a file at version 1.0, and a file that does
  not enable `syntax.attributes`, gains no warning from this proposal and passes as in 0.1.0.
- `xini explain` explains every new code.

### Language server

- **Semantic tokens.** An attribute name is a `decorator` token, its argument names are `parameter` tokens.
- **Completion.** After `#[`, the built-in attributes that apply to the next target, then the declared attributes in
  scope with their qualified names; inside the argument list, the parameter names with their types. After `#![`, the
  attributes that apply to a file.
- **Hover** over an attribute shows its declaration and parameters; over a deprecated member at a use, the note and
  the replacement; over a member of the standard library, its stage, feature and promise as XIP-0003 describes.
- **Deprecated uses** carry the diagnostic tag `Deprecated`, which editors show struck through.
- **Go to definition** from an attribute name opens its `attribute` declaration.
- **Quick fixes.** `XINI8010` offers the close name and "declare `attribute {name}`"; `XINI1313` offers the replacement;
  `XINI8018` rewrites `@name(...)` to `#[name(...)]`; `XINI8012` offers to remove the blank line.

### Diagnostics

While `syntax.attributes` is unfinished, every condition that only its forms can raise has a code of the block
`XINI8000`-`XINI8999`, as XIP-0003 requires. The last column gives the permanent number this proposal intends, in the
modifier block or, for two conditions that types already report, the type code, so that other proposals leave it
free; it is assigned at stabilization.

| Code | Severity | Message | Help | Permanent |
|---|---|---|---|---|
| `XINI8009` | error | malformed attribute: {detail} | per detail: "close the attribute with `]`", "an attribute line holds one attribute and nothing else", "write the argument list directly after the name", "an argument is a string, an integer, `true`, `false` or a list of strings" | `XINI1320` |
| `XINI8010` | error | unknown attribute `{name}` | "did you mean `{close}`?" when one is close; "declare it with `attribute {name}(...)`" in its own file; "include the module that declares `{module}::{name}`"; for `unsafe`: "`unsafe` is a modifier: write `unsafe(\"reason\")` before the declaration" | `XINI1321` |
| `XINI8011` | error | attribute `{name}` cannot be applied to {target} | "`{name}` applies to {kinds}" | `XINI1322` |
| `XINI8012` | error | this attribute is attached to nothing | "remove the blank line between the attribute and its declaration"; "an attribute stands before a declaration"; "an inner attribute `#![...]` stands in the header"; "put `{name}` on its own line after the attribute" | `XINI1323` |
| `XINI8013` | error | wrong arguments for `{name}`: {detail} | per detail: "missing `{param}`", "`{name}` has no parameter `{param}`", "`{param}` is given twice", "positional arguments come before named ones", "`{param}` takes a {type}", "a string has 1 to 200 characters and no control or bidirectional character", "the integer lies outside the range of `long`", "`allow` takes one or more lint names as strings", "`{replacement}` is not written as a {kind}" | `XINI1324` |
| `XINI8014` | error | attribute `{name}` is given twice on {target}; or: more than 16 attributes on {target} | "remove one"; for a modifier and an attribute: "`deprecated(...)` is already a modifier of this definition" | `XINI1325` |
| `XINI8015` | error | an attribute cannot stand inside a conditional group | "move it out of `#if`; an attribute cannot depend on a symbol" | `XINI1326` |
| `XINI8016` | error | `{name}` is reserved to the standard library | "a library retires a member with `#[deprecated(...)]`; for other marks, declare an attribute"; for `intrinsic`: "only the prelude of XINI declares intrinsics" | `XINI1327` |
| `XINI8017` | error | malformed attribute declaration: {detail} | per detail: the grammar, "`{name}` is a built-in attribute", "`{name}` is reserved", "`{name}` is declared twice", "required parameters come first", "a parameter is optional by `?` or by a default, not both", "a file declares at most 256 attributes" | `XINI1328` |
| `XINI8018` | lint `legacy-attribute-syntax`, warn | `@{name}` is the older spelling of `#[{name}]` | "write `#[{name}(...)]` on the line before the item" | `XINI1329` |
| `XINI8019` | error | an `attribute` declaration must stand before the first section | "move it above `[...]`" | `XINI1131` |
| `XINI8020` | error | attribute `{module}::{name}` is not `pub` | "declare it `pub attribute {name}` in `{module}`" | `XINI1132` |

Two codes are permanent from 0.2.0 on, because the stable forms `@deprecated` and `@allow` raise them at version 1.1:

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI1313` | lint `deprecated-member`, warn | `{member}` is deprecated: {note} | "use `{replacement}`" when there is one; note at the attribute |
| `XINI1314` | lint `unknown-lint`, warn | unknown lint `{name}` | "did you mean `{close}`?" when one is close; `xini explain` lists the lints |

`XINI8009`, `XINI8012` and `XINI8019` (placement in the token stream) are declared by `XiniSyntaxFeatureCodes`
(`xini-syntax`); `XINI8010`, `XINI8011`, `XINI8013` to `XINI8018` and `XINI8020` by `XiniModelFeatureCodes`
(`xini-model`). `XINI8019` and `XINI8020` take at stabilization the codes that report the same conditions for types,
`XINI1131` and `XINI1132`, whose messages then name attribute declarations too. `XINI1313` and `XINI1314` are declared
by `XiniModifierCodes` (`xini-model`), the enum of `deprecated`; the script checker raises them for script items, as
it raises `XINI1312` for a deprecated path. Every diagnostic labels the attribute, its name or the use, never a value.

`XINI0052`, the reserved attribute line of 0.1.0, stays declared by `XiniSyntaxCodes` and is still raised by 0.2.0
for a `#[` or `#![` line inside a multi-line list or map value, with the help "an attribute cannot stand inside a
value; write the comment as `# [...]`".

## Versioning

- **Feature entry.** Every form of this proposal - attribute lines, `attribute` declarations, `#[...]` in script code -
  and every Java element is one feature, `syntax.attributes`, which enters at the stage **preview** in release line
  `0.2`, with the lowest language version 1.1 and the codes `XINI8009` to `XINI8020`. A file uses it with
  `#feature preview syntax.attributes for 0.2` and the host's grant `preview("syntax.attributes")` or `previewAll()`.
- **Why preview.** The form is complete, and the standard library uses it from the first day, but declared attributes
  and their Java view are new to XINI and need one release line of use before they freeze. Experimental would promise
  too little for a form that every user library is meant to adopt; stable at version 1.1 would freeze the declaration
  grammar, the parameter types and the API before anyone used them.
- **What an older file sees.** 0.1.0 reports every `#[` and `#![` line at XINI level as the reserved syntax of
  attributes: in the header, in key position, before a section header, inside the body of a unit declaration and
  inside a multi-line list or map value. The code is `XINI0052`, with the summary "reserved attribute line" and the
  message "attributes `#[...]` are reserved for a later XINI version" (the text of the reservation as shipped in
  0.1.0); its explanation says to remove the line or to write the comment as
  `# [...]`. In 0.2.0 such a line in a `#xini 1` file, and an `attribute` declaration there (`XINI1300` first in
  0.1.0), is `XINI0228` of XIP-0003, naming
  `syntax.attributes`, with the help "raise the header to `#xini 1.1` and add `#feature preview syntax.attributes for
  0.2`". At version 1.1 without the `#feature` line, each form is `XINI0228`. The one exception is a line inside a
  list or map value: it stays `XINI0052` at every version, with the help of Diagnostics, because no version gives it
  a meaning. A `#[` line in script code is `XINI2004` in 0.1.0 and the same `XINI0228` in 0.2.0. Nothing changes
  silently.
- **Stabilization.** When `syntax.attributes` becomes stable, it joins the language version of the release that
  stabilizes it, 1.2 or later; its conditions take `XINI1320` to `XINI1329`, and `xini migrate` removes its `#feature`
  lines.
- **The standard library** uses attributes independently of the feature's stage (see "Stages in the standard
  library"). The stage of each member follows XIP-0003.
- **Built-ins added later.** A new built-in attribute arrives with a language version or with a feature of its own.
  A file sees it only at that version or with that feature. It takes no name from a file, by the rank of names of
  XIP-0001: an attribute that the file declares keeps its name and its meaning, also after the file raises its header.
  The built-in one is then written `#[xini.prelude::name]`.
- **`@` in scripts** is inert at version 1.0, as in 0.1.0, has its documented meaning from version 1.1 on, and is
  removed in language version 2.

## Compatibility

- **Files.** No file that loads in 0.1.0 changes its values. Every new form is an error in 0.1.0: a `#[` or `#![` line
  at XINI level is the reserved syntax above, an `attribute` declaration is `XINI1300`, and `#` in script code is
  `XINI2004`. A file that does not enable the feature sees no attribute and no effect of one: each form is an error
  there, and the deprecation warnings of attributes are reported only in files that enable the feature while it is
  not stable.
- **The reservation must ship.** The guarantee depends on 0.1.0 rejecting `#[` and `#![` lines at XINI level wherever
  `#` otherwise starts a comment: in the header, in key position, before a section header, inside a unit body and
  inside a multi-line list or map value (probed above: such a line in a unit body loads silently without the
  reservation). A line 1 that starts with `#![` is not a `#!` line there. The reservation does not touch a string or
  a text block, nor `#[` after a value on the same line, where `#` keeps its 0.1.0 meaning. Its cost is that the habit
  of commenting out a section as `#[old]` is an error at XINI level; the explanation of `XINI0052` says to write the
  comment as `# [...]`. Because the reservation covers list and map values, a `#[` line there never changes from a
  comment into an error in a later version; it is an error from 0.1.0 on.
- **`INI-1`.** Untouched. At INI level every `#` line is a comment and a line starting with `@` is a key, as `INI-1`
  specifies; attributes exist at XINI level only. Probed: the `.ini` file `[server]`, `#[deprecated]`,
  `@deprecated = 1`, `port = 1` loads without a diagnostic and with the keys `server."@deprecated"` and
  `server.port`. No `INI-1` case changes.
- **Script attributes.** `@deprecated` and `@allow` do what 0.1.0 documents in files at version 1.1 or later, which
  0.1.0 cannot load. A file at version 1.0 keeps every output of 0.1.0: its `@` attributes stay inert, and it gains no
  warning, also under `xini check --werror`. No error becomes a success or a success an error.
- **Outputs.** The help of `XINI0050` in a file that enables the feature names the attribute form. The help of
  `XINI0052` changes for a line inside a list or map value. A `#[` line that 0.1.0 reports as `XINI0052` elsewhere is
  `XINI0228` in 0.2.0, an error in both. `xini explain` lists the new codes.
- **Two spellings for 1.x.** The design does not remove a spelling. A key is deprecated with the modifier
  `deprecated("m")` or with `#[deprecated(...)]`, and a script item is marked with `@name` or `#[name]`, for the whole
  of 1.x. This is the price of changing no valid 1.0 or 1.1 text; the lint `XINI8018`, the language server's quick
  fix and the formatter's silence keep the cost to reading, and version 2 removes `@` in scripts.
- **XIP-0002.** XIP-0002 marks a script item with the prefix `unsafe("reason")` on the item's head, as it marks a
  data declaration; `@unsafe` is no form of it. Its meaning, placement rules and codes (`XINI8005`) are those of
  XIP-0002. Both proposals are drafts for 0.2.0, so nothing shipped changes.
- **XIP-0003.** Its member table is generated from the attributes of the module texts and gains the column
  `deprecated`; its open question on the marking form is answered by this proposal. `@FeatureStage` is unchanged.
- **Java API.** One new record and three methods on `@ApiStatus.NonExtendable` interfaces. No signature changes; a
  host that reads no attribute behaves as in 0.1.0.
- **Saving.** Attribute lines are lines of the file and are written back byte for byte. The editor keeps attribute
  lines with their declaration when it inserts, removes or rewrites comments, and removes them with a definition it
  removes.

## Security

- **Authority.** None. An attribute is a literal attached to a declaration. It reads no file, environment, clock or
  host, runs no code at load, and grants no script mode, opt-in or feature. A `replacement` is checked as syntax and
  never resolved, so an untrusted file cannot make the loader probe paths or learn whether a file exists. There is
  no active attribute and no conditional attribute, so the meaning of a declaration never depends on expanding one.
- **Two consents.** A file's attributes take effect only with its `#feature` line and the host's grant, as XIP-0003
  requires. The standard library's attributes need neither: they are parsed from the compiled, hash-checked module
  texts, and only the origin `OriginKind.LIBRARY`, which the include resolution gives after the hash check, switches
  the attribute forms on without a `#feature` line. A user file cannot obtain that origin.
- **No symbol switches an attribute.** Attributes inside conditional groups are errors, so a defined symbol cannot
  remove a deprecation, add a lint suppression or change a stage.
- **Stages cannot be forged.** Stage attributes are refused in every file that is not a module of the standard library
  resolved from the compiled library. A file named `xini.units` on disk, a host prefix, or a module that declares
  `#module xini.units` gains nothing. The feature table and the generated member table are compiled constants.
- **Suppression is bounded.** `allow` lowers lints, only in its own target's text, and never below a level the host or
  the command line set. It cannot hide an error, `XINI0231`, `XINI0232` or a lint of another file. An included file
  from an untrusted place can silence lints only in its own lines.
- **Declared attributes are claims, not proof.** A declared attribute states what the file's author wrote. A host that
  acts on one, for example on `audited`, must treat an attribute in a file it does not trust like any other content of
  that file; XINI never turns an attribute into a permission.
- **Secrets.** Arguments are literals written by the declaring author. No expression, symbol, `${ }` or key read can
  bring a value into them, so no `secret` value can reach one. An attribute line is not part of a value, and the
  masking of a `secret` key's source line in diagnostics is unchanged. The character bounds keep control and
  bidirectional characters out of hover, diagnostics and the Java view.
- **Limits.** 16 attributes per target, 16 arguments per attribute, 200 Unicode scalar values per string, 32 elements
  per list, 16 parameters and 256 declarations per file. Recognition reads one line; resolution is a lookup per name.
  Every attribute line counts against the existing parse limits of its file.
- **Supply chain.** Using a declared attribute of another module requires that module in the load, through an include
  that the host's resolution already governs. No attribute name is resolved from the class path, a resource or the
  network.

## Conformance

The cases live in the group `preview/syntax.attributes/` of XIP-0003, with a `provisional.tsv` that marks the
expectations that may change before the feature is stable. At stabilization they move to `core/attributes/`.

| Group / case | Expectation |
|---|---|
| `attributes/syntax/forms` | `#[a]`, `#[a()]`, `#[a("x")]`, `#[a(k = 1, l = true, m = ["x", "y"])]`, `#![a]` load; a trailing comment after `]` is allowed |
| `attributes/syntax/malformed` | missing `]`, `#[a] #[b]`, `#[a, b]`, `#[a ("x")]`, `#[a(${ 1 })]`, a key after `]` are each `XINI8009` |
| `attributes/syntax/comment-blank` | `# [old]` is a comment; `#[old]` is an attribute line |
| `attributes/syntax/line-one` | `#!/usr/bin/env xini` on line 1 still moves the marker; a `#![x]` line 1 does not: the file has no marker (the warning `XINI0005`), the line is `XINI0228` at 1:1 naming `syntax.attributes`, and `#xini 1.1` on line 2 is `XINI0003` |
| `attributes/syntax/integer` | `-1`, `0x1F`, `1_000` and the bounds of `long` load; `9223372036854775808` and `1L` are `XINI8013` |
| `attributes/placement/attached` | an attribute before a key, a section header, a `fn`, a `unit`, an `enum`, a `type`, an `attribute` declaration attaches to it; a comment line between is allowed |
| `attributes/placement/detached` | a blank line, a directive (`#include` included) or the end of the file after an attribute is `XINI8012` |
| `attributes/placement/body` | an attribute before a unit and before a variant alone on the next line attaches to it; a second unit or variant on that line is `XINI8012`; before a facet `XINI8011` |
| `attributes/placement/value` | a `#[` and a `#![` line inside a multi-line list and inside a multi-line map are `XINI0052` with the value help, at version 1.0, at 1.1 without the feature and with it |
| `attributes/placement/script` | an attribute before a `fn`, `struct`, `enum`, `const`, `type` and `extern` item and before a method attaches; `allow` before a `script { }` block, a `use` item and an `impl` block attaches, `deprecated` there is `XINI8011` |
| `attributes/placement/inner` | `#![a]` in the header loads and a `#feature` line may follow it; after the first section header `XINI8012` |
| `attributes/placement/conditional` | an attribute or an `attribute` declaration inside `#if` is `XINI8015`, in an inactive branch the warning `XINI1716` |
| `attributes/builtin/deprecated-key` | `#[deprecated("m")]` on a key gives `XINI1312` at an override in another file, as the modifier does; both on one definition `XINI8014`; deprecated in two files, the warning carries `note`, `replacement` and `since` of the innermost included file's definition |
| `attributes/builtin/deprecated-member` | a deprecated unit declaration, unit, variant, type, file and declared attribute each give `XINI1313` at a use in another file, none in the declaring file |
| `attributes/builtin/deprecated-not-inherited` | in a deprecated `unit` and `enum` declaration, `5ft` and a variant give one `XINI1313` naming the declaration; a member of a deprecated file gives none, the include of the file gives one |
| `attributes/builtin/deprecated-feature-off` | a file without `syntax.attributes` that uses a member and overrides a key deprecated by `#[deprecated]` in another file gets no `XINI1313` and no `XINI1312`; over the modifier `deprecated("m")` it still gets `XINI1312` |
| `attributes/builtin/replacement` | a `replacement` that is not written as a member of its target's kind is `XINI8013`; one that names no existing member loads, is not resolved, and appears in the help |
| `attributes/builtin/allow` | `#[allow("comment-like-value")]` silences `XINI0028` on its key only; `#![allow(...)]` on the whole file; an unknown name is `XINI1314`; `-D comment-like-value` on the command line wins; `#[allow("a", "b")]` is listed in Java as `lints` = `["a", "b"]`; `#[allow]` and `#[allow(lints = ["a"])]` are `XINI8013` |
| `attributes/builtin/allow-not-errors` | `#[allow("XINI0028")]` and `#[allow("XINI0232")]` are `XINI1314` and lower nothing; an error inside the target stays an error |
| `attributes/builtin/stage-reserved` | `#[preview(...)]`, `#[experimental(...)]`, `#[stable(...)]` in a user file, also one declaring `#module xini.units`, are `XINI8016` |
| `attributes/builtin/unsafe` | `#[unsafe("r")]` and `#[unsafe]` are `XINI8010` with the modifier help |
| `attributes/declared/declare-use` | a declared attribute with required, optional and defaulted parameters is used positionally and by name; the Java view lists the arguments with defaults |
| `attributes/declared/unknown` | `#[audtied("x")]` beside a declared `audited` is `XINI8010` with "did you mean `audited`?" |
| `attributes/declared/targets` | an attribute declared `on key` before a section header is `XINI8011` |
| `attributes/declared/arguments` | each detail of `XINI8013`: missing, unknown, twice, positional after named, wrong type, string bounds |
| `attributes/declared/declaration` | each detail of `XINI8017`, a built-in name, `attribute on`, `x: string? = "a"`, a duplicate, 257 declarations; `attribute = 1` stays a key; a declaration after the first section header is `XINI8019` |
| `attributes/declared/target-kinds` | an attribute declared `on quantity` attaches to a `unit` declaration and not to one of its units; one declared `on quantity-unit` the reverse |
| `attributes/declared/later-built-in` | with a test built-in attribute `audited` at 1.2, a file that declares `attribute audited` has the same result at 1.1 and at 1.2; `#[xini.prelude::audited]` is the built-in one |
| `attributes/declared/qualified` | a `pub` attribute of an included named file used as `module::name` loads; a private one is `XINI8020`; one of a module not in the load is `XINI8010` |
| `attributes/declared/unnamed` | two files without `#module` that each declare `owner`: the Java view tells their uses apart by `declaration()` |
| `attributes/declared/overrides` | attributes of two definitions of one key are both listed, lowest first, with their origins |
| `attributes/script/hash-form` | `#[deprecated]` before a script `fn` gives `XINI1313` at a call in another file; `#` in an expression stays `XINI2004` |
| `attributes/script/legacy` | at version 1.0, `@deprecated` and `@allow` stay inert: no `XINI1313`, no `XINI1314`, no lint lowered; at version 1.1 without the feature they have the effect of `#[deprecated]` and `#[allow]`; with the feature they also carry `XINI8018`; both spellings on one item `XINI8014` |
| `attributes/gate/off` | at version 1.0 and at 1.1 without the `#feature` line, an attribute line and an `attribute` declaration are `XINI0228` naming `syntax.attributes` |
| `attributes/gate/no-grant` | with the line and without the host's grant, `XINI0231` at the line and `XINI0228` at each attribute |
| `attributes/ini-level` | an `.ini` file with `#[deprecated]`, `#![x]` and `@deprecated = 1` loads with the `INI-1` keys; no diagnostic for the `#` lines |
| `attributes/stdlib/stages` | through an include of a standard-library module, a preview member needs its `#feature` line (`XINI0228` without it) and a stable member does not: each member has the stage of its nearest stage attribute |
| `attributes/stdlib/include` | `#include 'xini:units'` in a `#xini 1.1` file without `#feature preview syntax.attributes` loads without `XINI0228`; `XiniFile.attributes()` of the module is empty |
| `attributes/stdlib/deprecated` | a stable member with a `deprecated` entry has stage stable and a filled `deprecated` column; a use of it, of a unit of a deprecated type and of a variant of a deprecated enum is `XINI0009` naming the declaration |
| `attributes/format/round-trip` | a file with attribute lines formats to the canonical spacing and saves byte for byte when unchanged |

The reservation in 0.1.0 has its own cases: in `core/reserved/`, a `#[` and a `#![` line in the header, in key
position, before a section header, inside a unit body and inside a multi-line map at version 1, and `# [x]`, `;[x]`
and `k = #[x]`, which stay a comment and a value; in `header/catalogue/`, a `#[x]` line in an inactive branch, which
is the warning `XINI1716`; in `ini-1/inert/`, `#[` and `#![` lines in an `.ini` file, which stay comments.

Outside the conformance suite: record tests for `XiniAttribute`; facade tests for the three `attributes()` methods;
store tests for the editor: a key inserted before an attributed header, with comments above and between its attribute
lines, lands before the whole leading block; `setComment` keeps the attribute lines directly above the declaration;
removal under `ATTACHED` and `NONE` removes the attribute lines; a build test that reads the module texts of the
standard library: every module has an inner stage attribute, no member is more mature than its enclosure or carries
an earlier `version` than it, and every `feature`, `since` and `version` agrees with the feature table. Its own cases
with invalid stage nesting are module texts in the test sources of that build test, which it parses directly; no
host API, prefix or origin can present a text as a standard-library module. A test checks that the generated member
table equals the one the loader reads; language-server
tests for completion, hover, the `Deprecated` tag and the quick fixes; fuzz targets with the feature off, to reach
recognition, and on.

## Alternatives

- **Do nothing.** Stages stay in a table invisible in the text, user libraries cannot retire a type, a unit or a
  variant, and `#[...]` lines remain comments that look like marks.
- **Macros or active attributes** that expand or rewrite their target (Rust attribute macros, Nim macro pragmas, Python
  decorators). They would run code while the data level loads, which today runs in every script mode, and a reader
  could not tell from the text what a declaration means. Rejected: attributes are inert, and the word "macro" is not
  used for them.
- **`@name(...)`**, the slot `XINI0050` reserves and the form of script attributes. One spelling across both layers
  today, but at INI level `@name` is a key, so the same line means a key in one file and a mark in another, and `@`
  offers no inner form for a file. Rejected for Rust's `#[...]` and `#![...]`, which read as a comment to INI tools and
  to INI-level loading, where attributes have no meaning anyway.
- **Bare modifier words** (`preview(...) pub unit ...`). Consistent with keys, but there is no modifier slot inside a
  body, the closed modifier set would grow with every mark, and a modifier word cannot be declared by a user. Rejected.
- **Only the external member table** (XIP-0003 as drafted). Invisible to readers and unavailable to user libraries.
  Rejected: the text is the single source, the table is generated.
- **The table as the source, attributes checked against it.** Two places to edit for one fact. Rejected.
- **Open names without declaration.** Rust rejects an unknown attribute name, but leaves the attributes of a known
  tool namespace (`rustfmt::`, `clippy::`) to that tool, so the compiler does not check `#[clippy::lint_name]`. Open
  names in XINI would go further: a typo such as `#[depreacted]` would remove a warning without notice. Rejected: an
  undeclared name is an error, and every namespace is a module whose declarations XINI checks.
- **Namespaced names checked by nobody** (protobuf's registry of option numbers). Needs a registry. Rejected for
  declarations in the files themselves.
- **Stage attributes for every library** (Kotlin's opt-in markers). A user library could mark members preview, but XINI
  could not keep the stage's promise for it: no feature table, no lifetime limit, no release notes stand behind the
  mark. Rejected: users get `deprecated` and declare their own attributes.
- **`unsafe` as an attribute** (`#[unsafe("reason")]`, or the `@unsafe("reason")` that script items had). One
  mechanism for every mark, but attributes are inert data, and `unsafe` is an obligation checked at every use: it
  must stand in the syntax of the declaration, as the same prefix on data declarations and script items. Rejected: it
  stays a modifier.
- **Attributes on map entries and list elements.** A map entry would gain a target, but an entry of a value is no
  declaration: it has no path of its own, no override and no use that a warning could label, and a value is data that
  an attribute must not change. Rejected: such a line stays the reserved `XINI0052`; the key that holds the value
  carries the attribute.
- **Resolving `replacement`.** The help could prove that the successor exists, but for an include request resolving it
  asks the host's resolver and turns an untrusted file into a probe of the file system. Rejected: `replacement` is
  checked as syntax only, and include requests are not a form of it.
- **An attribute on one of several units of a line.** Applying it to the first one is short, but the reader cannot see
  which name carries it, and a reformatted line moves it. Rejected: the unit or variant stands alone on its line.
- **Warnings in every includer while the feature is preview.** A library could reach every user at once, but a file
  that has not enabled an unfinished feature would see its effect. Rejected: until the feature is stable, only files
  that enable it are warned.
- **Making `@deprecated` and `@allow` errors at version 1.1.** Frees `@` sooner, but a minor version only adds: a line
  valid under 1.0 keeps its meaning under 1.1. Rejected: `@` stays until version 2.
- **Leaving `@deprecated` and `@allow` inert.** No output changes, but the 0.1.0 documentation would stay wrong and the
  two spellings would differ in meaning. Rejected.
- **Blank lines between an attribute and its target** (allowed in Rust). An edit that inserts a line would silently move
  an attribute to another declaration. Rejected: the attribute must touch its target.
- **Several attributes in one bracket** (`#[a, b]`, as in C#). Shorter, but one attribute per line keeps diffs and the
  line-oriented reader simple. Rejected.
- **A trailing form** (`port = 1 #[a]`). After a value, ` #` starts a comment. Rejected.
- **Attributes inside conditional groups** (Rust `cfg_attr`). A symbol could switch a stage or a deprecation. Rejected.
- **Stable at version 1.1 directly.** Freezes the declaration grammar and the Java view before use. Rejected for
  preview.

## Prior art

- **Rust attributes** ([reference](https://github.com/rust-lang/reference/blob/master/src/attributes.md),
  [stability attributes](https://github.com/rust-lang/rustc-dev-guide/blob/master/src/stability.md)): outer `#[...]`,
  inner `#![...]`, inert and active kinds; `unstable` and `stable` only in crates with `staged_api`. XINI takes the
  form and the reservation of stage marks to the standard library; it avoids active attributes and silent tool names.
- **Kotlin opt-in** ([opt-in requirements][opt-in-requirements]): libraries declare their own markers. XINI takes "a
  mark is declared before it is used"; it avoids user-defined stages.
- **Java `@Deprecated` and `@PreviewFeature`** ([`Deprecated`][deprecated], [`PreviewFeature`][previewfeature]):
  deprecation is open to all, preview marks are internal to the JDK. XINI draws the same line.
- **Swift `@available`** ([attributes][attributes]): labelled arguments and `renamed` for a fix. XINI takes labelled
  arguments and `replacement`; it keeps stages in separate names.
- **C# attributes** ([general attributes][general-attributes], [Experimental][experimental]): attributes are declared
  classes whose valid targets are part of the declaration. XINI takes declared targets (`on`); it avoids attributes as
  code.
- **Python PEP 702** ([PEP 702](https://github.com/python/peps/blob/main/peps/pep-0702.rst)): checkers report every use
  of a deprecated name. XINI takes the warning at each use; it avoids decorators that run code.
- **Nim pragmas** ([manual](https://github.com/nim-lang/Nim/blob/devel/doc/manual.md)): one syntax for inert marks,
  user pragmas and macro pragmas. XINI avoids a syntax whose reader cannot tell which one runs code.
- **Elixir module attributes** ([module attributes][module-attributes]): `@doc` before the next definition. XINI takes
  the placement before the next declaration.
- **Go and TypeScript** ([Go doc comments][go-doc-comments], [JSDoc][jsdoc]): deprecation in comments. XINI avoids
  meaning in comments; XIP-0002 already rules it out.
- **JSON Schema and protobuf** ([validation vocabulary][validation-vocabulary], [options registry][options-registry]):
  annotations that assert nothing; open options need a registry. XINI takes inert annotations and replaces the registry
  by declarations.

[opt-in-requirements]: https://github.com/JetBrains/kotlin-web-site/blob/master/docs/topics/opt-in-requirements.md
[deprecated]: https://github.com/openjdk/jdk/blob/master/src/java.base/share/classes/java/lang/Deprecated.java
[previewfeature]: https://github.com/openjdk/jdk/blob/master/src/java.base/share/classes/jdk/internal/javac/PreviewFeature.java
[attributes]: https://github.com/swiftlang/swift-book/blob/main/TSPL.docc/ReferenceManual/Attributes.md
[general-attributes]: https://learn.microsoft.com/en-us/dotnet/csharp/language-reference/attributes/general
[experimental]: https://github.com/dotnet/csharplang/blob/main/proposals/csharp-12.0/experimental-attribute.md
[module-attributes]: https://github.com/elixir-lang/elixir/blob/main/lib/elixir/pages/getting-started/module-attributes.md
[go-doc-comments]: https://github.com/golang/website/blob/master/_content/doc/comment.md
[jsdoc]: https://github.com/microsoft/TypeScript-Website/blob/v2/packages/documentation/copy/en/javascript/JSDoc%20Reference.md
[validation-vocabulary]: https://github.com/json-schema-org/json-schema-spec/blob/main/specs/jsonschema-validation.md
[options-registry]: https://github.com/protocolbuffers/protobuf/blob/main/docs/options.md

## Open questions

None. The questions of the draft are settled:

- **Documentation** is no attribute. XIP-0005 adds `///` and `//!` at the data level; the name `doc` stays reserved.
- **Rewriting old spellings** is a quick fix of the language server. `xini migrate` does not rewrite `@name` or the
  modifier `deprecated("m")`, because both stay valid at every version 1.x.
- **Parameter types** are `string`, `bool`, `long` and `List<string>`, each optional with `?`. A data enum as a
  parameter type can follow in a later version without changing a declaration written today.
- **Attributes of declarations in Java.** Types, units, variants and script items have no view in the facade, and their
  attributes get none. Tools read them from the syntax views.
