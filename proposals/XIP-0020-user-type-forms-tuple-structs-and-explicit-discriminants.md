# XIP-0020: User type forms: tuple structs and explicit discriminants

| Field | Value |
|---|---|
| XIP | 0020 |
| Title | User type forms: tuple structs and explicit discriminants |
| Project | Origami |
| Author | Erik Pförtner |
| Status | Draft |
| Target | unscheduled |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

Script code gains tuple structs, `struct Port(u16);`, whose fields are numbered instead of named, and explicit
discriminants on enums whose variants carry no data, `enum Level { Low = 1, High = 10 }`, with `value()` and
`from_value`. Both shorten code that scripts already write with a one-field struct or a pair of `match`
expressions. Both forms are errors with a precise help today; they arrive as two preview features.

## Motivation

Both forms are rejected with a help that names the workaround:

| Text | 0.1.0 |
|---|---|
| `struct P(i32, i32);` | `XINI2100` "expected `{`, found `(`", help "tuple structs are not supported; declare named fields" |
| `enum E { A = 1, B = 2 }` | `XINI2100` "expected `,` or `}`, found `=`", help "explicit discriminants are not supported" |

The workarounds load today and give `level = normal`, `privileged = true` (probed):

```xini
#xini 1
#scripts allow
script {
    enum Level { Low, Mid, High }
    impl Level {
        fn code(self) -> int {
            match self { Level::Low => 1, Level::Mid => 5, Level::High => 10 }
        }
        fn from_code(c: int) -> Level? {
            match c { 1 => Some(Level::Low), 5 => Some(Level::Mid), 10 => Some(Level::High), _ => None }
        }
    }
    struct Port { value: u16 }
    fn admin(p: Port) -> bool { p.value < 1024 }
}

[log]
level_code: int = 5
level: string = ${ match Level::from_code(self.level_code) { Some(Level::High) => "high", Some(_) => "normal", None => "unknown" } }
privileged: bool = ${ admin(Port { value: 80 }) }
```

The two `match` expressions repeat every pair of variant and number, and nothing checks that they agree. A struct
with one field named `value` exists only to give `u16` a name of its own, and every use spells the field out.

## Design

### Tuple structs

```
struct_item   = "struct" IDENT ( "{" fields "}" | "(" tuple_fields ")" ";" ) ;
tuple_fields  = type { "," type } [ "," ] ;          (* 1 ..= 16 fields *)
```

- **Construction** is a call of the type name: `Port(80)`, `Point(1, 2)`. Each argument has exactly its field's
  type, with literal adaptation as for any argument.
- **Access** is by position: `p.0`, `p.1`, with the tuple-access lexing of 0.1.0 (`t.0.1` is two accesses).
- **Patterns**: `Point(x, y)`, `Port(n)`, with `_` and `..` as in tuple patterns.
- **Struct update** `Point(..p)` is not offered; a tuple struct has at most 16 fields and is rebuilt by position.
- **Identity.** A tuple struct is a nominal type: `Port` is not `u16`, and `Port(80) == 80` is `XINI2302`. Equality,
  hashing as a map key and the rules of `pub` and `use` are those of a struct with named fields.
- **Storage and export.** Where a named struct can be a computed result, a tuple struct can too; the tree and the
  export show it as a struct whose field names are `0`, `1`, and so on.

```xini
#xini 1.1
#feature preview scripts.tuple_structs for 0.4
#scripts allow
script {
    struct Port(u16);
    fn admin(p: Port) -> bool { p.0 < 1024 }
}

[log]
privileged: bool = ${ admin(Port(80)) }
```

For a Java reader: `struct Point(int, int);` is `record Point(int x, int y)` without component names. The common
use is the one-field "newtype" that gives a primitive a name of its own.

### Explicit discriminants

```
enum_item     = "enum" IDENT "{" variant { "," variant } [ "," ] "}" ;
variant       = IDENT [ "=" [ "-" ] INTEGER ] | ... ;   (* tuple and struct variants as in 0.1.0 *)
```

- A discriminant is allowed only when **every** variant of the enum is a unit variant and **every** variant has one.
  An enum with some discriminants, or with a data variant and a discriminant, is `XINI8201`.
- Values are `int` literals, distinct within the enum (`XINI8200`), written in any order.
- `E::A.value()` returns the `int`. `E::from_value(n: int) -> E?` returns the variant or `None`. Both exist only on
  enums that declare discriminants; on other enums they stay `XINI2209` "no field or method". A method `value` or a
  function `from_value` in the file's own `impl E` wins, and so does a variant of the name: with
  `enum L { Low(int), from_value(int) }`, `L::from_value(3)` builds the variant, as in 0.1.0 (probed).
- Matching, equality and display (`to_string()` gives the variant name, never the number) are unchanged. There is no
  implicit discriminant and no `ordinal()`: an enum without `=` has no number.

```xini
#xini 1.1
#feature preview scripts.discriminants for 0.4
#scripts allow
script {
    enum Level { Low = 1, Mid = 5, High = 10 }
}

[log]
level_code: int = 5
level: string = ${ match Level::from_value(self.level_code) { Some(Level::High) => "high", Some(_) => "normal", None => "unknown" } }
```

For a Java reader: `enum Level { LOW(1), MID(5), HIGH(10); final int value; ... }` with a static lookup method,
written in one line. XINI has no `ordinal()` on purpose: reordering variants never changes a number.

### Java API

None. Script types do not appear in the facade; a computed tuple struct reaches Java as a struct value, as named
structs do.

### Command line

None beyond the new codes and the `--enable-preview` names. `xini fmt` prints both forms as written.

### Language server

Hover on `p.0` shows the field type; hover on a variant with a discriminant shows `= 5`. Completion offers `value`
and `from_value` only where they exist.

### Diagnostics

Numbers are provisional, in the block `XINI8200`-`XINI8209`.

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI8200` | error | discriminant `{n}` is used by `{a}` and `{b}` | "give each variant its own value" |
| `XINI8201` | error | `{enum}` mixes discriminants with {variants without one, data variants} | "give every variant a value, or none; data variants take no value" |
| `XINI8202` | error | `{type}` has {n} fields, found {m} arguments | "a tuple struct is built with one argument per field: `{type}({fields})`" |
| `XINI8203` | error | a tuple struct has at most 16 fields | "declare named fields" |

At stabilization they take the next free codes of the item block `XINI2200`-`XINI2299`.

## Versioning

Two features, `scripts.tuple_structs` and `scripts.discriminants`, enter at **preview** with the lowest language
version 1.1 in the release line that builds them; the examples write `for 0.4` for that line. In a file without the
feature both forms stay errors; the existing help of `XINI2100` becomes `XINI0228` naming the feature, because the
parser already detects both shapes (the help text above proves it).

## Compatibility

Both forms are `XINI2100` in 0.1.0, so no loading file changes. The cases that pin the 0.1.0 helps change from
`XINI2100` to `XINI0228` only. `value` and `from_value` exist only on enums that could not be declared before.
`INI-1` is untouched: an INI-level file has no scripts.

## Security

None, because both forms are new spellings of types that scripts already have: no authority, no new path for a
secret, no new resource beyond one field access or one lookup in a table of at most the variant count.

## Conformance

| Group / case | Expectation |
|---|---|
| `script/items/tuple-structs.results` | construction, `.0` access, patterns, equality, map keys, a computed tuple struct in the tree |
| `script/items/tuple-struct-errors.diagnostics` | wrong arity `XINI8202`, 17 fields `XINI8203`, `Port(80) == 80` `XINI2302` |
| `script/items/discriminants.results` | `value()`, `from_value` hit and miss, negative values, display by name; a variant named `from_value` wins |
| `script/items/discriminant-errors.diagnostics` | duplicate `XINI8200`; partial and data-variant mixes `XINI8201`; `value()` on a plain enum `XINI2209` |
| `script/items/type-forms-feature-off.diagnostics` | both forms without the feature are `XINI0228` |

## Alternatives

- **Do nothing.** The workarounds work. Rejected as the long-term answer: the pair of `match` expressions can drift
  apart unnoticed, and the help already promises nothing better.
- **Implicit discriminants (0, 1, 2) and `ordinal()`.** Rejected: reordering variants would change numbers that
  may be stored in keys; Java's `ordinal()` documentation warns against exactly this use.
- **Discriminants on data variants.** Rejected: a number would no longer identify a value, and `from_value` could
  not build the data.
- **Associated constants instead** (`const LOW: int = 1;` in an `impl`). Possible with XIP-0006's associated items
  later, but it keeps two lists apart again.

## Prior art

- **Rust.** Tuple structs and unit-only enums with explicit discriminants, `enum E { A = 1 }`
  ([Reference, Structs][rust-structs]; [Reference, Enumerations][rust-enums]). XINI takes both forms; it avoids
  implicit discriminants and casts with `as`.
- **Java.** Records declare components with names ([JLS 8.10][jls-records]); `Enum.ordinal()` is "designed for use by
  sophisticated enum-based data structures" and not for general use ([Enum][java-enum]). XINI keeps names optional
  for small positional types and has no ordinal.
- **Kotlin.** Value classes wrap one value under a new type name ([Inline value classes][kotlin-value]). XINI's
  one-field tuple struct serves the same purpose without the boxing rules.

[rust-structs]: https://doc.rust-lang.org/reference/items/structs.html
[rust-enums]: https://doc.rust-lang.org/reference/items/enumerations.html
[jls-records]: https://docs.oracle.com/javase/specs/jls/se25/html/jls-8.html#jls-8.10
[java-enum]: https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/lang/Enum.html
[kotlin-value]: https://kotlinlang.org/docs/inline-classes.html

## Open questions

1. **Data-level enums.** XIP-0001 adds `enum` at data level. Default: discriminants stay script-only; a data-level
   enum is read and written by variant name, and a later proposal decides whether files may also write the number.
2. **Unit structs** (`struct Marker;`). Default: not part of this proposal.
3. **The type of a discriminant.** Default: `int`. `enum E: u8 { ... }` could follow if a use appears.
4. **Field count limit.** Default: 16, so that a positional type stays readable; a larger one has named fields.
5. **Code numbers.** Provisional; a number taken when this is built moves to the next free number of the same block.
