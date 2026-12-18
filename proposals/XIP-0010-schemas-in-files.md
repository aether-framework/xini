# XIP-0010: Schemas in files

| Field | Value |
|---|---|
| XIP | 0010 |
| Title | Schemas in files |
| Project | Kanji |
| Author | Erik Pförtner |
| Status | Draft |
| Target | 0.3.0 |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

A schema becomes a XINI file: it declares which paths exist, their types, which are `required` and which are
`secret`, also for every child of a section through `*`, and a configuration names it with `#schema 'file'` or the
host applies it. `#strict` turns keys the schema does not declare from warnings into errors, and `#require` stays
reserved with a better help. Authors get typo and type errors from the file alone, and a schema can be shared by
files, the command line and the editor without Java code.

## Motivation

XINI 0.1.0 has two ways to state what a configuration must look like, and neither covers a typo in a key name.

**The Java schema.** The host declares keys in code and installs them on the loader:

```java
XiniSchema schema = XiniSchema.of(
        XiniKey.ofInt("server.port").withDefault(8080),
        XiniKey.ofString("server.host").withDefault("0.0.0.0"));
XiniLoadResult result = Xini.loader().schema(schema).unknownKeys(UnknownKeys.ERROR).tryLoad(Path.of("app.xini"));
```

It catches `prot = 8080`, but only inside that host. `xini check`, the editor and a second program reading the same
file know nothing of it, and `UnknownKeys.ALLOW` is the default, so the typo loads silently unless the host opts in.

**A declarations file.** A base file can declare paths, and a declared type binds every layer above it; the
conformance case `include/declared-binding` shows a higher `pool = "many"` failing with `XINI1102` against
`pool: int = 4` below. This file and its includer load today:

```xini
#xini 1
; base.xini
[server]
required port: int
host: string? = "0.0.0.0"
```

```xini
#xini 1
#include 'base.xini'

[server]
port = 8080
prot = 8081
```

`server.prot` is a new key and nobody is told. The base file also cannot say "every section below `upstreams` has a
`host`", it cannot declare a key that may be absent without making its type optional (`port: int` alone is
`XINI1106`), and it is a layer of values rather than a description: a default in it is a value of the configuration.

0.1.0 reserves the three directives for this work. `#schema`, `#strict` and `#require` are recognised and are
`XINI0221` ("{name} is reserved and has no function in language version 1") with the help "reserved for a later
language version"; the conformance cases `header/catalogue/reserved-help-schema`, `-strict` and `-require` pin them.

## Design

### Overview

- A **schema file** is a XINI file whose header contains the line `#schema` without an argument. It declares paths:
  types, `required`, `?`, protective modifiers, wildcard sections, `unit`, `enum` and `type` declarations, and
  `check` forms. It holds no values.
- A configuration file **names** a schema with `#schema 'path'`. The host can **add** schemas with
  `XiniLoader.Builder.schemaFile(...)`, the command line with `--schema`.
- Every schema of a load becomes a **declaration layer** below every data file. Its declarations take part in the
  existing rules: a declared type binds every definition of the path, `required` must be fulfilled, protective
  modifiers are sticky.
- After the merge, every defined path that no schema declares is `XINI8102`: a warning by default, an error when any
  file of the load says `#strict` or the host asks for `UnknownKeys.ERROR`.
- `#require` keeps no function; its help now names what does its job.

Schemas build on XIP-0001: its restricted types (`type Port: u16 { min = 1 }`) and data enums are the vocabulary of
constraints. This proposal adds no constraint syntax of its own.

### Schema files

```
schema-marker = "#schema" { blank } [ trailing-comment ] line-end ;
```

- **Marker.** A file is a schema file when its header has the marker line. The marker is header-only and
  unconditional, like `#scripts` (`XINI0210`, `XINI0211`); twice is `XINI0212`.
- **Declarations.** Every entry of a schema file is a declaration without a value:

  | Form | Meaning in a schema file |
  |---|---|
  | `port: int` | the path may be defined; when it is, it is an `int` |
  | `required port: int` | the path must be defined by a data file or the host (`XINI1310` otherwise) |
  | `proxy: string?` | the path may be defined and may be left without a value |
  | `secret password: string` | as `port: int`, and the path is secret in every layer |
  | `read-only`, `volatile`, `deprecated("...")` before a declaration | sticky, as everywhere |

  In a schema file `port: int` is legal; in a data file it stays `XINI1106`. A declaration needs a type, except
  below `**` (see Wildcards).
- **No values.** `= ...` on an entry of a schema file is `XINI8100`, with the help "a schema declares paths; put the
  default into a base file and include it". A computed value, `fn` and `mut fn` are values too.
- **No composition modifiers.** `open`, `open(...)`, `final`, `override` and `local` are about how data files
  override each other and are `XINI8101` in a schema file.
- **Types and checks.** `unit`, `enum` and `type` declarations stand in a schema file as in any file, and a `pub`
  one is reachable as `module::Name` when the schema file has a `#module` name. `check` forms stand in a schema file
  and run under the script mode of the schema file, as every script runs under its own file's mode.
- **Composition.** A schema file may `#include` other schema files. Including a data file from a schema file, or a
  schema file from a data file, is `XINI8104`: a schema is named with `#schema`.
- **Documentation.** `///` comments (XIP-0005) on declarations are the documentation that hover and completion show.

```xini
#xini 1.1
#feature preview schema.files for 0.3
#schema
#module app.schema
#include 'xini:types'

pub type Workers: u16 { min = 1, max = 256 }

[server]
/// The port the HTTP listener binds.
required port: xini.types::Port
host: xini.types::Host
workers: Workers

[db]
required url: xini.types::Url
secret password: string

[upstreams.*]
required host: xini.types::Host
weight: u8

[plugins.**]
```

### Wildcards

- **`*`** as a whole segment of a header or a key in a schema file matches exactly one segment. `[upstreams.*]` with
  `required host: ...` declares `upstreams.<s>.host` for every section `<s>` directly below `upstreams` that a data
  file defines, and requires the `host` of each of them. It requires no section to exist.
- **`**`** as the last segment of a header matches one or more segments: every path below is declared, of any type.
  `[plugins.**]` is the file form of the Java `XiniSchema.allowAnyBelow("plugins")`. `**` elsewhere is `XINI8103`.
- A quoted `'*'` is a literal segment named `*`, as today. In a data file an unquoted `*` stays `XINI0029`.
- **Precedence.** An exact declaration wins over a `*` declaration of the same path, which wins over `**`. Two exact
  declarations of one path in the schemas of a load must agree, as for every layer: `XINI1108` otherwise.

### Naming a schema

```
schema-directive = "#schema" blank+ string { blank } [ trailing-comment ] line-end ;
```

- **In a data file.** `#schema 'app.schema.xini'` is header-only and unconditional, at most once per file. The path
  follows the rules of an include path: relative to the file, inside the roots, no scheme, the same codes
  (`XINI1401`, `XINI1403`, `XINI1404`). The schema file is read once per load like any file and counts against the
  include budgets.
- **Not a schema.** A named file without the marker is `XINI8105`.
- **The host.** `XiniLoader.Builder.schemaFile(...)` adds a schema to every load of the loader, whether or not the
  files name one. `xini check --schema FILE` does the same.
- **Scope.** Every schema named by any file of the load graph, and every schema of the host, applies to the whole
  merged configuration. A schema is not private to the file that names it, because the merge is one namespace.

### The declaration layers

- **Rank.** Schema files rank below every data file, in the order the loader meets them: host schemas first, then
  schemas named by data files in rank order. The rank decides nothing between schemas, because two schemas that
  disagree on a path are an error, not an override.
- **Binding.** A declared type binds every definition (`XINI1102`, `XINI1108`). A `required` declaration must be
  fulfilled (`XINI1310`). A protective modifier is sticky on the path. A restricted type checks its facets
  (`XINI1143`). All of this reuses existing rules and codes.
- **No values.** A schema layer contributes no value. A path declared `port: int` and defined by no data file is
  absent.
- **INI-level files.** A schema governs the definitions of XINI-level files. Definitions of INI-level files keep
  their opaque one-segment paths and are not matched against schema declarations; a host that needs typed access to
  an INI file keeps using the Java schema.

### Undeclared keys and `#strict`

After the merge, each defined path that is not declared by any schema of the load, exactly or by a wildcard, is
`XINI8102` at its winning definition, with "did you mean `{close}`?" when a declared path is close. It names the
path, never the value.

| Situation | `XINI8102` is |
|---|---|
| no schema in the load | not raised |
| a schema, no `#strict`, host `UnknownKeys.ALLOW` or `WARN` | a warning (lint `undeclared-key`, default warn) |
| a schema and `#strict` in any file of the load | an error |
| a schema and host `UnknownKeys.ERROR` | an error |

```
strict-directive = "#strict" { blank } [ trailing-comment ] line-end ;
```

`#strict` is header-only, unconditional, at most once per file, and takes no argument. Its meaning is fixed: it makes
undeclared keys errors, nothing else. It changes no value and no other rule. `#strict` in a load without any schema
is `XINI8106`. The host's `unknownKeys` applies to file schemas as to the Java schema; the stricter of the host's
setting and the files' wins. A Java schema installed with `schema(...)` is validated after the file schemas, with its
own codes `XINI5060`-`XINI5063`, as today.

### `#require`

`#require` keeps no function. The jobs it was reserved for are done elsewhere: the language version by `#xini`, the
presence of another file by `#include`, the capabilities a script needs by `extern` items. Its `XINI0221` help
changes from "reserved for a later language version" to "use `#xini` for a version, `#include` for a file, or
`extern` items for what scripts need".

**Near-miss suggestions.** The lint `XINI0230` today suggests `#schema`, `#strict` and `#require` for lines like
`#scheme`, although they have no function. From this proposal on it suggests only names that have a function at the
file's language version and with the file's features: `#schema` and `#strict` in a file that enables
`schema.files`, never `#require`.

### Java API

```java
public interface XiniLoader {
    interface Builder {
        /**
         * Adds a schema file that applies to every load of this loader, whether or not the files name one.
         *
         * @param source the schema file; it must contain the `#schema` marker
         * @return this builder
         * @throws NullPointerException if {@code source} is {@code null}
         */
        @NotNull
        Builder schemaFile(@NotNull XiniSource source);
    }
}
```

- `schemaFile` may be called several times; every source applies. A source that is not a schema file is `XINI8105`
  in the load result, not an exception, as every content problem of a load is a diagnostic.
- `XiniSchema` gains no method in this proposal. A generator from `XiniSchema` to a schema file is open question 4.
- The load graph of `XiniLoadResult` lists schema files with the role `schema`.

### Command line

- `xini check --schema FILE ...` adds `FILE` as a host schema for every file checked. The option may be repeated.
- `xini check` of a schema file alone checks it as a schema: declarations, wildcards and types, without data.
- `xini export` and `format` treat schema files as files; `export` of a load lists no values for them.

### Language server

- A file with `#schema 'x'` gets completion of declared keys in each section (with the completion support of the
  language server), hover with the declared type and its `///` documentation, and go to definition from a key to its
  declaration.
- `XINI8102` offers the quick fix "rename to `{close}`" when a declared path is close.
- In a schema file, hover over `*` and `**` lists the paths of the open workspace they match.

### Diagnostics

While `schema.files` is unfinished, its own conditions have codes in the block `XINI8000`-`XINI8999`, as XIP-0003
requires. **The numbers are provisional**: this proposal uses `XINI8100`-`XINI8109`, and the numbers are assigned in
order when the feature is built. At stabilization `XINI8100`, `XINI8101`, `XINI8103` and `XINI8104` take the next free
numbers of the type block `XINI1100`-`XINI1199`, and `XINI8102`, `XINI8105` and `XINI8106` those of the directive block
`XINI0200`-`XINI0249`.

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI8100` | error | a schema file holds no values | "a schema declares paths; put the default into a base file and include it" |
| `XINI8101` | error | `{modifier}` cannot stand in a schema file | "a schema declares; overriding is decided by the data files" |
| `XINI8102` | lint `undeclared-key`, warn; error under `#strict` | `{path}` is not declared by the schema | "did you mean `{close}`?"; otherwise "declare it in `{schema}`" |
| `XINI8103` | error | `**` stands only as the last segment of a header | "write `[{prefix}.**]`" |
| `XINI8104` | error | a schema file and a data file cannot include each other | "name a schema with `#schema '{path}'`" |
| `XINI8105` | error | `{path}` is not a schema file | "add the line `#schema` to its header" |
| `XINI8106` | error | `#strict` needs a schema | "name one with `#schema '...'`, or remove `#strict`" |

`XINI0221` keeps its message for `#require`, with the new help above. `XINI0220` reports a malformed `#schema` or
`#strict` line with the reasons "expected a quoted path or nothing" and "`#strict` takes no argument".

## Versioning

- **Feature.** `#schema` in both forms, `#strict`, wildcards and `schemaFile` are one feature, `schema.files`, which
  enters at **preview** in release line `0.3` with the lowest language version 1.1. A file enables it with
  `#feature preview schema.files for 0.3`; the host grants it with `preview("schema.files")` or `previewAll()`, and
  `schemaFile(...)` and `--schema` need that grant too (`XINI7120` on the command line).
- **Why 1.1.** The constraint vocabulary is XIP-0001's restricted types and data enums, which exist at 1.1.
- **What an older file sees.** In 0.1.0 and 0.2.0, `#schema` and `#strict` are `XINI0221`. In 0.3.0 a file that uses
  them without the feature line gets `XINI0228` naming `schema.files`, recognised on the directive name, which the
  stable grammar already reports. A data file without `#schema` and `#strict` in a load without host schemas behaves
  exactly as before.
- **Stabilization.** The feature joins the language version of the release that makes it stable, 1.2 or later; its
  codes take permanent numbers.

## Compatibility

- **No existing file changes meaning.** `#schema` and `#strict` are errors in every file that loads today, and a load
  without a schema raises no new diagnostic.
- **The relaxed declaration** `port: int` is legal only in schema files, which do not exist today; `XINI1106` stays
  for data files.
- **`INI-1` is untouched.** At INI level `#schema` and `#strict` lines are comments, as every `#` line is there, and a
  schema never matches INI-level definitions.
- **Java API.** One method is added to `XiniLoader.Builder`; nothing changes for hosts that do not call it. A host
  with a Java schema and `UnknownKeys` keeps its results; file schemas add declarations, so a key declared only by a
  file schema is not "unknown" to the file check, while the Java schema still reports it with `XINI5063` under its
  own setting.

## Security

- **Authority.** A schema file is read through the resolvers and roots of the load, with the include rules: no
  scheme, no network, the same jail. Its `check` forms run under its own file's script mode and the host's ceiling;
  facets of restricted types run in every mode under XIP-0001's fixed limits.
- **Secrets.** A schema can only add secrecy: `secret` is sticky, so declaring `db.password` secret in a schema masks
  it even where the data file forgets the modifier. `XINI8102` names paths only. A facet failure on a secret key keeps
  XIP-0001's masked message.
- **Limits.** Schema files count against the depth, file count and size budgets of includes. Wildcard matching is one
  pass over the defined paths, with a lookup per segment; a `*` never matches more paths than the data defines.
- **Supply chain.** None, because no dependency is added. A schema file shipped in a jar is read through the class-path
  resolver the host chose.

## Conformance

- `schema/file/marker`, `schema/file/value` (`XINI8100`), `schema/file/composition-modifier` (`XINI8101`),
  `schema/file/plain-declaration`: `port: int` is legal in a schema and `XINI1106` in a data file.
- `schema/name/basic`: a typo `prot` under a schema is the warning `XINI8102` with "did you mean `port`?".
- `schema/name/not-a-schema` (`XINI8105`), `schema/name/path-rules` (`XINI1401`, `XINI1403`, `XINI1404`),
  `schema/name/twice` (`XINI0212`).
- `schema/binding/type` (`XINI1102`), `schema/binding/required` (`XINI1310`), `schema/binding/secret-sticky`,
  `schema/binding/facet` (`XINI1143`, masked for a secret key).
- `schema/wildcard/star-required`, `schema/wildcard/double-star`, `schema/wildcard/double-star-not-last`
  (`XINI8103`), `schema/wildcard/precedence`, `schema/wildcard/quoted-star-literal`.
- `schema/strict/error`, `schema/strict/without-schema` (`XINI8106`), `schema/strict/host-error`.
- `schema/include/data-from-schema` (`XINI8104`), `schema/include/schema-from-schema`.
- `schema/ini/unmatched`: an included `.ini` file is not matched.
- `schema/feature-off`: `#schema` without the feature line is `XINI0228`; a `#xini 1` file keeps `XINI0221`.
- `header/catalogue/reserved-help-require`: the new help text.
- `api/schema-file`: `schemaFile(XiniSource)` applies to a file that names no schema.

## Alternatives

- **Do nothing.** The Java schema and declaration files remain. Typos stay silent outside hosts that opt in.
- **Schema sections in the data file** (`[#schema]` or annotations on each entry). Rejected: it mixes description
  and data, cannot be shared between files, and needs a second syntax beside declarations that already exist.
- **JSON Schema as the schema language.** Rejected: it cannot express XINI's types (quantity types, `duration`,
  `secret`), and authors would learn a second syntax for paths.
- **Schema values as defaults.** Rejected for now (open question 1): a schema with values is a base file, and base
  files already exist.
- **`#strict` as a general strict mode** for duplicate keys, implicit strings and the like. Rejected: a switch that
  changes several rules makes copying lines between files unsafe; `#strict` means one thing.
- **Give `#require` a function.** Rejected: every job named for it has a home, and a second way to state the same
  thing is a source of disagreement.

## Prior art

- **JSON Schema** links data to a schema with `$schema` and closes objects with `additionalProperties: false`
  ([core][jsc], [validation][jsv]). XINI takes the closed-or-open choice per load; it avoids a separate language.
- **The YAML language server** reads a schema from a comment, `# yaml-language-server: $schema=...`
  ([docs][yamlls]). XINI takes the in-file reference, as a directive that the loader also honours.
- **XML Schema** names schemas with `xsi:schemaLocation` and treats the location as a hint ([spec][xsd]). XINI
  avoids hints: a named schema is always read, and its absence is an error.
- **CUE** unifies data with definitions, and closed definitions reject undeclared fields ([spec][cue]). XINI takes
  "a schema is a layer of declarations"; it avoids unification of values.
- **Pkl** amends a typed module, whose properties carry types and constraints ([reference][pkl]). XINI keeps data in
  its own files and the schema beside it.

[jsc]: https://json-schema.org/draft/2020-12/json-schema-core
[jsv]: https://json-schema.org/draft/2020-12/json-schema-validation
[yamlls]: https://github.com/redhat-developer/yaml-language-server#using-inlined-schema
[xsd]: https://www.w3.org/TR/xmlschema-1/#xsi_schemaLocation
[cue]: https://cuelang.org/docs/reference/spec/
[pkl]: https://pkl-lang.org/main/current/language-reference/index.html

## Open questions

1. **Defaults in a schema file.** Default: no values; defaults live in base files. The alternative allows `= value`
   as a default that applies when no data file defines the path, which `XiniKey.withDefault` does in Java.
2. **Is `#schema` without an argument the right marker?** Default: yes, one directive name for "this is a schema"
   and "use this schema". The alternative is a separate name, which would need a new reserved word at 1.1.
3. **Schemas for INI-level files.** Default: not matched; INI keys are opaque. A later step could match an INI file
   through the host's section separator.
4. **Generating a schema file from `XiniSchema`.** Default: not in this proposal. A `XiniSchema.toSchemaFile()` beside
   `toTemplate()` would let a host publish its Java schema for the editor; it needs a mapping of Java predicates, which
   have no file form.
5. **Should an undeclared key warn by default under a schema?** Default: warn, so that adding a schema to a working
   load never fails it. The alternative is "error whenever a schema is named", which makes `#strict` unnecessary.
6. **Code numbers.** Default: the provisional numbers above; a number that is taken when the feature is built moves to
   the next free number of the block.
