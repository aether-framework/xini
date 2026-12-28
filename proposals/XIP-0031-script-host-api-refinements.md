# XIP-0031: Script host API refinements

| Field | Value |
|---|---|
| XIP | 0031 |
| Title | Script host API refinements |
| Project | Kabuki |
| Author | Erik Pförtner |
| Status | Accepted |
| Target | 0.2.0 |
| Language level | none |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

Three decisions of the experimental script host API that 0.1.0 left open are settled: a `mut fn` called through a
transaction's handle inside `edit` joins that transaction; a handle whose function changed its signature fails with
its own code and can be renewed; and `debug(x)` reaches a sink that the host installs, with an output limit that
drops text instead of failing the script. The API is experimental, so the changes are cheap now, before XIP-0034
promotes it.

## Motivation

The script host API lets Java call `fn` and `mut fn` keys of a configuration through `XiniFunction`. Three refusals
of 0.1.0 were chosen as safe defaults and marked for a decision.

**A `mut fn` inside `edit`.** The contract of `XiniFunction` says: "A `mut fn` called inside `XiniConfig#edit` is
refused with `IllegalStateException`". An application that wants to raise a limit and resize a pool in one atomic
step cannot:

```java
XiniFunction resize = config.function("pool.resize");
config.edit(tx -> {
    tx.set("pool.max", 100);
    resize.call(Integer.class, 90);   // IllegalStateException: refused inside edit
});
```

Outside `edit` the call publishes its own change and runs the checks at once, so `resize(90)` fails the check
`self.size <= self.max` before `pool.max` is raised. In Java terms: two `@Transactional` methods that cannot share a
transaction.

**A handle whose function changed.** A handle fixes the parameter and result types when it is made. After a reload
or `replaceScript` that changes the signature, a call "throws as opening it would", which is `XINI5005` with the
message "`pool.twice` is not a function" (`XiniAccessCodes.NOT_A_FUNCTION`). The key is still a function; only its
signature changed. The message misleads, and there is no way to ask a handle whether it is current.

**`debug(x)` goes nowhere.** The prelude's `debug(x)` evaluates its argument, charges a step and shows the value to
nobody (`PreludeRows.debug`, "Compiles a call that evaluates its argument and shows it to nobody"). There is no API to
install a sink. The output limit `XINI3014` ("script output limit exceeded") is declared and mapped from the
framework's output-limit trap, but nothing charges output, so it is never raised. Script authors debug by writing
values into keys.

## Design

### A. Calls that join a transaction

A transaction view hands out handles bound to it. `XiniTransaction` inherits `function(path)` from `XiniSection`;
its contract becomes:

```java
// XiniTransaction
/**
 * Returns a handle that calls a function against this transaction's candidate state.
 *
 * <p>A pure {@code fn} reads the candidate state, the transaction's earlier writes included. A {@code mut fn} writes
 * into the transaction: its writes are visible to later reads of the callback and are published with the edit, or
 * not at all. Checks run once, when the edit commits, over the result of every write of the callback. A call that
 * fails leaves the transaction as it was before the call; the callback may catch the failure and continue. The
 * handle is confined to the callback's thread and lifetime, like the transaction.
 *
 * @param path dotted path relative to this view
 * @return a handle bound to this transaction
 * @throws IllegalStateException if called from another thread or after the callback
 */
@Override
@NotNull
@ApiStatus.Experimental
XiniFunction function(@NotNull String path);
```

```java
config.edit(tx -> {
    tx.set("pool.max", 100);
    int old = tx.function("pool.resize").call(Integer.class, 90);   // joins the edit
});                                                                   // checks run here, once
```

Rules:

- The writer lock is the edit's; the call does not take it again and cannot deadlock against its own edit.
- The call keeps its own budget and deadline. A deadline that expires is `XINI3015`, as outside an edit.
- The host's write grant (`ScriptPolicy.Builder.allowWritesBelow`) applies per call, as today: a call that may not
  write is `XINI5009` before anything runs.
- The change is published with the cause `EDIT`, not `SCRIPT`: one edit, one change, whatever wrote it.
- A handle of the configuration (not of the transaction) called inside an edit stays `IllegalStateException`; its
  message names the remedy: "inside edit, call tx.function(path)".
- A failure of a call through a transaction's handle that escapes the callback is a failure of the transaction:
  `tryEdit` returns it as its result.
- `rollback()` drops the writes of joined calls with the others.
- While a call through a transaction's handle runs, a function of the host can neither change the transaction,
  `rollback()` included, nor call through it: both are `IllegalStateException`, which fails the call with `XINI3018`
  if it escapes. The same holds for a call from inside an evaluation of the configuration on its thread. A call that
  fails therefore leaves the transaction as before it, whatever the host function tried.
- Another thread that waits to change the configuration gives up only when one call runs for a quarter of the script
  deadline, not for the time the edit holds the lock between calls.

### B. Changed signatures

A call through a handle whose function now has other parameter or result types fails with the new code `XINI5013`
instead of `XINI5005`. `XINI5005` keeps its meaning: the key is not a function. Two methods are added:

```java
// XiniFunction
/**
 * Tells whether the function at the path still has the signature of this handle.
 *
 * @return {@code false} when the key is gone, no longer a function, or has another signature
 * @throws IllegalStateException for a handle of a transaction used on another thread or after the callback
 */
@ApiStatus.Experimental
boolean isCurrent();

/**
 * Returns a handle for the function now at the path of this one.
 *
 * @return a new handle with the current signature
 * @throws XiniMissingKeyException if nothing is defined at the path ({@code XINI5000})
 * @throws XiniTypeException if the path defines no function ({@code XINI5005})
 */
@NotNull
@ApiStatus.Experimental
XiniFunction renew();
```

The signature a handle depends on is the parameter types, the result type and whether the function writes or is
secret. Parameter names are not part of it: Java passes arguments by position, so a renamed parameter keeps a handle
current. A handle of a transaction renews into the same transaction. A function is secret when it is declared
`secret` or reads a secret; `XINI5013` writes `secret ` before the signature of a secret one. A handle of a
transaction outside its thread or callback does not answer: `isCurrent()` and `renew()` throw, as `function(path)`
does there, since `false` would claim a change of the signature.

Silent re-binding, which the open question of 0.1.0 offered, is rejected: a call with `(int)` arguments against a
function that now takes `(long, string)` would either fail later with a worse error or, worse, succeed with a
different meaning. A body change without a signature change keeps working, as today: handles re-resolve per call.

### C. The `debug` sink

```java
// ScriptPolicy.Builder (xini-runtime, host package)
/**
 * Installs the receiver of {@code debug(x)} output.
 *
 * <p>The sink receives one line per call, on the thread that evaluates the script. A {@code debug} call in a
 * {@code secret} body delivers {@code ***}. Output beyond {@link ScriptLimits#maxOutput()} per evaluation is
 * dropped, and the sink receives one notice instead. Without a sink, {@code debug} evaluates its
 * argument and writes nothing.
 *
 * @param sink the receiver
 * @return this builder
 */
@NotNull
@Contract("_ -> this")
public Builder debugSink(@NotNull DebugSink sink);
```

```java
/**
 * Receives the output of {@code debug(x)}.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@FunctionalInterface
public interface DebugSink {

    /**
     * Receives one line.
     *
     * @param file the shown name of the file of the call
     * @param line the one-based line of the call
     * @param text the structural text of the value, or {@code ***}, or the notice of dropped output
     */
    void accept(@NotNull String file, int line, @NotNull String text);
}
```

```java
ScriptPolicy policy = ScriptPolicy.allow()
        .debugSink((file, line, text) -> System.err.println(file + ":" + line + ": " + text))
        .build();
```

- **The text** is the text of `Any.to_string` (XIP-0001): what `\{x}` writes for a type with a text form, the structural
  text for every other.
- **The limit.** `ScriptLimits.withMaxOutput(int)` in `xini-runtime`, with the facade shortcut
  `XiniLimits.withMaxScriptOutput(int)` beside the existing `withMaxScriptSteps`; default 65,536 UTF-16 units per
  evaluation, at most 16,777,216. A call charges the UTF-16 units it writes. When the limit is reached, further
  `debug` output of that evaluation is dropped and the sink receives once the notice "output limit of 65536
  characters reached; further debug output is dropped" (`XINI3014`).
- **Determinism.** `debug` never changes a result. A script that loads without a sink loads the same way with one,
  and the memo of a computed value does not depend on its output. This is why the limit drops instead of trapping.
- **Exceptions of the sink** propagate to the thread's uncaught-exception handler after the evaluation, as listener
  exceptions do; the evaluation itself is not affected.
- **Threads.** The sink may be called from the evaluation pool; it must be thread-safe.

`XINI3014` changes from an error that nothing raised to the notice above. Its code keeps its condition, "script
output limit"; its severity becomes `INFO`.

### Facade rule

`DebugSink` and `ScriptPolicy` live in `de.splatgames.aether.xini.runtime.host` of `xini-runtime`, which the facade
already exposes through `XiniLoader.Builder.scripts(ScriptPolicy)`. Neither names an Aether Nodes type.
`ScriptLimits.withMaxOutput` and `XiniLimits.withMaxScriptOutput` take an `int`.

### Command line

None. The command line denies scripts.

### Language server

None. Hover on `debug` shows its declaration from the prelude (XIP-0001), with the note that the host decides where the
text goes.

### Diagnostics

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI5013` | error | the signature of `{path}` changed since the handle was made: {old} is now {new} | "get a current handle with `renew()` or `function(path)`" |
| `XINI3014` (changed) | info | output limit of {limit} characters reached; further debug output is dropped | "raise it with `XiniLimits.withMaxScriptOutput`" |

`XINI5013` is declared in `XiniAccessCodes` of the facade, after `XINI5011`.

## Versioning

No file can see the change. The API is experimental in 0.1.0 and changes under its rules; XIP-0034 decides whether
it is promoted in 0.2.0 with these changes in place.

## Compatibility

- **Files.** None change meaning. `debug` without a sink behaves exactly as today.
- **API.** `XiniTransaction.function` changes its contract from "refuse a `mut fn`" to "join". A program that called
  a `mut fn` through a transaction's handle got `IllegalStateException`; it now gets the call. A program that catches
  `XiniTypeException` for `XINI5005` after a signature change now catches the same exception type with `XINI5013`.
  New methods on `XiniFunction` (`@ApiStatus.NonExtendable`) and on the final builder and limits classes break no
  implementer. Every changed element is `@ApiStatus.Experimental`, so japicmp does not check it.
- **Diagnostics.** `XINI3014` was never raised; its severity change affects no output. `INI-1` is untouched: an
  INI-level file has no scripts.

## Security

- **Authority.** A joined `mut fn` writes only what the host's write grant allows, checked per call before anything
  runs. `debug` reads nothing the script could not already read, and the script cannot read the sink back: it gains
  no channel to the host or another script.
- **Secrets.** `debug` in a `secret` body writes `***`, as the script chapter already requires; the sink never sees a
  secret value. `XINI5013` names types, never values.
- **Limits.** Output is bounded per evaluation. A joined call keeps its own step budget, depth and deadline.
- **Supply chain.** None.

## Conformance

| Test or case | Expectation |
|---|---|
| `ScriptHostEditTest.joinsTransaction` | `tx.set("pool.max", 100)` then `tx.function("pool.resize").call(90)` publishes one change with cause `EDIT` |
| `ScriptHostEditTest.checksAtCommit` | a joined call that breaks a check fails the edit with `XINI4010`, as every edit whose result breaks a check does; nothing published |
| `ScriptHostEditTest.failedCallKeepsTransaction` | a trapping call inside the callback leaves earlier writes, and the callback can continue |
| `ScriptHostEditTest.outerHandleRefused` | a configuration handle inside `edit` is `IllegalStateException` naming `tx.function` |
| `ScriptHostHandleTest.signatureChanged` | after `replaceScript` with other parameter types, `call` is `XINI5013`, `isCurrent()` is false, `renew()` works |
| `ScriptHostHandleTest.bodyChanged` | a changed body keeps the handle current |
| `script/host/debug-sink` (API runner) | each `debug(x)` reaches the sink with file and line; a `secret` body writes `***`; past the limit the notice `XINI3014` arrives once; the value of every key is the same with and without a sink |

## Alternatives

- **Do nothing.** The three refusals stay. Rejected: the API is experimental exactly so that these can be settled
  before promotion.
- **Join implicitly** (a configuration handle called inside `edit` joins the edit of the current thread). Magic that
  depends on the calling thread; the transaction view is confined to the callback anyway, so the explicit form costs
  nothing. Rejected.
- **Silent re-binding.** Rejected above.
- **`debug` traps at the limit.** A script would load with no sink and fail with one. Rejected for dropping.
- **A sink on the loader instead of the policy.** The policy already carries everything the scripts may reach; a
  second place would split it. Rejected.

## Prior art

- **JDBC and Jakarta transactions** let calls join the transaction of the connection they are made on, explicitly
  through that connection. XINI takes the explicit binding to the transaction view. [JTA][jta]
- **GraalVM polyglot** routes a guest language's output to streams the host installs on the `Context`. XINI takes
  the host-installed sink and adds a limit. [Context.Builder.out][graal]
- **Rust `dbg!`** prints file, line and value to standard error and returns the value. XINI takes file, line and
  structural text. [dbg][rust]

[jta]: https://jakarta.ee/specifications/transactions/2.0/jakarta-transactions-spec-2.0
[graal]: https://www.graalvm.org/sdk/javadoc/org/graalvm/polyglot/Context.Builder.html#out(java.io.OutputStream)
[rust]: https://doc.rust-lang.org/std/macro.dbg.html

## Open questions

None. The questions of the draft are settled:

- **Checks per joined call.** Once at commit. Running them per call would refuse an intermediate state the callback is
  about to repair, which is the problem this solves.
- **Cause of a joined write.** `EDIT`. A listener that must know that a script wrote reads the changed paths.
- **Default output limit.** 65,536 UTF-16 units per evaluation.
- **`debug` at load.** Load-time evaluations (constants, checks) reach the sink like any other. A host that does not
  want load output installs the sink after the first load with `toBuilder()`.
- **Code number.** `XINI5013`.
