# XIP-0028: Hot reload: file watching

| Field | Value |
|---|---|
| XIP | 0028 |
| Title | Hot reload: file watching |
| Project | Kabuki |
| Author | Erik Pförtner |
| Status | Draft |
| Target | 0.3.0 |
| Language level | none |
| Created | 2026-12-17 |
| Issues | none yet |

## Summary

A live configuration can watch its files and reload itself when one of them changes on disk, keeping the last good
state when the new files do not load. The application opts in with `XiniConfig.watch()`, gets a `XiniWatch` handle
to stop it and a callback for failed reloads, and listeners see the change with the cause `EXTERNAL`. Nothing
changes for an application that does not call `watch()`: XINI still starts no thread of its own.

## Motivation

XINI 0.1.0 starts no thread (`NoWatcherThreadTest`), and `XiniConfig.isStale()` says so in its contract: "No thread
watches the files. An application that wants to react to changes asks when it suits it and reloads." Every server
that wants hot reload writes the same loop:

```java
XiniConfig config = Xini.loader().load(Path.of("config/app.xini"));
ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor();
timer.scheduleWithFixedDelay(() -> {
    if (config.isStale()) {
        XiniReloadResult result = config.tryReload(ReloadOptions.defaults().keepPending().keepVolatile());
        if (result.hasErrors()) {
            log(result.render());                  // keep the old state, tell the operator
        }
    }
}, 2, 2, TimeUnit.SECONDS);
```

The loop works, but each application decides again how often to poll, which options to pass, how to report a broken
file only once, and how to stop. Polling every two seconds hashes every file of the load graph every two seconds:
`isStale()` compares content, not times. The JDK's `WatchService` would tell the application when to look, but its
use is subtle: it watches directories, not files; it misses events under load (`OVERFLOW`); it does not exist on
every file system; and a Kubernetes ConfigMap is updated by swapping a symbolic link, which shows up as an event on
the link's directory, not on the file.

All parts a watcher needs already exist in 0.1.0 and were built for it:

| Part | 0.1.0 |
|---|---|
| detect | `isStale()` compares the content of every file of the graph with the disk, and follows symbolic links |
| apply | `tryReload(ReloadOptions)` is all-or-nothing and keeps the last good state on failure (`XINI4060`) |
| own writes | a save records the fingerprint of the bytes it wrote, so `isStale()` is false after it |
| report | `XiniChange.Cause.EXTERNAL` exists and is documented "Reserved for a change made outside this process" |
| watch set | `XiniSnapshot.files()` lists the files of the current state |
| threading | the listener executor and the serial delivery of notifications |

The names `XiniConfig.watch()`, `XiniWatch` and `onReloadFailure` were kept free for this proposal.

## Design

### Overview

`watch()` starts one daemon thread for the configuration. It registers the parent directory of every file in
`snapshot().files()` with a `WatchService`, waits for events, waits a short quiet period, asks `isStale()`, and if
the answer is yes calls `tryReload` with the watch's options. A successful reload publishes one change with the cause
`EXTERNAL`. A failed one leaves the configuration as it was and calls the failure listeners. After every reload the
watch set is computed again, because includes may have changed. Where a directory cannot be registered the watch
polls `isStale()` instead.

### Java API

In the facade package `de.splatgames.aether.xini`. No type names an Aether Nodes type.

```java
// XiniConfig
/**
 * Starts watching the files of this configuration with the default options.
 *
 * @return the running watch
 * @throws IllegalStateException if a watch of this configuration is running, or inside an edit callback
 * @see #watch(WatchOptions)
 */
@NotNull
@CheckReturnValue
XiniWatch watch();

/**
 * Starts watching the files of this configuration.
 *
 * <p>The watch runs on one daemon thread of its own and reloads with {@link WatchOptions#reload()} when the content
 * of a file of the current state changes. A successful reload is published with
 * {@link de.splatgames.aether.xini.event.XiniChange.Cause#EXTERNAL}; a failed one keeps the current state and is
 * passed to the failure listeners of the watch. Class-path resources and memory files are not watched. At most one
 * watch runs per configuration; a snapshot cannot be watched.
 *
 * @param options how to detect and reload
 * @return the running watch
 * @throws NullPointerException if {@code options} is {@code null}
 * @throws IllegalStateException if a watch of this configuration is running, or inside an edit callback
 */
@NotNull
@CheckReturnValue
XiniWatch watch(@NotNull WatchOptions options);
```

```java
/**
 * A running watch of the files of one configuration.
 *
 * <p>Closing it stops the thread; a reload that is running completes first. Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.3.0
 */
@ApiStatus.NonExtendable
public interface XiniWatch extends AutoCloseable {

    /**
     * Registers a listener for reloads that failed.
     *
     * <p>The listener runs on the listener executor of the configuration, in the order of the failures. A failure is
     * reported once per content of the files: the same broken files are not reported again until they change.
     *
     * @param listener receives the result of the failed reload
     * @return a subscription that ends the registration
     * @throws NullPointerException if {@code listener} is {@code null}
     */
    @NotNull
    XiniSubscription onReloadFailure(@NotNull Consumer<XiniReloadResult> listener);

    /**
     * Tells whether the watch uses the file system's events or polls.
     *
     * @return {@code true} while at least one directory is polled
     */
    boolean isPolling();

    /**
     * Tells whether the watch still runs.
     *
     * @return {@code false} after {@link #close()}
     */
    boolean isRunning();

    /**
     * Stops the watch. A second call does nothing.
     */
    @Override
    @NonBlocking
    void close();
}
```

```java
/**
 * Chooses how a watch detects and reloads; immutable.
 *
 * @author Erik Pförtner
 * @since 0.3.0
 */
public final class WatchOptions {

    /**
     * Returns the defaults: reload keeping pending and volatile changes, a quiet period of 200 ms, and polling every
     * 2 s where events are not available.
     *
     * @return the default options
     */
    @NotNull
    public static WatchOptions defaults();

    /** @return a copy that reloads with the given options */
    @NotNull
    public WatchOptions withReload(@NotNull ReloadOptions reload);

    /** @return a copy with the given quiet period, from 0 to 10 s */
    @NotNull
    public WatchOptions withQuietPeriod(@NotNull Duration quietPeriod);

    /** @return a copy with the given poll interval, from 100 ms to 1 h */
    @NotNull
    public WatchOptions withPollInterval(@NotNull Duration interval);

    /** @return a copy that never uses file-system events and always polls */
    @NotNull
    public WatchOptions pollingOnly();

    /** @return a copy whose thread comes from the given factory instead of a daemon thread of XINI */
    @NotNull
    public WatchOptions withThreadFactory(@NotNull ThreadFactory factory);
}
```

The short JavaDoc above stands for the full form of the conventions. `ReloadOptions` gains a package-private reader
for its selection; no public signature changes. `XiniChange.Cause.EXTERNAL` keeps its name; its JavaDoc becomes "The
files were changed on disk and a watch read them again."

### Behaviour

- **Detection.** File-system events are hints. Every decision is made by `isStale()`, which compares content. An
  `OVERFLOW` event, a modified directory and a created or deleted entry all lead to the same check.
- **Quiet period.** After the first event the watch waits until no event arrived for the quiet period, so an editor
  that writes a file in three steps causes one reload. The wait is bounded at ten quiet periods; then it checks.
- **Reload.** `tryReload(options.reload())` runs on the watch thread and takes the writer lock as any reload does.
  An `edit` on another thread waits for it, and the reload waits for an `edit` that runs.
- **Success.** One notification with the cause `EXTERNAL`, the changed paths and both states, delivered like every
  change. A reload that changes no key publishes nothing, as today.
- **Failure.** The state stays; `XINI4060` is in the result, as for `tryReload`. The failure listeners receive the
  result. The watch remembers the fingerprints of the failed files and does not report them again until they
  change; it does keep watching.
- **Files that keep changing.** `XINI4063` of `tryReload` already ends a reload whose files change while they are
  checked. The watch treats it as a failure and tries again after the next quiet period.
- **The watch set.** The parent directories of every file of `snapshot().files()` that lies on a file system, after
  symbolic links are resolved, plus the directories of the links themselves. A link swap such as a Kubernetes
  ConfigMap update is an event in the link's directory and leads to the `isStale()` check. After every successful
  reload the set is recomputed: a new include is watched, a removed one is not.
- **Polling fallback.** A directory that `WatchService` cannot register (the file system has none, or registration
  fails) is polled: every poll interval the watch calls `isStale()`. `isPolling()` turns true, and the first failure
  to register is reported once as `XINI4064` to the failure listeners in a result without errors.
- **Own saves.** A save records the fingerprint it wrote; `isStale()` is then false and no reload happens.
- **Stopping.** `close()` sets a flag and closes the `WatchService`; the thread ends after a running reload. A
  configuration that nobody references any more stays reachable from its watch thread until the watch is closed:
  the application closes the watch, as it closes any resource it started.
- **Threads.** One thread per watch, named `xini-watch-<n>`, a daemon, unless a thread factory is given. No thread
  exists before `watch()` is called; `NoWatcherThreadTest` keeps its assertion for every configuration that is not
  watched.

### Where it lives

Detection is an internal class of `xini-store` (`store.internal`), using `java.nio.file.WatchService` and
`XiniFileStore`'s fingerprints. The handle, the options and the thread are in the facade. The JDK is the only
dependency.

### Command line

None in this proposal. `xini check --watch` (check again on every change) is a natural follow-up; open question 4.

### Language server

None. Editors watch the files of a workspace themselves and tell the server through the protocol.

### Diagnostics

The numbers are provisional.

| Code | Severity | Message | Help |
|---|---|---|---|
| `XINI4064` | info | `{directory}` cannot be watched; its files are checked every {interval} | "the file system offers no change events; `WatchOptions.withPollInterval` sets the interval" |

`XINI4064` is declared in `XiniReloadCodes` of the facade, after `XINI4063`.

## Versioning

No file can see the change: language level none. The API is new in 0.3.0 and enters as `@ApiStatus.Experimental`
under the rules of XIP-0003 and XIP-0034; it becomes stable when the owner promotes it.

## Compatibility

- **Files.** None change meaning.
- **API.** Two new methods on `XiniConfig`, which is `@ApiStatus.NonExtendable`, so adding them breaks no
  implementer, and two new types. No existing signature changes.
  `XiniChange.Cause.EXTERNAL` is now produced; its documentation in 0.1.0 already says that constants may be added
  and that a `switch` keeps a `default` branch, and this constant was there from the start.
- **Behaviour.** An application that never calls `watch()` sees no thread and no change. `INI-1` is untouched: a
  watched INI-level file is reloaded by the same rules as any other.

## Security

- **Authority.** The watch reads the files that the load already read, through the same resolver and root rules. It
  opens no new path: a new include is only watched after a reload that the loader's rules allowed.
- **Secrets.** Failure results are rendered with the masking of every reload diagnostic. `XINI4064` names a
  directory, never a value.
- **Limits.** One thread per watch. The number of watched directories is at most the number of files of the load,
  itself bounded by `XiniLimits.withMaxFiles`. A file that changes without pause leads to at most one reload per
  quiet period, and each reload carries the limits of a load.
- **Symbolic links.** A link that now leads elsewhere makes `isStale()` true, as today; the reload applies the root
  rules to the new target, so a link swapped to a file outside the allowed roots fails the reload and keeps the old
  state.
- **Supply chain.** None: JDK only.

## Conformance

The change has no language behaviour, so it adds no case to `xini-conformance`. The facade's tests specify it, every
wait bounded:

| Test | Expectation |
|---|---|
| `XiniWatchTest.reloadsOnChange` | a changed key arrives in a listener with cause `EXTERNAL` within the bound |
| `XiniWatchTest.keepsStateOnBrokenFile` | a broken file keeps the state, calls the failure listener once, and a fix reloads |
| `XiniWatchTest.ownSaveIsNotAReload` | `save()` causes no reload |
| `XiniWatchTest.newIncludeIsWatched` | after a reload that adds an include, a change of the include reloads |
| `XiniWatchTest.linkSwap` | replacing a symbolic link's target in one rename reloads |
| `XiniWatchTest.pollingOnly` | with `pollingOnly()` a change is seen after the poll interval |
| `XiniWatchTest.keepsPendingAndVolatile` | defaults keep unsaved and volatile changes; a dropped one is `XINI4062` |
| `XiniWatchTest.closeStopsThread` | after `close()` the thread ends and no further reload happens |
| `NoWatcherThreadTest` | unchanged: no thread without `watch()` |

## Alternatives

- **Do nothing.** Each application keeps writing the loop above. Rejected: the parts exist, and a shared watcher
  handles the cases applications get wrong (link swaps, overflow, own saves).
- **Watch from the loader** (`Xini.loader().watch(true)`). It starts a thread at load time, before the application
  has registered its listeners. Rejected for an explicit call on the configuration.
- **A shared watch thread for all configurations.** Saves threads, but couples unrelated configurations and their
  failures. Rejected; a thread factory lets the application pool them.
- **Reload with `ReloadOptions.defaults()`.** A reload the application did not ask for would drop its unsaved and
  volatile changes silently. Rejected for defaults that keep both.
- **Cause `RELOAD`.** A listener could not tell an explicit reload from one the disk caused. Rejected; `EXTERNAL` was
  reserved for this.

## Prior art

- **Java `WatchService`** reports directory events and can overflow; it is the basis here, and its limits are why
  `isStale()` decides. [WatchService][jdk]
- **Apache Commons Configuration** separates a reloading detector from a trigger that polls. XINI takes the
  separation (events as trigger, content as detector) and avoids reloading on time stamps. [Reloading][commons]
- **Kubernetes** updates mounted ConfigMaps by an atomic symbolic-link swap; watchers that watch the file miss it.
  XINI watches the link's directory. [ConfigMap updates][k8s]
- **Spring Cloud `@RefreshScope`** rebuilds beans after a refresh event but leaves detection to the application.
  XINI takes the event-to-listener model and adds detection. [Refresh scope][spring]

[jdk]: https://docs.oracle.com/en/java/javase/25/docs/api/java.base/java/nio/file/WatchService.html
[commons]: https://commons.apache.org/proper/commons-configuration/userguide/howto_reloading.html
[k8s]: https://kubernetes.io/docs/concepts/configuration/configmap/#mounted-configmaps-are-updated-automatically
[spring]: https://docs.spring.io/spring-cloud-commons/reference/spring-cloud-commons/application-context-services.html#refresh-scope

## Open questions

1. **Default quiet period.** Default: 200 ms. Editors that save through a temporary file need about 50 ms; a slower
   deployment tool may need more, and `withQuietPeriod` sets it.
2. **Watching class-path resources.** Default: never. A resource in a jar does not change while the JVM runs; one in
   an exploded directory could, but the resolver does not say where it lives.
3. **Weak reference to the configuration.** Default: strong; the watch ends only by `close()`. A weak reference
   would end a forgotten watch but makes the lifetime depend on the garbage collector.
4. **`xini check --watch`.** Default: not part of this proposal.
5. **Hooks.** XIP-0022 may let a script react to a change. Default: a watch-triggered reload is an `EXTERNAL` change
   like any other, and XIP-0022 decides whether hooks see it.
6. **Code number.** Default: `XINI4064`; a number taken when this is built moves to the next free one of the reload
   range.
