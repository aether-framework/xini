# XIP-0038: Editor plugin colours

| Field | Value |
|---|---|
| XIP | 0038 |
| Title | Editor plugin colours |
| Project | Kanna |
| Author | Erik Pförtner |
| Status | Draft |
| Target | 0.2.0 |
| Language level | none |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

This proposal fixes which colour every syntactic role of XINI gets in the editors, as a contract between the
language server's semantic tokens, the IntelliJ plugin's colour entries and the VS Code extension. It records the
owner's rules for the "GitHub Dark (Material)" scheme, adds the server tokens that are still missing (struct fields,
annotation names, pattern bindings, declared library types) and gives VS Code the same roles. A test reads the
bundled scheme and fails when a rule is broken.

## Motivation

The language server colours XINI through semantic tokens (`XiniSemanticTokens`, `SyntaxPaint` and the syntax
classifier `XiniHighlighting` in `xini-lsp`). The IntelliJ plugin maps each token to one of its own colour entries
(`XiniColors.forToken`), lists them on a settings page (`XiniColorSettingsPage`) and ships one scheme file,
`colorSchemes/XiniGitHubDarkMaterial.xml`. The VS Code extension declares one custom token type, `unit`, with the super
type `enumMember`, and leaves every colour to the theme.

Three problems are visible in this file, which loads without a diagnostic:

```xini
#xini 1
#module skyharbor.zones
#scripts allow
#include 'units.xini'
script {
    use skyharbor.units::Ticks;

    enum Danger { Safe, Contested { hearts: int }, Deadly(string) }

    struct Zone { name: string, pvp: bool, respawn: Ticks }

    impl Zone {
        fn danger(self) -> Danger {
            if !self.pvp { Danger::Safe } else { Danger::Contested { hearts: 3 } }
        }
    }

    fn describe(danger: Danger) -> string {
        match danger {
            Danger::Safe => "safe",
            Danger::Contested { hearts } => "contested, \{hearts} hearts",
            Danger::Deadly(why) => "deadly, \{why}",
        }
    }

    @deprecated("use describe")
    fn label(danger: Danger) -> string = describe(danger);
}

[harbor]
name = "Harbor"
pvp: bool = true
respawn: skyharbor.units::Ticks = 2sec
danger = ${ describe(Zone { name: self.name, pvp: self.pvp, respawn: self.respawn }.danger()) }
```

`units.xini` declares `#module skyharbor.units` and `pub unit Ticks: long { t = 1, sec = 20t }`; `harbor.danger` is
`contested, 3 hearts`.

- **`@deprecated` is half coloured.** The classifier maps only the `@` token to `decorator`; the name `deprecated`
  has no token and shows in the plain text colour. The settings page preview shows the same: `@` coloured,
  `allow(...)` plain.
- **`hearts` has two colours in one arm.** In `Danger::Contested { hearts }` the shorthand pattern binds a local, but
  it gets no token and stays white; in `\{hearts}` the same local is a `variable` token and blue. A reader cannot tell
  that the two are one binding.
- **Rules exist only as screenshots.** Which role gets which colour was decided by the owner on screenshots of the
  playground. Nothing in the repository states the rules, and nothing fails when a change breaks one.

In 0.1.0, built-in type names such as `List` are coloured like keywords. With XIP-0001 the prelude declares them as
types; their colour should then follow from the declaration, like a user's own type.

## Design

### Overview

Colour is decided in three layers, and this proposal fixes each:

1. **Roles.** The server sends one semantic token per role: a standard LSP token type with modifiers, or a XINI
   custom type with a standard fallback for clients that do not know it.
2. **Entries.** The IntelliJ plugin maps each token to one `TextAttributesKey` with a fallback to a Java entry, so any
   scheme gives a sensible colour; the VS Code extension declares the custom types and maps them to TextMate scopes.
3. **The owner's scheme.** `XiniGitHubDarkMaterial.xml` overrides the entries where the "GitHub Dark (Material)"
   scheme's Java colours do not give the owner's rule.

### The owner's rules

These rules hold for the "GitHub Dark (Material)" scheme of the Material Theme UI plugin. They are the acceptance
criteria of the IntelliJ plugin in 0.2.0.

| Role | Colour |
|---|---|
| keys, at their declaration and as `self.x` / `root.x` reads outside `impl` | orange (`ffab70`) |
| parameters of `fn` items and `impl` methods | orange (`ffab70`) |
| `_` in patterns and as a placeholder | orange, as parameters |
| keywords, data-level modifiers, built-in type names (`int`, `string`, `bool`, ...) | the scheme's keyword red |
| annotations: `@` and the name (`@deprecated`, `@allow`), later `#[name]` of XIP-0004 | red, as keywords |
| `::` | red, as every operator |
| enum names and enum variants | the scheme's constant light blue, italic |
| function and method declarations, calls of functions and methods, `check` names | the method-declaration purple |
| classes: quantity types, type aliases, `struct` names, declared library types from 0.2.0 | purple, as classes |
| locals, including pattern bindings | the scheme's local-variable blue |
| struct fields, at the declaration, in literals, in patterns and as `.x` on a value | white, as Java record components |
| `self.x` inside an `impl` block | white: `self` is the struct value, `x` its field |
| module paths before `::` (`skyharbor.units` in `skyharbor.units::Ticks`) | muted lavender `a99bc4` |

The rule for fields mirrors Java: a record component accessed as `zone.pvp()` is plain text, while a field
reassigned in a method is coloured. In XINI a field never changes, so it stays white everywhere, and a key, which is
what the host application reads, stands out in orange. Seeing `self.pvp` in white therefore says "a field of the
`impl` type", and seeing it in orange says "a key of this section".

From 0.2.0, a type that the prelude or a library module declares (`List`, `Map`, `Result` and the types of
`xini:types`) is coloured purple like a class, because its colour comes from its declaration. The scalar type names
that the grammar fixes stay red. A file's own `List` (XIP-0001) has the colour of its own declaration, without the
modifier `defaultLibrary`.

Roles not named by a rule keep the colours of 0.1.0: section names purple as classes, directives in the annotation
colour of the scheme, constants (`const`) and units in the light blue of static final fields, strings, numbers and
comments as Java's.

### Tokens the server sends

| Role | Token type | Modifiers | Change in 0.2.0 |
|---|---|---|---|
| key name, key read outside `impl` | `property` | - | none |
| section name, section read, `extern` capability | `namespace` | - | none |
| parameter | `parameter` | `declaration` at the declaration | none |
| local | `variable` | `declaration` at the binding | **pattern shorthand**: `{ hearts }` in a pattern and `Zone { name }` in a literal are `variable` tokens, the binding resp. the local read |
| struct field | custom `field`, fallback `variable` | `declaration` at the declaration | **new**: field declarations, `name:` in literals and patterns, `.name` on a struct value, `self.name` inside `impl` |
| constant | `variable` | `readonly` | none |
| `_` | custom `wildcard`, fallback `variable` | - | none |
| function, method | `function`, `method` | `declaration` at the declaration | none |
| `check` name | `function` | `declaration` | none |
| enum name | `enum` | - | none |
| enum variant | `enumMember` | `declaration` at the declaration | none |
| struct name | `struct` | - | none |
| quantity type, type alias | `type` | `declaration` at the declaration | none |
| scalar built-in type (`int`, `string`, ...) | `type` | `defaultLibrary` | none |
| declared library type (`List`, `xini.types::Port`) | `class` | `defaultLibrary` | **new**, with XIP-0001 |
| unit | custom `unit`, fallback `enumMember` | `declaration` at the declaration, `defaultLibrary` for built-in units | none |
| module path before `::` | custom `module`, fallback `namespace` | - | none |
| annotation | `decorator` | - | **the name after `@` joins the `@` token** |
| keyword, modifier, directive, string, number, comment, operator | `keyword`, `modifier`, `macro`, `string`, `number`, `comment`, `operator` | - | none |

A token never starts or ends inside a masked `secret` value, as today.

### IntelliJ entries

The plugin keeps one entry per role, each with a Java fallback, and maps tokens as the table above says. New in 0.2.0
is `XINI_FIELD`, based on `INSTANCE_FIELD_ATTRIBUTES`, which the "GitHub Dark (Material)" scheme leaves at the plain
text colour; `class` maps to `XINI_TYPE`. The other entries exist: `XINI_SECTION`, `XINI_KEY`, `XINI_DIRECTIVE`,
`XINI_DECORATOR`, `XINI_MODIFIER`, `XINI_KEYWORD`, `XINI_STRING`, `XINI_NUMBER`, `XINI_UNIT`, `XINI_COMMENT`,
`XINI_OPERATOR`, `XINI_FUNCTION_DECLARATION`, `XINI_FUNCTION_CALL`, `XINI_CONSTANT`, `XINI_TYPE`, `XINI_STRUCT` and
`XINI_ENUM` on the master branch; `XINI_METHOD_CALL`, `XINI_PARAMETER`, `XINI_LOCAL_VARIABLE`, `XINI_WILDCARD`,
`XINI_MODULE`, `XINI_BUILTIN_TYPE` and `XINI_ENUM_MEMBER` in a change that is being integrated for 0.1.0. Units
already have their own entry and settings page, so the 0.1.0 complaint that "units look like fields" is answered by
`XINI_UNIT`; this proposal keeps it.

The scheme file overrides, with the reason in its comment:

| Entry | Override |
|---|---|
| `XINI_KEY`, `XINI_PARAMETER` | foreground `ffab70` |
| `XINI_WILDCARD` | inherits `XINI_PARAMETER` |
| `XINI_ENUM` | based on `STATIC_FINAL_FIELD_ATTRIBUTES` |
| `XINI_FUNCTION_CALL`, `XINI_METHOD_CALL` | based on `METHOD_DECLARATION_ATTRIBUTES` |
| `XINI_MODULE` | foreground `a99bc4` |
| `XINI_DECORATOR` | based on `JAVA_KEYWORD`, when the scheme's annotation colour is not red |

The settings page preview contains every role of the rules table, with `@deprecated("...")` coloured as a whole, a
`match` with a shorthand binding, an `impl` with `self.field` and a section with `self.key`.

### VS Code

VS Code colours by theme, and an extension cannot ship colours for one theme without overriding the user's choice.
The extension therefore:

- declares the custom token types `unit`, `field`, `module` and `wildcard` in `contributes.semanticTokenTypes`, with
  the super types `enumMember`, `variable`, `namespace` and `variable`;
- maps them in `contributes.semanticTokenScopes` to TextMate scopes that common themes colour: `unit` to
  `constant.other.unit.xini`, `field` to `variable.other.field.xini`, `module` to `entity.name.namespace.xini`,
  `wildcard` to `variable.language.wildcard.xini`;
- documents, in its README and on the editor page of the user documentation
  (`docs.splatgames.de/user/aether/xini`), an `editor.semanticTokenColorCustomizations` block that reproduces the
  owner's rules in the "GitHub Dark" theme for those who want them.

### Syntax

None.

### Meaning

None.

### Java API

None. `XiniSemanticTokens.KINDS` gains the custom kind `field`; the class is part of the internal registration.

### Command line

None.

### Language server

The server's legend gains `field` and the standard type `class`. Tokens change as the table "Tokens the server
sends" marks.

### Diagnostics

None.

## Versioning

No `#xini` level gates colours. A `#xini 1` file gets the same roles; a declared library type is purple in any file
whose name resolves to a declaration, which is every file once XIP-0001 is built (its open question 2).

## Compatibility

No file, API or command-line output changes. Clients see a different token on four sites: struct fields (before: no
token), shorthand pattern names (before: no token), annotation names (before: no token) and declared library types
(before: `type` with `defaultLibrary`). A client that does not know `field` colours fields as variables, never as keys.
`INI-1` is untouched: an INI-level file gets section, key, string and comment tokens only, as before.

## Security

- **Authority.** None.
- **Secrets.** Tokens carry ranges and categories, never text. The rule that no token starts or ends inside a masked
  value holds for the new tokens; the secret token sweep test gains a fixture with a `secret` key next to each new
  role.
- **Limits.** The number of tokens grows by at most one per field, binding and annotation name; the provider's
  existing cancellation polling applies.
- **Supply chain.** None. No dependency is added to either plugin; the VS Code change is manifest data.

## Conformance

A new group `tooling/tokens`: `input.xini` and `expected.tokens` with one line per token (line, column, length,
type, modifiers).

- `fields`: declaration, literal, pattern, `.x` on a value and `self.x` inside `impl` are `field`.
- `self-key-outside-impl`: `self.x` in a section's `${ }` is `property`.
- `pattern-shorthand`: `{ hearts }` is `variable` with `declaration`, and its use in a template is `variable`.
- `annotation-name`: `@deprecated("m")` is one `decorator` token from `@` to the end of the name.
- `module-path`: `skyharbor.units::Ticks` is `module`, `operator`, `type`.
- `wildcard`: `_` in a `match` arm.
- `builtin-type`: `int` is `type` with `defaultLibrary`; `List` is `class` with `defaultLibrary` once XIP-0001 is built.
- `secret-neighbours`: no new token inside a masked value.

In `editors/intellij`, a colour contract test reads `XiniGitHubDarkMaterial.xml` and the entry fallbacks and asserts
each row of the rules table, so a change to the scheme that breaks a rule fails the plugin build. `XiniColorsTest`
covers each token-to-entry mapping. In `editors/vscode`, a test reads `package.json` and asserts the custom types and
scopes.

## Alternatives

- **Leave fields without a token.** They are white in the owner's scheme either way. Rejected: without a token no
  user can give fields a colour, and other schemes cannot tell a field from plain text.
- **Fields as `property`.** Rejected: keys are `property`, and the rule is that keys and fields look different.
- **Ship a full colour scheme instead of overrides.** Rejected: users keep their own schemes; the plugin should only
  fill gaps where the Java fallbacks do not give the rule.
- **Force colours in VS Code through `configurationDefaults`.** Rejected: it overrides the user's theme choice.
- **Do nothing.** The rules stay in screenshots and the next token change breaks one unnoticed.

## Prior art

- **VS Code** ([semantic highlight guide][vscode-semantic]): custom token types with super types, and
  `semanticTokenScopes` to reach TextMate themes. XINI takes both.
- **IntelliJ Platform** ([syntax highlighting and colour settings][idea-colors]): `TextAttributesKey` with fallback
  keys and a `ColorSettingsPage`. XINI takes fallbacks to Java's entries so any scheme works.
- **rust-analyzer** ([user manual][ra]): custom semantic token types and modifiers beyond the LSP set, with standard
  fallbacks for other clients. XINI takes the fallback discipline.
- **Language Server Protocol 3.17** ([semantic tokens][lsp-tokens]): the standard types and modifiers, among them
  `defaultLibrary`.

[vscode-semantic]: https://code.visualstudio.com/api/language-extensions/semantic-highlight-guide
[idea-colors]: https://plugins.jetbrains.com/docs/intellij/syntax-highlighting-and-error-highlighting.html
[ra]: https://rust-analyzer.github.io/book/
[lsp-tokens]: https://microsoft.github.io/language-server-protocol/specifications/lsp/3.17/specification/#textDocument_semanticTokens

## Open questions

1. **Struct literal shorthand.** `Zone { name }` names a field and reads a local. Default: a `variable` token (blue),
   like the pattern shorthand, because the name is what the reader must find.
2. **Directives.** Not covered by a rule. Default: the scheme's annotation colour, as in 0.1.0.
3. **Scalar type names after XIP-0001.** If the prelude also declares `string` or `int` as types, they could become
   purple. Default: they stay red; only generic and library types become purple.
4. **A second bundled scheme.** Default: none; only "GitHub Dark (Material)" is the owner's scheme.
5. **VS Code colours for the owner's rules.** Default: documented as a customization block, not applied.
