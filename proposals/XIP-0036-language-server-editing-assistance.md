# XIP-0036: Language server editing assistance

| Field | Value |
|---|---|
| XIP | 0036 |
| Title | Language server editing assistance |
| Project | Kanna |
| Author | Erik Pförtner |
| Status | Draft |
| Target | unscheduled |
| Language level | none |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

The XINI language server gains code actions with quick fixes, rename, inlay hints and semantic-token deltas, and hover
and definition reach the script sites that answer nothing today: locals, enum variants, method calls, module paths and
`_`. Every feature is a view of the editor load, runs no script and shows no `secret` value. It waits for provider
slots that Aether Nodes does not have yet, so no version is planned.

## Motivation

The 0.1.0 server publishes diagnostics but cannot repair them. `HostDiagnostics` in `xini-lsp` drops the suggestions
and the payload of every model diagnostic, because "the editor offers no code actions for XINI yet". This file loads
with two errors, and each names its repair in its help:

```xini
#xini 1
#scripts allow
[world]
respawn: int = 40
delay: int = ${ self.respwn * 2 }
mode: strng = "x"
```

Line 5 is `XINI2501` "no key or section `world.respwn`" with the help "`world.respawn` exists"; line 6 is `XINI1100`
"unknown type `strng`" with the help "did you mean `string`?". The editor shows both messages and offers no fix.

Other gaps of today, each visible in `xini-lsp`:

- **Rename.** Renaming a `fn`, a local or a unit is a text search by hand. References already find every site.
- **Hover and definition stop at some script sites.** `XiniHover` and `XiniDefinition` answer for key and section
  names, include paths, key and section reads, script items, quantity types and units. A local or parameter, an enum
  variant, a method call on a value (`departures.push(at)`), a module path before `::` and `_` get no answer.
- **Inlay hints.** A `let` without a type and a unit literal (`5minute` in `Ticks`) say nothing about what they become.
- **Semantic tokens** are sent in full on every change; a large file resends every token.

The Aether Nodes IDE layer has no slot for code actions, rename, inlay hints or semantic-token deltas
(`LanguageFeatures.Builder` registers hover, definition, references, links, symbols, folding, highlighting and
formatting). XINI does not build these on the raw-request hook of the framework server.

## Design

### Overview

Like XIP-0035, the work has two owners. Aether Nodes adds provider slots for code actions, rename (with prepare),
inlay hints and semantic-token deltas, under its own rules. XINI registers providers for them and extends hover and
definition to the missing sites, which needs no framework change and may come earlier.

### Code actions and quick fixes

- A diagnostic whose help names one replacement (`XINI1100` "did you mean `string`?", `XINI2501` "`world.respawn`
  exists") becomes a quick fix that writes it. Where the model has the replacement only as help text today, it
  attaches it as a structured suggestion with a span. `HostDiagnostics` keeps the suggestion and translates its span
  to the host's source map; a suggestion whose span cannot be translated is dropped.
- The quick fixes that other proposals name are registered here: XIP-0001 (raise the header), XIP-0003 (`#feature`
  lines), XIP-0004 (`@name` to `#[name]`), XIP-0005 (doc comments).
- **Rules no quick fix breaks.** No quick fix inserts `unsafe`, except the one case that XIP-0002 names. No quick fix
  writes `#scripts allow` or `#scripts text`: requesting script execution is the author's decision, and `XINI2015`
  says how. No quick fix writes a symbol grant or a host grant into the editor settings. No quick fix reads, moves or
  shows a `secret` value; a quick fix whose edit would lie inside a masked value is not offered.
- Source actions: "format document" (the existing formatter) and "sort keys of this section" are not offered; sorting
  changes the meaning of duplicate keys.

### Rename

Rename works on the sites that references already find: locals, parameters, script items, enum variants, struct
fields, units and quantity types, across the files of the load and of other open loads that read them. A key or a
section is not renamed: its name is read by the host application, which the editor does not see. `prepareRename` on a
key or a section answers with the message "a key name is read by the host application; rename it there and here".
A rename that would collide with a name in scope is refused with the colliding site. A name of the prelude is free for a
rename (XIP-0001), unless the file uses the built-in one by its bare name: that use would change its meaning, so the
rename is refused with its site.

### Inlay hints

- the inferred type after a `let` without an annotation (`let n = 3` shows `: int`);
- a unit literal in the base unit of its type (`5minute` in `Ticks` shows `= 6000 t`);
- parameter names at call sites of user `fn` items with two or more parameters.

No inlay hint shows a value read from a key. A hint never stands inside a masked `secret` value.

### Hover and definition for the missing sites

| Site | Hover | Definition |
|---|---|---|
| local, parameter | the declared or inferred type | the `let`, the parameter or the pattern binding |
| enum variant | the variant with its fields | the variant in the `enum` item |
| method call on a value | the method's signature (built-in: once XIP-0001 declares it) | the `impl` method or the prelude declaration |
| module path before `::` | the module name and the file that declares it | the `#module` line of that file |
| `_` | "matches anything and binds nothing" | none |

### Semantic-token deltas

When the framework serves `textDocument/semanticTokens/full/delta`, XINI needs no change of its own: the provider
keeps producing full token lists, and the framework computes the delta.

### Syntax

None.

### Meaning

None. Every feature reads the editor load; only an applied edit changes a file, and the user applies it.

### Java API

None in XINI's public API; the providers are internal to `xini-lsp`.

### Command line

None.

### Language server

As above. The server advertises `codeActionProvider` with the kinds `quickfix` and `source`, `renameProvider` with
`prepareProvider`, `inlayHintProvider`, and the delta form of semantic tokens, each once the framework slot exists.

### Diagnostics

None. No code is added; the numbers of the existing codes do not change.

## Versioning

No `#xini` level gates these features. A quick fix that raises the header or uses a newer form is offered only where
the target version is one the running release reads.

## Compatibility

No file, API or command-line output changes. Clients that do not use the new capabilities ignore them. `INI-1` is
untouched: an INI-level file gets no quick fix that changes its level, and no rename crosses into it.

## Security

- **Authority.** A quick fix never requests scripts, never grants a capability and never inserts `unsafe` beyond
  XIP-0002. A rename edits only files of the loads the editor has open.
- **Secrets.** No hover, inlay hint, quick fix title or edit carries a `secret` value; no edit lies inside one. The
  secret token sweep test covers each new provider.
- **Limits.** Rename and code actions reuse the bounds of references; inlay hints are computed for the visible range
  only.
- **Supply chain.** None.

## Conformance

`tooling/quick-fix` (one case per fix: input, diagnostic code, expected edited file), `tooling/rename` (sites renamed
across two files; a key refused with its message; a collision refused), `tooling/inlay` (types, unit literals,
parameter names, nothing in a secret value), `tooling/hover-sites` and `tooling/definition-sites` (the five sites of
the table). The secret sweep test adds one fixture per provider.

## Alternatives

- **Raw-request hook.** Rejected for the reason of XIP-0035: the framework owns the protocol.
- **Rename keys and sections too.** Rejected for now: the host's code reads them by name, and a rename that cannot see
  the host leaves the application broken while the files look consistent.
- **Value inlay hints** (the effective value of an overridden key). Rejected: a value hint is one more view a
  `secret` could leak through, and hover already shows the value of a non-secret key.
- **Do nothing.** Hover and definition stay blind at five script sites, and suggestions computed by the model are
  thrown away.

## Prior art

- **Language Server Protocol 3.17** ([code action][lsp-action], [rename][lsp-rename], [inlay hint][lsp-inlay],
  [semantic tokens][lsp-tokens]): request shapes, `prepareRename`, deltas.
- **rust-analyzer** ([user manual][ra]): quick fixes from compiler suggestions, type and parameter inlay hints. XINI
  takes both; it avoids assists that rewrite large blocks.
- **Java in IntelliJ IDEA** ([rename refactorings][idea-rename]): rename warns about usages it cannot update, such as
  reflection. XINI takes the warning and refuses where the user cannot see the host.

[lsp-action]: https://microsoft.github.io/language-server-protocol/specifications/lsp/3.17/specification/#textDocument_codeAction
[lsp-rename]: https://microsoft.github.io/language-server-protocol/specifications/lsp/3.17/specification/#textDocument_rename
[lsp-inlay]: https://microsoft.github.io/language-server-protocol/specifications/lsp/3.17/specification/#textDocument_inlayHint
[lsp-tokens]: https://microsoft.github.io/language-server-protocol/specifications/lsp/3.17/specification/#textDocument_semanticTokens
[ra]: https://rust-analyzer.github.io/book/
[idea-rename]: https://www.jetbrains.com/help/idea/rename-refactorings.html

## Open questions

1. **Key and section rename.** Default: refused with a message. A later version could offer it with a confirmation
   that names the host code it cannot see.
2. **Hover and definition first.** The five sites need no framework change. Default: they may be built in any
   release before the rest, as a change of this proposal's scope.
3. **Parameter-name hints.** Default: on for calls with two or more parameters; a setting `xini.inlayHints.*` could
   switch each kind off.
4. **Quick fix for `XINI2015`.** Default: none; the help text names the directive. Writing `#scripts allow` stays a
   human edit.
5. **Target.** Default: `unscheduled` until Aether Nodes plans the slots; then the release after theirs.
