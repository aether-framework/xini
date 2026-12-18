# XIP-0009: Value write forms

| Field | Value |
|---|---|
| XIP | 0009 |
| Title | Value write forms |
| Project | Kanji |
| Author | Erik Pförtner |
| Status | Draft |
| Target | unscheduled |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

Two value forms that XINI 0.1.0 reserves get a meaning. `hosts += ["c"]` extends the list or map that lower layers
give a path, instead of replacing it, and `$"..."` is a template string with `\{...}` interpolation that is data when
it uses only preprocessor symbols. Both serve authors of layered files who today repeat a whole list or need
`allow` for a string that only joins constants.

## Motivation

**Lists are replaced whole.** Across files the unit of merging is the key path, and a higher layer replaces the
whole value of a path. The conformance case `include/merge-sections` pins it: a lower `l = [1, 2]` and a higher
`l = [3]` give `[3]`. A deployment file that wants one more host repeats the base list:

```xini
#xini 1
#include 'base.xini'

[proxy]
; base.xini has: hosts = ["a.example", "b.example"]
hosts = ["a.example", "b.example", "c.example"]
```

When the base list gains a host, the deployment file silently drops it. `hosts += "c"` is reserved for this case:
the conformance case `core/reserved#append` reports it as `XINI0051` ("`+=` is reserved; write the complete value").

**A string that joins constants needs a script.** A URL built from preprocessor symbols is written as a computed
value, and a computed value is a script:

```xini
#xini 1
#scripts allow
#define HOST "api.example"
#define PORT 8443

[client]
url = ${ "https://\{HOST}:\{PORT}/v1" }
```

The file needs `#scripts allow` and the host's grant, though nothing in the body reads a key or runs code beyond
joining two constants. In a file under `deny` the value does not load. A symbol alone, `${HOST}`, is data in every
mode; a string around two symbols is not. `$"..."` is reserved for this: `core/reserved#template` reports
`x = $"a ${b}"` as `XINI1006` ("`$\"` is reserved; write a template as `${ \"...\" }`").

## Design

### Overview

- **Append** `path += value` is a data definition whose value is the value of the path in the layers below,
  extended by `value`. It is an override and follows the override rules of data definitions.
- **Template strings** `$"..."` are string values with interpolation `\{...}`, the syntax that strings in scripts
  already have. A template whose every interpolation is one defined preprocessor symbol is data, resolved at load in
  every script mode, as `${NAME}` is. Every other template is a computed value and falls under the script mode of
  its file.

The two forms are separate features, `syntax.append` and `syntax.template_strings`.

### Append

```
append-entry = { modifier } path [ ":" type ] { ws } "+=" { ws } ( list | map ) [ comment ] eol ;
```

- **Meaning.** The value of the path is the value it has in the layers ranked below the file, followed by the
  elements of the list, or, for a map, with the entries of the map added. An entry of the map with a key that the
  lower map has replaces that entry in place; the order of the lower map is kept and new keys follow in the order
  written.
- **Chains.** Each file's `+=` applies to the result of the layers below it in rank order. With `base < mid < app`,
  `hosts = ["a"]` in `base`, `hosts += ["b"]` in `mid` and `hosts += ["c"]` in `app` give `["a", "b", "c"]`. Two
  sibling files that both append apply in their rank order.
- **What it needs below.** The path must have a value from a lower layer: a data value or a symbol reference. With
  none, or only a `required` declaration, the entry is `XINI8090`. A lower computed value or function is
  `XINI8091`: a data entry cannot extend the result of a script.
- **Types.** The lower value must be a list or a map (`XINI8092`). The elements are checked against its element type,
  declared or inferred, by the rules of list and map elements, with their codes. A type annotation on the append
  entry must equal the declared type of the path, as for every override (`XINI1108`).
- **The right-hand side is a literal list or map.** `hosts += "c"` stays an error, now `XINI8093` with the help
  "write `hosts += [\"c\"]`". The single-element form is not added because `List<List<string>>` would make it
  ambiguous.
- **In one file.** A path has one definition per file. `=` and `+=` for the same path in one file, or two `+=`, are
  the existing `XINI1201`.
- **Override rules.** An append overrides each lower definition of the path as a data definition without
  `override` does: it is accepted where such an override is accepted and refused where it is refused (`XINI1600`
  under `final`, `XINI1603` under `open(...)` that does not name the file, `XINI1604` below a `final` section).
  `override` may be written before it and is checked as usual. Sticky modifiers stay: an appended `secret` list is
  secret as a whole.

```xini
#xini 1.1
#feature preview syntax.append for 0.4
#include 'base.xini'

[proxy]
hosts += ["c.example"]
headers += { "X-Env" = "prod" }
```

For a Java reader: the base list behaves like an unmodifiable list, and `+=` is `Stream.concat(lower, added)`,
evaluated once at load, not a shared mutable list.

### Template strings

```
template-string = "$" string ;        (* string: the "..." form of the value chapter, with \{ } interpolation *)
```

- **Form.** `$"..."` is the value; nothing may follow it but a comment. Inside, the escapes of `"..."` strings apply
  and `\{expr}` interpolates as in a script string. A `$"""` text block is not part of this proposal.
- **Data templates.** When every interpolation is exactly one preprocessor symbol defined for the file (the rule
  that makes `${NAME}` a symbol reference), the template is data: it is resolved at load in every mode, its value is
  the string with each symbol's canonical text in place, and it is a data definition for the override rules and the
  Java API. A template without any interpolation is a plain string.
- **Script templates.** Every other template means exactly `${ "..." }` with the same text inside the quotes: a
  computed value of type `string`, a script definition, run only under `allow`. `url = $"\{self.scheme}://h"` is
  `url = ${ "\{self.scheme}://h" }`.
- **Where.** As the whole value of an entry, like `${ }`. Not inside a list or map (the existing "`${` is not allowed
  here" rule applies to it too: `XINI2016`).

```xini
#xini 1.1
#feature preview syntax.template_strings for 0.4
#define HOST "api.example"
#define PORT 8443

[client]
url = $"https://\{HOST}:\{PORT}/v1"
```

loads under `#scripts deny` and gives `https://api.example:8443/v1`.

### Saving

The store keeps `+=` and `$"..."` as written. An API write of an appended path replaces the append entry of the
file that owns it with `path = [...]` holding the full value, because a write states the whole value. An API write
of a data template replaces it with a plain string. `xini export` shows the resulting values; flattened XINI output
writes `=` with the full value.

### Java API

None, because both forms produce ordinary values. `XiniEntry` reports the definition site of the append entry as the
origin of the value, as for every override; the audit lists every contributing definition of the path.

### Command line

None, because `check`, `format` and `export` handle the forms through the model.

### Language server

Hover over an append entry shows the resulting value and the lower definitions it extends. Hover over a data
template shows the resolved string. Semantic tokens colour `+=` as an operator and `$` as part of the string.

### Diagnostics

While a feature is unfinished its own conditions have codes in the block `XINI8000`-`XINI8999`, as XIP-0003
requires. **The numbers are provisional**: this proposal uses `XINI8090`-`XINI8099`, and the numbers are assigned in
order when a feature is built. At stabilization each condition takes the next free number of the block
`XINI1000`-`XINI1099` (values and literals).

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI8090` | error | nothing to append to: no lower layer gives `{path}` a value | "write `{path} = [...]`" |
| `XINI8091` | error | `{path}` is computed in `{file}` and cannot be extended by data | "override it with a value or a computed value" |
| `XINI8092` | error | `+=` extends a list or a map, but `{path}` is `{type}` | "write `{path} = ...` to replace it" |
| `XINI8093` | error | `+=` takes a list or a map literal | "write `{path} += [{value}]`" |

`XINI0051` and `XINI1006` stay declared and are raised for the forms in a file that does not enable the features
until a release ships them; then `XINI0228` takes their place there.

## Versioning

- **Features.** `syntax.append` and `syntax.template_strings` enter at preview in the release line that schedules
  them, with the lowest language version 1.1, and are enabled per file with `#feature preview` and the host's grant.
- **What an older file sees.** 0.1.0 reports `XINI0051` and `XINI1006`. A release that ships a feature reports
  `XINI0228` for its form in a file without the `#feature` line, recognised on the tokens `+=` after a key and `$"` at
  the start of a value, which the stable grammar already rejects.
- **Stabilization.** A stable form joins the language version of its release, 1.2 or later.

## Compatibility

- Both forms are errors in every 0.1.0 file at XINI level, so no file that loads today changes meaning.
- **Lower files are untouched.** An append changes only the value of its own path in its own load graph. A base file
  loaded alone has the value it has today.
- **`INI-1` is untouched.** At INI level `hosts += "c"` and `x = $"a"` keep the meaning the `INI-1` table gives them;
  no INI-level file can append or template.
- **API.** No signature changes; `set` replaces an append with the full value, as a write always does.

## Security

- **Authority.** A data template reads symbols only, which every mode already resolves; it runs nothing. A script
  template is a computed value and needs `allow` and the host's grant, unchanged.
- **Secrets.** Secrecy is sticky on the path, so an appended secret list stays secret. Symbols are never secret.
  A script template that reads a `secret` key must be declared `secret`, as every script must.
- **Limits.** Every append entry is a literal of its file and counts against that file's size limit; the result is
  at most the sum of the literals of the load graph, which the graph's total size budget bounds. A chain of appends
  is linear in the layers.
- **Supply chain.** None, because no dependency is added.

## Conformance

- `override/append/list`, `override/append/map`, `override/append/chain`, `override/append/siblings`.
- `override/append/no-lower` (`XINI8090`), `override/append/computed-lower` (`XINI8091`),
  `override/append/not-composite` (`XINI8092`), `override/append/scalar-rhs` (`XINI8093`).
- `override/append/final` (`XINI1600`), `override/append/same-file` (`XINI1201`), `override/append/secret-sticky`.
- `core/template/symbols-deny`: a symbol-only template loads under `deny`.
- `core/template/key-is-script`: `$"\{self.x}"` needs `allow`.
- `core/template/in-list`: `XINI2016`.
- `core/reserved#append` and `core/reserved#template` stay as they are for `#xini 1` files; new cases pin `XINI0228`.
- `save/append/*`, `save/template/*`: round trip; an API write turns the form into `=`.

## Alternatives

- **Do nothing.** Authors repeat lists and write `${ "..." }` with `allow`. This is the default until asked.
- **Merge lists element by element by default.** Rejected: it changes the meaning of every existing layered file.
- **A modifier instead of an operator** (`append hosts = [...]`). Rejected: modifiers are about protection and
  composition of a path, not about how its value is computed, and `+=` is already the reserved spelling.
- **`${name}` inside templates.** The reserved example `$"a ${b}"` used it. Rejected: `${` already opens a computed
  value, and two interpolation syntaxes for one string kind are harder to read than one.
- **Template strings that may read keys without a script.** Rejected: reading a key from data creates a second
  evaluation path beside scripts, with its own cycles and secret rules.

## Prior art

- **HOCON** has `a += b` as shorthand for `a = ${?a} [b]` and string substitution ([spec][hocon]). XINI takes the
  operator; it avoids HOCON's self-reference to the same path, because XINI appends to lower layers only.
- **systemd** unit files append to list settings when a setting is repeated in a drop-in, and an empty assignment
  resets the list ([systemd.unit][systemd]). XINI makes appending explicit, so that repetition never appends.
- **Docker Compose** merges sequences of some keys across files and replaces others ([merge][compose]). XINI avoids
  per-key rules: the author chooses with `=` or `+=`.
- **C#** writes interpolated strings as `$"..."` ([docs][csharp]); **Kotlin** interpolates `"$x"` and `"${x}"`
  ([docs][kotlin]). XINI takes the `$` prefix of C# and keeps its own `\{...}`.

[hocon]: https://github.com/lightbend/config/blob/main/HOCON.md#the--field-separator
[systemd]: https://www.freedesktop.org/software/systemd/man/latest/systemd.unit.html
[compose]: https://docs.docker.com/reference/compose-file/merge/
[csharp]: https://learn.microsoft.com/en-us/dotnet/csharp/language-reference/tokens/interpolated
[kotlin]: https://kotlinlang.org/docs/strings.html#string-templates

## Open questions

1. **Append without a lower value.** Default: `XINI8090`, because a silent empty start hides a missing include. The
   alternative treats a missing lower value as empty.
2. **Map keys that exist below.** Default: the appended entry replaces the lower entry in place. The alternative is
   an error for a repeated key.
3. **Removing elements.** A `-=` is not proposed. Default: none; a file that needs fewer elements writes `=`.
4. **Data templates with `long` symbols and padding.** Default: the canonical text of the symbol, no format
   specification, as in scripts (`\{x:08}` stays reserved there).
5. **Code numbers.** Default: the provisional numbers above; a number that is taken when the feature is built moves
   to the next free number of the block.
