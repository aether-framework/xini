# XIP-0002: Unsafe

| Field | Value |
|---|---|
| XIP | 0002 |
| Title | Unsafe |
| Project | Samurai |
| Author | Erik Pförtner |
| Status | Draft |
| Target | 0.2.0 |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

From version 1.1 on, the author of a file, a key, a data declaration or a script item can mark it `unsafe`, so that
every use needs an explicit, local `unsafe` at the use site: on the write of a key, before a type, on the include, in
an `unsafe { }` block in script code, or, for layers that cannot write a modifier, in the host's allowance of the
path. A host that says nothing denies every unsafe use; it may choose to be warned instead, and it may allow uses per
module or per include prefix. `unsafe` arrives as the preview feature `syntax.unsafe` (XIP-0003).

## Motivation

A XINI file cannot do more than the host grants. It can still be dangerous to use. A shared defaults module that
binds every network interface is legal, loads, and gives no sign of its risk where it is included:

```xini
#xini 1
#module acme.dev

[server]
host = "0.0.0.0"
tls = false
```

```xini
#xini 1
#include 'dev.xini'

[server]
port = 8080
```

The second file loads without a diagnostic, and `server.host` reads as `0.0.0.0`. The include is one line that looks
like any other include. The same holds for other members that a company or a user may need and that are risky by
design:

- a permissive type next to a strict one, such as a URL type that also takes `http:` and `file:` for local
  development, next to one that takes `https` only;
- a script function whose precondition the language cannot check, or that wraps a `@volatile extern fn` and so makes
  every caller non-deterministic;
- a key whose value turns a protection off (`tls_verify = false`), which the host reads in Java.

Today such risk lives only in documentation. Nothing at the use site says that the author of the use has seen it, no
host can refuse it, and the audit (`XiniAudit`) has no row for it.

There is no form for it either. Every candidate is an error in XINI 0.1.0 (probed): `unsafe port = 1`, `unsafe [s]`
and `unsafe pub type Local: int { min = 0 }` are `XINI1300` (unknown modifier `unsafe`), and so are
`unsafe(false) v: bool = true` and `unsafe(NONE, LEGACY) c: string = "x"`; `origin: unsafe uri = "http://x"` is
`XINI1101` (malformed type);
`unsafe("r") pub unit Foo { a = 1 }` is `XINI1120`; `#include unsafe 'dev.xini'` and `#include? unsafe 'dev.xini'`
are `XINI0220`; `#include 'dev.xini' unsafe` is `XINI1402`. In an `allow` file with an `allow` ceiling,
`k: int = ${ unsafe { 1 } }` is `XINI2106` ("`unsafe` is not part of XINI script"), with `XINI2201` and `XINI2100`;
`@unsafe("r") fn f() -> int = 1;` in a `script { }` block is `XINI2116` (unknown attribute); `unsafe("r") pub fn
f() -> long { 1 }` and `unsafe fn f() -> int = 1;` are `XINI2100` (expected an item), and `unsafe fn f() -> int = 1`
in key position is `XINI0031`.

0.1.0 also reserves the directive name `#unsafe` without function. It is `XINI0221` with the message "the directive
#unsafe is reserved for a later XINI version" and the help "remove the line; this XINI version does not support it".
That protects files at version 1.0: a 1.0 file that writes `#unsafe "reason"` gets an error, in 0.1.0 and in every
later release, and never believes itself marked while a loader reads the line as a comment. A file at version 1.1
needs no such protection, because 0.1.0 rejects its header (`XINI0001`).

## Design

### Overview

Two forms, which never imply each other:

- **A mark** defines an obligation. A file, a data declaration and a script item are marked with a reason:
  `#unsafe "reason"` on a file, `unsafe("reason")` before a data declaration and before a script item.
  A key is marked on its declaring definition, in one of exactly two forms that say in the syntax what is unsafe:
  `unsafe k: T = d` (the key as a whole) or `unsafe(v1, v2) k: T = d` (only the listed values). The thing marked is
  an **unsafe member**.
- **An opt-in** discharges the obligation at one use. It never carries a reason: the modifier `unsafe` on a write of
  a marked key, the word `unsafe` before a type in an annotation or a declaration head, `#include unsafe` on an
  include, the block `unsafe { ... }` in script code, and, for an INI-level layer, a host-supplied value and a read
  from Java, the host's allowance of the path (`XiniLoader.Builder.allowUnsafe`). A read from Java may instead opt in
  at the read itself, through the view `config.unsafe()`.

A use of an unsafe member without an opt-in is an error. A mark never opts in for anything, and an opt-in never
marks anything: a function marked `unsafe("...")` still writes `unsafe { }` around the unsafe calls in its body, a
file marked `#unsafe "..."` still writes `#include unsafe` for an unsafe file it includes, and a member that uses an
unsafe member either opts in, or marks itself and still opts in. A mark is a promise to the consumers of a member:
the declaration itself needs no opt-in, but every use, also in the declaring file, does.

**Nothing is implied.** Which keys and which values are unsafe is written in the syntax of the declaration, never
derived from a default, a type or a comment. A reader who sees `unsafe(false) tls_verify: bool = true` knows that
`false` is the unsafe value; a key without a mark has no unsafe value.

**An opt-in encapsulates.** A member that opts in for its uses and is not marked itself is safe: a `pub fn` whose
body calls a marked function inside a closed `unsafe { }` block, or a key that is not marked and whose annotation
names a marked type after the word `unsafe`. Its author has taken on the risk. Calling, reading or overriding such a
member is no unsafe use, needs no opt-in and is never judged by the host's policy; only the inner use, where the
opt-in is written, is. This is Rust's model: a safe function that contains an `unsafe` block is safe to call.

**The host decides** about each direct use, for each load: allowed, warned about or denied. A host that says nothing
denies. It may allow or be warned about the uses of one module or of one include prefix only ("deny everything but
my own module"). Every mark and every direct use is listed by the audit, also the inner uses that a safe member
encapsulates.

This applies to every author alike: the standard library, modules under a host prefix and a user's own files. The
mark makes risk visible and auditable; it grants no authority.

`unsafe` states risk, not maturity. Whether a feature is final is a separate concept with its own words, host
switches, audit rows and lifecycle (XIP-0003). No `unsafe` form enables a preview feature, and no preview opt-in
discharges an `unsafe` obligation. A member can be final and unsafe, or preview and safe. The forms of this proposal
are themselves the preview feature `syntax.unsafe` (see Versioning): a file that marks or opts in requests that
feature with a `#feature` line, and the host enables it, before any rule below applies. That consent is about
maturity and is separate from every opt-in of this proposal.

### What can be marked

| Member | Mark | Who can use it |
|---|---|---|
| a file (named or unnamed) | `#unsafe "reason"` in its header | every file that includes it; the host that loads it as the root |
| a data key, as a whole | modifier `unsafe` on its declaring definition | every layer that overrides it, every script that reads it, the host program |
| some values of a data key | modifier `unsafe(v1, v2, ...)` on its declaring definition | every layer and script that writes one of the values, the host program when it supplies or writes one |
| a quantity type, a data enum, a restricted type | `unsafe("reason")` before the declaration head | every place that chooses the type (below) |
| a script item (`fn`, `struct`, `enum`, `const`, `type`), a method or associated function of an `impl` block | `unsafe("reason")` before the item's head | every script that names it, calls it or matches on it |

```
unsafe-directive = "#unsafe" blank+ ( string | raw-string ) ;
decl-mark        = "unsafe(" { ws } ( string | raw-string ) { ws } ")" ;      (* before a data declaration *)
item-mark        = "unsafe(" { ws } ( string | raw-string ) { ws } ")" ;      (* before a script item *)
item             = { attribute } [ item-mark ws { ws } ] [ "pub" ws { ws } ]
                   ( fn_item | struct_item | enum_item | const_item | type_item )
                 | { attribute } ( impl_item | use_item | extern_item ) ;
method-entry     = { attribute } [ item-mark ws { ws } ] method ;             (* inside an impl block *)
key-modifier     = "unsafe"                                                    (* key mark or write opt-in *)
                 | "unsafe(" { ws } mark-value { { ws } "," { ws } mark-value } [ { ws } "," ] { ws } ")" ;
mark-value       = literal | variant ;                                         (* of the key's declared type *)
annotation       = ":" { ws } [ "unsafe" blank+ ] type ;                       (* opt-in in a type position *)
```

As for every modifier with arguments, the argument list opens directly after the word, without a blank.

- **The reason** of a file, declaration or item mark is mandatory: 1 to 200 characters after trimming blanks, with no
  control character (`U+0000` to `U+001F`, `U+007F` to `U+009F`) and no bidirectional formatting character
  (`U+061C`, `U+200E`, `U+200F`, `U+202A` to `U+202E`, `U+2066` to `U+2069`). Diagnostics, hover and the audit show
  it in full, never cut, in the code font of the output. A mark without a reason, with a reason outside these
  bounds, with two arguments or with a value that is not a string is `XINI8005` (`XINI8000` for the directive). A key
  mark carries no reason: its form states what is unsafe.
- **No mark depends on a symbol.** `#unsafe` belongs to the placement class of `#module` and `#scripts`: header
  only, outside every conditional group, at most once (`XINI0210`, `XINI0211`, `XINI0212`). Nothing but a trailing
  comment may follow the string (`XINI8000`). The same holds for every other mark: a key mark, a declaration mark and
  `unsafe("reason")` before a script item inside a conditional group (`#if` to `#endif`) is `XINI8005`, also in an
  active branch. Otherwise whoever defines the symbol could switch the mark off. Opt-ins may stand in conditional
  groups; they discharge only their own uses.
- **Data declarations.** In a file that enables the feature, the recognition patterns of `unit`, `enum` and `type`
  declarations gain one prefix, `unsafe(...) _`, which marks the declaration:
  `unsafe("accepts plain HTTP") pub type AnyUrl: uri { schemes = ["http", "https", "file"] }`. A matched line is
  committed, as for every declaration pattern. A declaration that uses a marked type opts in where it names it, in
  the type position: `pub type Local: unsafe acme.units::Raw { min = 0Raw }`. A bare `unsafe` before a declaration
  head is `XINI8005` with the help "write `unsafe` before the base type".
- **Script items.** `item-mark` and `method-entry` extend the item grammar of chapter 12. The mark is a prefix of the
  item's head, as on a data declaration: after the item's attributes, before `pub` and the item keyword,
  `unsafe("accepts any host") pub fn raw_host(h: string) -> string { h }`, also before a method or an associated
  function in an `impl` block. In a file that enables the feature, `unsafe(` at the start of an item is the mark; a
  bare `unsafe` there (`unsafe fn`) stays `XINI2106`. Before an `extern` item (`unsafe("r") extern fn ...`), a `use`
  item and an `impl` block itself the mark is `XINI8005`: a host function is the host's own code, and its risk is the
  host's decision. `@unsafe("reason")` is no form of this proposal: it stays `XINI2116`, unknown attribute, and in a
  file that enables the feature its help names the prefix.
- **Overrides.** Files, data declarations and script items are never overridden, so their mark never changes between
  definitions. Keys follow the rules of the next section.

A mark in a place that cannot carry one has exactly one code per form:

| Form | Code |
|---|---|
| `unsafe(...)` before a section header, an entry-form `fn` or `mut fn`, a `check`, a `script { }` block | `XINI1304` (modifier not applicable) |
| `unsafe("r")` before an `extern` item, a `use` item, an `impl` block | `XINI8005` |
| `@unsafe("r")` before any script item | `XINI2116` |
| a mark inside a conditional group | `XINI8005` |
| a malformed reason or value list | `XINI8005`; `XINI8000` for `#unsafe` |

A section is reached by marking its keys; a function that other files call is a `pub fn` item.

### What counts as a use

A use is a place in a file that **chooses** an unsafe member: it names it, includes it, calls it, or writes it. The
file that chooses it decides, by the rule that XIP-0001 gives for library members. A member's own declaration is not
a use; every other place in the declaring file that chooses it is.

| Use | Example | Opt-in |
|---|---|---|
| an include of a marked file | `#include 'acme:dev.xini'` | `#include unsafe 'acme:dev.xini'` |
| the root file of a load is marked | `xini check dev.xini`, `loader.load(dev)` | the host's policy (below) |
| a type annotation naming a marked type | `origin: acme.types::AnyUrl = "http://localhost"` | `origin: unsafe acme.types::AnyUrl = ...` |
| a `type` declaration whose base is a marked type | `pub type Local: acme.units::Raw { min = 0Raw }` | `pub type Local: unsafe acme.units::Raw { ... }` |
| a write in a XINI file of a key marked as a whole, or of a listed value: a data key or a computed key | `tls_verify = false` over `unsafe(false) tls_verify: bool = true` | `unsafe tls_verify = false` |
| a write by an INI-level layer or a host-supplied value | `tls_verify = false` in `local.ini` | `XiniLoader.Builder.allowUnsafe("server.tls_verify")` |
| script code: a call of a marked `fn` or method, a path to a marked `const`, a struct literal or variant of a marked type, a pattern naming a variant of a marked enum, a read or write of a key marked as a whole, a write of a value-listed key, a unit literal of a marked quantity type, a call of a value of an `unsafe fn` type | `acme.net::raw_host(x)`, `self.admin_token` | inside `unsafe { ... }` |
| a read or binding of a key marked as a whole, a write of such a key or of a listed value, from Java | `config.getString("server.admin_token")` | `allowUnsafe("server.admin_token")` on the loader, or the view: `config.unsafe().getString(...)` |

Not a use:

- **A safe member that encapsulates.** A call of a `pub fn` that is not marked, whose body uses a marked member inside
  a closed `unsafe { }` block; a read or an override of a key that is not marked, whose annotation opts in for a
  marked type or whose computed value uses a marked member inside a block; an include of a file that is not marked,
  whose own lines opt in. The member's author opted in where the use stands, and that inner use is the only one the
  host's policy judges and the audit lists. Reading such a key from Java needs no opt-in either.
- **A safe value of a value-listed key.** A write of a literal that is not listed, and every read.
- **A value of a declared type.** Reading or overriding a key whose declared type is marked, writing a variant of a
  marked data enum or a unit of a marked quantity type into such a key, or a `file:` URL into a key of a marked
  `AnyUrl`: the type was chosen once, by the place that named it, and that place opted in.
- **A name in a type position of script code.** A `use` item (the names it imports are used where they appear); a
  type in a type position of script code (`let x: acme::Raw = ...`) or in the signature of an entry-form `fn`,
  because the value got its type from an expression, which is a use.
- **A reference to a marked function.** Naming a marked `fn` item or method without calling it yields a value of the
  type `unsafe fn(...) -> R` (below); the call of that value is the use.
- **Existence and enumeration.** `root.has(path)`, `keys()` and section listings in script code, and their Java
  counterparts, reveal that a marked key exists, never its value.
- **A line in an inactive branch** of `#if`, which is never resolved.
- **`#include?` of a missing file.** No file is reached, so nothing is used; the opt-in on that line is not the lint
  `XINI8002`, because the file may exist in another environment.

### Marks and opt-ins on keys

```
modifier = ... | key-modifier ;        (* added to the modifier list of chapter 10, 8.1 *)
```

A key has two forms of mark, and only these two. Both stand on the **declaring definition** of the path, which is
its lowest definition in rank order:

- **`unsafe k: T = d`: the key as a whole is unsafe.** Every write of it needs the opt-in, whatever the value: an
  override in a XINI file, an INI-level layer, a host-supplied value, a script write and a write from Java. Every
  read of it in script code and from Java is a use as well.
- **`unsafe(v1, v2, ...) k: T = d`: only the listed values are unsafe.** A write of a listed value needs the opt-in;
  a write of any other value needs none. A read is no use: the value in the key was either safe or opted in for
  where it was written. Examples: `unsafe(false) tls_verify: bool = true`,
  `unsafe(NONE, LEGACY) cipher: Cipher = MODERN`.

On an override, the bare modifier `unsafe` is the opt-in for that write: `unsafe tls_verify = false`. So the same
word marks on the declaring definition and opts in on every other definition; its place in rank order decides, as
for every protective modifier.

- **The value list** holds only literals and variants of the declared type `T`, each checked against `T` with the
  rules of a value of `T`; the declaring definition must therefore declare its type. An empty list, an element that
  is not a literal or variant of `T`, an element given twice, and an element equal to the declared default `d` are
  `XINI8005`: the default must be safe. A value-list mark on a declaring definition whose value is computed is
  `XINI8005`, because its default is not known before it runs. Equality is the `==` of `T`, so `unsafe(0ms)` on a
  `duration` key also lists `0s`. Predicates such as `unsafe(< 1024)` are not part of version 1.1 (Alternatives).
- **A `secret` key** takes only the whole-key form. A value list on a `secret` key is `XINI8005`, because the
  diagnostic and the audit row of a write would tell which listed value it was.
- **Which writes of a value-listed key need the opt-in.** A literal written in a XINI file or an INI-level file needs
  it exactly when it equals a listed value. A value that is only known when it runs - a computed value (`${ ... }`),
  a write by a script, a host-supplied value - always needs it, because the loader cannot see it before it runs. A
  write from Java needs it when its value equals a listed value.
- **A write of a listed value without the opt-in** is the error `XINI8001`, at load, in `xini check` and in the
  language server alike. It is labelled at the value and points at the declaration with a note that shows the
  `unsafe(...)` list; its help reads "write `unsafe {key} = {value}` if you mean it".
- **An override cannot mark.** `unsafe(...)` on an override is `XINI8006`, and so is a bare `unsafe` on an override
  of a key that is not marked, because its author may have meant a mark that the rank order turned into an override.
  An override keeps the mark of the declaring definition and cannot remove it. So a file never makes a key unsafe
  under the feet of the files below it, and never hides the mark of a key it overrides.
- **An opt-in that reaches nothing** - `unsafe` on a write of a value-listed key whose value is not listed - is the
  lint `XINI8002`.
- **Order of siblings.** Which definition is lowest follows the rank order (chapter 11, rules R1 to R3), so it can
  depend on include order. When a file includes `a.xini`, which marks `k`, and `b.xini`, which defines `k` without a
  mark, the order decides: `b` before `a` makes `a`'s mark an override (`XINI8006` in `a.xini`); `a` before `b` makes
  `b`'s definition an override without opt-in (`XINI8001` in `b.xini`, when the mark covers its value). Both
  diagnostics carry a note at the include lines of the including file, and their help names that file and the other
  order.
- **Applicability.** The key modifiers stand on a data key and a computed key. Before an entry-form `fn` or `mut fn`,
  a `check`, a `script { }` block and a section header they are `XINI1304`; the help names the right form.
- **Class.** On the declaring definition the modifier is protective: it belongs to the path, as `secret` does. On
  an override it describes that one definition and never crosses files.
- `unsafe = 1` and `[unsafe]` stay a key and a section, by the rule of chapter 10, 8.1 that a word followed by `:` or
  `=` is a key.

**Opt-in in a type position.** The word `unsafe` before the type of an annotation opts in for every marked type that
the annotation names, also inside `List<...>`, `Map<string, ...>` and `T?`:
`origin: unsafe acme.types::AnyUrl = "http://localhost"`. The same holds for the base of a `type` declaration. It
reaches nothing else: not the key's value, not the override of a marked key, not other lines. A unit literal that
would select a marked quantity type in a key without a declared type is `XINI8001` with the help "declare the type:
`{key}: unsafe {type} = ...`"; the annotation is the one place where a type is chosen with an opt-in. Before a type
that names no marked type, the word is the lint `XINI8002`.

### Opt-in on an include

```
include = "#include" [ "?" ] blank+ [ "unsafe" blank+ ] path-string ;
```

- `#include unsafe 'x.xini'` and `#include? unsafe 'x.xini'` opt in for the one file the request reaches, if that
  file is marked. The opt-in reaches neither the files that file includes nor any other include line.
- An opt-in on an include that reaches an existing file without a mark is the lint `XINI8002`. With a missing
  optional file it is no lint (see above).
- The word stands before the path. After the path, `unsafe` stays `XINI1402`, as every word there.
- The include opt-in reaches only the file's mark. It does not cover the overrides that the included file makes:
  a XINI file writes `unsafe` on its own lines, and an INI-level file is covered by `allowUnsafe`.

### Opt-in for INI-level layers, host-supplied values and the loader

An INI-level file carries no modifiers (chapter 10, 8.7), and host-supplied values form the top layer, treated like
an INI-level layer (chapter 11, 7.6). Neither can write `unsafe`, yet both can write a marked key. Their opt-in is
the host's allowance of the path, which also opts in for the host's own reads and writes of it from Java:

```java
/**
 * Allows unsafe uses of marked keys for the layers and readers that cannot write {@code unsafe} themselves.
 *
 * <p>Each argument is a path or a path prefix ending in {@code .*}. A write of a marked key by an INI-level file or
 * by a host-supplied value opts in exactly when one argument covers its path; otherwise a write that needs the opt-in
 * is {@code XINI8001}. For a key marked {@code unsafe(v1, ...)}, an INI value needs it when it equals a listed value,
 * and a host-supplied value always needs it. Typed reads, bindings and writes of a covered key from Java opt in as
 * well, without the view {@code unsafe()}. Allowing a path that is not marked has no effect. An allowance is no use
 * in a XINI file and opts in for none of its lines. Allowances accumulate: each call adds its paths, and no call
 * removes one.
 *
 * @param paths the allowed paths and prefixes
 * @return this builder
 * @throws NullPointerException if the array or an element is {@code null}
 * @throws IllegalArgumentException if an element is not a valid path or prefix, or more than 1,024 are added
 * @since 0.2.0
 */
@NotNull
@Contract("_ -> this")
Builder allowUnsafe(@NotNull final String... paths);
```

- **The allowance is the host's own decision.** It names the path in the host's code, so the host has seen the risk.
  An allowed override by an INI-level file and an allowed host-supplied value load under every policy, and the audit
  lists them with the forms `INI` and `HOST`. The policy (below) judges the uses that the host cannot see: the opt-ins
  that files write.
- A write that needs the opt-in and is not allowed fails the load with `XINI8001`: at the INI line for an INI-level
  file, without a source label for a host-supplied value. An INI value of a value-listed key that is not listed needs
  nothing; a host-supplied value always needs the allowance, because the loader treats it as a value set at run
  time.
- The help of `XINI8001` for an INI-level file reads "an INI file cannot write `unsafe`; the host allows the path
  with `XiniLoader.Builder.allowUnsafe`, or `xini check --allow-unsafe <path>`".
- The name breaks the builder's habit of naming an option by its noun (`scripts`, `limits`, `preview`), as
  `allowRoot` does: the call is a permission, and its name says so.

### Opt-in in script code: the `unsafe` block

```
unsafe-block  = "unsafe" { ws } block ;                          (* an expression, wherever a block may stand *)
function-type = [ "unsafe" blank+ ] "fn" "(" [ types ] ")" [ "->" type ] ;   (* chapter 12, 4.6 *)
```

- Every use of an unsafe member in script code stands inside an `unsafe { ... }` block. A use outside one is `XINI8001`.
  For keys: every read and write of a key marked as a whole, and every write of a value-listed key, whatever the value,
  because a script's value is not known before it runs; a read of a value-listed key is no use. The block is an
  expression whose value is the value of its body, like every block: `k: int = ${ unsafe { acme.net::timeout_ms() } }`.
- The block is lexical. It covers the code it contains, nested blocks and closures included, and nothing outside it.
  It does not reach into the body of a function it calls: a function body has its own uses, discharged inside that
  body. A dynamic lookup in a helper function therefore traps (below) even when the helper is called from inside a
  block.
- A function marked `unsafe("...")` does not make its body an `unsafe` block. Each unsafe use inside it needs its
  own block, and its callers need a block around each call.
- **Function values.** The name of a marked `fn` item or method used as a value has the type `unsafe fn(A) -> R`.
  Taking the value is not a use; calling a value of an `unsafe fn` type is, and needs a block at each call. A value
  of type `fn(A) -> R` is accepted where `unsafe fn(A) -> R` is expected; the reverse is `XINI2301` (mismatched types)
  with the help "call it inside `unsafe { ... }` through a closure, or declare the parameter `unsafe fn`". So
  `let f = acme.net::raw_host; f(x)` is `XINI8001` at `f(x)`, and `fn wrap() -> fn(string) -> string =
  acme.net::raw_host;` is `XINI2301`. A closure that calls the function inside a block, `|x| unsafe {
  acme.net::raw_host(x) }`, has a safe type: its author discharged the obligation. Function values stay what chapter
  12, 4.6 says: not key-storable and never across the host boundary.
- A block that contains no unsafe use is the lint `XINI8002` (`unused-unsafe`, warning). A block nested in another
  block is the same lint: the outer block already covers it.
- In a file that enables the feature, `unsafe` is a keyword of script code in two places only: before `{` in an
  expression, and before `fn` in a type. Every other `unsafe` in script code (`unsafe fn` as an item,
  `unsafe f(x)`, `&unsafe`) stays `XINI2106`, with the help "mark the item with `unsafe(\"reason\")` before it; put
  unsafe uses inside `unsafe { ... }`".
- A dynamic lookup (`root.get(path)`) that reaches a key marked as a whole from outside an `unsafe { }` block cannot be
  seen at load. It is the trap T24 (`XINI8007`) when it is evaluated, a value trap like T20 (a dynamic lookup of a
  `secret` key from a body that is not `secret`). The closed list of traps in chapter 12, 5.12 gains this row.
- **Where script uses are found.** Script uses are found by name resolution, which runs nothing and needs no grant.
  They are checked in every file that **requests** `allow`, whatever the host grants, so a file gives the same
  `XINI8001` under every host. A file that requests `deny` or `text`, or none, has no script code to check. The audit
  and `xini check` use the same analysis.

### Use from the Java API

A marked key can be read by a script, where the `unsafe { }` block applies, and by the host program through the Java
API, whose call site the file cannot see. A read of a key marked as a whole, and a write of such a key or of a listed
value, opts in from Java in one of two forms, and either is enough on its own; a code base picks the one its team
prefers:

- **On the loader**, `allowUnsafe(path...)` above. The host states its risks in one place, next to its other grants,
  and the read sites stay as they are. When a lower layer stops marking a key, one line changes.
- **At the read**, the view `unsafe()` of a section. Every read site is visible and searchable, like `unsafe { }` in
  scripts. When a lower layer stops marking a key, every read site still compiles and works; only the sign becomes
  superfluous.

```java
/**
 * Returns a view of this section whose reads, bindings and writes opt in for keys marked {@code unsafe}.
 *
 * <p>The view reads the same state as this section. Through it, a key marked {@code unsafe} reads, binds and, for a
 * live section, is written as every other key, and a listed value of a key marked {@code unsafe(v1, ...)} is written
 * as every other value. A key that is not marked reads through it as through this
 * section. The view of a {@link XiniLiveSection} is a {@link XiniLiveSection}.
 *
 * @return the opted-in view of this section; never {@code null}
 * @since 0.2.0
 */
@NotNull
@Contract(pure = true)
XiniSection unsafe();
```

```java
final String token = config.unsafe().getString("server.admin_token");
final Server server = config.unsafe().bind("server", Server.class);
```

- **Without an opt-in, a direct read fails.** These views of a key marked as a whole throw `XiniAccessException`
  with the code `XINI8008` unless the path is allowed on the loader or the read goes through `unsafe()`: the typed
  getters, `getValue`, `entry(path).value()`, the getters of `lenient()`, a binding that reaches the key, and every
  write of it. A write of a listed value of a value-listed key throws the same; a read of such a key, and a write of
  a value that is not listed, need nothing. A missing opt-in is never a warning, in Java as in a file; the policy does
  not lower it.
- **A safe key needs nothing.** A key that is not marked reads without an opt-in, also when its value was computed
  inside an `unsafe { }` block or its annotation opted in for a marked type. The member's author took on the risk.
- These views need no opt-in: existence and enumeration (`has`, `keys`, section views without values), the audit,
  and whole-configuration outputs that the host starts on purpose - export, save, change events and the command
  line. They are no reads of one path.
- The failure is reported at the read, not at the load, because a host may never read a marked key that a module
  defines. A load reports no warning for marked keys that are not allowed; the audit lists them
  (`unsafeKeysNotAllowed()`), so a host that opts in on the loader can compare its allowances with the marks once, in
  a test.
- An opted-in read from Java is the host's own decision, like an allowance, and no policy refuses it.

### Writes and the document editor

A write never leaves a file that fails to load again under the same host.

- **Writes through the configuration.** A write of a key marked as a whole, and a write of a listed value, needs an
  opt-in: the allowance of its path, or the view `unsafe()` (`XINI8008` otherwise). When such a write plans a new
  overriding definition (`XiniWritePolicy.rootOverride()`, `writeTo(file)`, chapter 14, 5.3), the new line in a XINI
  target whose header enables `syntax.unsafe` carries the opt-in `unsafe`; a write of a value that is not listed
  carries none; in an INI-level target it carries nothing, and the write is
  refused unless the path is allowed, so that the reload succeeds. A XINI target that cannot carry the opt-in (version
  1.0, or no `#feature` line for `syntax.unsafe`) is refused with `XINI4004` ("the target cannot opt in for `{path}`");
  the write never adds a header line. A write that replaces a value keeps the modifiers of its line; when it
  replaces a listed value by one that is not listed, the line keeps its `unsafe`, which is then the lint `XINI8002`,
  and when it writes a listed value onto a line without `unsafe`, it adds the opt-in.
- **The document editor.** `XiniDocumentEditor.addModifier` refuses `UNSAFE_VALUES` with
  `IllegalArgumentException`, as it refuses `DEPRECATED`: a value list is the author's text. `addModifier(path,
  UNSAFE)` adds the opt-in on an override and is refused on the declaring definition, where it would mark the key;
  a mark is the author's decision. At INI level it is refused, as every modifier is. `removeModifier(path, UNSAFE)`
  removes the opt-in of an override, or the whole-key mark of the declaring definition; `removeModifier(path,
  UNSAFE_VALUES)` removes the value list. Removing an opt-in that a use on the line still needs throws
  `IllegalArgumentException` ("the opt-in is needed by {use}").
- **The constants.** `XiniModifier` gains `UNSAFE` (`keyword()` `"unsafe"`: the whole-key mark on the declaring
  definition, the opt-in on an override) and `UNSAFE_VALUES` (`keyword()` `"unsafe()"`: the value-list mark). Both
  are protective on the declaring definition; `UNSAFE` on an override describes that definition only. `UNSAFE_VALUES`
  is the only constant whose keyword carries an argument list, because its bare spelling is the other constant; the
  editor matches a modifier written with an argument list to `UNSAFE_VALUES` and a bare one to `UNSAFE`, so a removal
  never hits both. The JavaDoc of `isProtective()` names both beside the four protective modifiers of 0.1.0. The
  opt-in in a type position (`k: unsafe T`) is part of the annotation, not a modifier, and the editor keeps it with
  the annotation.

### Host policy

```java
package de.splatgames.aether.xini.model.header;

/**
 * Decides what a load does with the direct uses of unsafe members that carry their opt-in in a file, and with a
 * marked root file.
 *
 * <p>A use without its opt-in is an error under every policy. The policy decides only about uses that a file opted
 * in for and about the mark of the root file, which no file can opt in for. The use of a safe member that
 * encapsulates an unsafe use is no use; only the inner use is judged, under the policy of the file that writes it.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@FeatureStage(feature = "syntax.unsafe", stage = Stage.PREVIEW, since = "0.2")
@ApiStatus.Experimental
public enum UnsafePolicy {

    /**
     * Opted-in uses and a marked root file load without a diagnostic.
     */
    ALLOW,

    /**
     * Opted-in uses and a marked root file load, and the load reports one warning {@code XINI8004} that counts them.
     */
    WARN,

    /**
     * Every opted-in use and a marked root file are the error {@code XINI8003}, and the load fails. This is the
     * policy of a host that chooses none.
     */
    DENY
}
```

Three methods on `XiniLoader.Builder` (`@ApiStatus.NonExtendable`), in the pattern of `scripts`,
`scriptsForModule` and `scriptsBelow`:

```java
/**
 * Sets the policy for the direct uses of unsafe members in every file of a load.
 *
 * <p>A host that calls no method of this group gets {@link UnsafePolicy#DENY}. A file to which a policy of
 * {@link #unsafeUsesForModule(String, UnsafePolicy)} or {@link #unsafeUsesForPrefix(String, UnsafePolicy)} applies
 * takes that policy instead.
 *
 * @param policy the policy for every file without a more specific one
 * @return this builder
 * @throws NullPointerException if {@code policy} is {@code null}
 * @since 0.2.0
 */
@NotNull
@Contract("_ -> this")
Builder unsafeUses(@NotNull final UnsafePolicy policy);

/**
 * Sets the policy for the direct uses written in the file that claims one module name.
 *
 * <p>The name is the file's own {@code #module} claim. The policy applies only when exactly one file in a load claims
 * the name, and it replaces the load-wide policy for that file, higher or lower. A name claimed by two files receives
 * {@link UnsafePolicy#DENY} wherever this builder names it. When a prefix policy also applies to the file, the lower
 * of the two applies.
 *
 * @param module valid module name claimed by a file
 * @param policy the policy for the direct uses in that file
 * @return this builder
 * @throws NullPointerException if an argument is {@code null}
 * @throws IllegalArgumentException if the name is invalid or more than 1,024 module policies are added
 * @since 0.2.0
 */
@NotNull
@Contract("_, _ -> this")
Builder unsafeUsesForModule(@NotNull final String module, @NotNull final UnsafePolicy policy);

/**
 * Sets the policy for the direct uses written in the files that a registered include prefix reaches.
 *
 * <p>The policy applies to every file whose identity starts with {@code prefix:/}, and it replaces the load-wide
 * policy for those files, higher or lower. When a module policy also applies to a file, the lower of the two
 * applies.
 *
 * @param prefix an include prefix registered with {@code includePrefix}, or {@code xini} for the standard library
 * @param policy the policy for the direct uses in those files
 * @return this builder
 * @throws NullPointerException if an argument is {@code null}
 * @throws IllegalArgumentException if the prefix is malformed or more than 1,024 prefix policies are added
 * @since 0.2.0
 */
@NotNull
@Contract("_, _ -> this")
Builder unsafeUsesForPrefix(@NotNull final String prefix, @NotNull final UnsafePolicy policy);
```

```java
final XiniLoader loader = Xini.loader()
        .preview("syntax.unsafe")
        .unsafeUsesForModule("app.main", UnsafePolicy.ALLOW)
        .unsafeUsesForPrefix("acme", UnsafePolicy.WARN)
        .allowUnsafe("server.tls_verify")
        .build();
```

This host denies every unsafe use except those its own module `app.main` writes, which it allows, and those of its
`acme:` modules, about which it is warned.

- **The host has the last word.** A policy applies to every direct use in every file of the load: the root, included
  files, host-prefix files and library modules. No file can raise it.
- **A silent host denies.** The load fails with `XINI8003` at every opted-in use. An unsafe use that the host has
  not looked at, and that may do critical things, is a clear break, not a message in a log. `WARN` is a choice the
  host makes on purpose: the load succeeds and reports one warning `XINI8004` per load, labelled at the first use,
  which counts the uses and names the method that decides.
- **Direct uses only.** The policy of a file judges the uses whose opt-in that file writes: its `unsafe` modifiers, its
  `unsafe` before a type, its `#include unsafe` lines and its `unsafe { }` blocks. A use of a safe member that
  encapsulates an unsafe use (What counts as a use) is no use and is judged nowhere; the inner use is judged once, under
  the policy of the file that contains it. So "deny everything but my own module" is two calls, and the other files may
  still call the safe functions and read the safe keys of that module.
- **A marked root file** is a use by the host, which chose to load it; it has the form `ROOT` and is judged under the
  policy of the root file. Under `ALLOW` it is silent, under `WARN` it is counted by `XINI8004`, under `DENY` it is
  `XINI8003` at the mark. The root's own key marks and declaration marks are declarations, not uses; the host's reads
  of its marked keys need their own opt-in in Java.
- **Allowances and Java reads are not judged.** An allowed override by an INI-level file, an allowed host-supplied
  value and an opted-in read from Java are the host's own decisions, named in its code; they load and read under
  every policy and are audited.
- **The policy grants nothing.** It changes no script mode, capability, host function grant, include root or secret
  mask. A `deny` file that opts in still runs no script.
- **`lenientOverrides(true)` does not apply.** It turns type conflicts of overrides into warnings (`XINI1600`,
  `XINI1602`, `XINI1603`). `XINI8001` and `XINI8006` are obligations, not conflicts, and stay errors.

### Audit

`XiniAudit` (`@ApiStatus.Experimental`, `@ApiStatus.NonExtendable`) gains three methods and two records, each marked
`@FeatureStage(feature = "syntax.unsafe", stage = Stage.PREVIEW, since = "0.2")` while the feature is unfinished. They
are filled without running anything, also when the policy is `DENY` and when a use lacks its opt-in.

```java
/**
 * Returns every unsafe mark of the load, in file order and then source order.
 *
 * @return the marks; never {@code null}
 * @since 0.2.0
 */
@NotNull
@Unmodifiable
@Contract(pure = true)
List<UnsafeMark> unsafeMarks();

/**
 * Returns every direct use of an unsafe member in the load, with or without its opt-in, in file order and then
 * source order.
 *
 * @return the uses; never {@code null}
 * @since 0.2.0
 */
@NotNull
@Unmodifiable
@Contract(pure = true)
List<UnsafeUse> unsafeUses();

/**
 * Returns the paths of marked keys that no argument of {@code allowUnsafe} covers, in path order.
 *
 * @return the paths; never {@code null}
 * @since 0.2.0
 */
@NotNull
@Unmodifiable
@Contract(pure = true)
List<XiniPath> unsafeKeysNotAllowed();

@FeatureStage(feature = "syntax.unsafe", stage = Stage.PREVIEW, since = "0.2")
@ApiStatus.Experimental
record UnsafeMark(@NotNull XiniFile file,
                  @NotNull MarkKind kind,
                  @NotNull String member,
                  @Nullable XiniPath path,
                  @Nullable String reason,
                  @NotNull @Unmodifiable List<String> values,
                  int line,
                  int column) {
    enum MarkKind { FILE, KEY, UNIT, ENUM, TYPE, ITEM }
}

@FeatureStage(feature = "syntax.unsafe", stage = Stage.PREVIEW, since = "0.2")
@ApiStatus.Experimental
record UnsafeUse(@Nullable XiniFile file,
                 @NotNull UseForm form,
                 @NotNull String member,
                 @Nullable XiniPath path,
                 @NotNull XiniFile declaringFile,
                 @Nullable String value,
                 boolean optedIn,
                 @Nullable UnsafePolicy policy,
                 int line,
                 int column) {
    enum UseForm { ROOT, INCLUDE, KEY, DECLARATION, SCRIPT, INI, HOST }
}
```

- `member` is the qualified name (`acme.types::AnyUrl`), the path of a key in text (`server.tls_verify`), or the
  identity of a file. `path` is the key's path as `XiniPath`, as `secrets()` gives it, exactly for `KEY` marks and for
  uses of a marked key; otherwise `null`. `reason` is the reason of the mark, and `null` exactly for `KEY` marks,
  which carry none. `values` holds the listed values of a value-list mark, as written in the declaration and in
  list order; it is empty for a whole-key mark and for every other kind.
- `value` of a use is the listed value that a write of a value-listed key used, as the declaration writes it, so the
  audit records which unsafe value was chosen. It is `null` for every other use, also for a computed, script or
  host-supplied value that is not known to equal a listed value at load. Apart from `value`, which is author text of
  the declaration, no row carries a value of any key, and no row ever carries a value of a `secret` key, because a
  `secret` key takes no value list.
- `file` of a use is `null` exactly for the form `HOST`; `line` and `column` are then `0`. For `ROOT` the file is the
  root and the position is that of the mark.
- `policy` is the policy under which the use was judged: the policy of the file that writes it, for an opted-in use
  of the forms `ROOT`, `INCLUDE`, `KEY`, `DECLARATION` and `SCRIPT`. It is `null` for a use without its opt-in, which
  no policy judges, and for the forms `INI` and `HOST`, which are the host's own decisions.
- The rows list direct uses only. A use of a safe member that encapsulates an unsafe use has no row; its inner use
  has one, in the file that contains it, whoever calls or reads the safe member.
- The component order is that of the other rows of the audit: file, the facts of the row, line and column last.
- The records validate as the existing rows do: `NullPointerException` for a null component that must not be null,
  `IllegalArgumentException` for a line or column below one (except for `HOST`), an empty reason, a reason on a `KEY`
  mark or none on another kind, `values` on a mark that is not `KEY`, a `value` that is not one of the declaration's
  listed values, a `path` that does not match `kind` or `form`, or a `policy` that is set where it must be `null` or
  missing where it must be set.
- `render()` adds one summary line: `unsafe: {m} marks, {u} uses ({o} opted in), {k} keys not allowed`.
- An `unsafe` opt-in that reaches no unsafe member is not a use and has no row; it is the lint `XINI8002`.

### Command line

- The options of this section belong to the preview feature `syntax.unsafe`. They are accepted only after
  `--enable-preview` or `--enable-preview=syntax.unsafe` (XIP-0003), which also enables the feature for the files
  that request it; otherwise they are `XINI7120`.
- `xini check --unsafe <allow|warn|deny>` sets the load-wide policy of the check; the default is `deny`, as for a
  silent host. `--unsafe-module <module>=<policy>` and `--unsafe-prefix <prefix>=<policy>`, each repeatable, set the
  policies of `unsafeUsesForModule` and `unsafeUsesForPrefix`. `--allow-unsafe <path>`, repeatable, allows a path as
  `allowUnsafe` does.
- `xini check` checks each named file as its author sees it, not as a host loads it: the checked file's own
  `#unsafe` mark is not a use there, and is reported in the summary only. Every other direct use - includes,
  annotations, overrides, declarations and script uses - follows the policies. So a module author can run
  `xini check --enable-preview=syntax.unsafe dev.xini` on a marked module, and a build that must not use unsafe
  members runs the same command on the files that use them.
- `xini check` finds script uses statically, with the analysis above, in every file that requests `allow`, although
  it runs no script (it loads under `deny`). A file whose only unsafe uses are in scripts fails `xini check` under
  `deny` as it fails a host.
- `xini explain` explains the new codes.
- The formatter knows the modifier, the include word, the mark forms, the block and the function type in a file that
  requests `syntax.unsafe`, as XIP-0003 specifies for every feature. Its word list of script mode then treats
  `unsafe {` and `unsafe fn` in a type as keywords.

### Language server

- Hover over a use or a mark shows the mark's reason and the declaring file. Hover over a write of a value-listed key
  shows the `unsafe(...)` declaration with its list, whether or not the written value is listed.
- Uses are highlighted with a semantic token modifier `unsafe`, so that they stand out without reading every line.
- Uses of a safe member that encapsulates an unsafe use are not highlighted; the inner use is, in its own file.
- `XINI8001` for a write of a listed value offers the quick fix "add `unsafe`", which writes the opt-in before the
  key. The author has just written a value that the declaration names as unsafe, and the fix spells out the decision
  in the syntax. Every other `XINI8001` has no quick fix that inserts `unsafe`: there the opt-in is a decision about
  a member the author may not have looked at, and a one-key repair would make it a reflex. The help of the
  diagnostic shows the form to write.
- `XINI8002` offers the quick fix "remove `unsafe`".

### Diagnostics

While `syntax.unsafe` is unfinished, every condition that only its forms can raise has a code of the block
`XINI8000`-`XINI8999`, as XIP-0003 requires, and its text may still change between release lines. When the feature
becomes stable, each condition gets a permanent code in the block of its topic and the 8xxx number is retired. The
last column gives the permanent number this proposal intends, so that other proposals leave it free; it is assigned
at stabilization.

| Code | Severity | Message | Help | Permanent |
|---|---|---|---|---|
| `XINI8000` | error | malformed `#unsafe` directive: {detail} | "write `#unsafe \"reason\"`" | `XINI0222` |
| `XINI8001` | error | `{member}` is unsafe; this use needs `unsafe`; for a listed value: `{value}` is an unsafe value of `{path}`. Note at the mark: "marked unsafe here: {reason}", or for a key "declared `unsafe` here" and "declared `unsafe({values})` here" | per form: "write `unsafe {key} = {value}` if you mean it" (a write of a key or a listed value), "write `unsafe` before the type" (an annotation or a declaration base), "declare the type: `{key}: unsafe {type} = ...`" (a unit literal), "write `#include unsafe '...'`", "put this use inside `unsafe { ... }`"; for an INI-level file or a host value: the `allowUnsafe` help above; in a file that cannot opt in (version 1.0, or no `#feature` line): "raise the header to `#xini 1.1`, add `#feature preview syntax.unsafe for {line}` and write ..."; for a sibling order: the includer and the other order | `XINI1330` |
| `XINI8002` | lint `unused-unsafe`, warn | `unsafe` here reaches no unsafe member | "remove `unsafe`" | `XINI1331` |
| `XINI8003` | error | the host denies unsafe uses in `{file}`; `{member}` is used here. Note at the mark: "marked unsafe here: {reason}" | "remove the use, or ask the host to allow it: `XiniLoader.Builder.unsafeUses`, `unsafeUsesForModule` or `unsafeUsesForPrefix`" | `XINI1332` |
| `XINI8004` | warning | this load has {n} unsafe uses, and the host chose to be warned about them | "a host allows them with `XiniLoader.Builder.unsafeUses`, `unsafeUsesForModule` or `unsafeUsesForPrefix`" | `XINI1333` |
| `XINI8005` | error | malformed unsafe mark: {detail} | the form for the member, e.g. "`unsafe(\"reason\") pub type Name: base { ... }`" or "`unsafe(false) tls_verify: bool = true`"; for a value list: "the list is empty", "`{value}` is not a value of `{type}`", "`{value}` is listed twice", "`{value}` is the default; the default must be safe", "a value list needs a declared type and a literal default", "a `secret` key takes `unsafe` without a list"; for a bare `unsafe` before a declaration: "write `unsafe` before the base type"; for a script item mark after `pub`: "write `unsafe(\"reason\")` before `pub`"; in a conditional group: "move the mark out of `#if`; a mark cannot depend on a symbol" | `XINI1334` |
| `XINI8006` | error | an override cannot mark `{path}` unsafe | for `unsafe(...)`: "mark the key where it is declared"; for a bare `unsafe` over a key that is not marked: "`{path}` is not marked where it is declared; remove `unsafe`, or move the mark to the declaration"; for a sibling order: the includer and the other order | `XINI1335` |
| `XINI8007` | error (trap T24) | dynamic lookup of unsafe key `{path}` outside an `unsafe` block | "put the lookup inside `unsafe { ... }`" | `XINI3028` |
| `XINI8008` | error (exception) | `{path}` is unsafe, and this read does not opt in | "allow the path with `XiniLoader.Builder.allowUnsafe`, or read it through `unsafe()`" | `XINI5020` |
| `XINI4004` | error (existing) | the change of `{path}` was refused: the target cannot opt in for `{path}` | "write to a target whose header declares `#xini 1.1` and enables `syntax.unsafe`" | (stays) |

`XINI8000` is declared by `XiniSyntaxFeatureCodes` (`xini-syntax`). `XINI8001` to `XINI8006` are declared by
`XiniModelFeatureCodes` (`xini-model`); `XINI8002` carries the lint name `unused-unsafe` at level `warn`, for
`@allow`, `-A` and `-W`. The script checker raises `XINI8001` and `XINI8002` for script uses, as it raises `XINI1312`
for a deprecated path today. `XINI8007` is declared by `XiniRuntimeFeatureCodes` (`xini-runtime`), `XINI8008` by
`XiniFacadeFeatureCodes` (`xini`). The feature's entry in the feature table lists `XINI8000` to `XINI8008`. These are
the first 8xxx numbers; when a feature that is built earlier takes them, this feature takes the next free ones in
order. `XINI4004` keeps its declaration and gains the reason above.

Existing codes whose texts change: the help of `XINI1300` at version 1.0 for the word `unsafe` gains "the modifier
`unsafe` needs `#xini 1.1` and the preview feature `syntax.unsafe`"; the help of `XINI2106` for `unsafe` in a file
that enables the feature changes as given above; the help of `XINI2116` for `@unsafe` in a file that enables the
feature reads "mark the item with `unsafe(\"reason\")` before it"; `XINI0221` for `#unsafe` at version 1.0 reads
"the directive `#unsafe` needs `#xini 1.1`" with the help "raise the header to `#xini 1.1` and add `#feature preview
syntax.unsafe for {line}`". At version 1.1 in a file that does not enable the feature, every form of this proposal is
`XINI0228` of XIP-0003, which names `syntax.unsafe`.

Every diagnostic of this proposal labels the mark, the modifier, the include line, the annotation or the name in
script code, never a value. The source line of a `secret` key is masked in these diagnostics as in every diagnostic.

### Example

The host registers the prefix `acme` for the two module files. Release line `0.2` is assumed.

```xini
#xini 1.1
#feature preview syntax.unsafe for 0.2
#module acme.types
unsafe("accepts plain HTTP and file URLs") pub type AnyUrl: uri { schemes = ["http", "https", "file"] }
pub type Url: uri { schemes = ["https"] }
pub enum Cipher { MODERN, COMPAT, LEGACY, NONE }

[server]
unsafe(false) tls_verify: bool = true
unsafe(NONE, LEGACY) cipher: Cipher = MODERN
unsafe admin_token: string = ""
```

```xini
#xini 1.1
#feature preview syntax.unsafe for 0.2
#unsafe "binds every interface without TLS"
#module acme.dev
#include 'acme:types.xini'

[server]
host = "0.0.0.0"
unsafe tls_verify = false
cipher = COMPAT
```

```xini
#xini 1.1
#feature preview syntax.unsafe for 0.2
#module app.main
#include 'acme:types.xini'
#include unsafe 'acme:dev.xini'

[server]
origin: unsafe acme.types::AnyUrl = "http://localhost:8080"
public: acme.types::Url = "https://api.example.org"
tls_verify = true
```

The syntax says what is unsafe: `tls_verify` only when it is `false`, `cipher` only when it is `NONE` or `LEGACY`,
`admin_token` always. `acme.dev` writes `false` with the opt-in and `COMPAT`, which is not listed, without one;
`app.main` writes `true`, which is not listed, without one. Without `unsafe` on `tls_verify = false`, the load fails
with `XINI8001` at `false`, with a note at `unsafe(false)` in `acme:types.xini` and the help "write
`unsafe tls_verify = false` if you mean it".

A host that enables `preview("syntax.unsafe")` and says nothing else denies: the load fails with `XINI8003` at the
two opted-in uses of `app.main` (the include and the annotation) and at the one of `acme.dev` (`tls_verify`). With

```java
.unsafeUsesForModule("app.main", UnsafePolicy.ALLOW)
.unsafeUsesForPrefix("acme", UnsafePolicy.WARN)
```

it loads with one warning `XINI8004` (one use, in `acme.dev`), and the audit row of that use has the value `false`
and the policy `WARN`. Without `unsafe` on the include or before the type of `origin`, each is `XINI8001` under every
policy. Without the host's `preview` grant, each `#feature` line is the warning `XINI0231`, and each mark and opt-in
is `XINI0228`. `xini check --enable-preview=syntax.unsafe dev.xini` reports the one opted-in use under `deny`; the
module's own `#unsafe` mark is not a use in a check. The host reads `server.tls_verify`, `server.cipher` and
`server.origin` without an opt-in; it reads `server.admin_token` only with `allowUnsafe("server.admin_token")` or
through `config.unsafe()`.

## Versioning

- **Feature entry.** All forms, Java API elements and command-line options of this proposal form one feature,
  `syntax.unsafe`, which enters at the stage **preview** in release line `0.2`, with the lowest language version 1.1
  (XIP-0003). A file uses any of them only with the header line `#feature preview syntax.unsafe for 0.2` and the
  host's grant `preview("syntax.unsafe")` (or `previewAll()`). On another release line the line is `XINI0224`; a file
  rebinds by writing the new line after reading the release notes. The feature's diagnostics are the 8xxx codes of
  Diagnostics. When the feature becomes stable, it becomes part of the language version of the release that
  stabilizes it, its `#feature` lines are removed (`xini migrate`), and its conditions take the permanent codes.
- **Version 1.1 is the lowest version**, the version XIP-0001 introduces, because the marks need its `type` and
  `enum` declarations and its include prefixes to be useful. A file at version 1.0 that requests the feature is
  `XINI0008` at its `#feature` line.
- **Only errors gain meaning.** At version 1.0 every form is an error or a reserved name, probed in 0.1.0 (see
  Motivation): the key, section and `type`/`enum` prefixes are `XINI1300`, the opt-in in a type position `XINI1101`, the
  `unit` prefix `XINI1120`, the include forms `XINI0220`, the block and item forms `XINI2106`, `XINI2100` (also the
  item mark `unsafe("r")`) and `XINI0031`, and `#unsafe` is `XINI0221`. At version 1.1 without the feature, the same
  text is an error as well: the stable grammar of 1.1 does not know it, and recognition turns it into `XINI0228`. The
  feature gives meaning only to these lines, as XIP-0003 requires of every unfinished feature.
- **Inactive branches.** At version 1.0, and at 1.1 without the feature, an `unsafe` modifier line in an inactive
  branch is the warning `XINI1716`, because the modifier is unknown there (probed at 1.0: `secret port = 1` in an
  inactive branch is clean, `unsafe port = 1` is `XINI1716`, and so are `unsafe(false) v: bool = true` and
  `origin: unsafe uri = "http://x"`). In a file that enables the feature the modifier is
  known, so a well-formed inactive line is clean, as an inactive `secret` line is; only a malformed one
  (`unsafe(x) port = 1`) is `XINI1716`. Include lines there are not resolved. A mark inside a conditional group is
  `XINI8005` in a file that enables the feature, active or not, by the placement rule.
- **What a file sees that cannot opt in.** A file at version 1.0, or a file at 1.1 without the `#feature` line,
  cannot opt in. When it uses a marked member of a file that enables the feature - includes a marked file, names a
  marked type, overrides a marked key - the use is `XINI8001` with the help to raise the header and add the line. It
  fails closed and never loads the member silently. This is where `unsafe` reaches across files: a feature is
  otherwise a matter of the file that writes its forms (XIP-0003), but an obligation that a mark creates binds every
  user of the member. An INI-level file has no version and no feature; the host's allowance covers it.
- **0.1.0 reads a 1.1 file** as `XINI0001` (unsupported version). A 1.0 file that writes `#unsafe` gets `XINI0221`
  from 0.1.0 and from 0.2.0 alike; only the message and help change (Compatibility).
- **Members marked later.** Marking a member that is already used breaks every use without an opt-in, loudly. In the
  standard library a member is never marked within a major version: a risky variant is a new member with a new name.
  For host-prefix and user modules nothing versions members (XIP-0001); their authors carry this cost, and their
  users see an error, never a silent change.
- **Members added later** to the forms (a new markable kind) follow the per-member rule of XIP-0001, or enter as a
  feature of their own (XIP-0003).

## Compatibility

- **Files.** No 0.1.0 file changes meaning: every form is an error or a reserved directive at version 1.0, and a 1.0
  file keeps those outcomes in 0.2.0. A 1.1 file without the `#feature` line sees every form as an error. `unsafe = 1`
  and `[unsafe]` stay a key and a section at every version.
- **`INI-1`.** Untouched. Modifiers, directives, features and scripts do not exist at INI level, so
  `unsafe port = 1` in a `.ini` file stays an opaque key named `unsafe port` (probed: it loads clean). No `INI-1`
  expectation changes. An INI file that overrides a marked key needs the host's allowance, but no 0.1.0 load contains
  a marked key.
- **Outputs.** These texts change, and none of them changes whether a file loads:
  - the help of `XINI1300` for the word `unsafe` at version 1.0;
  - the help of `XINI2106` for `unsafe` in a file that enables the feature;
  - the help of `XINI2116` for `@unsafe` in a file that enables the feature;
  - the message and help of `XINI0221` for `#unsafe` at version 1.0, which are "the directive `#unsafe` is reserved
    for a later XINI version" and "remove the line; this XINI version does not support it" in 0.1.0, and "the
    directive `#unsafe` needs `#xini 1.1`" and "raise the header to `#xini 1.1` and add `#feature preview
    syntax.unsafe for 0.2`" in 0.2.0;
  - the reason of `XINI4004`, which gains one case.

  At version 1.0, a `#unsafe` line in an inactive branch gets the outcome that 0.1.0 gives a reserved directive
  there. In a file that enables the feature the same line is `XINI0211` (an error), because the directive is then a
  header directive that cannot stand in a conditional group. This change only affects files that raise their header
  and request the feature.
- **Java API.** A new enum `UnsafePolicy`; four methods on a builder that callers cannot implement (`allowUnsafe`,
  `unsafeUses`, `unsafeUsesForModule`, `unsafeUsesForPrefix`); one method `unsafe()` on `XiniSection`, overridden with
  the return type `XiniLiveSection` in `XiniLiveSection`; three methods and two records on the experimental,
  non-extendable `XiniAudit`; two new constants of `XiniModifier`, `UNSAFE` (keyword `unsafe`) and `UNSAFE_VALUES`
  (keyword `unsafe()`), which the enum's JavaDoc allows ("a later minor release may add constants");
  `XiniDocumentEditor.addModifier` refuses one more constant. Every new element carries
  `@FeatureStage(feature = "syntax.unsafe", stage = Stage.PREVIEW, since = "0.2")` and `@ApiStatus.Experimental` while
  the feature is preview, so japicmp does not check it. `XiniSection` is implemented only by XINI; a caller that
  implements it outside XINI breaks, as for every method XINI adds there. A host that does not enable `syntax.unsafe`
  sees no mark, because no file can write one, and no new diagnostic.
- **Command line.** `xini check` gains `--unsafe`, `--unsafe-module`, `--unsafe-prefix` and `--allow-unsafe`, each
  accepted only after `--enable-preview` names the feature. Its default changes no exit status for a file 0.1.0 can
  load.
- **XIP-0001.** XIP-0001's Security section has the bullet "Risky members": XIP-0002 specifies how an author marks a
  member `unsafe` and how a use opts in, the mark states risk, never maturity, an opt-in grants no authority, and
  XIP-0001 marks no member. This proposal is that specification. XIP-0001's Versioning names `unsafe` among the gates
  that stay per file; this proposal adds that the obligation of a mark binds every user of the marked member
  (Versioning).

## Security

- **Authority.** None is added, by construction. A mark, an opt-in, an allowance and a policy change no script mode,
  capability, host function grant, include root or secret mask. No script runs unless its file requests `allow` and
  the host grants it, with or without `unsafe`. Checking script uses runs nothing. The list of built-in functions
  does not change.
- **Not a boundary.** A mark is cooperative: a hostile module simply does not mark its members. "No unsafe uses"
  means that no honest author declared a risk, not that the load is safe. The boundaries stay the script modes, the
  host's grants, the include roots and the limits. The documentation says this where it explains `unsafe`.
- **Deny by default.** A host that says nothing denies every opted-in use and a marked root file. `WARN` and
  `ALLOW` are choices the host makes in its code, load-wide, per module or per prefix. A Java read of a marked key
  without an opt-in fails under every policy.
- **Host enforcement.** Under `DENY` an honest author's mark becomes a refusal at every direct opted-in use in the
  files the policy covers, and a marked root file fails. No file can raise a policy. Only the host itself goes past
  it, with an allowance or an opted-in read in its own code, which is audited.
- **Encapsulation is trust in the author.** A safe member that encapsulates an unsafe use carries no obligation to
  its users, so a host that allows one module accepts every use that module encapsulates, for every caller. The
  inner use is still judged under the policy of the module that writes it, and the audit lists it. A host that does
  not trust a module's author denies that module; its callers then fail at load, because the module's inner uses do.
- **Module names are claims.** `unsafeUsesForModule` trusts the file's `#module` claim, as `scriptsForModule` does; a
  name claimed by two files gets `DENY`. A file that is not in the load can be imitated by another file that claims
  its name. A host that loads files from places it does not trust raises by `unsafeUsesForPrefix`, whose prefixes
  only the host registers, or lowers those places by prefix: where a module and a prefix policy both apply, the lower
  one wins.
- **No escape through values.** A marked function taken as a value keeps its obligation in its type
  (`unsafe fn`), so every call is visible in a block; function values never reach keys or the host. A dynamic lookup
  of a marked key outside a block traps.
- **Secrets.** A reason is author text in a declaration, never a value; it is bounded, and control and bidirectional
  formatting characters are rejected, so it cannot reorder or hide the text around it. Diagnostics, hover and audit
  rows of this proposal carry the member's name and the reason, never a value, its length or its shape. A marked
  `secret` key keeps every rule of `secret`: its views stay masked, and a script that reads it is `secret` and also
  needs `unsafe { }`. The two rules are independent; neither satisfies the other. A `secret` key takes no value list,
  so no diagnostic or audit row can tell which listed value a write of it used.
- **Preview.** The feature's paths run only in files that request `syntax.unsafe` and in loads whose host enables
  it (XIP-0003). Without both, its forms are only recognised, under the bounded recognition of XIP-0003.
- **Limits.** The checks are static, linear in the number of names a load resolves, and need no new budget. The trap
  `XINI8007` is charged like every dynamic lookup. `allowUnsafe`, `unsafeUsesForModule` and `unsafeUsesForPrefix`
  take at most 1,024 entries each.
- **Supply chain.** The standard library of 0.2.0 marks no member. Marks in host-prefix modules are written by the
  host's own authors, and the host's policy applies to them as to every file. An INI file from elsewhere cannot opt
  in for itself; only the host can, by path.

## Conformance

New cases under `xini-conformance`. While the feature is preview they form the group `preview/syntax.unsafe/`, with a
`provisional.tsv` that marks the cases whose expectation may still change; at stabilization they move to the group
`unsafe/` named below, take the permanent codes and lose the mark. Unless a case says otherwise, its files declare
`#xini 1.1` and `#feature preview syntax.unsafe for` the running release line, and the host enables the feature.
Each case names its expectation.

| Group / case | Expectation |
|---|---|
| `unsafe/mark/file` | `#unsafe "r"` in the header marks the file; inside `#if` it is `XINI0211`, twice `XINI0212`, in the body `XINI0210` |
| `unsafe/mark/file-malformed` | `#unsafe`, `#unsafe ""`, `#unsafe x` and `#unsafe "r" "s"` are `XINI8000` |
| `unsafe/mark/reason` | a reason of 201 characters, a reason with `U+0007` or `U+202E` is `XINI8005`; a reason of 200 characters is shown in full in `XINI8001`; a key mark carries none |
| `unsafe/mark/declarations` | `unsafe("r")` before `unit`, `enum`, `type`, with and without `pub`, marks the type; without reason `XINI8005`; a bare `unsafe` before a declaration is `XINI8005` with the help to write it before the base |
| `unsafe/mark/key` | `unsafe k: string = ""` on the declaring definition marks the key as a whole; `unsafe(...)` on an override, and a bare `unsafe` on an override of a key that is not marked, are `XINI8006` |
| `unsafe/mark/values` | `unsafe(false) tls_verify: bool = true` and `unsafe(NONE, LEGACY) cipher: Cipher = MODERN` mark the listed values; the audit row lists them |
| `unsafe/mark/values-invalid` | an empty list, `unsafe(maybe)` on a `bool` key, a value listed twice, `unsafe(true) k: bool = true` (the default), a list without a declared type, a list with a computed default, and a list on a `secret` key are each `XINI8005` with its help |
| `unsafe/mark/values-equality` | `unsafe(0ms) t: duration = 30s`: an override `t = 0s` needs `unsafe` |
| `unsafe/mark/item` | `unsafe("r")` before `fn`, `struct`, `enum`, `const`, `type`, with and without `pub`, and before a method in an `impl` block marks it; before `extern`, `use` and `impl` `XINI8005`; `pub unsafe("r") fn` is `XINI8005` with the help to write the mark before `pub` |
| `unsafe/mark/item-legacy` | `@unsafe("r")` before an item is `XINI2116`; in a file that enables the feature its help names `unsafe("r")` before the item; the item is not marked |
| `unsafe/mark/not-markable` | `unsafe("r")` before a section, a computed key, an entry-form `fn`, a `check`, a `script { }` block is `XINI1304`, each alone |
| `unsafe/mark/conditional` | a key mark, a declaration mark and an item mark inside `#if`, active or inactive, are `XINI8005`; an opt-in there is allowed |
| `unsafe/mark/sibling-order` | siblings `a` (marks `k`) and `b` (defines `k`): `b` before `a` is `XINI8006` in `a`, `a` before `b` is `XINI8001` in `b`; both notes name the includer |
| `unsafe/use/include` | including a marked file without `unsafe` is `XINI8001` at the include; with it the load succeeds; the opt-in does not reach the file's own includes |
| `unsafe/use/include-optional` | `#include? unsafe` with a missing file loads without `XINI8002`; with an unmarked file it is `XINI8002`; `#include 'x' unsafe` stays `XINI1402` |
| `unsafe/use/annotation` | naming a marked type in an annotation needs `k: unsafe T`; the override of that key without naming the type needs none; `k: unsafe u16` is `XINI8002` |
| `unsafe/use/unit-literal` | a unit of a marked quantity type in a key without a declared type is `XINI8001` with the help to declare `k: unsafe T`; in a key whose declared type is that type it needs nothing, as a variant and a `file:` URL need nothing |
| `unsafe/use/key-override` | overriding a key marked as a whole needs `unsafe`, whatever the value; the mark stays on the path |
| `unsafe/use/listed-value` | over `unsafe(false) tls_verify: bool = true`: `tls_verify = false` is `XINI8001` at `false` with a note at the declaration and the help "write `unsafe tls_verify = false` if you mean it"; `unsafe tls_verify = false` loads and its row has the value `false`; `tls_verify = true` loads with no row; `unsafe tls_verify = true` is `XINI8002` |
| `unsafe/use/listed-value-runtime` | over a value-listed key, a computed value `${ ... }` without `unsafe` is `XINI8001` whatever it yields; a script write outside `unsafe { }` is `XINI8001`; a host-supplied value without `allowUnsafe` fails with `XINI8001` |
| `unsafe/use/listed-value-ini` | `local.ini` writing an unlisted value loads; writing a listed value is `XINI8001` unless the path is allowed |
| `unsafe/use/listed-value-read` | a script reading a value-listed key outside a block, and the host reading it from Java, need no opt-in |
| `unsafe/use/computed-override` | `override unsafe admin_token: string = ${ ... }` over a key marked as a whole loads; without it `XINI8001`; a use inside the body still needs a block |
| `unsafe/use/declaration-base` | `pub type Local: unsafe acme.units::Raw { min = 0Raw }` loads; without `unsafe` `XINI8001`; `unsafe("r") pub type L2: unsafe acme.units::Raw { ... }` marks and opts in |
| `unsafe/use/same-file` | a key annotation naming a marked type of its own file needs `unsafe` before the type; the declaration itself needs none |
| `unsafe/use/mark-and-opt-in` | `unsafe k: unsafe acme.types::AnyUrl = "http://x"` on the declaring definition marks the key and opts in for the type; neither is `XINI1301` |
| `unsafe/use/ini-layer` | `local.ini` overriding a marked key is `XINI8001` with the `allowUnsafe` help; with `allowUnsafe("server.tls_verify")` it loads under every policy, `DENY` included, and has an `INI` row |
| `unsafe/use/host-value` | a host-supplied value over a marked key that is not allowed fails with `XINI8001`; allowed, it loads under `DENY` and has a `HOST` row |
| `unsafe/use/encapsulated-fn` | module `m` has a `pub fn safe()` that calls a marked function inside `unsafe { }`; a file calls `m::safe()` outside any block: no `XINI8001`, no row for the call, one `SCRIPT` row in `m` |
| `unsafe/use/encapsulated-key` | module `m` defines `origin: unsafe acme.types::AnyUrl = ...`; another file overrides `origin` without `unsafe` and loads; the host reads `origin` from Java without an opt-in |
| `unsafe/script/block` | a call of a marked `pub fn` outside `unsafe { }` is `XINI8001`; inside it loads and evaluates |
| `unsafe/script/read-key` | `self.k` of a key marked as a whole outside a block is `XINI8001`; `root.has("k")` and `keys()` are not uses |
| `unsafe/script/pattern` | a `match` arm naming a variant of a marked enum outside a block is `XINI8001` |
| `unsafe/script/method` | a call of a marked method outside a block is `XINI8001` |
| `unsafe/script/marked-fn-body` | an unsafe call inside a marked fn without a block is `XINI8001` (the mark is no opt-in) |
| `unsafe/script/fn-value` | `let f = m::raw;` loads; `f(x)` outside a block is `XINI8001`; returning `m::raw` as `fn(string) -> string` is `XINI2301`; a closure with a block inside has a safe type |
| `unsafe/script/unused-block` | a block without unsafe use, and a nested block, are `XINI8002`; `@allow(unused-unsafe)` silences it |
| `unsafe/script/dynamic` | `root.get("k")` of a key marked as a whole outside a block traps `XINI8007`; in a helper called from inside a block it traps too; of a value-listed key it does not trap |
| `unsafe/script/other-words` | `unsafe fn` as an item, `unsafe f(x)` stay `XINI2106` with the new help |
| `unsafe/script/grant-independent` | a file that requests `allow` with an unsafe script use outside a block is `XINI8001` under an `allow` and a `deny` grant alike, and runs nothing under `deny` |
| `unsafe/script/deny-file` | a file that requests `deny` with `${ acme.net::raw_host(x) }` reports no `XINI8001` and runs nothing |
| `unsafe/policy/silent` | a host that enables the feature and sets no policy fails each opted-in use with `XINI8003` |
| `unsafe/policy/warn` | `WARN`: opted-in uses load with one `XINI8004` that counts them |
| `unsafe/policy/allow` | `ALLOW`: no diagnostic; a missing opt-in is still `XINI8001` |
| `unsafe/policy/deny` | `DENY`: each opted-in use is `XINI8003` |
| `unsafe/policy/root` | a marked root file: `ALLOW` silent, `WARN` counted in `XINI8004`, `DENY` `XINI8003` at the mark; a `ROOT` row in each case; its own key marks are no uses |
| `unsafe/policy/module` | load-wide `DENY` with `unsafeUsesForModule("app.main", ALLOW)`: the opt-ins of `app.main` load, the same opt-ins in another file are `XINI8003`; a lower module policy under a higher load-wide one lowers; a name claimed twice gets `DENY` |
| `unsafe/policy/prefix` | load-wide `DENY` with `unsafeUsesForPrefix("acme", WARN)`: the opt-ins of `acme:` files load with `XINI8004`, the others are `XINI8003` |
| `unsafe/policy/module-and-prefix` | a file under `acme:` claiming `app.main`, with `ALLOW` for the module and `DENY` for the prefix, is judged under `DENY` |
| `unsafe/policy/encapsulated` | load-wide `DENY`, `ALLOW` for module `m`; a file calls a safe `pub fn` of `m` that encapsulates an unsafe call and loads; the audit row of the inner use has the policy `ALLOW` |
| `unsafe/policy/lenient` | with `lenientOverrides(true)`, `XINI8001` and `XINI8006` stay errors |
| `unsafe/policy/no-authority` | a `deny` file with every opt-in under `ALLOW` still runs no script; no ceiling changes |
| `unsafe/secret/masked` | `XINI8001` on a marked `secret` key shows no value; a script reading it needs `secret` and `unsafe { }` |
| `unsafe/version/v10` | at version 1.0 each form keeps its 0.1.0 code (`unsafe(false) v: bool = true` `XINI1300`, `origin: unsafe uri = ...` `XINI1101`); a 1.0 file including a marked 1.1 file is `XINI8001` with the help to raise the header; `#feature preview syntax.unsafe` in a 1.0 file is `XINI0008` |
| `unsafe/version/no-feature` | at 1.1 without the `#feature` line each form is `XINI0228` naming `syntax.unsafe`; with the line and no host grant the line is `XINI0231` and each form `XINI0228` with the host help; a file without the line that includes a marked file is `XINI8001` |
| `unsafe/version/inactive` | in a file that enables the feature a well-formed `unsafe` modifier line in an inactive branch is clean, `unsafe(x) port = 1` there is `XINI1716`; without the feature both are `XINI1716`; an inactive `#include unsafe` is not resolved |
| `unsafe/audit/rows` | marks and direct uses appear in `unsafeMarks()` and `unsafeUses()` with `path` for keys and the judging `policy`, also under `DENY` and for uses without opt-in (`policy` `null`); `unsafeKeysNotAllowed()` lists marked keys that no allowance covers |
| `unsafe/java/opt-in` | without an opt-in, a typed read, `getValue`, a `lenient()` getter and a binding of a key marked as a whole throw `XINI8008` under every policy; `has` and export do not; with `allowUnsafe` for the path, or through `config.unsafe()`, the same reads and the binding succeed; a Java write of a listed value without an opt-in throws `XINI8008`, of another value succeeds |
| `unsafe/java/write` | a `rootOverride()` write of an allowed key marked as a whole writes `unsafe` into a XINI target that enables the feature and nothing into an INI target, and both reload; a write of a listed value writes `unsafe`, of another value none; a 1.0 XINI target and a 1.1 target without the `#feature` line are `XINI4004` |
| `unsafe/java/editor` | `addModifier(p, UNSAFE_VALUES)` throws; `addModifier(p, UNSAFE)` adds the opt-in on an override and throws on the declaring definition; `removeModifier(p, UNSAFE)` removes only the opt-in and throws when a use needs it; `removeModifier(p, UNSAFE_VALUES)` removes only the list |
| `unsafe/lsp/listed-value` | hover over `tls_verify = false` shows `unsafe(false) tls_verify: bool = true`; `XINI8001` there offers "add `unsafe`", which yields `unsafe tls_verify = false`; `XINI8001` for an include offers no such fix |
| `unsafe/cli/check` | `xini check --enable-preview=syntax.unsafe` (policy `deny`) passes a marked module's own file, fails a file whose only unsafe use is in a script, and accepts an INI override with `--allow-unsafe`; `--unsafe allow` without `--enable-preview` is `XINI7120` |
| `ini1/unsafe-word` | `unsafe port = 1` in a `.ini` file loads as the key `unsafe port` |

No existing `INI-1` case changes.

## Alternatives

- **Do nothing.** Risk stays in documentation; no host can refuse it, and no audit counts it (see Motivation).
- **A file-wide opt-in** (`#unsafe` as an opt-in for every use in the file, like Kotlin's module-wide `-opt-in` or
  Go's import of `unsafe`). Not part of this proposal; possible in a later version if a use case demands it. One line
  would cover every use of the file, so an author could no longer see which line takes the risk. Wide decisions belong
  to the host's policy. `#unsafe` stays the mark of a file, so a file-wide opt-in would need another form.
- **A section form** (`unsafe [dev]` as an opt-in for every key below). Rejected here: a section reaches keys in
  other files and lines far from the header, which is the audit problem of a file-wide form at a smaller scale.
- **An include opt-in that covers the included INI file's overrides.** Rejected: the include line names a file, not
  keys, and an INI file reached through several includes would be covered by whichever line happens to carry the
  word. The host names the paths instead.
- **A per-expression opt-in in scripts** (Swift's `unsafe` before one expression). Rejected in favour of
  Rust's block: one block form is easier to read and to search, and the lint `XINI8002` keeps blocks from growing
  without need.
- **Forbidding a marked function as a value.** Rejected: it would forbid passing a marked function to a safe helper
  that calls it inside a block. The `unsafe fn` type keeps the obligation at each call, as in Rust.
- **A mark that opts in for its own body** (Rust before the 2024 edition). Rejected: the declaration and the use are two
  obligations. Rust moved away from it ([RFC
  2585](https://raw.githubusercontent.com/rust-lang/rfcs/master/text/2585-unsafe-block-in-unsafe-fn.md)).
- **Mandatory propagation, as for `secret`** (whatever uses an unsafe member is unsafe itself). Rejected: it leaves no
  place where an author discharges the risk, and every caller up to the host would carry the mark.
- **One mechanism for risk and maturity** (Kotlin's `@RequiresOptIn` serves both). Rejected: a reader of the opt-in
  could not tell risk from immaturity, and a maturity marker must disappear on graduation while a risk mark stays.
  XIP-0003 has its own words.
- **Named markers** (`unsafe(net)`, `unsafe(tls)`), so a host can deny one kind. Rejected here: they invite a
  general tagging system. `unsafeUsesForModule` and `unsafeUsesForPrefix` let a host decide per module or per prefix.
- **A warning for a missing opt-in** (Swift's strict mode warns). Rejected: a warning that every build ignores makes
  the mark worthless, and a missing opt-in is always a mistake of the file, which the file's author can repair.
- **Script uses checked only where scripts run.** Rejected: a file would load under one host and fail under another
  that grants `allow`, and `xini check`, which runs no script, would never see them.
- **A silent host means `ALLOW`** (Rust, Kotlin). Rejected: the host would never learn that its configuration takes
  risks. **A silent host means `WARN`** (Java's `--illegal-native-access`). Rejected: a warning that no one reads
  lets an unsafe use that does critical things pass unseen; an unsafe use should be a clear break until the host
  decides. `WARN` stays available as the host's explicit choice.
- **Policy propagates through safe members** (a call of a safe function that contains an `unsafe` block counts as an
  unsafe use of the caller). Rejected: removing `unsafe` from a lower layer would then change the outcome for every
  caller, and a safe member could never take a risk on for its users. The inner use is judged once, where it is
  written, as Rust treats a safe function with an `unsafe` block.
- **One form of opt-in for Java reads.** Only the loader (`allowUnsafe`): the read sites carry no sign. Only the view
  (`config.unsafe()`): every read site must change, and must change again when a lower layer stops marking the key.
  Both forms are offered; either is enough, and a code base picks one.
- **`unsafeUsesForModule` that only lowers**, as `scriptsForModule` does. Rejected: "deny everything but my own
  module" could not be written. Raising by module trusts a claim, which Security weighs; the prefix form cannot be
  claimed by a file.
- **Other names**: `risky`, `insecure`, `delicate` (kotlinx.coroutines), `untrusted`, `@OptIn`. In Rust, C#, Go and
  Swift `unsafe` is about memory safety and undefined behaviour, which XINI does not have, and a reader might expect
  that meaning. Kept anyway: the word is the one readers already search for and know to review, its two roles (mark
  and opt-in) are the ones Rust gives it, and the mandatory reason says what the risk is. `untrusted` names a source,
  not a member; `insecure` covers only part of the risk; `delicate` is not widely known.
- **An unsafe value implied by the default** (`tls_verify: bool = true` makes every other value unsafe). Rejected: a
  reader of `tls_verify = false` cannot see in the syntax that `false` is an exception to the rule that a value is
  safe, and learns it only when the load fails or the host misbehaves. The value list names each unsafe value.
- **Writing the declared default needs no opt-in.** Rejected for the same reason: it makes the obligation depend on a
  value that the writing line does not show. A key is unsafe as a whole, or for the values its declaration lists.
- **Predicates in the value list** (`unsafe(< 1024) port: u16 = 8080`, `unsafe(matches "http:*")`). Not part of
  version 1.1. A later version may add them; the list of literals and variants covers the cases known today, and a
  predicate would need its own rules for types and for the cost of the check.
- **A reason on a key mark** (`unsafe("turns checks off") tls_verify`). Rejected: a key has exactly the two forms,
  and the parenthesised form lists values. The value list itself says what is unsafe.
- **A mark on any key through a section** (`unsafe("r") [dev]`). Rejected here for the same reason as the section
  opt-in; keys are marked one by one.
- **A quick fix that inserts `unsafe`.** Rejected: the opt-in is a decision, and a one-key repair would make it a
  reflex.

## Prior art

- **Rust.** `unsafe` "defines extra safety conditions" on `unsafe fn` and marks code that "the programmer asserts
  satisfies safety conditions" in `unsafe {}`
  ([Reference](https://raw.githubusercontent.com/rust-lang/reference/master/src/unsafe-keyword.md)); the 2024 edition
  warns on unsafe operations in an `unsafe fn` body without a block ([Edition
  Guide](https://raw.githubusercontent.com/rust-lang/edition-guide/master/src/rust-2024/unsafe-op-in-unsafe-fn.md)).
  XINI takes the word, the two roles, the block, the `unsafe fn` type of a marked function and a lint for a block
  without an unsafe operation; it avoids the old implied body block.
- **Clippy.** The lint `undocumented_unsafe_blocks` "checks for `unsafe` blocks and impls without a `// SAFETY: `
  comment"; it belongs to the restriction group, which is off unless a project enables it ([source][source]). XINI keeps
  the reason on the mark and leaves a reason at the use to a later lint (Open questions 1).
- **Rust lint levels and cargo-geiger.** `forbid(unsafe_code)` holds for one crate, and Cargo caps dependency lints
  ([rustc book](https://raw.githubusercontent.com/rust-lang/rust/master/src/doc/rustc/src/lints/levels.md)); geiger
  counts unsafe use over the dependency graph
  ([README](https://raw.githubusercontent.com/geiger-rs/cargo-geiger/master/README.md)). XINI puts the policy in the
  host, which sees the whole load, and the count in the audit.
- **C#.** `unsafe` needs `AllowUnsafeBlocks`, "false" by default ([compiler options][compiler-options]); the open
  "Unsafe Evolution" proposal says a member-level `unsafe` "has no external impact" and moves to a caller obligation
  ([proposal][proposal]). XINI takes the build-level switch and the visible caller obligation from the start.
- **Kotlin.** `@RequiresOptIn` with `@OptIn`, propagate or consume, error by default ([KEEP][keep]); kotlinx.coroutines
  uses the one mechanism for "delicate", experimental, preview, obsolete and internal APIs
  ([Annotations.kt][annotations-kt]). XINI takes the error default and the separate mark and opt-in; it avoids one
  mechanism for risk and maturity.
- **Swift.** SE-0458 adds `@unsafe` declarations and an `unsafe` expression, checked only in a strict mode whose
  diagnostics are warnings
  ([SE-0458](https://raw.githubusercontent.com/swiftlang/swift-evolution/main/proposals/0458-strict-memory-safety.md)).
  XINI takes the declaration mark, written as a prefix and not as an attribute; it avoids a mode that is off by
  default and warnings for a missing opt-in.
- **Java.** The operator decides with `--enable-native-access` and `--illegal-native-access=allow|warn|deny`, `warn` by
  default, and preview has its own switch ([`java`
  manual](https://raw.githubusercontent.com/openjdk/jdk/master/src/java.base/share/man/java.md)). XINI takes the host's
  three-step policy and two separate switches for risk and maturity; it avoids `warn` as the default.
- **Go.** Importing `unsafe` is the opt-in; such a package "must be vetted manually"
  ([spec](https://raw.githubusercontent.com/golang/go/master/doc/go_spec.html)). XINI avoids the file granularity, which
  says nothing about which line is risky.

[source]: https://raw.githubusercontent.com/rust-lang/rust-clippy/master/clippy_lints/src/undocumented_unsafe_blocks.rs
[compiler-options]: https://raw.githubusercontent.com/dotnet/docs/main/docs/csharp/language-reference/compiler-options/language.md
[proposal]: https://raw.githubusercontent.com/dotnet/csharplang/main/proposals/unsafe-evolution.md
[keep]: https://raw.githubusercontent.com/Kotlin/KEEP/master/proposals/opt-in.md
[annotations-kt]: https://raw.githubusercontent.com/Kotlin/kotlinx.coroutines/master/kotlinx-coroutines-core/common/src/Annotations.kt

## Open questions

1. **A reason at the use.** Clippy's restriction lint asks for a `// SAFETY:` comment on each block. Default: no
   reason at the opt-in, which keeps "a mark has a reason, an opt-in has none"; a later lint may ask for a comment
   before a block or a key.
2. **Code numbers.** Other proposals add codes at the same time. Default: the 8xxx numbers above while the feature
   is preview, and the permanent numbers listed in Diagnostics at stabilization; a number taken when this is built
   moves to the next free number of the same block, with the messages above.
