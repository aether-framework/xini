# XIP-0036: Language server editing assistance

| Field | Value |
|---|---|
| XIP | 0036 |
| Title | Language server editing assistance |
| Project | Kanna |
| Author | Erik Pförtner |
| Status | Accepted |
| Target | 0.2.0 |
| Language level | none |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

The XINI language server gains code actions with quick fixes, rename, inlay hints and a request for the overrides of a
key, and definition and hover reach the last sites that answer nothing today, such as directives, attributes and `_`.
Every feature is a view of the editor load, runs no script and hides or shortens nothing beside a `secret` key,
because the editor shows the open file anyway. All of it is built in 0.2.0 on the slots of Aether Nodes 0.2.0, and
semantic-token deltas follow later for VS Code only.

## Motivation

The 0.1.0 server published diagnostics but could not repair them. `HostDiagnostics` in `xini-lsp` dropped the
suggestions and the payload of every model diagnostic, because "the editor offers no code actions for XINI yet". This
file loads with two errors, and each names its repair in its help:

```xini
#xini 1
#scripts allow
[world]
respawn: int = 40
delay: int = ${ self.respwn * 2 }
mode: strng = "x"
```

Line 5 is `XINI2501` "no key or section `world.respwn`" with the help "`world.respawn` exists"; line 6 is `XINI1100`
"unknown type `strng`" with the help "did you mean `string`?". The 0.1.0 editor showed both messages and offered no fix.

Other gaps of 0.1.0, each visible in `xini-lsp` of that release:

- **Rename.** Renaming a `fn`, a local or a unit is a text search by hand. References already find every site.
- **Definition stops at a few sites.** It answers for keys, sections, include paths, script items, locals, parameters,
  fields, enum variants, methods, quantity types and units, also in a file with errors. It gives nothing on `#if FAST`,
  on `@allow`, on the word `override`, on the module in `wait: app.base::Ticks` and on a unit of a built-in type.
- **Overrides are visible in one direction only.** From a key, definition goes to the next lower occurrence. Nobody who
  edits a base file sees that another file overrides the key, and a chain of three files shows one step.
- **Inlay hints.** A `let` without a type and a unit literal (`5minute` in `Ticks`) say nothing about what they become.
- **Semantic tokens** are sent in full on every change; a large file resends every token.

The Aether Nodes IDE layer of 0.1.0 had no slot for code actions, rename or inlay hints (`LanguageFeatures.Builder`
registered hover, definition, references, links, symbols, folding, highlighting and formatting). Aether Nodes 0.2.0
adds them. XINI does not build standard requests on the raw-request hook of the framework server.

## Design

### Overview

Like XIP-0035, the work has two owners. Aether Nodes adds provider slots for code actions, rename (with prepare) and
inlay hints, under its own rules. XINI registers providers for them. The missing sites of hover and definition and the
request for overrides need no new slot and come first.

| Part | Release |
|---|---|
| hover and definition for the missing sites, overrides of a key | 0.2.0, first |
| code actions with quick fixes, rename, inlay hints | 0.2.0, with the slots of Aether Nodes 0.2.0 |
| semantic-token deltas | later, for VS Code only; IntelliJ IDEA asks for full lists |

### Code actions and quick fixes

- A diagnostic whose help names one replacement (`XINI1100` "did you mean `string`?", `XINI2501` "`world.respawn`
  exists") becomes a quick fix that writes it. Where the model has the replacement only as help text today, it
  attaches it as a structured suggestion with a span. `HostDiagnostics` keeps the suggestion and translates its span
  to the host's source map; a suggestion whose span cannot be translated is dropped.
- The quick fixes that other proposals name are registered here: XIP-0001 (raise the header), XIP-0003 (`#feature`
  lines), XIP-0004 (`@name` to `#[name]`), XIP-0005 (doc comments).
- **Rules no quick fix breaks.** No quick fix inserts `unsafe`, except the one case that XIP-0002 names. No quick fix
  writes a symbol grant or a host grant into the editor settings. A quick fix works beside a `secret` key like beside
  any other key.
- A quick fix is *preferred* only when its result is certain: the replacement is exact and not merely similar, and it
  cannot change what the file is allowed to do. A fix for text in a branch that is not active is never preferred,
  because that text was never checked with the values it is written for. Exactly the preferred fixes are part of the
  fix-all action of VS Code; IntelliJ IDEA has no fix-all action for a language server.
- **Fixes that need a load.** Whether a removal keeps the rest of the file as it is, or whether the conversion that
  replaces a cast exists, takes a load of the changed text in memory. The server offers such a fix only after that load
  has shown it, when the caret stands at the diagnostic. One request checks at most eight changes; a check begins only
  while it can end within 200 ms of the start, the first three within 500 ms, and the very first always runs. In a file
  of more than 4,000 lines no change is checked. The results are kept until the workspace changes, so the next request
  at the same place goes on where this one stopped. What is not checked is not offered.
- Source actions: "format document" (the existing formatter) and "sort keys of this section" are not offered; sorting
  changes the meaning of duplicate keys.

#### The quick fix for `#scripts allow`

`XINI2015` says that the scripts of a file will not run. When the header has no `#scripts` directive, the server offers
one quick fix that writes `#scripts allow` below the `#xini` line. Requesting script execution is a decision of the
author, so this fix differs from every other one:

- Its title is "Request script execution with `#scripts allow` (the host must still grant it)".
- It is never preferred and never part of a fix-all action. It has the kind `quickfix.scripts.allow`, so that an editor
  or a user can filter it.
- It is offered for the one file whose diagnostic was asked about, and it edits only that file.
- It is not offered for `#scripts deny`, for `#scripts text` or in an INI-level file: there the author has already
  decided, or the file has no header. The editor does not know what the host will grant, which is why the title says
  it.
- It changes the text and nothing else. The editor analyses the scripts of the file as before and still runs none.

What the server enforces and what it cannot:

| | Who |
|---|---|
| the title, the missing `isPreferred`, the kind, the cases without the fix | the server |
| no answer to a request that asks for `source.fixAll` or another `source` kind | the server |
| no edit without a request: the server never sends this change on its own | the server |
| that a person picks the entry from a menu | the editor |
| that an editor does not run every `quickfix` of a file at once, on save or by a script | the editor and its settings |

An applied fix grants nothing. The host application decides at every load whether the scripts of this file run, and a
host without a grant runs none.

### Rename

Rename works on the sites that references already find: locals, parameters, script items, enum variants, struct
fields, units and quantity types, across the files of the workspace that read them, closed files included.

Keys, sections and the functions of a section are renamed too. The segment under the caret changes in every header,
entry and script path that names it, in every layer. The host application reads keys by their names, which the editor
does not see, so the answer reminds of it and the documentation says it. A place that cannot be changed refuses the
rename and is named: the same path in an INI-level file or in an inactive branch, or a text or a `const` that a script
gives to `get` or `has` of a section. A receiver counts as a section unless its type is known to be another one. The
section `[a.b]` of an INI-level file counts as the path `a.b`, because an application can split it. Every other text of
a script that spells the old or the new name stays as it is, and the answer names the first one and their number.

The symbol of a `#define` is renamed in its file alone, because symbols do not cross an include: in every directive, in
every value `${NAME}` and where a script reads it. The new name is what `#define` accepts. A symbol without a `#define`
in the file belongs to the host or to XINI, and a rename of it is refused. So is one whose name also stands in a script
in an inactive branch, where nobody can tell what it means, and a new name that the file declares or reads already.
Text such as `m = SLOW` is no read of a symbol and refuses nothing.

A rename that would collide with a name in scope is refused with the colliding site. A name of the prelude is free for a
rename (XIP-0001), unless the file uses the built-in one by its bare name: that use would change its meaning, so the
rename is refused with its site.

### Inlay hints

A hint stands only where it tells something new:

- parameter names at call sites of user functions and methods with two or more parameters beside `self`, by default in
  front of literals only. The setting `xini.inlayHints.parameterNames` takes `literals`, `all` and `off`; with `all`, an
  argument whose name contains the name of the parameter (`max_count` for `count`) still shows none;
- the inferred type after a `let` without an annotation, unless the value shows it: `let n = 3`, `let p = Point { .. }`
  and `let m = Mode::Fast` show none, `let n = twice(3)` shows `: int`. A calculation shows its type only with operands
  of one literal type and a result of that type, so `1 + 2L` and `5sec / 1t` have a hint. The setting
  `xini.inlayHints.types` switches it;
- a unit literal in the base unit of its type (`5minute` in `Ticks` shows `= 6000 t`), off unless
  `xini.inlayHints.units` is `true`.

A call or a `let` with a syntax error shows none. A call shows no names when it has too few or too many arguments, or
when its function is declared twice. The hints do not depend on `#scripts`, because the editor runs no script. No inlay
hint shows a value read from a key.

### Hover and definition for the missing sites

| Site | Hover | Definition |
|---|---|---|
| the symbol in `#if`, `#elif`, `#ifdef`, `#ifndef`, `#undef`, `${FAST}` and a script expression | the value the load sees, and where it comes from; "not defined here" or "in a branch not taken" without one | the `#define` in force there; none for a symbol of the host |
| `#xini`, `#scripts`, `#define`, `#if`, `#elif`, `#else`, `#endif`, `#ifdef`, `#ifndef`, `#undef`, `#include`, `#module` | what the directive does, and the effective script mode | none; the `#define` name is its own definition |
| the word `override` before a key or a section header | what it overrides, with its file | the next lower occurrence of the key; the header of the section below, or its first key |
| the word `override` before `fn` and `mut fn` | the function it overrides, with its file | the function below |
| the word `override` before `check` | a check cannot be overridden | none |
| the module in a key annotation (`app.base::Ticks`) | the module name and its file | the `#module` line of that file |
| a unit of a built-in type (`5min`) | the unit and its factor | the type in the XINI library |
| `@allow` and its arguments | what the attribute silences | its entry in the XINI library, when it has one |
| `_` | "matches anything and binds nothing" | none |

The hover on a symbol that the host sets shows its value and says "set by the host".

`#region`, `#endregion`, `#error`, `#warning` and the reserved directives have no hover of their own. "None" is an
answer by design: the site is known, and a test walks the words of the conformance files and lists each silent one with
its reason, so that a new form of the language cannot be forgotten.

### Overrides of a key

A new request answers for a whole document which of its keys override another occurrence and which are overridden. It is
a request of XINI's own, because LSP has none with this meaning.

- Method: `xini/keyOverrides`. The server announces it in `initialize` as `experimental.xiniKeyOverrides: true`.
- Parameters: `{ "textDocument": { "uri": string } }`.
- Result:

```json
{
  "complete": true,
  "keys": [
    {
      "name": "world.respawn",
      "range": {"start": {"line": 4, "character": 9}, "end": {"line": 4, "character": 16}},
      "overrides": [{"uri": "file:///app/base.xini", "range": {}}],
      "overriddenBy": [{"uri": "file:///app/test.xini", "range": {}}]
    }
  ]
}
```

What the answer contains:

- **The whole chain in both directions.** `overrides` lists every lower occurrence and `overriddenBy` every higher one,
  the nearest first. A key that does neither is left out. Every range is the last part of the key's name.
- **All files.** The occurrences come from the load of the document itself and from the loads of the files that include
  it, directly or through others: open documents first, then the `.xini` and `.ini` files of the workspace folders. A
  file outside of them is not searched. An unsaved buffer wins over the file on disk.
- **Several roots.** When two files include the same base and each overrides a key, both are listed, although they never
  meet in one load. An occurrence that several loads contain is listed once, and never in both directions: the load
  of the document decides for the files that it reads, and an occurrence in another file that one including file puts
  below the key and another above it counts as above.
- **What does not count.** A `local` key has no relation to a public key of the same path. An entry in a branch not
  taken and an override that the load rejects are not part of a chain.
- **Order.** The keys stand in document order. Occurrences of the same distance are ordered by URI and position.
- **Bounds.** At most 1,000 keys, 100 occurrences for each direction of a key, 64 including files that are loaded and
  2,000 files that are searched for includes. When a bound is reached, `complete` is false and the rest is correct.
- **Content.** The answer has names and positions, never a value or a type. A file with a syntax error answers for the
  keys that were read.
- **Errors.** An unknown document gives an empty list, a cancelled request the usual LSP error.

VS Code shows the answer as code lenses above the key ("overrides 1", "overridden by 2"), and IntelliJ IDEA shows it as
icons in the gutter, like the ones of Java methods. A click with one target jumps there, and with more targets it opens
a list. An editor without support for the request loses nothing else. Definition on the word `override` is the same
relation, one step down, for every LSP client.

### Semantic-token deltas

Deltas are not part of 0.2.0. When the framework serves `textDocument/semanticTokens/full/delta`, XINI needs no change
of its own: the provider keeps producing full token lists, and the framework computes the delta. IntelliJ IDEA asks
for full lists only and gets no deltas; the gain is limited to VS Code.

### Syntax

None.

### Meaning

None. Every feature reads the editor load; only an applied edit changes a file, and the user applies it. Hover,
definition, rename and inlay hints in a script answer whether or not the file requests `#scripts allow`: the editor
analyses the scripts as it would for a run, and runs none.

### Java API

None in XINI's public API; the providers are internal to `xini-lsp`.

### Command line

None.

### Language server

As above. The server advertises `codeActionProvider` with the kinds `quickfix` and `source.fixAll`, `renameProvider`
with `prepareProvider`, `inlayHintProvider` and the experimental capability of the overrides request. Code actions and
hover are answered in less than 50 ms in a document of 5,000 lines once the load is warm; the overrides request has
the same target when no file on disk has to be searched. A fix that needs a load of the changed text has the time
bounds of [Code actions and quick fixes](#code-actions-and-quick-fixes) instead.

### Diagnostics

None. No code is added; the numbers of the existing codes do not change.

## Versioning

No `#xini` level gates these features. A quick fix that raises the header or uses a newer form is offered only where
the target version is one the running release reads.

## Compatibility

No file, API or command-line output changes. Clients that do not use the new capabilities ignore them. `INI-1` is
untouched: an INI-level file gets no quick fix that changes its level, and no rename crosses into it.

## Security

- **Authority.** A quick fix never grants a capability and never inserts `unsafe` beyond XIP-0002. One quick fix writes
  the *request* for scripts, only by hand and with a title that says what is still missing; the grant stays with the
  host. A person who applies it without reading gives a file no more rights than the host already allows it. A rename
  edits only files of the workspace, and without one only the open files.
- **Files.** The overrides request reads `.xini` and `.ini` files of the workspace folders to find their includes. It
  follows no symbolic link out of them and returns nothing of a file but names and positions.
- **Secrets.** The editor shows the text of the file, so its features show a `secret` value like any other. The log of
  the server never holds one, and a test covers that. The library and the command line mask secrets as before.
- **Limits.** Rename and code actions reuse the bounds of references; inlay hints are computed for the visible range
  only; the overrides request has the bounds above.
- **Supply chain.** None.

## Conformance

`tooling/quick-fix` (one case per fix: input, diagnostic code, expected edited file), `tooling/rename` (sites renamed
across two files; a key over three layers; a key in an INI file, in an inactive branch or as a text refused; a
collision refused), `tooling/inlay` (types, unit literals, parameter names), `tooling/hover-sites` and
`tooling/definition-sites` (the sites of the table).

- `quick-fix/scripts-allow`: the directive is written below `#xini`, the action is not preferred, and its title names
  the host.
- `quick-fix/scripts-denied`, `quick-fix/scripts-as-text` and `quick-fix/scripts-in-ini`: no fix for `#scripts deny`,
  for `#scripts text` and in an INI-level file. A language-server test covers a request of the kind `source.fixAll`.
- `overrides/chain`: three files, seen from the lowest, the middle and the highest one.
- `overrides/two-roots`: two files override the same base key and do not include each other.
- `overrides/not-in-chain`: a `local` key, a branch not taken and a rejected override.
- `overrides/unsaved` and `overrides/closed-file`: an unsaved buffer wins; an including file need not be open.
- `overrides/secret`: a `secret` key in the chain answers like any other key.
- `overrides/bounds`: a reached bound sets `complete` to false.

## Alternatives

- **Raw-request hook.** Rejected for the reason of XIP-0035: the framework owns the protocol.
- **Refuse to rename keys and sections.** The host's code reads them by name, and a rename that cannot see the host can
  leave the application broken while the files look consistent. Rejected: a person who renames a key by hand has the
  same problem and misses files as well. The answer names the risk instead.
- **Value inlay hints** (the effective value of an overridden key). Rejected: hover already shows the value.
- **Overrides through a standard request.** `textDocument/implementation` has the right direction upwards only, and
  IntelliJ IDEA does not send it. The type hierarchy answers for one key at a time and calls keys types.
- **Overrides in the hover only.** Hover lists them already, but one has to know which key to point at.
- **No quick fix for `#scripts allow`.** Safe, but `XINI2015` is the first thing a new user meets, and its help asks for
  exactly this line. The danger is an unnoticed change, and the rules above rule that out as far as a server can.
- **Do nothing.** The suggestions that the model computes are thrown away, and nobody sees that a key is overridden.

## Prior art

- **Language Server Protocol 3.17** ([code action][lsp-action], [rename][lsp-rename], [inlay hint][lsp-inlay],
  [semantic tokens][lsp-tokens]): request shapes, `prepareRename`, deltas.
- **rust-analyzer** ([user manual][ra]): quick fixes from compiler suggestions, type and parameter inlay hints. XINI
  takes both; it avoids assists that rewrite large blocks.
- **Java in IntelliJ IDEA** ([rename refactorings][idea-rename]): rename warns about usages it cannot update, such as
  reflection. XINI takes the warning for the code of the host and refuses for places in its own files.

[lsp-action]: https://microsoft.github.io/language-server-protocol/specifications/lsp/3.17/specification/#textDocument_codeAction
[lsp-rename]: https://microsoft.github.io/language-server-protocol/specifications/lsp/3.17/specification/#textDocument_rename
[lsp-inlay]: https://microsoft.github.io/language-server-protocol/specifications/lsp/3.17/specification/#textDocument_inlayHint
[lsp-tokens]: https://microsoft.github.io/language-server-protocol/specifications/lsp/3.17/specification/#textDocument_semanticTokens
[ra]: https://rust-analyzer.github.io/book/
[idea-rename]: https://www.jetbrains.com/help/idea/rename-refactorings.html

## Open questions

None. The questions of the draft are settled:

- **Parameter-name hints.** On for calls with two or more parameters, in front of literals by default; the settings
  `xini.inlayHints.*` switch each kind.
- **A request of XINI's own in IntelliJ IDEA.** IntelliJ IDEA sends a request of a language's own only through LSP4J
  classes, which it ships itself. One class of the plugin uses them for the overrides. The plugin bundles nothing and
  gets no dependency, and XINI itself still does not use LSP4J.
