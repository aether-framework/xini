# XIP-0027: Review of the reserved words

| Field | Value |
|---|---|
| XIP | 0027 |
| Title | Review of the reserved words |
| Project | Samurai |
| Author | Erik Pförtner |
| Status | Accepted |
| Target | 0.2.0 |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

Every word and directive that XINI 0.1.0 reserves "for a later version" is either claimed by a named proposal, turned
into a guiding word whose error explains what to write instead, or turned into a working form. Six script words no
proposal claims (`async`, `await`, `try`, `catch`, `throw`, `yield`) become guiding, four directives (`#pragma`,
`#once`, `#elifdef`, `#elifndef`) are decided, and a rule fixes how later minor versions may add words at all.
Authors get errors that say what to do, and the language keeps only reservations it means to use.

## Motivation

XINI 0.1.0 has three classes of words that a script cannot use as a name (`ReservedWords.java`):

| Class | Words | Error |
|---|---|---|
| core words | `let` `mut` `fn` `struct` `enum` `impl` `const` `type` `use` `extern` `pub` `as` `self` `super` `root` `if` `else` `match` `loop` `while` `for` `in` `break` `continue` `return` `true` `false` | `XINI2100` "expected a name, found `type`" |
| reserved for later | `trait` `where` `dyn` `mod` `static` `async` `await` `yield` `macro` `try` `catch` `throw` `hook` `on` `action` `priv` `crate` | `XINI2105` "`try` is reserved for a later version of XINI" |
| guiding | `null` `nil` `var` `val` `new` `class` `interface` `void` `ref` `move` `unsafe` `byte` `short` | `XINI2106` "`class` is not part of XINI script (use `struct`, `enum` and `impl`)" |

Two problems follow.

**A promise nobody holds.** "Reserved for a later version" says a meaning will come. For six words no proposal
plans one, and two of them contradict the design: the script chapter lists "no exceptions with `catch`: a trap cannot
be swallowed" as a non-goal, yet `catch` is reserved as if it might arrive. A Java author who writes `try { ... }`
learns only that the word is not available yet, not that XINI handles errors with `Result` and `?`.

**Keys that scripts trip over.** INI files often have keys named `type`, `on`, `class` or `static`. This file loads,
but every reading line is an error (probed against 0.1.0):

```xini
#xini 1
#scripts allow
[relay]
on = 1
type = 2
v: int = ${ self.on }      # XINI2105 `on` is reserved for a later version of XINI
w: int = ${ self.type }    # XINI2100 expected a name, found `type`
```

The language already has the answer, the quoted segment `self."on"` and `self."type"` (both load and give 1 and 2,
probed), but no error mentions it. A Java author knows the problem from `obj.class`; the error should say "write
`self."on"`".

The directives have the same defect. `#pragma once` is `XINI0221` "`#pragma` is reserved and has no function in
language version 1", with the help "every file is loaded once per load graph; no guard is needed". The help is right
and the message is wrong: no version will give `#pragma` a function. `#elifdef B` in a conditional group is the same
`XINI0221` (in 0.1.0, `XINI1716` in an inactive branch) with the help "write `#elif defined(NAME)`", although C23 has
made `#elifdef` standard and the meaning is unambiguous.

Language version 1.1 is defined in 0.2.0 (XIP-0001, XIP-0003). It is the one moment at which the reserved set can be
corrected cleanly, because the set is a property of the language version.

## Design

### Overview

1. A rule for the reserved set of every later language version.
2. A decision for each word and directive, recorded in one table.
3. Better errors: guiding words for the words that will never come, and the quoted-segment help after `.`.
4. `#elifdef` and `#elifndef` become directives at version 1.1.

### The rule for later versions

- **The reserved set belongs to the language version.** A file is checked with the set of the version it declares.
  A `#xini 1` file sees the set of 1.0 in every later release.
- **A minor version never takes a name away.** A word that is a valid name in version 1.N stays a valid name in
  every version 1.M with M > N, wherever it was valid. A new form of a minor version uses a word that is already
  reserved, or a contextual word that is a keyword only in the position of the new form (as `unit` is a keyword
  only at the start of a line). Java added `var`, `record`, `yield`, `sealed` and `permits` the same way (JLS §3.9).
- **The library reserves no word.** The names of the prelude are ordinary names with the lowest rank, and a file may
  use each of them for its own items (XIP-0001). The only fixed names beside the words of this proposal are those of
  the primitive types, a closed set.
- **A reserved word leaves its class only by a proposal.** It is claimed by a proposal that gives it a meaning,
  becomes guiding, or is released as a name. Releasing is the only change that makes text valid that was invalid; it
  happens at a minor version and never the other way round.
- **Core words and guiding words do not change.** A guiding word can later receive a meaning only through a
  proposal of its own; until then its error states what to write instead.

### Decisions for the script words

| Word | Decision at 1.1 | Error and help |
|---|---|---|
| `trait`, `where`, `dyn` | claimed by XIP-0006 | `XINI2105`, unchanged |
| `macro` | claimed by XIP-0014 | `XINI2105`, unchanged |
| `mod` | claimed by XIP-0021 (inline modules) | `XINI2105`, unchanged |
| `priv`, `crate`, `static` | guiding, as XIP-0021 decides | `XINI2106` with the helps of XIP-0021 |
| `hook`, `on`, `action` | claimed by XIP-0022 | `XINI2105`, unchanged |
| `yield` | guiding: XIP-0019 rejects generators and does not claim it | `XINI2106`, help "build a `List` and return it" |
| `async`, `await` | guiding | `XINI2106`, help "scripts run synchronously inside a read; there is nothing to wait for" |
| `try` | guiding | `XINI2106`, help "errors are values: `?` passes an `Err` on, `match` handles it" |
| `catch` | guiding | `XINI2106`, help "a trap cannot be caught; return `Err(e)` and match on the `Result`" |
| `throw` | guiding | `XINI2106`, help "return `Err(e)`; a check fails by returning `false`" |
| `as` (cast) | stays a core word | `XINI2107` "`as` casts are not supported; use `.to<T>()`", unchanged; `use path as Name` keeps working |

A claimed word whose proposal is withdrawn or rejected comes back to this table: the proposal that withdraws it
decides between guiding and released. If XIP-0021 is not accepted, `priv`, `crate` and `static` become guiding here
with the same helps.

The guiding words of 0.1.0 keep their class and their helps. `unsafe` is claimed by XIP-0002 for a directive and a
guiding word at the same time; nothing changes for it here.

### The help after `.`

When a word that is not a valid name follows `.` at the end of a plain dotted path, the error gains the help
`write self."on"`, with the path as written. The parser does not know yet whether the path starts at a key or at a
local, so every receiver made of plain words joined by dots gets the help. A receiver with a quoted or computed
segment, a number, `true` or `false`, or a path written with `::` gets the general help "write a different name, or a
quoted segment for a key". This applies to all three
classes, `self.type` included: a core word keeps `XINI2100`, a reserved word `XINI2105`, and a guiding word keeps its
own help and gains this one as a second. The help is added in every language version, because it only explains an
error that already exists.

Field names of user structs are not affected: `struct P { on: int }` stays `XINI2105`. A struct field is a script
name, not a key, and its author can choose another one.

### Directives

| Directive | 0.1.0 | Decision at 1.1 |
|---|---|---|
| `#elifdef NAME`, `#elifndef NAME` | `XINI0221`, help "write `#elif defined(NAME)`" | directives: exactly `#elif defined(NAME)` and `#elif !defined(NAME)` |
| `#pragma`, `#once` | `XINI0221`, help "every file is loaded once per load graph; no guard is needed" | guiding: `XINI0242` "`#pragma` is not a XINI directive", same help |
| `#open` | `XINI0221` | claimed by XIP-0013 |
| `#require`, `#schema`, `#strict` | `XINI0221` | claimed by XIP-0010 |
| `#feature`, `#preview` | `XINI0221` | claimed by XIP-0003 |
| `#unsafe` | `XINI0221` | claimed by XIP-0002 |

**`#elifdef` and `#elifndef`.** Grammar, in the notation of the preprocessor chapter:

```
elif-line    = "#elif" condition
             | "#elifdef" symbol-name
             | "#elifndef" symbol-name ;
```

They may stand wherever `#elif` may stand: after an `#if`, `#ifdef` or `#ifndef` line and before `#else` or `#endif`.
A name that is not a symbol name is the error of `#ifdef` with a bad name. In a `#xini 1` file they stay reserved:
`XINI0221` with today's help, which gains "or declare `#xini 1.1`", also in a branch that is not active, unlike other
reserved directives: the lines behind it would otherwise belong to the branch before it and be left out unnoticed.
Example:

```xini
#xini 1.1
#ifdef PROD
[db]
host = db.internal
#elifdef STAGING
[db]
host = db.staging
#else
[db]
host = localhost
#endif
```

**`#pragma` and `#once`.** They are guiding in every language version, because no version will give them a
function. Only the code and message change; the help stays.

### Java API

None. The reserved set is not exposed as API; `xini explain XINI2106` lists the guiding words.

### Command line

None beyond the new messages, which `xini check` prints like any other.

### Language server

The editor plugins colour reserved and guiding words from the same table as the parser. The TextMate grammar of VS
Code and the lexer of the IntelliJ plugin read the word lists of the version a file declares, so `async` in a
`#xini 1.1` file is coloured as a guiding word. Completion never offers a reserved or guiding word as a name.

### Diagnostics

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI0242` | error | `{name}` is not a XINI directive | per directive, as in the table above |

Changed, not new: `XINI2106` gains five helps; `XINI2100`, `XINI2105` and `XINI2106` gain the quoted-segment help
after `.`. `XINI0242` is declared in `XiniDirectiveCodes` of `xini-syntax`, next to `XINI0221`.

### As built

The language server offers `#elifdef` and `#elifndef`, and completes a symbol behind them, only in a `#xini 1.1` file.
Folding, outline and navigation treat their branches like those of `#elif`.

The colouring described under Language server is not built. Neither the TextMate grammar of VS Code nor the lexer of
the IntelliJ plugin colours any reserved or guiding word, at any version: the words are lexed as names, and only the
parser rejects them. Both editors colour the directive names `#elifdef` and `#elifndef` whatever the file declares.
Colouring by version needs, in both editors, a word list per version and the version of the file's marker: the IntelliJ
lexer would have to carry it in its state, and a TextMate grammar cannot read it from the first line without a second
copy of its script rules.

## Versioning

- **Version 1.1** adds `#elifdef` and `#elifndef`. A `#xini 1` file that uses them gets `XINI0221`, whose help names
  `#xini 1.1`.
- **All versions** get the new guiding class of `async`, `await`, `try`, `catch`, `throw`, `yield`, `#pragma` and
  `#once`, and the quoted-segment help. These change which error a file gets, not whether it gets one: a word that
  is an error in 1.0 stays an error in 1.0. The guiding words of XIP-0021 change at 1.1, as that proposal states.
- **Later versions** follow the rule above: only claimed words gain a meaning, and new keywords are contextual.

## Compatibility

No file that loads today changes meaning; one is refused. Every form this proposal touches is an error in 0.1.0 and
stays an error, except `#elifdef` and `#elifndef` in a `#xini 1.1` file, which no earlier release loads. A reserved
directive in a branch that is not active is only the warning `XINI1716`, with one exception: `#elifdef` and
`#elifndef` in a `#xini 1` file are `XINI0221` there too. Skipping them would give the lines behind them to the branch
before, so the file would lose them without an error, and raising its marker would change which lines are active.
0.1.0 and 0.1.1 load such a file; 0.2.0 refuses it.

Changed expectations, all on text that fails in 0.1.0:

- the rows of `script/parsing/reserved-words.diagnostics.corpus` for `async`, `await`, `try`, `catch`, `throw` and
  `yield` change from `XINI2105` to `XINI2106`;
- `header/catalogue/reserved-help-elifdef` and `reserved-help-elifndef` keep `XINI0221` in their `#xini 1` file and
  gain the help naming `#xini 1.1`;
- `header/catalogue/reserved-help-pragma` and `reserved-help-once` change from `XINI0221` to `XINI0242`.

A host that matches the code `XINI2105` for these words sees `XINI2106` instead. Diagnostic codes are API in the
sense that a code is never reused; a condition reported under a better code is a change to an error that the release
notes list. `INI-1` is untouched: an INI-level file has no scripts and no directives.

## Security

- **Authority.** None: the change is lexical.
- **Secrets.** The quoted-segment help repeats the path as written, never a value.
- **Limits.** None.
- **Supply chain.** None.

## Conformance

| Group / case | Expectation |
|---|---|
| `script/parsing/reserved-words.diagnostics.corpus` | changed rows as listed under Compatibility |
| `script/parsing/guiding-words` | `async`, `await`, `try`, `catch`, `throw`, `yield` as a name are `XINI2106` with their helps, in `#xini 1` and `#xini 1.1` |
| `script/parsing/reserved-words.diagnostics.corpus` | each claimed word, and `priv`, `crate` and `static`, stays `XINI2105` in `#xini 1` |
| `script/access/quoted-segment-help` | `self.on`, `self.type`, `self.class` give their code plus the help naming `self."on"` |
| `script/access/quoted-segment` | `self."on"` and `root.relay."type"` read the keys |
| `script/parsing/files/scoping-words-1-0`, `scoping-words-1-1` | `priv`, `crate` and `static` as a name and in item position are `XINI2105` in `#xini 1` and `XINI2106` with the helps of XIP-0021 in `#xini 1.1` |
| `preprocess/elifdef` | `#elifdef` and `#elifndef` select the right branch at 1.1, fall through when no branch is taken, report a bad name as `#ifdef` does (`XINI1700`) and follow the structure rules of `#elif`; in a `#xini 1` file they are `XINI0221` with the version help, in an inactive branch too; each file of an include graph is read at its own version |
| `header/catalogue/reserved-help-pragma`, `reserved-help-once` | changed to `XINI0242` with the unchanged help |
| `script/parsing/special-forms.diagnostics.corpus` (`as-cast`) | `1 as long` stays `XINI2107` |
| `script/quantity/types/files/use-renamed` | `use app.game::Ticks as GT;` loads |

## Alternatives

- **Do nothing.** The six words stay "reserved for later" with no plan, and `catch` keeps contradicting a non-goal.
  Rejected: the reservation is a promise in every error message.
- **Release the six words as names.** `let try = 1;` would load. It frees words no one asked for and closes the door
  to a guiding message a Java or Kotlin author benefits from. Rejected.
- **Allow any word after `.` as a key name** (`self.on`). Convenient, and JavaScript does it. It makes two spellings
  of one path legal, competes with the quoted segment that the language chose for every non-identifier key, and would
  clash with a later postfix keyword. Rejected in favour of the help; open question 2 keeps it visible.
- **Raw identifiers** (`r#on`, as in Rust). The quoted segment already covers keys, and struct fields can be renamed.
  Rejected.
- **Make `#pragma once` a no-op.** It would accept a line that does nothing. Rejected: the help explains why it is
  not needed.

## Prior art

- **Java** adds keywords as contextual ("restricted identifiers" and "contextual keywords") so old code keeps
  compiling: `var`, `yield`, `record`, `sealed`. XINI takes the rule for minor versions. [JLS §3.9][jls]
- **Rust** reserves `try`, `async`, `await`, `yield` and others per edition and offers raw identifiers `r#try`.
  XINI takes reservation per language version and avoids raw identifiers. [Rust keywords][rust]
- **C23** adds `#elifdef` and `#elifndef` as shorthands for `#elif defined`. XINI takes both. [N2645][c23]
- **Kotlin** has hard, soft and modifier keywords; most new words are soft and stay valid names. XINI's contextual
  words follow the same idea. [Kotlin keywords][kotlin]

[jls]: https://docs.oracle.com/javase/specs/jls/se25/html/jls-3.html#jls-3.9
[rust]: https://doc.rust-lang.org/reference/keywords.html
[c23]: https://www.open-std.org/jtc1/sc22/wg14/www/docs/n2645.pdf
[kotlin]: https://kotlinlang.org/docs/keyword-reference.html

## Open questions

None. The questions of the draft are settled:

- **`try` for a `try` block.** Guiding; a later proposal may claim it, which the rule allows (a guiding word gains a
  meaning only through a proposal).
- **Any word after `.`** No; the help points to the quoted segment. Revisit if users ask.
- **`on` as a contextual word.** Follow XIP-0022, which claims `on` for `on change` and makes it contextual, because
  `on` is a common key name.
- **`yield` for generators later.** Guiding; a later proposal that wants generators may claim it, as the rule allows.
- **Code number.** `XINI0242`.
