# XIP-0022: Hooks and triggers

| Field | Value |
|---|---|
| XIP | 0022 |
| Title | Hooks and triggers |
| Project | Kabuki |
| Author | Erik Pförtner |
| Status | Draft |
| Target | unscheduled |
| Language level | `#xini 1.1` |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

A file can declare a hook, `hook mark on change(self.port) { ... }`, a writing function that runs when a write from
the host changes one of the keys it names. The hook runs inside the same transaction, before checks, so its writes
commit or roll back together with the write that triggered it, and hook writes never trigger hooks. Hooks need the
write capability and a separate grant from the host; silence on either side means no hook runs.

## Motivation

A rule such as "when the port changes, a restart is required" belongs to the configuration, but XINI can state only
half of it. The file declares the flag and a function that sets it; the host must watch the key and call the
function. This file loads today, with the warning `XINI2610` until the host grants writes (probed):

```xini
#xini 1
#scripts allow
[server]
port: int = 8080
volatile restart_required: bool = false
mut fn mark_restart() { self.restart_required = true; }
```

Every host that loads it must also write:

```java
config.onChange("server", change -> {
    if (change.affects("server.port")) {
        config.function("server.mark_restart").call();
    }
});
```

The rule is split across two languages, the listener runs after the commit in a second transaction, and a host that
forgets the listener silently breaks the rule. The words that would express it in the file are reserved: `hook`,
`on` and `action` are `XINI2105` "reserved for a later version of XINI" (probed for `hook` and `on` in items,
`action` as a key name in a script path).

## Design

### Overview

A hook is a key-writing function with a trigger instead of a caller. It keeps every rule of `mut fn`: static
targets, the write capability, transactions, no saving. It adds one trigger, `on change`, and one round of
execution per transaction. This proposal is a sketch at the size of an unscheduled proposal; the details below are
the defaults it would start from.

### Syntax

```
hook_item = [ "secret" ] "hook" IDENT "on" "change" "(" path { "," path } [ "," ] ")" block ;
```

A hook stands where a `mut fn` stands: as an entry of a section. `on` and `change` are contextual words here: `on`
is a keyword only after the name of a hook, so a key named `on` stays readable as `self.on` (XIP-0027 recommends
this). Each `path` is a static anchored path to a data key of the effective configuration, the same rule as a write
target (`XINI2605`, `XINI2501`).

```xini
#xini 1.1
#feature experimental scripts.hooks for 0.4
#scripts allow
[server]
port: int = 8080
host = "localhost"
volatile restart_required: bool = false
hook mark_restart on change(self.port, self.host) {
    self.restart_required = true;
}
```

### Meaning

- **Trigger.** A hook runs when a transaction started by the host - `set`, `edit`, `remove`, `reset`, or a call of a
  `mut fn` - changes the value of at least one of its paths. "Changes" means the committed value would differ; a
  write of the same value is no change.
- **Inside the transaction.** The order of a commit becomes: the host's writes; then each triggered hook, once, in
  load order (files in include order, entries in text order); then the checks; then the commit. A hook sees the
  writes of the transaction, as a `mut fn` does (read your writes).
- **One round.** Writes made by hooks never trigger hooks, not even another hook. There are no cascades and no
  cycles to detect.
- **Failure.** A trap in a hook, or a failed check after it, rolls back the whole transaction, including the host's
  writes, and the host's write fails with the trap, as a failed check does today.
- **Not triggered by** loading, `reload`, or a write that a hook made. A reload re-reads files; a hook that wrote
  into the old state would see its writes replaced.
- **Notification.** Listeners receive one change for the transaction, with the cause of the host's operation; the
  changed paths include the hook's writes. The audit lists each hook run with its writes.
- **Not callable.** A hook is not a function value and cannot be called by the host or by a `mut fn`
  (`XINI8222`).

### Authority

A hook runs only when **both** hold, in addition to `allow`:

1. the host granted the write capability to its file, for its targets (as for every `mut fn`);
2. the host granted hooks: `ScriptPolicy.Builder.allowHooks()`.

Without the second grant the file loads with the warning `XINI8221` and the hook never runs; the host's writes
commit without it. A hook has no capability a `mut fn` lacks: no file, network, process or clock beyond what the
file declares with `extern`.

### `action`

This proposal does not need the word `action`. It becomes a guiding word (`XINI2106`) at language version 1.1 with
the help "a writing function is `mut fn`; a function that runs on a change is a `hook`".

### Java API

```java
// de.splatgames.aether.xini.runtime.host.ScriptPolicy.Builder
@NotNull
Builder allowHooks();
```

`allowHooks()` throws `IllegalStateException` on a builder whose ceiling is not `allow`, as the write grants do.
`XiniAudit` gains a row kind for a hook run (name, trigger paths, written paths); its shape follows the existing
script rows.

### Command line

`xini check` reports the codes; `--enable-experimental=scripts.hooks@<line>` grants the feature. The command line
never grants hooks, as it never grants writes.

### Language server

Hover on a hook lists its trigger paths and targets; find references on a key includes the hooks that watch it.

### Diagnostics

Numbers are provisional, in the block `XINI8220`-`XINI8229`.

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI8220` | error | `{path}` cannot trigger a hook: {reason} | "a hook watches data keys by static path" |
| `XINI8221` | warning | hook `{name}` will not run: the host does not grant hooks | "the host enables hooks with `ScriptPolicy.allow().allowHooks()`" |
| `XINI8222` | error | hook `{name}` cannot be called | "a hook runs when a key it watches changes; call a `mut fn` instead" |
| `XINI8223` | error | a hook watches the key `{path}` that it writes | "a hook's writes never trigger hooks; this watch is useless" |

At stabilization they take the next free codes of the write block `XINI2600`-`XINI2699`.

## Versioning

`scripts.hooks` enters at **experimental**, with the lowest language version 1.1, in the release line that builds
it; the example writes `for 0.4`. In a file without the feature, `hook` stays `XINI2105`, reported as `XINI0228`
where recognition applies (the word `hook` at the start of an entry).

## Compatibility

`hook`, `on` and `action` are reserved in 0.1.0, so no loading file uses them as script names. Making `on`
contextual turns an error into a valid name read (`self.on`), which only gives meaning to text that fails today. The
order of a transaction does not change for a configuration without hooks. `INI-1` is untouched: an INI-level file
has no scripts.

## Security

- **Authority.** A hook adds no capability; it needs the write capability and a new, separate grant, and both
  default to off. "Scripts have no ambient authority" holds: a hook cannot run without the file's `allow`, the
  host's write grant and the host's hook grant.
- **Secrets.** A hook that reads a `secret` key is declared `secret` and writes only `secret` targets, as a `mut fn`
  (`XINI2607`).
- **Limits.** One round per transaction, each hook at most once, under the host-call limits; a trap rolls back.
  Without cascades, the work of a transaction is bounded by the number of hooks.
- **Supply chain.** None.

## Conformance

| Group / case | Expectation |
|---|---|
| `script/hooks/trigger.state` | `set("server.port", 9090)` runs the hook; the flag is `true` in the same commit |
| `script/hooks/same-value.state` | setting the same value runs no hook |
| `script/hooks/one-round.state` | a hook writing a key that another hook watches does not run the other hook |
| `script/hooks/rollback.state` | a trap in a hook and a failed check after it roll back the host's write |
| `script/hooks/not-granted.diagnostics` | without `allowHooks()` the file warns `XINI8221` and writes commit without the hook |
| `script/hooks/no-reload.state` | `reload` runs no hook |
| `script/hooks/errors.diagnostics` | a computed key as trigger `XINI8220`; calling a hook `XINI8222`; self-watch `XINI8223` |
| `script/hooks/on-key.results` | with the feature on, `self.on` reads a key named `on` |
| `script/hooks/feature-off.diagnostics` | `hook` without the feature is `XINI0228` |

## Alternatives

- **Do nothing.** Hosts keep writing listeners. Rejected as the end state: the rule lives outside the file.
- **Hooks after the commit**, as listeners. Rejected: a second transaction can fail after the first committed, and
  the configuration is briefly in a state the rule forbids.
- **Cascading hooks with a depth limit**, as database triggers. Rejected: order and termination become hard to read;
  one round covers the configuration cases.
- **Hooks on load or on reload.** Rejected for now: a load must not write, and a reload replaces the state.
- **Hooks that call the host for side effects** (send a message). Rejected: "no ambient authority"; the host
  observes the change through its listeners.

## Prior art

- **PostgreSQL triggers.** Row and statement triggers run before or after a change, inside the transaction, and
  can recurse; recursion is the author's problem ([CREATE TRIGGER][pg-trigger]). XINI takes "inside the
  transaction" and removes recursion.
- **Kotlin observable properties.** `Delegates.observable` runs a handler after an assignment
  ([Delegated properties][kotlin-observable]). XINI's hook is the same idea, declared in the file instead of the code.
- **Java beans.** `PropertyChangeListener` is told after a bound property changed ([PropertyChangeListener][java-pcl]);
  XINI's listeners are of this kind already, and stay.

[pg-trigger]: https://www.postgresql.org/docs/current/sql-createtrigger.html
[kotlin-observable]: https://kotlinlang.org/docs/delegated-properties.html#observable-properties
[java-pcl]: https://docs.oracle.com/en/java/javase/25/docs/api/java.desktop/java/beans/PropertyChangeListener.html

## Open questions

1. **Triggers on reload and on external changes.** With XIP-0028 (file watching), a changed file reloads. Default:
   no hook runs on reload; a later trigger `on reload` could run in the reload's own transaction.
2. **Old and new value in the hook.** Default: none; the hook reads the new value with `self.port`. A parameter
   `on change(self.port) |old|` could follow.
3. **Stage.** Default: experimental, because the transaction order is new. Preview once one release line used it.
4. **`on` contextual or reserved.** Default: contextual, as XIP-0027 recommends.
5. **Code numbers.** Provisional; a number taken when this is built moves to the next free number of the same block.
