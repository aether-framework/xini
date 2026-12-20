# XIP-0015: Further declared value types

| Field | Value |
|---|---|
| XIP | 0015 |
| Title | Further declared value types |
| Project | Bonsai |
| Author | Erik Pförtner |
| Status | Draft |
| Target | unscheduled |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

XINI gains two built-in declared types and one library type: `regex`, a regular expression checked at load and
matched in scripts in linear time; `bytes`, binary data written as base64 text; and `xini.types::Uuid`, a string with
a new `format = uuid` facet. `version` is not added, because XIP-0001's `xini.types::Semver` covers it. The proposal
states the rule that decides between a built-in type and a library type, so that later candidates are judged the same
way.

## Motivation

The declared-type mechanism exists so that types can be added without touching the literal grammar: `bigint`,
`decimal`, `path`, `uri` and enums are its first members, they are never inferred, and their text is checked at load.
The value chapter names `regex`, `uuid` and `version` as further members, and the script chapter defers regular
expressions and `bytes`.

Today a pattern is a string, and nothing checks it before the host compiles it:

```xini
#xini 1

[filter]
allow = '^(api|web)\.example\.com$'
deny = '^(admin'
```

`deny` loads; the host's `Pattern.compile` throws later, at the first request, with no file position. A script cannot
match it either: string methods offer `contains`, `starts_with` and `matches_glob`, and a glob cannot express
alternatives.

Binary values have the same problem. A key, a certificate fingerprint or a salt is written as base64 text, and every
host decodes and validates it itself. A UUID is a `string`, and `0f8fad5b-d9cb-469f-a028-` loads.

XIP-0001 has meanwhile added restricted types with facets, among them `format = host` and `format = semver`, and the
library types `xini.types::Url` and `xini.types::Semver`. This changes the question from "which built-in types" to
"built-in or library".

## Design

### Built-in or library: the rule

- A **library type** is a restricted type of XIP-0001: a base type plus facets. It fits a value that is text, or a
  number, with a syntax rule. Its value in scripts and in Java is its base type.
- A **built-in type** is a new type name of the language. It is needed when a value has its own representation or
  operations that no base type has.

By that rule `version` and `uuid` are library types, `regex` and `bytes` are built-in.

### `regex`

- **Declaration.** `pattern: regex = '^(api|web)\.example\.com$'`. The value is a string literal, usually raw. It must
  be a pattern of the supported syntax (`XINI8150` otherwise), at most 1,024 Unicode scalar values (`XINI8151`).
- **Syntax.** The subset of `java.util.regex.Pattern` that has a linear-time matcher: literals and escapes, `.`,
  character classes with ranges and negation, the predefined classes `\d \w \s` and their negations, anchors `^ $ \b
  \B`, groups `( )`, non-capturing `(?: )`, named `(?<name> )`, alternation, and the quantifiers `* + ? {n} {n,}
  {n,m}` with lazy forms. Back-references, look-around, possessive quantifiers, atomic groups and embedded flags
  other than `(?i)` are `XINI8152`. In this subset a pattern means the same in XINI and in `Pattern`.
- **Scripts.** A `regex` key reads as a value of type `regex`; `s.parse<regex>()` builds one at run time and returns
  `Result<regex, string>`. Methods: `is_match(s) -> bool`, `find(s) -> (int, int)?`,
  `captures(s) -> Map<string, string>?`, `replace_all(s, with) -> string`, `split(s) -> List<string>`, `text()`.
  `regex` is displayable as its source text, and is not key-storable from scripts.
- **Cost.** Matching runs a Thompson-style automaton without backtracking and charges `(1 + n) * (1 + p)` steps, with
  `n` the length of the text and `p` of the pattern, the cost model of `matches_glob`. No input can take more.
- **Java.** `getRegex(path)` returns a `java.util.regex.Pattern` compiled from the source text; the subset rule makes
  its meaning equal. Binding supports `Pattern` components.

```xini
#xini 1.1
#feature preview types.regex for 0.4
#scripts allow

[filter]
allow: regex = '^(api|web)\.example\.com$'
deny: regex = '^(admin'
matches: bool = ${ self.allow.is_match("api.example.com") }
```

`deny` is `XINI8150` at load: "unclosed group".

### `bytes`

- **Declaration.** `salt: bytes = "c2FsdHk="`. The value is a string literal in base64 of RFC 4648, section 4, with
  padding; whitespace is not allowed inside. Anything else is `XINI8153`. The empty string is zero bytes.
- **Scripts.** A value of type `bytes` with `len()`, indexing to `u8`, `slice(from, to)`, `==`, `to_hex()`,
  `to_base64()`, and `"...".decode_base64() -> Result<bytes, string>`. Literals of bytes in scripts are left to the
  string literal proposal.
- **Display.** `bytes` is displayable as base64. It is key-storable and host-passable as `byte[]`.
- **Java.** `getBytes(path)` returns a fresh `byte[]`; binding supports `byte[]` components. A `secret` bytes key is
  masked like every secret value.

### `xini.types::Uuid`

- **Facet.** `format = uuid` joins the closed facet list of XIP-0001 for the base `string`: 32 hexadecimal digits in
  the groups 8-4-4-4-12 separated by `-`, either case, the textual form of RFC 9562, section 4. No braces, no `urn:`
  prefix. A failure is XIP-0001's `XINI1143`.
- **Library.** `xini:types` gains `pub type Uuid: string { format = uuid }` at the language version of the release
  that adds it.
- **Java.** Binding supports `java.util.UUID` components for keys of any string type; `UUID.fromString` is applied to
  the value, which the facet has already checked.

### `version`

Not added. `xini.types::Semver` of XIP-0001 is the type for versions, and comparing versions in scripts is a library
function, not a type.

### Command line and language server

No command changes; `check` reports the new codes. The language server colours `regex` and `bytes` as built-in types,
and hover over a `regex` value shows whether it compiles.

### Diagnostics

While a feature is unfinished its own conditions have codes in the block `XINI8000`-`XINI8999`, as XIP-0003
requires. **The numbers are provisional**: this proposal uses `XINI8150`-`XINI8159`, and the numbers are assigned in
order when a feature is built. At stabilization each condition takes the next free number of the type block
`XINI1100`-`XINI1199`; a run-time failure of `parse<regex>()` is a `Result`, not a trap.

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI8150` | error | `{path}` is not a valid regular expression: {detail} | per detail, such as "close the group opened here" |
| `XINI8151` | error | a regular expression has at most 1,024 characters | "split the pattern" |
| `XINI8152` | error | `{construct}` is not supported in a XINI regular expression | "XINI matches in linear time; rewrite without {construct}" |
| `XINI8153` | error | `{path}` is not base64: {detail} | "write padded base64, such as `\"c2FsdHk=\"`" |

For a `secret` key every message names the path only, never the value or its shape.

## Versioning

- **Features.** `types.regex` and `types.bytes` enter at preview in the release line that schedules them, with the
  lowest language version 1.1; the facet `format = uuid` and `xini.types::Uuid` enter with the library version of
  that release, under the rules of XIP-0001 and XIP-0003 for library members.
- **What an older file sees.** In 0.1.0 `x: regex`, `x: bytes` and `format = uuid` are unknown types or facets
  (`XINI1100`, and XIP-0001's `XINI1142`). A release that ships a feature reports `XINI0228` in a file without the
  `#feature` line.
- **Type names.** `regex` and `bytes` become names of the prelude at the language version where they are stable, with
  the lowest rank (XIP-0001). The set of fixed primitive type names is closed and does not gain them. A file that
  declares its own `enum regex` keeps it, at an older version and after it raises its header or enables the feature; the
  built-in type is then `xini.prelude::regex`.

## Compatibility

- Every new form is an error in every 0.1.0 file; no file that loads today changes meaning.
- **`INI-1` is untouched.** INI-level files have no declared types.
- **Strings stay strings.** A pattern or a base64 value written without the declaration is a string, as today.
- **API.** Two getters and three binding targets are added; no signature changes.

## Security

- **Authority.** None is added. Matching and decoding are pure computations.
- **Secrets.** Diagnostics of a secret key name the path only, as XIP-0001 requires of facets.
- **Limits.** Patterns are at most 1,024 characters; matching is linear in text and pattern and charged to the step
  budget, so no pattern can cause catastrophic backtracking. Base64 decoding is linear and bounded by the file size.
- **Supply chain.** None, because the matcher is written in XINI and no dependency is added.

## Conformance

- `types/regex/valid`, `types/regex/invalid` (`XINI8150`), `types/regex/too-long` (`XINI8151`),
  `types/regex/backreference` (`XINI8152`), `types/regex/lookaround` (`XINI8152`).
- `script/regex/is-match`, `script/regex/captures`, `script/regex/replace-all`, `script/regex/cost-linear`.
- `types/bytes/valid`, `types/bytes/empty`, `types/bytes/invalid` (`XINI8153`), `types/bytes/secret-masked`.
- `types/uuid/valid`, `types/uuid/invalid` (`XINI1143`).
- `types/*/feature-off`: `XINI0228`; `#xini 1` files keep `XINI1100`.
- `types/regex/own-name`, `types/bytes/own-name`: a file with its own `enum regex` or `enum bytes` gives the same result
  with and without the feature, and `xini.prelude::regex` is the built-in type.

## Alternatives

- **Do nothing.** Patterns, binary data and UUIDs stay strings that each host validates.
- **`regex` with full `Pattern` semantics.** Rejected: back-references and look-around need backtracking, and a file
  or a script could then make a load spend exponential time.
- **`uuid` and `version` as built-in types.** Rejected by the rule above: they are strings with syntax, which
  restricted types express without a new type name.
- **Hex for `bytes`.** Rejected as the only form: base64 is shorter and is what PEM and most tools emit. A `to_hex()`
  method covers display.

## Prior art

- **RE2** guarantees linear-time matching by leaving out back-references and look-around ([syntax][re2]). XINI takes
  the same subset decision and keeps the `Pattern` spelling ([Java][pattern]).
- **JSON Schema** has `pattern` with ECMA-262 regular expressions and a `format` keyword with `uuid`
  ([validation][jsv]). XINI takes `format = uuid` as a facet; it avoids a second regex dialect.
- **Pkl** has a `Regex` type and a `DataSize` type in its standard library ([reference][pkl]). XINI takes the idea that
  a pattern is a typed value, checked when the file is read.
- **RFC 9562** defines the UUID text form ([RFC][uuid]); **RFC 4648** defines base64 ([RFC][b64]).

[re2]: https://github.com/google/re2/wiki/Syntax
[pattern]: https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/util/regex/Pattern.html
[jsv]: https://json-schema.org/draft/2020-12/json-schema-validation
[pkl]: https://pkl-lang.org/main/current/language-reference/index.html
[uuid]: https://www.rfc-editor.org/rfc/rfc9562#section-4
[b64]: https://www.rfc-editor.org/rfc/rfc4648#section-4

## Open questions

1. **Is the rule right?** Default: built-in only for values with their own representation or operations. Owner
   decision, because every later type is judged by it.
2. **`(?i)` and other flags.** Default: only `(?i)`, applied to the whole pattern. Other flags change meaning across
   engines.
3. **Script methods of `regex`.** Default: the six above. `captures` returns named groups only; numbered groups are
   left out to keep patterns readable.
4. **Base64 variants.** Default: standard alphabet with padding. The URL-safe alphabet could be a second type later.
5. **Code numbers.** Default: the provisional numbers above; a number that is taken when a feature is built moves to
   the next free number of the block.
