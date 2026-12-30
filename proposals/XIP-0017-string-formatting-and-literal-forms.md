# XIP-0017: String formatting and literal forms

| Field | Value |
|---|---|
| XIP | 0017 |
| Title | String formatting and literal forms |
| Project | Origami |
| Author | Erik Pförtner |
| Status | Draft |
| Target | unscheduled |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

Script interpolations gain format specifications, `"\{port:>6}"` and `"\{ratio:.2}"`, and script code gains raw
strings with hash delimiters, `#'it's'#`, for text that contains a quote. A lint at data level reports values such
as `1m30s` that look like a duration but are silently text. Width suffixes such as `42u8` stay rejected; byte
strings, `b"\x00\xff"`, give script literals of the `bytes` type of XIP-0015.

## Motivation

Three small gaps show up as soon as a script builds text or a file holds a duration.

**Padding and precision.** Format specifications are reserved: `"\{self.port:04}"` is `XINI2114` ("format
specifications in interpolations are reserved"). The substitute is a method chain, and it is wrong for negative
numbers. This file loads today:

```xini
#xini 1
#scripts allow
[report]
delta: int = -42
ratio: double = 0.333333
line = ${ "delta=\{self.delta.to_string().pad_start(8, "0")} ratio=\{self.ratio}" }
```

`line` is `delta=00000-42 ratio=0.333333` (probed): the zeros go before the sign, and there is no way to round a
`double` to two places for display without arithmetic and a second `to_string`.

**A quote inside a raw string.** `'...'` never interpolates and has no escapes, so it cannot contain `'`. A script
that needs the text `it's '\{x}'` literally must use `"..."` and escape the backslash and both braces. In script
code `#` is never a token (`XINI2004`), so no form exists today.

**`1m30s` is text.** Go and many tools spell minutes `m`. In XINI minutes are `min`, and `m` is not a duration
unit. A value without a declared type that does not parse as a literal is text, so this loads without a word:

```xini
#xini 1
[game]
respawn = 1m30s
grace = 1h30m
```

`respawn` and `grace` are the strings `1m30s` and `1h30m` (probed). The mistake surfaces only when Java calls
`getDuration("game.respawn")`. With `respawn: duration = 1m30s` the load fails with `XINI1102` ("expects
`duration`, found text `1m30s`") and no help; in a script, `1m30s` is `XINI2211` "no unit `m` in scope".

## Design

### Overview

| Part | Where | Gate |
|---|---|---|
| Format specifications `\{expr:spec}` | script mode, inside `"..."` and `"""` | preview feature `scripts.format_specs` |
| Raw strings with hash delimiters | script mode only | preview feature `scripts.raw_strings` |
| Byte strings `b"..."` | script mode only, needs `bytes` of XIP-0015 | preview feature `scripts.byte_strings` |
| Lint `duration-spelling` | data level, values without a declared type | stable, from the language version of its release |
| Better help for `XINI1102` and `XINI2211` | both levels | stable, every language version |

Width suffixes are not proposed (see Alternatives).

### Format specifications

```
interpolation = "\{" expr [ ":" format-spec ] "}" ;
format-spec   = [ [ fill ] align ] [ "+" ] [ "0" ] [ width ] [ "." precision ] [ kind ] ;
fill          = any character except "{" "}" "\" ;
align         = "<" | ">" | "^" ;
width         = digit { digit } ;               (* 0 ..= 1024 *)
precision     = digit { digit } ;               (* 0 ..= 64 *)
kind          = "x" | "X" | "o" | "b" | "e" ;
```

The `:` is a single colon at nesting depth zero of the interpolation; `::` of a path is not a colon here, as today
(`"\{u64::MAX}"` loads). The specification is text up to the closing `}`; it holds no expression, so width and
precision are fixed when the file is checked.

| Spec part | Applies to | Meaning |
|---|---|---|
| `fill` `align` `width` | every displayable type | pad the canonical text to `width` characters; default align `>` for numbers, `<` otherwise; default fill a blank |
| `+` | integers, floats, `decimal`, `bigint` | write `+` before a non-negative value |
| `0` | integers, floats, `decimal`, `bigint` | pad with zeros after the sign; ignores `fill` and `align` |
| `.precision` | floats, `decimal` | round half to even to that many places; for other types `XINI8171` |
| `x` `X` `o` `b` | integer types | radix 16, 16 upper case, 8, 2, without prefix; for other types `XINI8171` |
| `e` | floats | scientific form with `precision` places |

Width counts Unicode scalar values, as `len()` does. The canonical text of 0.1.0 stays the text of every value
without a specification.

```xini
#xini 1.1
#feature preview scripts.format_specs for 0.4
#scripts allow
[report]
delta: int = -42
ratio: double = 0.333333
port: u16 = 80
line = ${ "delta=\{self.delta:08} ratio=\{self.ratio:.2} port=[\{self.port:>6}] mask=\{255:08b}" }
```

`line` is `delta=-0000042 ratio=0.33 port=[    80] mask=11111111`. In Java the same line is
`String.format("delta=%08d ratio=%.2f port=[%6d] mask=%8s", ...)` with a manual binary conversion; XINI checks the
specification against the type when the file is checked, where Java's `Formatter` throws at run time.

**Cost.** The result length is charged before the text is built, as for `pad_start`. A width above 1024 or a
precision above 64 is `XINI8170`.

**Secrets.** A specification changes only layout. An interpolation of a `secret` value is secret by the existing
rule; its masked form `***` is not padded, so the width of a secret is never shown.

### Raw strings with hash delimiters

```
hashed-raw       = hashes "'" { any character } "'" hashes ;     (* one line, no line terminator *)
hashed-raw-block = hashes "'''" { ws } eol { block-line } { ws } "'''" hashes ;
hashes           = "#" { "#" } ;                                 (* 1 ..= 16, the same count on both sides *)
```

The forms exist **in script mode only**. The content ends at the first `'` (or `'''`) followed by exactly as many
`#` as opened it. Nothing inside is processed: no escape, no interpolation. `#'it's'#` is the four characters
`it's`; `##'a'#b'##` is `a'#b`. A block follows the layout rules of `'''`.

At data level the text stays what it is today: `v = #'it's'#` is the text `#'it's'#` (probed), and `#` keeps its
comment meaning at the start of a line. In Java terms, the form is the raw string literal that Java considered and
withdrew; Java text blocks still process escapes.

The region scanner that finds the end of `${ ... }` learns the form, so `${ #'}'# }` closes at the last `}`. Today
the same text is `XINI2001` or `XINI2004`, so no loading file changes.

### Byte strings

```
byte-string = "b" '"' { byte-char | "\x" hex hex | "\\" | '\"' | "\n" | "\r" | "\t" | "\0" } '"' ;
byte-char   = any printable ASCII character except '"' and "\" ;
```

A byte string is a literal of type `bytes` (XIP-0015) in script mode: `b"PNG\r\n"` is six bytes, `b"\x00\xff"` two.
The `b` stands directly before the quote; `b "x"` keeps its 0.1.0 meaning, a name and a string. A byte string never
interpolates, and a character outside printable ASCII is `XINI8173`: bytes above 127 are written as `\x..`, so no
text encoding is involved. At data level, `bytes` values stay base64 strings as XIP-0015 specifies; this form does
not exist there.

Today `b"abc"` in a script is `XINI2201` "cannot find `b` in this scope" followed by `XINI2100` (probed).

### The lint `duration-spelling`

A value of a key **without a declared type** whose text is two or more `amount unit` pairs, of which at least one
unit is `m` and the others are built-in duration units, and which becomes a valid duration literal when each `m`
is replaced by `min`, gets the warning `XINI1045` at the value. A quantity type in scope that declares the unit `m`
(a length, with XIP-0001) turns the lint off for that value. `1m30s` and `1h30m` are reported; `5m`, `1m2x` and a
quoted `"1m30s"` are not. The value stays text: a lint never changes meaning.

The help of `XINI1102` for a `duration` key and of `XINI2211` for a unit `m` gains "minutes are `min`: write
`1min30s`" when the replacement would succeed.

### Java API

None. The facade exposes no script syntax, and the lint arrives through the existing diagnostics.

### Command line

None beyond the new codes in `xini check` and the options `--enable-preview=scripts.format_specs`,
`--enable-preview=scripts.raw_strings` and `--enable-preview=scripts.byte_strings`. `xini fmt` prints
specifications, hashed strings and byte strings as written.

### Language server

The semantic tokens mark a format specification as `string.format` and a hashed raw string as `string`. Hover on an
interpolation with a specification shows the type and the rendered example of the specification with the value
`42`. The lint offers no quick fix in this proposal; a quick fix "write `1min30s`" belongs to the editing
assistance of XIP-0036.

### Diagnostics

Numbers are provisional. The feature codes take the block `XINI8170`-`XINI8179`, ten times the number of this
proposal, so that proposals written in parallel cannot collide.

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI8170` | error | invalid format specification `{spec}`: {reason} | "a specification is `[[fill]align][+][0][width][.precision][x\|X\|o\|b\|e]`" |
| `XINI8171` | error | `{part}` does not apply to `{type}` | per part: "precision applies to floats and `decimal`", "radix applies to integer types" |
| `XINI8172` | error | unterminated raw string; it closes with `'{hashes}` | "close it with the same number of `#` it opened with" |
| `XINI8173` | error | `{char}` cannot stand in a byte string | "write a byte above 127 or a control character as `\x..`" |
| `XINI1045` | lint `duration-spelling`, warn | `{text}` is text, not a duration | "minutes are `min`: write `{fixed}` for a duration, or quote the value to keep it as text" |

At stabilization `XINI8170`-`XINI8173` take the next free codes of the script syntax block `XINI2000`-`XINI2199`.
`XINI1045` is declared in `XiniValueCodes` of `xini-model` and is stable from the release that adds it.

## Versioning

- **Features.** `scripts.format_specs`, `scripts.raw_strings` and `scripts.byte_strings` enter at **preview**,
  each with the lowest language version 1.1, in the release line that builds them. A file uses them with
  `#feature preview <name> for <line>` and the host's grant. The examples write `for 0.4` for that line; the
  proposal is not scheduled, and the line is whichever release builds it.
- **Older files.** In a file without the feature, `\{x:04}` stays an error: `XINI0228` naming
  `scripts.format_specs` where recognition applies (the `:` at depth zero, which `XINI2114` already detects), and
  `XINI2114` in 0.1.0. A hashed raw string is recognised at the `#` that `XINI2004` reports today, a byte string at
  a name `b` that a string follows without a blank. `scripts.byte_strings` also needs the feature that brings
  `bytes` (XIP-0015); without it the literal has no type and is `XINI0228` naming that feature.
- **The lint** applies to files that declare the language version of the release that adds it, or a later one
  (XIP-0003). It adds no meaning; a file that loads keeps loading.

## Compatibility

- Every new script form is an error in 0.1.0: `XINI2114` for a specification (case
  `script/expressions/rejected.diagnostics#format-specification-reserved`), `XINI2004` or `XINI2001` for `#` in a
  script, `XINI2201` for `b"..."`. Their expectations change to `XINI0228` only, as XIP-0003 requires of
  recognised forms.
- At data level nothing changes meaning: hashed raw strings do not exist there, and `#'x'#` stays text.
- The lint adds a warning to files of its version such as `respawn = 1m30s`; they load with the same values.
- `INI-1` is untouched: an INI-level file has no scripts and no lints of this kind, and its text means what it
  meant.

## Security

- **Authority.** None added; formatting and literals are pure.
- **Secrets.** A secret interpolation stays secret and masked; padding never reveals its length (see above).
- **Limits.** The formatted length is charged before it is built; width and precision are bounded at check time.
  The raw-string scanner is linear in the text and bounds the hash count at 16.
- **Supply chain.** None.

## Conformance

| Group / case | Expectation |
|---|---|
| `script/formatting/specs.results` | each row of the spec table for each type it applies to, with signed and zero values |
| `script/formatting/spec-errors.diagnostics` | `XINI8170` for width 1025, `XINI8171` for `.2` on `int` and `x` on `double` |
| `script/formatting/secret.results` | `"\{self.pw:>20}"` in a `secret` body renders `***` unpadded |
| `script/formatting/feature-off.diagnostics` | the forms without the feature are `XINI0228` |
| `script/literals/hashed-raw.results` | `#'it's'#`, `##'a'#b'##`, a block form, and `${ #'}'# }` as one region |
| `script/literals/hashed-raw-errors.diagnostics` | `XINI8172` for an unclosed form and for mismatched hash counts |
| `script/literals/byte-strings.results` | `b"PNG\r\n".len()` is 6; `b"\x00\xff"[1]` is `255u8`; `b "x"` stays a name and a string |
| `script/literals/byte-string-errors.diagnostics` | a non-ASCII character in a byte string is `XINI8173` |
| `core/literals/hash-text.values` | at data level `#'it's'#` stays the text `#'it's'#` |
| `core/literals/duration-spelling.diagnostics` | `1m30s`, `1h30m` warn `XINI1045`; `5m`, `"1m30s"`, and a key typed by a length with unit `m` do not |
| `script/expressions/rejected.diagnostics#format-specification-reserved` | changed: `XINI0228` |

## Alternatives

- **Do nothing.** `pad_start` and `to_string_radix` cover some cases. Rejected: the sign case is wrong, decimal
  places need arithmetic, and the `1m30s` mistake stays silent.
- **printf style, `format("%08d", x)`.** Familiar from Java, but the specification is checked only at run time and
  arguments are matched by position. Rejected for the inline form, which the checker sees with its type.
- **Width and precision from expressions (`\{x:>w$}`).** Rejected: the cost would depend on a value; static bounds
  are simpler and cover configuration output.
- **Hashed raw strings at data level too.** Rejected: `#'x'#` is valid text there today, and a minor version only
  adds.
- **Width suffixes `42u8`.** Rejected again: the literal grammar is shared by both levels and frozen, and the
  expected type already gives the width (`let x: u8 = 42`, `42.to<u8>()`).
- **Accept `m` as minutes.** Rejected: `m` is the metre in XIP-0001, and a second spelling of a unit is a trap of
  its own. The lint teaches the one spelling.

## Prior art

- **Rust `std::fmt`.** The format spec `[[fill]align][sign]['#']['0'][width]['.' precision][type]` is checked at
  compile time by the `format!` macro ([std::fmt][rust-fmt]). XINI takes the grammar subset and the static check; it
  avoids width and precision arguments.
- **Python.** The format specification mini-language has the same shape and is used inside f-strings
  ([string, Format Specification Mini-Language][python-format]). XINI takes `^` for centring and `=`-free zero
  padding after the sign.
- **Java.** `java.util.Formatter` checks `%08d` at run time and throws `IllegalFormatException`
  ([Formatter][java-formatter]); text blocks still process escapes ([JEP 378](https://openjdk.org/jeps/378)), and
  raw string literals were withdrawn ([JEP 326](https://openjdk.org/jeps/326)). XINI moves the check to load time.
- **Rust and Swift raw strings.** `r#"..."#` in Rust ([Reference, Raw string literals][rust-raw]) and `#"..."#` in
  Swift ([SE-0200][se-0200]) close with the same number of `#`. XINI takes the hash count and keeps `'` as its
  raw quote.
- **Go.** `time.ParseDuration` accepts `1h30m` and `1m30s`, with `m` for minutes ([time.ParseDuration][go-duration]).
  This is where the mistaken spelling comes from; XINI keeps `min` and reports the Go spelling.

[rust-fmt]: https://doc.rust-lang.org/std/fmt/index.html
[python-format]: https://docs.python.org/3/library/string.html#format-specification-mini-language
[java-formatter]: https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/util/Formatter.html
[rust-raw]: https://doc.rust-lang.org/reference/tokens.html#raw-string-literals
[se-0200]: https://github.com/swiftlang/swift-evolution/blob/main/proposals/0200-raw-string-escaping.md
[go-duration]: https://pkg.go.dev/time#ParseDuration

## Open questions

1. **Pull the lint forward.** The lint and the two helps change no meaning and could ship alone in 0.2.0, the
   first release with a version that the lint can have. Default: ship them with the first release that has room,
   independent of the preview features.
2. **Byte strings at data level.** Default: none; a data-level `bytes` value is base64 text, as XIP-0015 specifies.
3. **Specifications for temporal values** (`\{d:%Y-%m}`). Default: no; temporal values keep their canonical
   ISO text, and a pattern language is a separate proposal.
4. **Locale.** Default: none, ever; formatting is locale-independent, like every text XINI produces.
5. **One feature or three.** Default: three, because the forms are independent and may stabilise apart.
6. **Code numbers.** Provisional: `XINI8170`-`XINI8173` while preview, `XINI1045` for the lint; a number taken when
   this is built moves to the next free number of the same block.
