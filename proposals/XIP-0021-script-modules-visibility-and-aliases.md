# XIP-0021: Script modules, visibility and aliases

| Field | Value |
|---|---|
| XIP | 0021 |
| Title | Script modules, visibility and aliases |
| Project | Kabuki |
| Author | Erik Pförtner |
| Status | Draft |
| Target | 0.3.0 |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

A file gains a data-level `use` line, `use xini.types::Port`, so that key annotations can name a library or module
type by its short name; script code gains inline modules (`mod`), glob imports, re-exports (`pub use`) and
`const fn`. The long qualified names of the 0.2.0 standard library are the first real demand for this; library
authors get a way to arrange names without moving items. The reserved words `priv`, `crate` and `static` become
guiding words with a help, because XINI does not need them.

## Motivation

**Annotations spell every qualified name in full.** A key annotation is data and is read in every permission mode;
`use` is an item of a `script { }` block and does not reach it in 0.1.0. Both files load or fail as shown (probed):

```xini
#xini 1
#module app.game
pub unit Ticks: long { t = 1, sec = 20t, minute = 60sec }
```

```xini
#xini 1
#include 'units.xini'

[spawn]
respawn: app.game::Ticks = 30sec
grace: app.game::Ticks = 1minute
shield: app.game::Ticks = 5sec
```

The second file loads; writing `script { use app.game::Ticks; }` and `respawn: Ticks = 30sec` instead is `XINI1100`
"unknown type `Ticks`". At 1.1 the script `use` reaches annotations (XIP-0001), but only in a file that runs its
scripts; most configuration files have none. With XIP-0001 every annotation of a library type takes this form, `port:
xini.types::Port = 8080`, and the library's own open question 9 leaves a short form to a later proposal.

**Library authors cannot arrange names.** The script language has no re-exports, no glob imports and no
namespaces inside a file. A named file that grows has two choices: one flat namespace, or a split into several
files whose users must each learn which file holds which name. XIP-0001 states the consequence: a function of 0.1.0
cannot leave the prelude within a major version, because nothing could re-export it. The forms are rejected today:

| Text in `script { }` | 0.1.0 |
|---|---|
| `mod net { }` | `XINI2105` "`mod` is reserved for a later version of XINI" |
| `use app::*;` | `XINI2100` "expected a name, found `*`", help "there are no glob imports" |
| `pub use app.base::Env;` | `XINI2100` "expected `fn`, `struct`, `enum`, `const` or `type`, found `pub`" |
| `const fn kib(n: long) -> long = n * 1024L;` | `XINI2100` "expected a name, found `fn`" |

**Constants cannot share logic.** A `const` initialiser calls no `fn` item (`XINI2317`), so two constants that
scale the same way repeat the arithmetic.

## Design

### Overview

| Part | Feature | Level |
|---|---|---|
| data-level `use` lines | `syntax.use` | data, every permission mode |
| `mod`, glob imports, `pub use` | `scripts.modules` | script items |
| `const fn` | `scripts.const_fn` | script items |
| `priv`, `crate`, `static` become guiding words | none, stable at 1.1 | script lexer |

All three features enter at **preview** in release line `0.3` with the lowest language version 1.1.

### Data-level `use` lines

```
use-line   = "use" blank+ use-target [ blank+ "as" blank+ IDENT ] { blank } [ comment ] eol ;
use-target = module-name "::" IDENT { "::" IDENT } | module-name "::" "*" ;
```

`module-name` is the dotted name of chapter 10's qualified type names (`app.game`, `xini.types`).

- **Where.** A `use` line stands in the body of the file before the first section header, as a unit declaration
  does (`XINI8210` otherwise). It is data: it is read in every permission mode, `deny` and `text` included.
- **What it names.** A type that exists in every script mode: a `pub` quantity type, and with XIP-0001 a library
  `enum` or restricted `type`. Naming a script item (`fn`, `struct`) is `XINI8211`: those exist only in `allow`
  files and are imported by the script `use`.
- **Scope.** The imported name is visible in every annotation of the file and in every script of the file, as if a
  script `use` of the same target were written in a `script { }` block. With a quantity type it brings its unit
  names into the lookup of postfix units, as the script `use` does.
- **Glob.** `use xini.types::*` imports every name the line could import one by one.
- **Rank.** The lines join the rank of names of XIP-0001, strongest first:
  1. names that the file declares, and names that a line imports by name;
  2. names of a glob over a module of a user or of a host prefix;
  3. names of the library: those of a glob over a library module (`xini.*`), and the prelude. The member that arrived
     in the lower version wins; with equal versions the glob comes before the prelude.
- **Conflicts.** A name that a `use` line imports by name, and that the file declares or another `use` line imports, is
  `XINI8212` at the line. The `use` of a `script { }` block keeps its own code for the same mistake, `XINI2203`. A name
  that two globs of one place provide is ambiguous only where it is used (`XINI8213` there); for two library modules
  only when both members arrived in one version.
- **The library stays free to grow.** A name that a library module gets later takes no name from the file, from a user's
  module or from an older member of the library. Two library modules may have one name for two things.
- **A user's module can hide a library name.** When `shop` gets a new `pub fn clamp`, a file with `use shop::*;` calls
  that one from then on. This is no error, because the author of the file chose the glob. The editor shows a hint at the
  glob: "`clamp` is also in `xini.prelude`". Who wants no surprise imports by name.
- **Globs and patterns.** A bare word in a pattern never looks at a glob. Otherwise a constant that a module gets later
  would turn a binding into a comparison, without any message. A constant in a pattern is imported by name or written
  with its module.
- **Globs and qualifiers.** Before `::`, a type that a glob provides comes after the modules that the file sees, so a
  new type never hides a module.
- **Names of the prelude.** A line may import a name that the prelude has. When `shop` declares `pub unit List`, the
  annotation `List` after `use shop::List` is the one of the shop, and the built-in type is `xini.prelude::List`. The
  name of a primitive type is `XINI8212`. `use xini.prelude::*` is allowed and changes nothing.
- **Not reached.** Included files and includers do not see a file's `use` lines; each file states its own.

```xini
#xini 1.1
#feature preview syntax.use for 0.3
#include 'units.xini'
use app.game::Ticks

[spawn]
respawn: Ticks = 30sec
grace: Ticks = 1minute
shield: Ticks = 5sec
```

The text `use x::Y` is not a key line: a key needs `=` or a value, and at XINI level `use app.game::Ticks` is
`XINI1300` "unknown modifier `use`" in 0.1.0 (probed). The directive form `#use` is not used, because a `#` line that
is not a known directive is a comment and `#use app.game::Ticks` loads silently today (probed).

### Inline modules: `mod`

```
mod_item = [ "pub" ] "mod" IDENT "{" { item } "}" ;
```

- A `mod` groups items inside a `script { }` block. Modules nest; each level counts toward the script nesting bound
  (`XINI2118`).
- **Names.** Inside the file an item of `mod net` is `net::Endpoint`. From another file it is
  `app.base::net::Endpoint` when the file is named, the module is `pub mod`, and the item is `pub`.
- **Visibility.** An item without `pub` is visible inside its module and the modules nested in it. `pub` makes it
  visible to the enclosing scope; `pub mod` with `pub` items, in a named file, exports it.
- **Lexical scope.** Code inside a module sees the names of every enclosing module and of the file, as a Java nested
  class sees the names of its outer class. There are no `self::` or `super::` paths: `self` and `super` are anchors
  of the configuration and keep that meaning.
- **Collisions.** A `mod` named like a single-segment file module visible to the file, or like a reserved qualifier
  (`host`, `clock`, `random`, `env`), is `XINI8214`.

### Glob imports

`use app.base::*;` in a `script { }` block imports every `pub` item of the module, and of an inline module
`use net::*;`. The rank and the conflict rules are those of the data-level glob: an explicit import or a declaration
wins, and a name that two globs of one place provide is `XINI8213` where it is used. An inline module counts as a user's
module. Java's `import app.base.*;` has the same rule for explicit imports. Unlike in Java, a glob also wins over the
names that are visible without an import. A glob that brings in `assert` or another check function hides it, so the line
is the warning `XINI2814`, which `@allow("shadowed-check")` switches off.

### Re-exports: `pub use`

```
use_item = [ "pub" ] "use" path [ "as" IDENT ] ";" ;
```

- `pub use app.base::Env;` in the named file `app.facade` makes `app.facade::Env` another name of the same item:
  the same type, equal values, one declaration. It is not a copy.
- The target must be `pub` (`XINI2204` otherwise) and in the visible set of the re-exporting file, as for every `use`.
- A glob re-export `pub use app.base::*;` is `XINI8215`. A library lists what it re-exports, so that its public names
  can be read from its text and checked between versions.
- A re-export in a file without `#module` is the warning `XINI2812`, as `pub` there is today.
- **The prelude** of XIP-0001 does not re-export: its members stay declared in it, and the rule that a function of
  0.1.0 does not leave the prelude within a major version stays. Library modules may re-export each other's names. A
  re-export is the same item, so it is no second thing of that name.

For a Java reader: `pub use` is what a Java package cannot do; the closest is a module's `requires transitive` for
whole packages, or a subclass that only renames.

### `const fn`

```
fn_item = { attribute } [ "pub" ] [ "const" ] "fn" IDENT ... ;
```

A `const fn` is an item function whose body is a constant expression of 0.1.0 plus calls of other `const fn` items:
it reads no key, calls no ordinary `fn`, no host function and no capability (`XINI8216`). It may be called from a
`const` initialiser, and from every place where an ordinary `fn` may be called. Constants are still evaluated once
at load, in dependency order, under the load budget; a trap is `XINI3024` as today. Recursion is bounded by the call
depth limit.

```xini
#xini 1.1
#feature preview scripts.const_fn for 0.3
#scripts allow
script {
    const fn kib(n: long) -> long = n * 1024L;
    const READ_BUFFER: long = kib(64L);
    const WRITE_BUFFER: long = kib(256L);
}

[io]
read_buffer: long = ${ READ_BUFFER }
```

### Guiding words `priv`, `crate`, `static`

The words stay unusable as names; their error moves from "reserved for a later version" to a guiding word
(`XINI2106`) at language version 1.1:

| Word | Help |
|---|---|
| `priv` | "items are private unless marked `pub`; remove `priv`" |
| `crate` | "XINI has no crates; a named file is the unit: write `app.base::Name`" |
| `static` | "write `const` for a constant; XINI has no mutable global state" |

### Java API

None. Module structure is script and data syntax; the facade exposes neither.

### Command line

`xini check` reports the new codes; `--enable-preview=syntax.use`, `scripts.modules` and `scripts.const_fn` grant
the features. `xini fmt` keeps `use` lines in the order written. `xini migrate` may offer to replace a qualified
annotation by a `use` line once `syntax.use` is stable; it does not do so by default.

### Language server

Go to definition and hover follow a `use` line and a re-export to the declaring item. Completion after `::` offers
the `pub` names of a module, inline modules included. Unused `use` lines are dimmed as the script `use` is.

### Diagnostics

Numbers are provisional, in the block `XINI8210`-`XINI8219`.

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI8210` | error | a `use` line must stand before the first section | "move it above `[{section}]`" |
| `XINI8211` | error | `{name}` is a script item; a `use` line names types only | "import it with `use` inside `script {{ }}`" |
| `XINI8212` | error | the `use` line brings `{name}`, which is imported twice, or declared in this file, or the name of a primitive type | "rename one with `as`" |
| `XINI8213` | error | `{name}` is provided by `{a}::*` and `{b}::*` | "import it by name: `use {a}::{name}`" |
| `XINI8214` | error | module `{name}` collides with {a file module, a reserved qualifier} | "choose another module name" |
| `XINI8215` | error | glob re-exports are not allowed | "list the names: `pub use {module}::Name;`" |
| `XINI8216` | error | a `const fn` cannot {read a key, call `{fn}`, call the host} | "make `{fn}` a `const fn`, or compute the value in a `${{ }}`" |
| `XINI8217` | lint `unused-use`, warn | `{name}` is imported but never used | "remove the line" |

At stabilization `XINI8210`-`XINI8212` take the next free codes of the type block `XINI1100`-`XINI1199` (they are
raised by the data layer), the others the next free codes of the item block `XINI2200`-`XINI2299` and of the lint
block `XINI2800`-`XINI2899`.

## Versioning

- **Features.** `syntax.use`, `scripts.modules` and `scripts.const_fn` enter at **preview** in release line `0.3`,
  each with the lowest language version 1.1. A file uses them with `#feature preview <name> for 0.3` and the host's
  grant.
- **Older files.** At version 1.0 and without the feature line, every form stays the error it is in 0.1.0: a
  `use` line is `XINI1300`, `mod` is `XINI2105`, `*` and `pub use` and `const fn` are `XINI2100`. Where recognition
  applies (the word `use` at the start of a line before the first section, and the three script shapes above, all
  already detected by the stable parser), the report is `XINI0228` naming the feature.
- **Guiding words.** `priv`, `crate` and `static` are guiding from language version 1.1 on; a `#xini 1` file keeps
  `XINI2105`. Both are errors on the same token.

## Compatibility

Every new form is an error in 0.1.0 (tables under Motivation and Versioning). `#use` stays a comment, untouched. A
script `use` keeps its meaning and still does not reach annotations; the data-level line is the one form that does.
XIP-0001's prelude is unchanged. `INI-1` is untouched: an INI-level file has no annotations, no `use` lines and no
scripts, and its text means what it meant.

## Security

- **Authority.** None added. A `use` line names a type the file could already name by its qualified path; the
  visible set (`XINI2513`) and the include rules are unchanged, so no file reaches a module it could not reach.
- **Secrets.** A re-exported item is the same item; its taint and its `secret` declaration go with it.
- **Limits.** Module nesting counts toward the script nesting bound; `const fn` calls run under the load budget and
  the call depth limit; glob lookups are bounded by the number of `pub` names of the visible modules.
- **Supply chain.** None. Re-exports make a library's public names explicit, which helps a reviewer see what it
  exposes.

## Conformance

| Group / case | Expectation |
|---|---|
| `core/names/use-line.values` | `use app.game::Ticks` then `respawn: Ticks = 30sec`; `as` renaming; glob |
| `core/names/use-line-errors.diagnostics` | after a section `XINI8210`; a script item `XINI8211`; duplicate `XINI8212`; glob ambiguity `XINI8213` at the use |
| `core/names/use-line-deny.values` | a `use` line works in a `#scripts deny` file |
| `core/names/hash-use-comment.values` | `#use app.game::Ticks` stays a comment |
| `script/items/modules.results` | `net::Endpoint` in the file, `app.base::net::Endpoint` from an includer, lexical scope |
| `script/items/module-errors.diagnostics` | a private item from outside `XINI2204`; a `mod env` `XINI8214` |
| `script/items/globs.results` | explicit import wins over a glob; ambiguity reported only at a use; a glob that provides `clamp` wins over the prelude |
| `script/items/globs-later-member.results` | with a test member `Foo` that a library module gets at 1.2, a file with globs over that module and over a user module with `Foo` has the same result at 1.1 and at 1.2; the same for a file that uses `Foo` of another library module, or of the prelude, since 1.1 |
| `script/items/globs-equal-version.diagnostics` | with two test library modules that both have `Foo` since 1.1, `Foo` behind both globs is `XINI8213`; imported by name it loads |
| `script/items/globs-user-module.results` | a user module with `pub fn clamp` behind a glob hides the one of the prelude without a diagnostic |
| `script/items/globs-pattern.results` | with a constant `PI` in a module behind a glob, `match 4 { PI => PI }` is `4`; after `use app.base::PI` the word is the constant |
| `script/items/globs-check-function.diagnostics` | a glob over a module with `pub fn assert` is `XINI2814` at the line |
| `core/names/use-line-prelude.values` | after `use app.game::List` the annotation `List` is the module's type and `xini.prelude::List<int>` the built-in one; `use app.game::Ticks as int` is `XINI8212` |
| `script/items/reexports.results` | `app.facade::Env` equals `app.base::Env`; values compare equal |
| `script/items/reexport-errors.diagnostics` | glob re-export `XINI8215`; re-export of a private item `XINI2204` |
| `script/items/const-fn.results` | constants calling `const fn`; dependency order; a trap is `XINI3024` |
| `script/items/const-fn-errors.diagnostics` | a key read or an ordinary call in a `const fn` is `XINI8216` |
| `script/parsing/guiding-words.diagnostics` | `priv`, `crate`, `static` at 1.1 are `XINI2106` with the helps; at 1.0 `XINI2105` |
| `script/items/modules-feature-off.diagnostics` | each form without its feature is `XINI0228` |

## Alternatives

- **Do nothing.** Annotations keep the qualified names. Rejected: the 0.2.0 library makes them long and frequent,
  and libraries cannot evolve their structure without breaking users.
- **Let the script `use` reach annotations.** Rejected: annotations are data and must work in `deny` files, where
  script items do not exist; a script block would then change the meaning of data.
- **A `#use` directive.** Rejected: `#use` is a comment today, and a minor version only adds.
- **Type aliases at data level** (`type Port = xini.types::Port`). Rejected: a second way to declare names; `use ...
  as` already renames.
- **Rust's module tree with `self::`, `super::`, `crate::`.** Rejected: `self` and `super` are configuration
  anchors, and a file is already the unit. Lexical scope is simpler and matches Java nested classes.
- **Glob re-exports.** Rejected: a library's public names should be readable from its text.

## Prior art

- **Java.** Single-type imports shadow type-import-on-demand declarations, and an on-demand name that two imports
  provide is an error only when used ([JLS 7.5][jls-imports], [JLS 6.4.1][jls-shadowing]). XINI takes both rules for
  globs. In Java the names of `java.lang` have the rank of such an import, so a new one can make a glob ambiguous, as
  `Record` did ([JEP 395][jep-395]); XINI puts the prelude below every glob. Java has no re-export of single names.
- **Rust.** `mod`, `use` with globs, and `pub use` re-exports ([Reference, Use declarations][rust-use]); `const fn`
  may be called in constant contexts ([Reference, Constant evaluation][rust-const]). XINI takes the forms; it avoids
  path roots `self::`, `super::` and `crate::` and visibility levels such as `pub(crate)`.
- **Kotlin.** Import aliases with `as` and star imports ([Packages and imports][kotlin-imports]). XINI takes `as` on
  data-level lines.
- **TypeScript.** `export { x } from "./m"` re-exports names without copying them
  ([Modules][ts-modules]). XINI's `pub use` has the same meaning; it rejects the glob form `export *`.

[jls-imports]: https://docs.oracle.com/javase/specs/jls/se25/html/jls-7.html#jls-7.5
[jls-shadowing]: https://docs.oracle.com/javase/specs/jls/se25/html/jls-6.html#jls-6.4.1
[jep-395]: https://openjdk.org/jeps/395
[rust-use]: https://doc.rust-lang.org/reference/items/use-declarations.html
[rust-const]: https://doc.rust-lang.org/reference/const_eval.html
[kotlin-imports]: https://kotlinlang.org/docs/packages.html
[ts-modules]: https://www.typescriptlang.org/docs/handbook/modules/reference.html

## Open questions

1. **Placement of `use` lines.** Default: before the first section header, like unit declarations. Allowing them
   anywhere at file scope would let a `use` appear after the annotations it serves.
2. **Data-level glob.** Default: allowed, with the ambiguity rule. A stricter design allows only names.
3. **Re-exports from the prelude.** Default: none; the prelude's rule stays. A later change could move heavier
   functions to `xini:math` and re-export them from the prelude.
4. **`const fn` in patterns.** Default: no; a pattern holds literals and constants, and a constant may call a
   `const fn`.
5. **Glob imports at all.** Default: yes in both levels, because the library modules have many short names. The
   lint `unused-use` keeps them honest.
6. **Code numbers.** Provisional; a number taken when this is built moves to the next free number of the same block.
