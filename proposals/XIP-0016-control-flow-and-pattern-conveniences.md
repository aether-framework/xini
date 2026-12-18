# XIP-0016: Control-flow and pattern conveniences

| Field | Value |
|---|---|
| XIP | 0016 |
| Title | Control-flow and pattern conveniences |
| Project | Origami |
| Author | Erik Pförtner |
| Status | Draft |
| Target | unscheduled |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

The script language gains four small forms that are errors today: labelled loops written as in Java,
`outer: for ... { break outer; }`; `let ... else` for an early exit when a pattern does not match; condition lists
`if let Some(p) = x, p > 0 { }` in place of Rust's let-chains; and slice patterns `[first, .., last]` over lists. A
safe-call operator `?.` is not added, because `a?.b` already has a meaning. Each form is its own feature and changes
no existing script.

## Motivation

Script code in XINI 0.1.0 has `if`, `if let`, `match`, `loop`, `while`, `while let` and `for`, `break` with a value,
`?` and `??`. Four common shapes are awkward.

**Leaving two loops.** `break` and `continue` apply to the innermost loop. Rust's label `'outer:` cannot exist,
because `'...'` is a raw string in XINI, so labelled loops were deferred "together with the feature". A search over a
grid needs a flag:

```xini
#xini 1
#scripts allow

[grid]
rows: List<List<int>> = [[1, 2], [3, 40], [5, 6]]
first_big: int? = ${ {
    let mut found: int? = None;
    for row in self.rows {
        for v in row {
            if v > 10 { found = Some(v); break; }
        }
        if found.is_some() { break; }
    }
    found
} }
```

**An early exit on a missing value.** `let` takes only irrefutable patterns: `let Some(v) = self.opt;` is `XINI2403`
("refutable pattern in a `let`, `for` or closure parameter; use `match` or `if let`"). Every optional read nests the
rest of the body one level deeper.

**A pattern and a condition together.** `if let Some(p) = self.proxy_port` cannot also test `p > 1024` in its head; the
test moves into a nested `if` with a duplicated `else`.

**Lists by shape.** A pattern cannot look into a list: `match hosts { [only] => ..., _ => ... }` is a syntax error,
and code indexes with `hosts[0]` after a length check.

## Design

### Overview

| Form | Feature | Today |
|---|---|---|
| `outer: for x in xs { ... break outer; }` | `scripts.loop_labels` | syntax error `XINI2100` |
| `let P = e else { ... };` | `scripts.let_else` | `XINI2100` at `else`, and `XINI2403` for a refutable `P` |
| `if let P = e, cond { }` | `scripts.condition_lists` | syntax error `XINI2100` at `,` |
| `[a, .., z]` as a pattern | `scripts.slice_patterns` | syntax error `XINI2100`, "expected a pattern" |

### Labelled loops

```
labelled-loop = label ":" { ws } ( loop-expr | while-expr | for-expr ) ;
label         = identifier ;
break-expr    = "break" [ label ] [ expr ] ;
continue-expr = "continue" [ label ] ;
```

- **Meaning.** `break outer` leaves the loop labelled `outer`; `continue outer` starts its next round. `break outer v`
  leaves a labelled `loop` with the value `v` (`XINI8162` for another kind of loop, as `XINI2113` is today).
- **Names.** A label is visible in the body of its loop. A label equal to the name of a local, parameter or constant
  visible at the loop is `XINI8160`, so `break outer` never reads as "break with the value of `outer`". An unknown
  label is `XINI8161`. A label on anything but a loop is `XINI8163`.
- **Why not `'outer`.** `'` opens a raw string. Java writes labels the same way, and a Java reader needs nothing new:

```xini
first_big: int? = ${ {
    let mut found: int? = None;
    rows: for row in self.rows {
        for v in row {
            if v > 10 { found = Some(v); break rows; }
        }
    }
    found
} }
```

### `let ... else`

```
let-else = "let" pattern [ ":" type ] "=" expr "else" block ";" ;
```

- **Meaning.** When the value matches the pattern, its bindings are in scope for the rest of the block. Otherwise the
  `else` block runs; its type must be `never` (`XINI8164`): it ends with `return`, `break`, `continue` or `fail(...)`.
- **Head.** The expression before `else` must not end with `}` of a block-like expression (`if`, `match`, a block);
  that is `XINI8165`, because `let x = if c { a } else { b } else { ... }` would be unreadable.
- **Irrefutable patterns** with `else` get the lint `XINI8166`.
- **For a Java reader** this is the guard form of pattern matching:
  `if (!(o instanceof Point p)) return 0;` followed by code that uses `p`.

```xini
script {
    fn port_or_zero(raw: string?) -> int {
        let Some(text) = raw else { return 0; };
        let Ok(port) = text.parse<int>() else { return 0; };
        port
    }
}
```

### Condition lists

```
if-head    = "if" condition { "," { ws } condition } block ;
while-head = "while" condition { "," { ws } condition } block ;
condition  = "let" pattern "=" expr-no-struct | expr-no-struct ;
```

- **Meaning.** The conditions are tested left to right; a `let` condition binds its names for the conditions after it
  and for the block. The first failure leaves the head; `else` runs as for a failed single condition.
- **Why not `&&`.** In 0.1.0 the head `if let P = a && b` already parses with `a && b` as the scrutinee: `if let true =
  x && y { }` is a valid script. Rust's let-chains would change its meaning; the comma is an error today and changes
  nothing.
- **For a Java reader:** `if (o instanceof Proxy p && p.port() > 1024)`.

```xini
mode = ${ if let Some(p) = self.proxy_port, p > 1024 { "user" } else { "system" } }
```

### Slice patterns

```
slice-pattern = "[" [ slice-element { "," slice-element } [ "," ] ] "]" ;
slice-element = pattern | [ identifier "@" ] ".." ;
```

- **Meaning.** A pattern over `List<T>`. Without `..` it matches a list of exactly that many elements; with one `..` it
  matches lists of at least the other elements, the `..` taking the middle. `rest @ ..` binds the middle as a
  `List<T>`. Two `..` are `XINI8167`.
- **Exhaustiveness** counts lengths: `[]` and `[_, ..]` together cover every list.

```xini
label = ${ match self.hosts {
    [] => "none",
    [only] => only,
    [first, .., last] => "\{first} to \{last}",
} }
```

### `?.` is not added

`a?.b` already parses: the postfix `?` applies to `a`, then `.b` to its value. In a body whose result is optional,
`?` on `None` returns `None`, so with `proxy: string?` the value `${ Some(self.proxy?.len()) }` of an `int?` key
is already Kotlin's `proxy?.length`. In a body of
another type, `?` on an optional is `XINI2309`. A `?.` token with Kotlin's meaning would change what existing scripts
mean, which a minor language version never does. Where `?` cannot apply, `opt.map(|p| p.len())` is the form.

### Java API, command line, language server

No Java API and no command-line change, because the forms are script syntax. The language server shows a label's
loop on hover, goes from `break outer` to its label, and folds nothing new.

### Diagnostics

While a feature is unfinished its own conditions have codes in the block `XINI8000`-`XINI8999`, as XIP-0003
requires. **The numbers are provisional**: this proposal uses `XINI8160`-`XINI8169`, and the numbers are assigned in
order when a feature is built. At stabilization each condition takes the next free number of the script block
`XINI2000`-`XINI2999`.

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI8160` | error | label `{name}` has the name of a visible local | "rename the label" |
| `XINI8161` | error | no loop is labelled `{name}` here | "did you mean `{close}`?" when one is close |
| `XINI8162` | error | `break {name}` with a value leaves a `{kind}` loop | "only a labelled `loop` returns a value" |
| `XINI8163` | error | a label stands only before a loop | "remove `{name}:`" |
| `XINI8164` | error | the `else` block of `let ... else` must not end normally | "end it with `return`, `break`, `continue` or `fail(...)`" |
| `XINI8165` | error | the value of `let ... else` cannot end with `}` | "put the expression in parentheses" |
| `XINI8166` | lint `irrefutable-let-else`, warn | this pattern always matches; `else` never runs | "remove `else { ... }`" |
| `XINI8167` | error | a slice pattern has at most one `..` | "remove one `..`" |

## Versioning

- **Features.** `scripts.loop_labels`, `scripts.let_else`, `scripts.condition_lists` and `scripts.slice_patterns`
  enter at preview in the release line that schedules them, with the lowest language version 1.1. They are natural
  first candidates for the lifecycle of XIP-0003, because each is small and self-contained.
- **What an older file sees.** Each form is a syntax error in 0.1.0. A release that ships a feature reports
  `XINI0228` in a file without the `#feature` line, recognised on the first tokens of the form.
- **Stabilization.** A stable form joins the language version of its release, 1.2 or later.

## Compatibility

- Every form is a syntax error in 0.1.0; no script that loads today changes meaning. The two near cases are checked
  above: `if let P = a && b` keeps its meaning because chains use `,`, and `a?.b` keeps its meaning because `?.` is
  not added.
- **`break NAME`** inside a `loop` keeps its meaning in every file without labels, and `XINI8160` forbids the clash in
  files with labels.
- **`INI-1` is untouched.** Scripts do not exist at INI level.

## Security

- **Authority.** None, because these are forms of pure script code.
- **Secrets.** Unchanged: taint follows values through patterns and bindings as it does through `match`.
- **Limits.** Loops charge steps as today; a slice pattern charges one step per element it binds, `rest @ ..`
  included.
- **Supply chain.** None, because no dependency is added.

## Conformance

- `script/labels/break-outer`, `script/labels/continue-outer`, `script/labels/break-value-loop`,
  `script/labels/break-value-for` (`XINI8162`), `script/labels/shadow` (`XINI8160`), `script/labels/unknown`
  (`XINI8161`), `script/labels/non-loop` (`XINI8163`).
- `script/let-else/some`, `script/let-else/ok`, `script/let-else/no-diverge` (`XINI8164`),
  `script/let-else/brace-head` (`XINI8165`), `script/let-else/irrefutable` (`XINI8166`).
- `script/conditions/if-let-then-test`, `script/conditions/while-let`,
  `script/conditions/and-is-scrutinee`: `if let true = x && y` keeps its 0.1.0 result.
- `script/slices/exact`, `script/slices/rest`, `script/slices/exhaustive`, `script/slices/two-rests` (`XINI8167`).
- `script/safe-call/existing`: `Some(self.proxy?.len())` in an optional body yields `None` for an absent proxy, as
  today.
- `script/*/feature-off`: `XINI0228`.

## Alternatives

- **Do nothing.** Flags, nested `if` and indexes remain correct. This is the default until a user asks.
- **Kotlin labels** `rows@ for` and `break@rows`. Rejected as the default: Java's form is the one most XINI users know;
  kept as open question 1.
- **Rust let-chains with `&&`.** Rejected: they change the meaning of a valid script.
- **`?.` with Kotlin's meaning.** Rejected: it changes the meaning of a valid script.
- **`guard let` as in Swift.** Rejected: `let ... else` needs no new keyword.

## Prior art

- **Java** labels statements with `name:` and leaves them with `break name` ([JLS 14.7][jlslabel]); pattern matching
  for `instanceof` scopes bindings into `&&` and after a negated test ([JLS 6.3.1][jlsscope]). XINI takes the label
  spelling and the guard shape.
- **Rust** has `let ... else`, let-chains and slice patterns ([let-else][rustlet], [slice patterns][rustslice]). XINI
  takes `let ... else` and slice patterns; it avoids `&&` chains for the reason above.
- **Swift** separates the conditions of `if` and `while` with commas, bindings flowing to the right
  ([statements][swift]). XINI takes the comma.
- **Kotlin** writes labels as `loop@` and has `?.` ([returns][kotlin]). XINI avoids both, for the reasons above.

[jlslabel]: https://docs.oracle.com/javase/specs/jls/se25/html/jls-14.html#jls-14.7
[jlsscope]: https://docs.oracle.com/javase/specs/jls/se25/html/jls-6.html#jls-6.3.1
[rustlet]: https://doc.rust-lang.org/reference/statements.html#let-else-statements
[rustslice]: https://doc.rust-lang.org/reference/patterns.html#slice-patterns
[swift]: https://docs.swift.org/swift-book/documentation/the-swift-programming-language/statements/
[kotlin]: https://kotlinlang.org/docs/returns.html

## Open questions

1. **Label spelling.** Default: Java's `outer:` with `break outer`. The alternative is Kotlin's `outer@` with
   `break@outer`, which needs no name rule against locals.
2. **Value breaks to an outer `loop`.** Default: allowed, `break outer v`. The alternative forbids values with labels.
3. **Slice patterns over `string`.** Default: lists only; a string is matched through `chars()`.
4. **One proposal or four.** Default: one proposal with four features; each can be scheduled alone.
5. **Code numbers.** Default: the provisional numbers above; a number that is taken when a feature is built moves to
   the next free number of the block.
