# XIP-0014: Macros

| Field | Value |
|---|---|
| XIP | 0014 |
| Title | Macros |
| Project | Kanji |
| Author | Erik Pförtner |
| Status | Draft |
| Target | unscheduled |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

The preprocessor's symbols grow in two steps that keep every rule of 0.1.0: a `#define` body may be any data value,
such as a list or a duration, and a symbol may take parameters, `#define URL(host, port) $"https://\{host}:\{port}"`,
used as `${URL("a", 443)}`. Both are typed, evaluated at load in every script mode, and never substitute bare words
or tokens. `#macro`, the script word `macro` and `with` on include lines stay reserved.

## Motivation

A symbol of XINI 0.1.0 is a named, typed constant: `bool`, `long` or `string`, defined by the file, the host or a
built-in. It is used in conditions, as the whole value `${NAME}`, and as a constant in scripts. Everything else is
reserved so that macros remain possible later: a body that is not one literal is `XINI1704` ("a `#define` value must
be `true`, `false`, an integer without a type suffix or a string; macros are not part of language version 1"),
and `NAME(` is `XINI1705`.

Two things cannot be said today without a script.

**A shared non-scalar value.** A list of hosts used by two sections is either written twice or computed:

```xini
#xini 1
#scripts allow
#define REGION "eu"

[proxy]
upstreams = ${ ["a.\{REGION}.example", "b.\{REGION}.example"] }

[health]
targets = ${ ["a.\{REGION}.example", "b.\{REGION}.example"] }
```

The file needs `allow` and the host's grant, and the list is written twice.

**A pattern with parameters.** Endpoints that differ only in host and port repeat their shape. A `fn` item can
capture the shape, but calling it is a script, again under `allow`.

The design keeps the door open on purpose: use sites are explicit (`${NAME}`, `${NAME(a, b)}`), directive arguments
are tokens with spans, the symbol table is a sealed type with one variant, and expansions can carry provenance.

## Design

### Overview

- **Value symbols.** `#define NAME <value>` accepts any literal value of the value chapter: a list, a map, a
  duration, a size, a float, a temporal value, in addition to the three scalar types. The type of the symbol is the
  inferred type of the literal.
- **Parameterised symbols.** `#define NAME(p1, p2) <body>` defines a symbol with parameters. The body is a literal
  value, a template string of XIP-0009, or a parameter or symbol alone. A use `${NAME(a1, a2)}` is a whole value.
- **What stays out.** No substitution of bare words, no token pasting, no stringizing, no recursion, no use inside
  conditions for anything but `bool`, `long` and `string`, and no flow across includes.

Both parts are one feature, `preprocess.macros`.

### Value symbols

```
define-directive = "#define" blank+ symbol [ blank+ value ] ;
value            = literal | list | map ;          (* the forms of the value chapter, on one line *)
```

- The value is one literal of the value chapter on the directive's line: `true`, `false`, numbers with or without
  suffix, strings, durations, sizes, temporal values, lists and maps. A bare word stays `XINI1704`, a second token
  too: a symbol is still exactly one value.
- The type is inferred as for an untyped key: `[80, 443]` is `List<int>`, `30s` is `duration`.
- **Use as a value.** `${HOSTS}` is a symbol reference, data in every mode, and adapts to a declared type of the key
  by the rules of the literal.
- **In conditions** only `bool`, `long` and `string` symbols can be compared, as today; naming another one there is
  `XINI8141`. `defined(NAME)` works for every symbol.
- **In scripts** a value symbol is a typed constant of its type, like the scalar symbols today.

```xini
#xini 1.1
#feature preview preprocess.macros for 0.4
#define UPSTREAMS ["a.eu.example", "b.eu.example"]
#define GRACE 30s

[proxy]
upstreams = ${UPSTREAMS}
drain: duration = ${GRACE}

[health]
targets = ${UPSTREAMS}
```

loads under `#scripts deny`.

### Parameterised symbols

```
define-params = "#define" blank+ symbol "(" [ param { "," { ws } param } ] ")" blank+ body ;
param         = symbol-part ;
body          = value | template-string | symbol ;
use           = "${" { ws } symbol "(" [ arg { "," { ws } arg } ] ")" { ws } "}" ;
arg           = literal | symbol ;
```

- **Body.** A literal value, a template string `$"..."` whose interpolations name parameters or symbols, or one
  parameter or symbol alone. A body names nothing else: a key path, a call, an operator or another parameterised
  symbol is `XINI8143`. So a body cannot call itself or another macro, and expansion always ends.
- **Arguments.** A literal or a symbol of type `bool`, `long` or `string`. The number of arguments must equal the
  number of parameters (`XINI8140`). A parameter takes the type of its first use and every use must agree
  (`XINI8142`).
- **Use.** `${NAME(args)}` is the whole value of an entry, like a symbol reference, and is data in every mode. It is
  not a list element and not a script form: in a script, a parameterised symbol is not visible (`XINI8144`); a
  script writes an `fn`.
- **Scope.** As every symbol: file-local, defined from the next line, removable with `#undef`, never across includes.
  The name-clash rule with script items (`XINI1726`) applies.
- **Provenance.** A diagnostic about an expanded value is reported at the use site, with a note at the `#define`.

```xini
#xini 1.1
#feature preview preprocess.macros for 0.4
#feature preview syntax.template_strings for 0.4
#define URL(host, port) $"https://\{host}:\{port}/v1"

[client.orders]
url = ${URL("orders.internal", 8443)}

[client.billing]
url = ${URL("billing.internal", 9443)}
```

For a Java reader: a parameterised symbol is a `static final` method that the compiler evaluates at compile time,
with literal arguments only, as constant folding does for `static final String` concatenation.

### What stays reserved

| Form | Decision |
|---|---|
| `#macro` | stays reserved; `#define` covers both forms |
| script word `macro` | stays reserved; the review of reserved words decides its future |
| `#include '...' with (...)` | stays reserved: arguments to an included file would make one file mean several things in one load; open question 3 |
| token bodies, `##`, `#` stringizing | never: they would substitute text that the lexer has already read |

### Java API

None, because host symbols stay `bool`, `long` and `string`, which `XiniLoader.Builder.define` already takes. A host
that needs a list writes it into a file or passes it as a value through the API.

### Command line

None, because `check` reports through the model. `xini export` shows expanded values.

### Language server

Hover over a use shows the expanded value; go to definition opens the `#define`. Semantic tokens colour a
parameterised symbol like a function name.

### Diagnostics

While `preprocess.macros` is unfinished, its own conditions have codes in the block `XINI8000`-`XINI8999`, as
XIP-0003 requires. **The numbers are provisional**: this proposal uses `XINI8140`-`XINI8149`, and the numbers are
assigned in order when the feature is built. At stabilization each condition takes the next free number of the
preprocessor block `XINI1700`-`XINI1739`.

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI8140` | error | `{name}` takes {n} arguments, found {m} | "pass {n} arguments to `{name}`" |
| `XINI8141` | error | `{name}` is a `{type}` and cannot be used in a condition | "conditions compare `bool`, `long` and `string` symbols" |
| `XINI8142` | error | parameter `{param}` is used as `{first}` and as `{second}` | "use each parameter with one type" |
| `XINI8143` | error | the body of `{name}` names `{what}`, which a symbol body cannot use | "a body is a value, a template of parameters and symbols, or one parameter" |
| `XINI8144` | error | `{name}` takes parameters and is not visible in scripts | "write an `fn` item" |

`XINI1704` and `XINI1705` keep their meaning in files that do not enable the feature; in a release that ships it,
such a file gets `XINI0228` instead, recognised on the same tokens.

## Versioning

- **Feature.** `preprocess.macros` enters at preview in the release line that schedules it, with the lowest language
  version 1.1. Parameterised bodies with templates also need `syntax.template_strings` of XIP-0009.
- **What an older file sees.** 0.1.0 reports `XINI1704` and `XINI1705`. A release that ships the feature reports
  `XINI0228` in a file without the `#feature` line.
- **Stabilization.** The forms join the language version of their release, 1.2 or later.

## Compatibility

- Both forms are errors in every 0.1.0 file; no file that loads today changes meaning.
- **A bare word is never substituted**, in this proposal as in 0.1.0, so every INI value keeps its meaning.
- **`INI-1` is untouched.** At INI level `#define` lines are comments.
- **Scripts.** Scalar symbols type as today. A value symbol is new and appears only in files that enable the feature.

## Security

- **Authority.** None is added. Symbols are constants of the file; a parameterised symbol is evaluated at load from
  literals and symbols only, with no key, no host call and no script.
- **Secrets.** Symbols are never secret, and a body cannot read a key, so no secret can enter a symbol.
- **Limits.** A body is one line, has no calls and cannot recurse, so an expansion is at most the size of the body
  plus its arguments. Each expansion counts against the size budget of the file that uses it.
- **Supply chain.** None, because no dependency is added.

## Conformance

- `preprocess/macros/value-list`, `preprocess/macros/value-duration`, `preprocess/macros/value-deny-mode`.
- `preprocess/macros/value-in-condition` (`XINI8141`), `preprocess/macros/value-in-script`.
- `preprocess/macros/params-basic`, `preprocess/macros/params-count` (`XINI8140`),
  `preprocess/macros/params-types` (`XINI8142`), `preprocess/macros/body-call` (`XINI8143`),
  `preprocess/macros/params-in-script` (`XINI8144`), `preprocess/macros/provenance`.
- `preprocess/macros/bare-word`: `port = PORT` stays the text `PORT`.
- `preprocess/macros/not-across-includes`.
- `preprocess/macros/feature-off`: `XINI0228`; the existing `XINI1704` and `XINI1705` cases stay for `#xini 1`.

## Alternatives

- **Do nothing.** Scripts remain the abstraction mechanism, which is the position of 0.1.0. A file that wants reuse
  writes a `fn` and needs `allow`. This is the default until a user asks.
- **C-style token macros.** Rejected: they substitute text after lexing, break the lossless tree and make every value
  depend on definitions far away.
- **Hygienic syntax macros as in Rust.** Rejected: they need a token-tree language inside configuration files for a
  need that values and templates meet.
- **Allowing calls inside bodies.** Rejected for now: one level keeps expansion obviously finite.

## Prior art

- **The C preprocessor** has object-like and function-like macros with token replacement, `#` and `##`
  ([cppreference][cpp]). XINI takes the names and the explicit parameter list; it avoids token replacement.
- **Rust** `macro_rules!` matches token trees and expands hygienically ([reference][rust]). XINI avoids a second
  grammar inside files.
- **Jsonnet** has functions over values for templating configuration ([reference][jsonnet]). XINI takes "functions of
  values, not of text", limited to literal arguments and evaluated at load.
- **CMake** has `macro()` and `function()` with textual argument replacement ([docs][cmake]). XINI avoids the
  confusion between the two that CMake documents.

[cpp]: https://en.cppreference.com/w/c/preprocessor/replace
[rust]: https://doc.rust-lang.org/reference/macros-by-example.html
[jsonnet]: https://jsonnet.org/ref/language.html
[cmake]: https://cmake.org/cmake/help/latest/command/macro.html

## Open questions

1. **Should XINI have macros at all?** Default: only the two forms above, and only when a user asks; scripts and the
   template strings of XIP-0009 cover most needs.
2. **Value symbols from the host.** Default: no; host symbols stay scalar.
3. **Include arguments with `with`.** Default: reserved. Giving them meaning needs a parameter declaration in the
   included file and one instance per argument set, as mounts in XIP-0011 have; a separate proposal.
4. **Parameter types.** Default: inferred from the first use. Written types, `#define URL(host: string, port: long)`,
   would be clearer and are possible later.
5. **Code numbers.** Default: the provisional numbers above; a number that is taken when the feature is built moves to
   the next free number of the block.
