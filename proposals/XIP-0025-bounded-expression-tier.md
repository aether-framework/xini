# XIP-0025: Bounded expression tier

| Field | Value |
|---|---|
| XIP | 0025 |
| Title | Bounded expression tier |
| Project | Samurai |
| Author | Erik Pförtner |
| Status | Draft |
| Target | unscheduled |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

The script language gains a bounded tier: computed values and checks without loops, user functions, items, host
calls or capabilities, so that every evaluation terminates and its cost is bounded by the size of the text and the
data. A host can grant `allow` restricted to this tier, which is safer to give to files it does not fully trust, and
a file can promise to stay inside it with `#scripts allow bounded`. The tier does not run without `allow`: the
file's request and the host's grant are still both required.

## Motivation

A host that loads files from several authors has two choices today: deny scripts, or allow all of them. This file
holds a plain validation:

```xini
#xini 1
#scripts allow
[pool]
min: int = 9
max: int = 8
check ordered = self.min <= self.max
```

Granted `allow`, the load fails with `XINI3022` "check `pool.ordered` failed: the check is false" (probed). Under
the default host grant `deny`, the file loads with the warning `XINI2015` "this file contains 1 script forms that
will not run: the host grants `deny`" (probed), and the check never runs. To get the check, the host must grant
`allow`, and that grant also admits `loop { }`, recursion, `extern fn` declarations and every capability the host
registered. Limits stop a runaway script, but only after it has spent its budget, at every read.

The intended answer has two parts. XIP-0001 gives restricted types with facets, which are data and run in every
mode; they cover range, length and pattern checks of single values. What they do not cover are relations between
keys (`min <= max`) and derived values (`url = "\{host}:\{port}"`). This proposal covers those with the smallest
script surface that can be granted with confidence.

A tier that runs *without* `allow` was the first idea. It is not proposed: the rule that no script runs unless the
file requests `allow` and the host grants it stays exactly as it is.

## Design

### The tier

A form is **bounded** when it uses only:

- literals, operators, unit literals, postfix units and conversions;
- reads of keys by static paths (`self.`, `super.`, `root.`, `module::`) and `Section` reads (`get`, `has`, `keys`);
- `let` and `let mut` locals and their assignments, blocks, `if`, `if let`, `match`, `?` and `??`;
- calls of the built-in functions and methods of the prelude;
- closures that stand directly as an argument of a built-in method, nested at most two deep.

It uses none of: `loop`, `while`, `for`; `script { }` blocks and their items (`fn`, `struct`, `enum`, `impl`,
`const`, `use`, `extern`); section-level `fn` and `mut fn`; `host::`, `clock::`, `random::`, `env::` and any other
capability.

Without loops, user functions and recursion, every evaluation terminates. Its steps are at most a constant times
the size of the text times `(1 + n)^d`, where `n` is the largest list or map it reads and `d` the closure depth, at
most 2. The existing limits still charge every step; the tier makes the worst case predictable before anything runs.

### The host's grant

```java
// de.splatgames.aether.xini.runtime.host.ScriptPolicy.Builder
@NotNull
Builder boundedOnly();
```

`ScriptPolicy.allow().boundedOnly().build()` grants `allow` restricted to the tier. It cannot be combined with
function, capability or write grants (`IllegalStateException` at `build()`), because the tier uses none. Under this
grant, in a file that requests `allow`:

- bounded forms run as under `allow`;
- every other form behaves as under `deny`: items do not exist, a computed key that is not bounded throws "script
  denied" (`XINI5004`) when read, and its check does not run. The load warns once, `XINI8251`, naming the forms.

The `ScriptMode` enum does not change: the grant is `ALLOW` with a restriction, so "the file requests `allow` and the
host grants it" stays literally true.

### The file's promise

```
scripts-directive = "#scripts" blank+ mode [ blank+ "bounded" ] ;   (* "bounded" only after "allow" *)
```

`#scripts allow bounded` requests `allow` and declares that every script form of the file is bounded. The checker
enforces it in every load: a form outside the tier is the error `XINI8250`, whatever the host grants. Under a full
`allow` grant the file runs as usual; under `boundedOnly()` nothing of it is denied.

```xini
#xini 1.1
#feature preview scripts.bounded for 0.4
#scripts allow bounded
[pool]
min: int = 2
max: int = 8
hosts: List<string> = ["a", "b"]
check ordered = self.min <= self.max
check named = self.hosts.all(|h| !h.is_empty())
size = ${ self.max - self.min }
```

`#scripts text bounded` and `#scripts deny bounded` are `XINI0220`: the promise is about forms that run.

For a Java reader: the tier is a single Java expression with `if`, `switch` and stream calls over the given lists,
but no loop, no method of your own and no I/O. The closest existing system is the Common Expression Language that
Kubernetes uses for validation rules.

### Java API

`ScriptPolicy.Builder.boundedOnly()` above, and `ScriptPolicy.isBoundedOnly()`. `XiniAudit` reports for each file
whether it declares `bounded` and which forms are outside the tier.

### Command line

`xini check --bounded` checks a file as if the host granted `boundedOnly()` and lists the forms outside the tier.
`--enable-preview=scripts.bounded` grants the feature.

### Language server

A form outside the tier in a `#scripts allow bounded` file is underlined with `XINI8250`; hover on `bounded` explains
the tier.

### Diagnostics

Numbers are provisional, in the block `XINI8250`-`XINI8259`.

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI8250` | error | {form} is not allowed in a bounded file | per form: "a bounded file has no loops; use `all`, `any`, `map` or `fold`", "a bounded file declares no items", "a bounded file calls no host function" |
| `XINI8251` | warning | the host grants bounded scripts only; {n} forms of this file will not run | "declare `#scripts allow bounded` and keep to the tier, or ask the host for a full `allow`" |
| `XINI8252` | error | closures nest {d} deep; a bounded file allows 2 | "compute the inner part in a separate key" |

At stabilization they take the next free codes of the script-mode codes of the directive block `XINI0200`-`XINI0249`
(for `XINI8251`) and of the script block `XINI2000`-`XINI2199`.

## Versioning

`scripts.bounded` enters at **preview** with the lowest language version 1.1 in the release line that builds it; the
example writes `for 0.4`. In a file without the feature, `#scripts allow bounded` stays `XINI0220` "unexpected text
after the script mode" (probed), reported as `XINI0228` where recognition applies (the word `bounded` after the
mode). The host's `boundedOnly()` is a Java API element of the same feature.

## Compatibility

`#scripts allow bounded` and `#scripts bounded` are errors in 0.1.0 (`XINI0220`, `XINI0240`), so no loading file
changes. A host that never calls `boundedOnly()` sees no change. `ScriptMode` keeps its three constants. `INI-1` is
untouched: an INI-level file has no directives and no scripts.

## Security

- **Authority.** The hard rule holds unchanged: a bounded form runs only when the file requests `allow` and the
  host grants `allow`, restricted or not. The restricted grant removes authority: no host function, no capability, no
  write, no item. A host can therefore grant it where it would not grant a full `allow`.
- **Secrets.** Unchanged. A bounded computed value that reads a `secret` key must be declared `secret` (`XINI2506`).
- **Limits.** Every evaluation terminates; the step bound above is polynomial in the data with degree at most 2,
  and the existing limits still apply on top. The tier is not a sandbox for hostile files: those still belong in
  `xini-isolation`.
- **Supply chain.** None.

## Conformance

| Group / case | Expectation |
|---|---|
| `script/bounded/tier.results` | each allowed form runs under `boundedOnly()` |
| `script/bounded/outside.diagnostics` | in a `bounded` file, `loop`, `for`, `script { }`, `fn`, `extern`, `host::` are `XINI8250` |
| `script/bounded/closure-depth.diagnostics` | three nested closures are `XINI8252` |
| `script/bounded/restricted-grant.state` | an `allow` file under `boundedOnly()`: bounded keys read, a key with `for` throws `XINI5004`, load warns `XINI8251` |
| `script/bounded/full-grant.state` | an `allow bounded` file under a full `allow` runs the same as under `boundedOnly()` |
| `script/bounded/mode-errors.diagnostics` | `#scripts text bounded` is `XINI0220` |
| `script/bounded/budget.counts` | a bounded file's steps grow with list size squared at most |
| `script/bounded/feature-off.diagnostics` | `#scripts allow bounded` without the feature is `XINI0228` |

## Alternatives

- **Do nothing; facets suffice.** XIP-0001's facets run in every mode and need no consent. Rejected only if relations
  between keys matter; if the owner finds facets enough after 0.2.0, this proposal is withdrawn (Open questions).
- **A tier that runs without `allow`.** Rejected: it would break the rule that no script runs without both consents,
  and a configuration file would gain behaviour that its host never agreed to.
- **A separate expression language** (CEL itself, or a fourth syntax). Rejected: a second language for the same
  job; the tier is a subset of the existing one, with the same semantics and errors.
- **A new `ScriptMode.BOUNDED` constant.** Possible, since the enum reserves room for new modes, but rejected: it
  would make "bounded" a mode that is not `allow`, and the hard rule is written in terms of `allow`.

## Prior art

- **CEL.** The Common Expression Language is "a non-Turing complete language designed for simplicity, speed,
  safety, and portability" ([cel-spec][cel-spec]); Kubernetes estimates and limits the cost of each rule before
  running it ([CEL in Kubernetes][k8s-cel]). XINI takes the idea of a subset with a known
  bound, inside its own script language.
- **Starlark.** Starlark has no `while` loops and forbids recursion, so that evaluation of build files terminates
  ([Specification][starlark]). XINI takes the same two exclusions.
- **Dhall.** Dhall is a total language: every well-typed expression normalises ([Safety guarantees][dhall]). XINI
  does not go as far; it bounds evaluation by the tier and charges it.

[k8s-cel]: https://kubernetes.io/docs/reference/using-api/cel/
[cel-spec]: https://github.com/google/cel-spec
[starlark]: https://github.com/bazelbuild/starlark/blob/master/spec.md
[dhall]: https://docs.dhall-lang.org/discussions/Safety-guarantees.html

## Open questions

1. **Needed at all.** Default: decide after 0.2.0, when XIP-0001's facets are in use; withdraw this proposal if
   relations between keys are rare in practice.
2. **Library functions.** XIP-0001's check functions are scripts in library modules. Default: a call of a library
   function is bounded when the library function's body is; the intrinsic modules mark their bounded members.
3. **Closure depth.** Default: 2. Depth 1 gives a linear bound but forbids `xs.all(|x| ys.any(|y| ...))`.
4. **`let mut` in the tier.** Default: allowed; without loops it is only a rebinding and cannot grow cost.
5. **Code numbers.** Provisional; a number taken when this is built moves to the next free number of the same block.
