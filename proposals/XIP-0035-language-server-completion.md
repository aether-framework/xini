# XIP-0035: Language server completion

| Field | Value |
|---|---|
| XIP | 0035 |
| Title | Language server completion |
| Project | Kanna |
| Author | Erik Pförtner |
| Status | Accepted |
| Target | 0.2.0 |
| Language level | none |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

The XINI language server gains completion and signature help: directives, section and key names, types, modifiers,
units after a number on a quantity key, script items and `self.`/`root.` paths are offered where they may stand.
Completion is read-only analysis of the same load the editor already builds, never runs a script and hides nothing
beside `secret`, because the file is open in the editor. It is built in 0.2.0 on the completion and signature-help
slots that Aether Nodes 0.2.0 adds.

## Motivation

The 0.1.0 server answered hover, definition, references, document symbols, folding, links, semantic tokens and
formatting (`XiniLanguageFeatures.builder`, `xini-lsp`). It offered nothing while the user typed. This file loads
as shown and reports one error:

```xini
#xini 1
unit Ticks: long { t = 1, sec = 20t, minute = 60sec }

[world]
autosave: Ticks = 5minute
respawn: Ticks = 0.5t
```

The load reports `XINI1105` "`0.5t` cannot be represented exactly as `Ticks`", with the note "a value of `Ticks` is
a whole number of `t`". The user had to know the unit names of `Ticks`, the type name, the spelling `read-only` of a
modifier and the directive `#include?`; the editor knew all of them and said nothing until the file was wrong.

Four gaps follow from this:

- **Units.** After `autosave: Ticks = 5` only the declaration two screens up tells which units exist. The analysis
  that a completion needs is already there: hover and semantic tokens resolve every unit of a key's declared type.
- **Key paths in scripts.** `${ self.respawn * 2 }` needs the exact key name, and a typo is `XINI2501` "no key or
  section `world.respwn`" after the fact.
- **Library growth.** XIP-0001 declares more than 200 built-ins in the prelude and adds the library modules. Without
  completion after `.` and after `#include 'xini:`, that library is reachable only by reading its documentation.
- **Every other editor feature waits for the same slot.** XIP-0001, XIP-0003, XIP-0004 and XIP-0005 each describe
  completion entries of their own and defer them to this slot.

The framework was the reason the gap existed. In Aether Nodes 0.1.0, `LanguageFeatures.Builder` in
`aether-nodes-ide` registered file extensions, syntax, a restartable lexer, diagnostics, highlighting, semantic
highlighting, custom highlight kinds, folding, symbols, links, hover, definition, references and formatting. It had no
completion and no signature-help provider, and the Aether Nodes `LanguageServer` served neither request. Its builder
has a `rawRequest` hook; XINI does not build features on it, because a second protocol layer inside XINI would
duplicate what the framework owns.

## Design

### Overview

The proposal has two parts with one owner each:

1. **Aether Nodes** adds a completion provider and a signature-help provider to its IDE layer, and the language server
   serves `textDocument/completion`, `completionItem/resolve` and `textDocument/signatureHelp` for a language that
   registers them. This is a change of Aether Nodes, made under its own rules, stage table and gate. XINI does not
   patch the framework and does not use the raw-request hook in its place.
2. **XINI** registers a `XiniCompletion` and a `XiniSignatureHelp` provider in `XiniLanguageFeatures.builder`. They
   answer from the editor load that hover and definition already open (`XiniEditorLoad`), with the same symbols from
   `xini.symbols.*` and the same unsaved buffers.

Both slots are part of Aether Nodes 0.2.0, and XINI 0.2.0 is built on that release. Nothing of this proposal is built
on a private hook.

### The framework slot

The shape below is the one Aether Nodes 0.2.0 provides, in short. The framework owns its names and form; this
proposal fixes only the behaviour that XINI relies on.

```java
public interface CompletionProvider {
    /** Items at an inclusive caret offset; never null, empty when nothing applies. */
    @NotNull
    CompletionList complete(@NotNull FeatureContext context, int offset, @NotNull CompletionTrigger trigger);

    /** Documentation and detail of one item, resolved lazily from the data the item carries; null for none. */
    @Nullable
    default CompletionDetails resolve(@NotNull FeatureContext context, @NotNull String data) { ... }
}

public interface SignatureHelpProvider {
    /** The signatures of the call around the caret, or null outside every call. */
    @Nullable
    SignatureHelp signatureHelp(@NotNull FeatureContext context, int offset, @NotNull SignatureHelpTrigger trigger);
}

// LanguageFeatures.Builder
Builder completion(@NotNull CompletionProvider provider, @NotNull Set<Character> triggers);
Builder signatureHelp(@NotNull SignatureHelpProvider provider, @NotNull Set<Character> triggers,
                      @NotNull Set<Character> retriggers);
```

The behaviour XINI relies on:

- A provider call runs on a snapshot with the request's cancellation, like `HoverProvider`.
- An item has a label, a kind from the LSP set, an optional detail, optional documentation as plain text or Markdown,
  an edit range in the current text, an optional filter text and an optional sort text.
- A list may be marked incomplete, so that the client asks again as the user types.
- The server caps a list at a bound it owns and marks a capped list incomplete.

### Where completion applies

Completion is computed from the syntax tree of the current text and the editor load. A position that lies inside a
comment or a string literal gets no items. A position inside an inactive conditional branch gets the data-level items
of its context, but no item derived from the load, because the load does not see that branch.

| Context | Trigger | Items |
|---|---|---|
| `#` at the start of a line | typing | the directives the file's level allows in this release at that place |
| after `#scripts ` | typing | `deny`, `text`, `allow` |
| after `#xini ` | typing | the language versions this release reads |
| inside the quotes of `#include` and `#include?` | `'`, `"`, `/` | see [Include paths](#include-paths), then `xini:` and the library modules once XIP-0001 is built |
| after `#if`, `#elif`, `#ifdef`, `#ifndef` | typing | the symbols the load sees: built-ins of the platform and the editor's `xini.symbols.*` |
| inside `[` of a section header | `[`, `.` | the section names of the load, path segment by segment |
| at the start of a key line | typing | key names of the section, then the modifiers that may stand there (see below) |
| after `=` of a key of type `bool` or of an enum type | `=`, blank | `true` and `false`, or the variants of the enum |
| after `:` of a key, after `<` of a type | `:`, `<`, typing | the built-in types, `List<...>`, `Map<...>`, the quantity types and type aliases visible in the file |
| after a number in the value of a key of a quantity type | typing | the units of the key's declared type |
| inside `${ }`, a `script { }` block, a `fn` body or a `check` | typing | locals, parameters, items, keywords of the expression grammar |
| after `self.` or `root.` | `.` | key and section names along the path |
| after `.` on a value in a script | `.` | fields, then methods, of the type of the value |
| after `::` | `:` | the members of a module or a type |

Each row is specified in detail below.

#### Directives

At the start of a line in the header, a `#` offers each directive that the file's level may use in this release:
`#xini`, `#module`, `#include`, `#include?`, `#scripts`, `#define`, `#undef`, the conditional directives `#if`,
`#ifdef`, `#ifndef`, `#elif`, `#else`, `#endif`, the diagnostics `#error` and `#warning`, and `#region` and
`#endregion`. A directive that the lexer knows but this release reserves (`#open`, `#pragma`, `#once`, `#require`,
`#schema`, `#strict`, `#feature`, `#preview`, `#unsafe`, `#elifdef`, `#elifndef` today) is not offered. A reserved
directive becomes an item in the release in which its proposal is built. After the header, only the directives that may
stand in the body are offered. `#module` and `#scripts` are not offered once another line of the file has them. An
INI-level file gets no directive items.

Each item carries the directive's one-line summary as detail. `#xini` is offered only on line 1. `#` is no trigger
character: it starts a comment as often as a directive, and a client that opened a list behind every `#` would take
the next Enter as the choice of the first item. The directives are offered as the user types the name, or on request.

#### Include paths

Inside the quotes of `#include` and `#include?` the server offers what the loader could open from this file:

- Directories, and files that end in `.xini` or `.ini`, one path segment at a time. The segment before the caret
  selects the directory, and nothing below it is read ahead.
- Only from the workspace folders of the editor and the include roots the load uses. A path that leaves all of them, by
  `..`, by an absolute path or through a symbolic link, gets no items, and its directory is not listed. The answer does
  not say whether such a path exists.
- Without a workspace folder and without an include root, only the directory of the file itself and what is below it.
- The file itself and hidden entries, whose name starts with a dot, are left out.
- At most 1,000 entries of one directory are read; a longer list is marked incomplete.

A directory that cannot be read gives an empty list and no error.

#### Sections and keys

Inside a section header, the names of the sections that the load declares are offered, path segment by segment:
after `[server.` only the children of `server`. Sections declared by included files are offered with the file as
detail.

At the start of a key line, the server offers:

1. the keys of the same section that the load declares elsewhere: in another occurrence of the section, or in an
   included file. A key that an included file declares and that therefore needs `override` writes `override` itself
   in front of the key; after a written `override` these keys come first;
2. the modifiers that may stand before a key and are not written yet, in the order the language defines them:
   `read-only`, `volatile`, `secret`, `final`, `open`, `override`, `deprecated`, `required`, `local`. Behind the dot
   of a dotted key no modifier is offered.

A key item shows the key's declared type as detail (`Ticks`, `int`, `List<string>`) and, for a `secret` key, the
detail `secret <type>`. No key item ever carries a value.

#### Types

After the `:` of a key annotation the server offers the built-in type names in the order that `XiniType` suggests
them (`string`, `char`, `bool`, ..., `path`, `uri`), `List<`, `Map<`, and the quantity types and type aliases that the
file can name: its own declarations and `module::Name` for the public declarations of included modules. Inside a
script, the same set plus the user's `struct` and `enum` items. A name of the prelude that the file uses for its own
item (XIP-0001) is offered once, as the file's, and the built-in one as `xini.prelude::List`.

#### Units after a number

When the caret follows a number in the value of a key whose declared type is a quantity type, the server offers the
units of that type, each with its factor as detail:

```xini
#xini 1
unit Ticks: long { t = 1, sec = 20t, minute = 60sec }

[world]
autosave: Ticks = 5
```

At the end of line 5 the items are `t` (detail `1 t`), `sec` (`20 t`) and `minute` (`1200 t`). A key of a built-in
quantity type gets the units that type accepts. A key without a declared type gets no unit items: its value is text,
and the server does not guess a type from the spelling. The same rule applies to a typed `let` inside a script
(`let a: Ticks = 40` offers the units of `Ticks`).

#### Scripts

Inside a script the place of the caret decides what the server offers. A file that does not say `#scripts allow`, or
says `deny` or `text`, gets the same help as one that does: the editor analyses its scripts as it would analyse them
for a run, and the help runs nothing.

At a free place, where a value can start, the groups come in this order. Inside a group the items that fit the
expected type come first, then the names in alphabetical order, upper and lower case mixed.

1. Locals and parameters in scope, the innermost and newest first.
2. The values that the expected type lists: the variants of an enum, `Some()` and `None`, `Ok()` and `Err()`, `true` and
   `false`.
3. The items of the file, then the names that `use` brought in.
4. The built-in functions and constructors.
5. The keywords that can stand there. A place where a statement can start gets `let`, `for`, `while` and `loop` too,
   `return` inside a function, and `break` and `continue` inside a loop.
6. The functions of the host as `host::name()` and the declared capabilities, then the modules the file sees.
7. The public items of these modules that the file does not import. Such an item adds its `use` line: behind the last
   `use` before the caret, else at the start of a script block before the caret, else in a new block behind the
   header. When the short name is taken, the item writes `module::name` and adds no import.

A local hides an item of the same name, and an item hides a built-in function. In a file of version 1.1 the hidden
function is offered as `xini.prelude::name`. A file of version 1.0 is not offered what version 1.1 added.

A function writes its name and `()`, with the caret between them when it has parameters, and only its name when `(`
already follows. Where `::` already follows, only names that a path can start with are offered. A `mut fn` is offered
only where the language allows a call of it. On the left side of an assignment the server offers only what can be
assigned.

Beside the words `for`, `while`, `if`, `match`, `fn`, `struct`, `enum` and `impl` the server offers the frame of the
construct as a second item, for example `for … in … { }`. A frame leaves its gaps empty, places the caret in the first
and writes its further lines with the indentation and the line end of the document. Inside an `impl` block the frame
of `fn` takes `self`. A frame is offered only where nothing but closing braces follows on the line and the next line
does not open a block, so that it never stands twice next to what is already written.

| Caret | Items |
|---|---|
| after `self.`, `super.`, `root.` or a longer path | the keys, then the sections below that path; a name that is no identifier or a reserved word gets quotes |
| after `.` on a value | the fields in the order of their declaration, the methods of its `impl` blocks, then the built-in methods of its type; behind an integer the units of the file too. Only what can be called when `(` already follows |
| after a number | the units of the type that the place expects; with a letter behind the number the units of the other quantity types of the file too |
| after `::` on an enum or a struct | the variants in the order of their declaration, then the functions of its `impl` blocks without `self` |
| after `::` on a built-in type | its constants |
| after `::` on a quantity type | its units, `ZERO`, `MIN` and `MAX` |
| after `::` on a module | its public items and its keys |
| in the place of a type | the types that a key can have, `struct` and `enum` types included |
| in a pattern | the variants of the matched type, those that no arm names yet first, and `_` |
| in the braces of a struct literal or of a struct pattern | the fields that it does not name yet |
| directly in a `script { }` block | the words that start an item |
| in a `use` | the modules, then the public items of the written module |

Nothing is offered where a new name is written, in comments and in text outside `\{ }`, and behind a value whose type
the checker does not know. An item that is accepted never leads to an error about its own name.

#### Signature help

Inside the parentheses of a call in a script, signature help shows the signature of the called `fn`, `extern fn` or
built-in, highlights the active parameter and shows its documentation once XIP-0005 is built. A method of a user
`impl` block shows its receiver as `self`. Triggers are `(` and `,`; `)` asks again, so that the help of an outer call
returns when an inner one closes.

#### Documentation in items

An item's detail is one line. Its documentation is resolved lazily through `completionItem/resolve` and is Markdown,
the form hover uses. When XIP-0005 is built, the documentation includes the text of the `///` comment.

#### Ordering and bounds

Items are sorted by context relevance first (locals before items before built-ins; declared keys before modifiers in
a key position after a modifier), then by name. The server returns at most 500 items per request and marks a longer
list incomplete. A request polls the cancellation of the request at the same interval as the semantic-token provider.

#### Response time

A completion request in a document of 5,000 lines is answered in less than 50 ms on a developer machine once the load
is warm, and a request in a document of 10,000 lines takes at most about twice as long. A benchmark measures both
sizes. The time counts from the request to the list; the documentation of one item, resolved lazily, has the same
target. A server that is cold or a load that an edit made stale may take longer, and the client can cancel such a
request at any time.

#### Files with a secret

A file with a secret is completed like any other: a `secret` key, a name beside it and its documentation are offered in
full. No key item carries a value, of a `secret` key or of any other.

### Syntax

None. Completion adds no syntax.

### Meaning

Completion and signature help are views of the editor load. They never change a file, never evaluate a script, a
condition with side effects or a value trap, and never read a file that the load does not read. The one exception is the
directory listing for include paths, which stays inside the workspace folders and the include roots.

### Java API

None in XINI's public API. The providers are internal classes of `xini-lsp`, and `XiniLanguageFeatures.builder`
registers them; a caller who extends the builder sees two more registrations. The framework types above are API of
Aether Nodes.

### Command line

None. Completion is an editor feature.

### Language server

The server advertises `completionProvider` with the trigger characters `[`, `.`, `:`, `<`, `/`, `'`, `"`, `@`, `=`
and the blank and `resolveProvider: true`, and `signatureHelpProvider` with `(` and `,` and the retrigger character
`)`. Behind `=` and a blank the server answers only at the value of a key and returns an empty list elsewhere. Both
editor plugins need no change: the VS Code client and the IntelliJ LSP client request completion when the server
advertises it. The plugin documentation drops the sentence that completion is missing.

### Diagnostics

None. Completion reports nothing; a failing provider call is a framework defect report, as for hover.

## Versioning

No `#xini` level gates the feature: it changes no file's meaning. What the server offers follows the file's level
and the release: an INI-level file gets no XINI items; a `#xini 1` file gets nothing that needs `#xini 1.1`; members of
a later version and forms of a feature that is not enabled (XIP-0003) are not offered. Where XIP-0001 lets a `#xini 1`
file resolve names to the prelude, completion follows that rule.

## Compatibility

No file, Java API or command-line output changes. The server's `initialize` response gains two capabilities;
clients that do not use them ignore them. The language server requires an Aether Nodes release with the two provider
slots, so XINI 0.2.0 raises its `aether-nodes.version` to that release. `INI-1` is untouched: completion changes no
file, and an INI-level file gets no XINI items at all.

## Security

- **Authority.** None new. Completion runs no script and calls no host function. The include-path items list
  directory entries of the workspace folders and the include roots; nothing outside them is listed, and a symbolic link
  that leaves them is not followed. A file opened from elsewhere cannot make the server list the home directory.
- **Secrets.** Completion hides nothing, because the file is open in the editor. A key item carries no value. The log of
  the server holds no value of the file.
- **Limits.** 500 items per list; the providers poll cancellation; the load is the one hover already builds, with its
  bounds.
- **Supply chain.** None. No dependency is added; the framework change adds none either.

## Conformance

A new group `tooling/completion`, one directory per case: `input.xini` with the caret marked by `<|>` (removed before
the load), `case.json` with the trigger, and `expected.completion` with one line per item: label, kind and detail,
tab-separated, in the order the server returns them.

- `directives-header`: `#` on line 2 lists the body and header directives of the release and no reserved one.
- `directives-ini-level`: an INI-level file gets no items.
- `scripts-modes`: after `#scripts ` the three modes.
- `include-paths`: files and directories of the root, nothing outside it, no link that leaves it.
- `include-paths-outside`: `../../` beyond the root and an absolute path give no items, whether or not they exist.
- `section-path`: `[server.` lists only the children of `server`.
- `key-modifiers`: the nine modifiers in order at the start of a key line.
- `override-keys`: after `override` the keys of an included section not yet declared.
- `type-annotation`: built-in names in suggestion order, then file and module types.
- `own-prelude-name`: in a file with its own `unit List`, `List` is the file's and `xini.prelude::List` the built-in.
- `unit-after-number`: `Ticks` above, three units with factors.
- `unit-untyped-key`: no units on a key without a type.
- `self-path` and `root-path`: key and section names along the path.
- `secret-key-name`: a `secret` key offered with `secret <type>` and no value.
- `inactive-branch`: data-level items only.
- `script-scope`: locals, items, `use` names, built-ins and keywords in that order.
- `struct-fields` and `enum-variants`: `.` and `::` on user types.
- `signature-help-fn`: the active parameter moves with `,`.

The language-server tests check the capabilities, the 500-item bound and cancellation. A benchmark checks the response
time at 5,000 and 10,000 lines.

## Alternatives

- **Build completion on the raw-request hook of the Aether Nodes server.** Rejected: XINI would own a second protocol
  layer for one request, and every other language on the framework would build its own. The framework is the right
  owner.
- **Wait until XIP-0001 is built.** Rejected: most items (directives, keys, types, units, `self.` paths) need no
  prelude. XIP-0001 adds its items to the same provider.
- **Snippets in the editor plugins only.** TextMate snippets know no declared type, no unit and no key of an included
  file. They would be wrong exactly where help is wanted.
- **Do nothing.** The analysis exists, the user types blind, and four proposals keep deferring their editor parts.

## Prior art

- **Language Server Protocol 3.17** ([completion][lsp-completion], [signature help][lsp-signature]): the request
  shapes, `isIncomplete`, lazy `completionItem/resolve`. XINI takes them as they are; the framework maps them.
- **rust-analyzer** ([user manual][ra]): completion from the same semantic model as diagnostics, postfix and
  path-segment completion. XINI takes "one model for every feature"; it avoids postfix snippets.
- **Taplo** ([TOML toolkit][taplo]): completion of TOML keys from a JSON Schema. XINI has declared types in the file
  itself and needs no external schema.
- **YAML Language Server** ([repository][yaml-ls]): schema-driven key and value completion. XINI takes "offer keys an
  included file declares"; it avoids network schema lookup.

[lsp-completion]: https://microsoft.github.io/language-server-protocol/specifications/lsp/3.17/specification/#textDocument_completion
[lsp-signature]: https://microsoft.github.io/language-server-protocol/specifications/lsp/3.17/specification/#textDocument_signatureHelp
[ra]: https://rust-analyzer.github.io/book/
[taplo]: https://taplo.tamasfe.dev/
[yaml-ls]: https://github.com/redhat-developer/yaml-language-server

## Open questions

None. The questions of the draft are settled:

- **Snippet insertion.** Items insert plain text, except the frames of constructs in scripts described in
  [Scripts](#scripts), which leave their gaps empty and place the caret in the first.
- **Keys of other open files.** A key that another open document declares in the same section, without an include
  between them, is not offered; only the load counts.
- **Item bound.** 500, or the framework's bound when that is lower.
- **Fuzzy matching.** The client filters.
- **Order of modifiers.** The order the language defines.
