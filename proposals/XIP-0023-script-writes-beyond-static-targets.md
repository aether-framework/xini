# XIP-0023: Script writes beyond static targets

| Field | Value |
|---|---|
| XIP | 0023 |
| Title | Script writes beyond static targets |
| Project | Kabuki |
| Author | Erik Pförtner |
| Status | Draft |
| Target | unscheduled |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

A `mut fn` may declare a write scope, `writes(self.pools)`, and inside it set, create and remove keys whose paths
are computed at run time, with `self.pools.set(path, value)` and `self.pools.remove(path)`: the two operations the
Java API already has. The scope keeps the write set decidable from the text, so the audit and the host's grants
still see exactly where a function can write. Creating and removing keys needs a grant of its own, and every rule
of today's writes is checked again at run time.

## Motivation

A `mut fn` writes only through an assignment whose target resolves at load to an existing data key. Both cases are
pinned by conformance:

| Text in a `mut fn` | 0.1.0 |
|---|---|
| `self[n] = 2;` | `XINI2605` (case `script/writes/static-target-dynamic-path`) |
| `self.missing = 2;` | `XINI2501` (case `script/writes/static-target-missing`) |

A function that resizes a pool by name therefore lists every pool. This file loads today, with `XINI2610` until the
host grants writes (probed):

```xini
#xini 1
#scripts allow
[pools]
small: int = 2
large: int = 8
mut fn resize(name: string, n: int) -> bool {
    match name {
        "small" => { self.small = n; true }
        "large" => { self.large = n; true }
        _ => false
    }
}
```

Each new pool needs a new arm, and a pool can neither be added nor removed by a script. The host can do both
through `XiniLiveSection.set` and `remove`, so the rules for creating and removing keys, and for saving them, already
exist; only scripts cannot reach them.

## Design

### Overview

| Part | Rule |
|---|---|
| write scope | `mut fn f(...) writes(p1, p2) { ... }`; each `p` a static anchored path to a section |
| `s.set(path, value)` | on a section `s` inside the scope: set or create the key at the relative `path` |
| `s.remove(path)` | on a section `s` inside the scope: remove the key at the relative `path` |
| grants | the write capability covering the scope; for creating and removing, the structure grant |

Static targets of 0.1.0 keep their rules and need no scope.

### Syntax

```
mut_fn  = [ "secret" ] "mut" "fn" IDENT "(" [ params ] ")" [ "->" type ] [ writes ] block ;
writes  = "writes" "(" path { "," path } [ "," ] ")" ;
```

`writes` is a contextual word in this position only. Each `path` is a static anchored path (`self.pools`,
`root.cache`) to a section of the effective configuration (`XINI8230` otherwise).

```xini
#xini 1.1
#feature preview scripts.dynamic_writes for 0.4
#scripts allow
[pools]
small = 2
large = 8
mut fn put(name: string, n: int) writes(self) {
    self.set(name, n);
}
mut fn drop(name: string) -> bool writes(self) {
    self.remove(name)
}
```

`put("large", 9)` changes a pool, `put("huge", 32)` adds one and `drop("small")` removes one. In Java the
same calls are `config.section("pools").set(name, n)` and `remove(name)`.

### Meaning

- **Where.** `set` and `remove` are methods of the `Section` value and exist only in the body of a `mut fn`, called
  on a static anchored section path that lies at or below one of the function's `writes` paths (`XINI8231`
  otherwise). Everywhere else `Section` stays read-only, as in 0.1.0.
- **`set(path, value)`.** `path` is a relative dotted key path, as the Java API takes it. When the key exists, the
  write follows every rule of a static write, checked at run time: a data key, not computed, not a function or a
  check, not `read-only`, not another file's `final` key, visible, and `value` of exactly the key's type. When the
  key does not exist, it is created with the static type of `value`, which must be a key type. A failed rule traps
  `XINI8232` with the reason, and the transaction rolls back.
- **`remove(path)`.** Removes a data key; the same run-time rules apply. Removing a key that does not exist changes
  nothing and returns `false`; otherwise `true`.
- **Save.** A created or removed key is saved exactly as a key created or removed through `XiniLiveSection.set` and
  `remove`: the store's placement rules decide the file and the position. A script never saves.
- **Transactions.** All writes of one host call commit together or not at all, as today; reads see the writes
  already made, creations and removals included.
- **Write set.** The audit reports a scoped function's write set as its `writes` paths, marked "dynamic below". The
  set is still decidable from the text.

### Authority

- **Writes.** The host's write capability must cover every `writes` path of the function. A prefix grant
  (`allowWritesBelow`) that does not contain a scope is `XINI2610` at load, as for a static target today.
- **Structure.** Creating and removing keys needs the new grant
  `ScriptPolicy.Builder.allowStructureBelow(String pathPrefix)`. Without it the file loads; a call that would create or
  remove traps `XINI8233` before anything changes, and the load warns `XINI8234` for each function that calls
  `remove` or may call `set` on an absent key.
- **Secrets.** A `secret` `mut fn` cannot create keys (`XINI8235` at load): a created key has no declaration, so it
  could not be `secret`, and a secret value would leave through it. Writing an existing `secret` key through `set`
  follows `XINI2607` at run time.

### Java API

```java
// de.splatgames.aether.xini.runtime.host.ScriptPolicy.Builder
@NotNull
Builder allowStructureBelow(@NotNull final String pathPrefix);
```

It throws `IllegalArgumentException` for the root, as `allowWritesBelow` does, and `IllegalStateException` on a
builder whose ceiling is not `allow`. `XiniFunction` gains `@NotNull List<XiniPath> writeScopes()`, empty for a
function without `writes`.

### Command line

`xini check` reports the codes; `--enable-preview=scripts.dynamic_writes` grants the feature. The command line grants
neither writes nor structure.

### Language server

Hover on a `mut fn` shows its write scope; find references on a section includes the functions whose scope covers
it.

### Diagnostics

Numbers are provisional, in the block `XINI8230`-`XINI8239`.

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI8230` | error | `{path}` is not a section and cannot be a write scope | "name the section that holds the keys" |
| `XINI8231` | error | `{call}` is outside the write scope of `{fn}` | "add `{section}` to `writes(...)`" |
| `XINI8232` | trap | cannot {set, remove} `{path}`: {reason} | per reason, as the static write codes |
| `XINI8233` | trap | creating or removing `{path}` needs the structure grant | "the host grants it with `allowStructureBelow(\"{prefix}\")`" |
| `XINI8234` | warning | `{fn}` may create or remove keys, which the host does not grant | as `XINI8233` |
| `XINI8235` | error | a `secret` function cannot create keys | "declare the key in the file, mark it `secret`, and write it" |

At stabilization they take the next free codes of the write block `XINI2600`-`XINI2699` and, for the traps, of
`XINI3000`-`XINI3099`.

## Versioning

`scripts.dynamic_writes` enters at **preview** with the lowest language version 1.1 in the release line that builds
it; the example writes `for 0.4`. In a file without the feature, `writes(...)` after a parameter list is the parse
error it is in 0.1.0, reported as `XINI0228` where recognition applies, and `Section.set` and `Section.remove` stay
`XINI2209` "no field or method".

## Compatibility

A `mut fn` without `writes` keeps every rule of 0.1.0; its static targets are still checked at load. `Section` gains
two methods that exist only inside a scoped `mut fn`; a call of them is `XINI2209` in 0.1.0. The save format of a
created key is the one the Java API already produces. `INI-1` is untouched: an INI-level file has no scripts, and a
key that a script creates in an INI-level layer is saved as the Java API saves it.

## Security

- **Authority.** No ambient authority is added. A scoped function writes only below its declared paths, only with
  the host's write capability for them, and creates or removes keys only with the separate structure grant. Both
  grants default to off; the file states its scope in its text, so a reviewer sees it.
- **Secrets.** A secret function cannot create keys; every write of an existing secret key follows the existing
  rule.
- **Limits.** Every `set` and `remove` is one step plus the charge of the path text; the live-state limits of the
  Java API bound the number of keys a transaction may create, and exceeding them traps and rolls back.
- **Supply chain.** None.

## Conformance

| Group / case | Expectation |
|---|---|
| `script/writes/dynamic-set.state` | `put("large", 9)` changes `pools.large`; unsaved change as from Java `set` |
| `script/writes/dynamic-create.state` | `put("huge", 32)` creates `pools.huge` with type `int`; save places it as Java does |
| `script/writes/dynamic-remove.state` | `drop("small")` removes the key; `drop("none")` returns `false` |
| `script/writes/dynamic-rules.state` | run-time traps `XINI8232` for a computed key, a `read-only` key, a type mismatch; rollback |
| `script/writes/dynamic-scope.diagnostics` | a key as scope `XINI8230`; a call outside the scope `XINI8231` |
| `script/writes/dynamic-grants.state` | without the structure grant, `put("huge", 32)` traps `XINI8233` and the load warns `XINI8234`; `put("large", 9)` works |
| `script/writes/dynamic-secret.diagnostics` | a `secret` scoped function that may create is `XINI8235` |
| `script/writes/dynamic-audit.state` | the audit lists the scope as the write set |
| `script/writes/dynamic-feature-off.diagnostics` | `writes(...)` without the feature is `XINI0228` |

## Alternatives

- **Do nothing.** Hosts create and remove keys from Java. Rejected as the end state: a configuration that manages
  a set of entries cannot state its own operations.
- **Computed paths without a scope.** Rejected: the write set would no longer be decidable, and neither the audit nor
  a prefix grant could describe a function.
- **Assignment creates keys** (`self[name] = n` creating when absent). Rejected: a typo in a static name would create
  a key instead of failing at load; creation must be visible in the call.
- **Writes from `${ }` values or checks.** Rejected, as in 0.1.0: reads stay pure.

## Prior art

- **Java Preferences.** `Preferences.put` creates or replaces, `remove` removes, and `node(path)` addresses a
  subtree by a computed path ([Preferences][java-prefs]). XINI's methods mirror its own Java API, which has the same
  shape.
- **Terraform.** `dynamic` blocks generate nested blocks from a collection, inside a declared block type
  ([Dynamic blocks][tf-dynamic]). XINI's scope plays the role of the declared block type.
- **Deno permissions.** Write access is granted per path prefix (`--allow-write=<path>`) and denied by default
  ([Security and permissions][deno-permissions]). XINI's scope and its grants follow the same least-privilege shape.

[java-prefs]: https://docs.oracle.com/en/java/javase/25/docs/api/java.prefs/java/util/prefs/Preferences.html
[tf-dynamic]: https://developer.hashicorp.com/terraform/language/expressions/dynamic-blocks
[deno-permissions]: https://docs.deno.com/runtime/fundamentals/security/

## Open questions

1. **Creating sections.** Default: `set("a.b", v)` creates the section `a` below the scope when needed, as the Java
   API does; an empty section cannot be created.
2. **Type of a created key.** Default: the static type of the value, written into the saved file only when it is
   not the type the literal would infer. A form `set<T>(path, value)` could fix it explicitly.
3. **One grant or two.** Default: two (writes, structure), because adding keys changes the shape that the host's
   bindings expect.
4. **Interaction with XIP-0007 and XIP-0022.** Default: a hook (XIP-0022) may declare a scope like any `mut fn`;
   `mut self` methods (XIP-0007) never write keys, unchanged.
5. **Code numbers.** Provisional; a number taken when this is built moves to the next free number of the same block.
