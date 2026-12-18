/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.aether.xini.isolation.wire;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.json.codec.JsonDecodeException;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.SequencedMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Carries one bounded execution request to an isolated worker.
 *
 * <p>Values are encoded before transport, files retain their host resource identities, overlay entries are kept in
 * ascending path order and live changes in the order they were made. The caller's cancellation token is intentionally
 * absent: the process framework transports its cancellation signal independently and the worker supplies that token
 * when rebuilding the request.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. All incoming collections are copied.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniWire#REQUEST
 */
@ApiStatus.Experimental
public final class WorkerRequest {

    /**
     * Greatest number of transported call arguments.
     */
    static final int MAX_ARGUMENTS = 65_536;

    /**
     * Requested operation.
     */
    @NotNull
    private final ExecutionRequest.Kind kind;

    /**
     * Distinct target paths in caller order.
     */
    @NotNull
    private final List<XiniPath> targets;

    /**
     * Encoded revealed call arguments.
     */
    @NotNull
    private final List<WireValue> arguments;

    /**
     * Finite script limits.
     */
    @NotNull
    private final ScriptLimits limits;

    /**
     * Encoded replacement overlay in ascending path order.
     */
    @NotNull
    private final SequencedMap<XiniPath, WireValue> overlay;

    /**
     * Source metadata in load order.
     */
    @NotNull
    private final List<WireFile> files;

    /**
     * Loader settings of the host's state image, in name order.
     */
    @NotNull
    private final SequencedMap<String, String> settings;

    /**
     * Encoded live values of the host's state, in the order they were made.
     */
    @NotNull
    private final SequencedMap<XiniPath, WireValue> changes;

    /**
     * Keys the host's state removed by live changes, in path order.
     */
    @NotNull
    private final List<XiniPath> removed;

    /**
     * Stores complete validated wire state.
     *
     * @param kind requested operation
     * @param targets distinct non-root targets
     * @param arguments revealed call arguments, present only for a call
     * @param limits finite script limits
     * @param overlay replacement values in ascending order
     * @param files unique source metadata
     * @param settings loader settings of the host's state image
     * @param changes live values of the host's state, in the order they were made
     * @param removed keys the host's state removed, distinct and in path order
     * @throws NullPointerException if an argument or collection element is {@code null}
     * @throws IllegalArgumentException if a collection exceeds its bound or violates request invariants
     */
    WorkerRequest(@NotNull final ExecutionRequest.Kind kind, @NotNull final List<XiniPath> targets,
                  @NotNull final List<WireValue> arguments, @NotNull final ScriptLimits limits,
                  @NotNull final SequencedMap<XiniPath, WireValue> overlay,
                  @NotNull final List<WireFile> files, @NotNull final Map<String, String> settings,
                  @NotNull final SequencedMap<XiniPath, WireValue> changes,
                  @NotNull final List<XiniPath> removed) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.targets = copyTargets(targets);
        this.arguments = copyArguments(arguments);
        this.limits = Objects.requireNonNull(limits, "limits");
        this.overlay = copyOverlay(overlay);
        this.files = copyFiles(files);
        this.settings = copySettings(settings);
        this.changes = copyChanges(changes);
        this.removed = copyRemoved(removed);
        if (!Collections.disjoint(this.changes.keySet(), this.removed)) {
            throw new IllegalArgumentException("a key is changed and removed at once");
        }
        if (this.kind == ExecutionRequest.Kind.CALL) {
            if (this.targets.size() != 1) {
                throw new IllegalArgumentException("CALL must contain exactly one target");
            }
        } else {
            if (this.targets.isEmpty()) {
                throw new IllegalArgumentException("EVALUATE and CHECK must contain at least one target");
            }
            if (!this.arguments.isEmpty()) {
                throw new IllegalArgumentException("arguments are permitted only for CALL");
            }
        }
    }

    /**
     * Encodes one runtime request and source list.
     *
     * <p>A runtime request may contain a script value in its overlay, but no script value has a wire representation.
     * Callers must evaluate or replace that value before requesting isolation.
     *
     * @param request validated runtime request
     * @param files unique source metadata in load order
     * @param catalog quantity declarations of the same load
     * @return immutable transport request
     * @throws NullPointerException if an argument or collection element is {@code null}
     * @throws IllegalArgumentException if a file key or resource is duplicated, a collection exceeds its bound, or a
     *         value cannot cross the isolation boundary
     */
    @NotNull
    @Contract(value = "null, _, _ -> fail; _, null, _ -> fail; _, _, null -> fail; _, _, _ -> new", pure = true)
    public static WorkerRequest of(@NotNull final ExecutionRequest request, @NotNull final List<WireFile> files,
                                   @NotNull final QuantityCatalog catalog) {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(files, "files");
        Objects.requireNonNull(catalog, "catalog");
        final List<WireValue> arguments = new ArrayList<>(request.arguments().size());
        for (final XiniValue argument : request.arguments()) {
            // an absent optional argument crosses as null
            arguments.add(argument == null ? null : WireValue.encode(argument, catalog));
        }
        final TreeMap<XiniPath, WireValue> overlay = new TreeMap<>();
        for (final Map.Entry<XiniPath, XiniValue> entry : request.overlay().entrySet()) {
            overlay.put(entry.getKey(), WireValue.encode(entry.getValue(), catalog));
        }
        return new WorkerRequest(request.kind(), request.targets(), arguments, request.limits(), overlay, files,
                Map.of(), new LinkedHashMap<>(), List.of());
    }

    /**
     * Returns a copy that carries the loader settings of the host's state image.
     *
     * <p>The worker applies them to its load and checks that its own image names the same settings.
     *
     * @param settings settings by name, as {@link de.splatgames.aether.xini.runtime.eval.StateImage#settings()} holds
     *                 them
     * @return new request with the settings, replacing earlier ones
     * @throws NullPointerException if {@code settings}, a name or a value is {@code null}
     * @throws IllegalArgumentException if there are more than {@link XiniWire#MAX_SETTINGS} settings or a name or a
     *         value is longer than {@link XiniWire#MAX_LEXEME_CHARS} characters
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public WorkerRequest withSettings(@NotNull final Map<String, String> settings) {
        return new WorkerRequest(this.kind, this.targets, this.arguments, this.limits, this.overlay, this.files,
                Objects.requireNonNull(settings, "settings"), this.changes, this.removed);
    }

    /**
     * Returns a copy that carries the live values of the host's state.
     *
     * <p>The worker makes them part of the state it loads, so that getters, listings and scripts see one state. The
     * overlay of a request is something else: the writes of a script that still runs.
     *
     * @param changes live values by absolute key in the order they were made, secret ones wrapped, as
     *                {@link de.splatgames.aether.xini.runtime.eval.StateImage#changes()} holds them
     * @param catalog quantity declarations of the same load
     * @return new request with the changes, replacing earlier ones
     * @throws NullPointerException if an argument, a key or a value is {@code null}
     * @throws IllegalArgumentException if there are more than {@link ExecutionRequest#MAX_TARGETS} changes, a key is
     *         the root or removed as well, or a value cannot cross the isolation boundary
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public WorkerRequest withChanges(@NotNull final Map<XiniPath, XiniValue> changes,
                                     @NotNull final QuantityCatalog catalog) {
        Objects.requireNonNull(changes, "changes");
        Objects.requireNonNull(catalog, "catalog");
        final SequencedMap<XiniPath, WireValue> encoded = new LinkedHashMap<>();
        for (final Map.Entry<XiniPath, XiniValue> entry : changes.entrySet()) {
            encoded.put(entry.getKey(), WireValue.encode(entry.getValue(), catalog));
        }
        return new WorkerRequest(this.kind, this.targets, this.arguments, this.limits, this.overlay, this.files,
                this.settings, encoded, this.removed);
    }

    /**
     * Returns the encoded live values of the host's state.
     *
     * @return immutable values by key in the order they were made; empty when none was changed
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable SequencedMap<XiniPath, WireValue> changes() {
        return this.changes;
    }

    /**
     * Resolves the live values of the host's state.
     *
     * @param catalog quantity declarations reconstructed for this load
     * @param cancellation worker-side cancellation token
     * @return the values in the order they were made, secret ones wrapped
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws JsonDecodeException if a value cannot resolve
     */
    @NotNull
    public @Unmodifiable SequencedMap<XiniPath, XiniValue> resolveChanges(@NotNull final QuantityCatalog catalog,
                                                                          @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(catalog, "catalog");
        Objects.requireNonNull(cancellation, "cancellation");
        return Collections.unmodifiableSequencedMap(resolve(this.changes, "changes", catalog, cancellation));
    }

    /**
     * Copies and bounds live values, keeping their order.
     *
     * @param values candidate values by key
     * @return immutable copy in the same order
     * @throws NullPointerException if the map, a key or a value is {@code null}
     * @throws IllegalArgumentException if the bound is exceeded or a key is the root
     */
    @NotNull
    private static SequencedMap<XiniPath, WireValue> copyChanges(
            @NotNull final SequencedMap<XiniPath, WireValue> values) {
        Objects.requireNonNull(values, "changes");
        if (values.size() > ExecutionRequest.MAX_TARGETS) {
            throw new IllegalArgumentException("changes exceed the execution-request limit");
        }
        final SequencedMap<XiniPath, WireValue> copied = new LinkedHashMap<>();
        for (final Map.Entry<XiniPath, WireValue> entry : values.entrySet()) {
            if (Objects.requireNonNull(entry.getKey(), "changed key").isRoot()) {
                throw new IllegalArgumentException("a change must not name the root path");
            }
            copied.put(entry.getKey(), Objects.requireNonNull(entry.getValue(), "changed value"));
        }
        return Collections.unmodifiableSequencedMap(copied);
    }

    /**
     * Resolves encoded values by key.
     *
     * @param values encoded values
     * @param member wire member the values come from, for the location of a failure
     * @param catalog quantity declarations reconstructed for this load
     * @param cancellation worker-side cancellation token
     * @return the values in the same order
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws JsonDecodeException if a value cannot resolve
     */
    @NotNull
    private static SequencedMap<XiniPath, XiniValue> resolve(@NotNull final SequencedMap<XiniPath, WireValue> values,
                                                             @NotNull final String member,
                                                             @NotNull final QuantityCatalog catalog,
                                                             @NotNull final Cancellation cancellation) {
        final SequencedMap<XiniPath, XiniValue> resolved = new LinkedHashMap<>();
        int index = 0;
        for (final Map.Entry<XiniPath, WireValue> entry : values.entrySet()) {
            cancellation.checkCancelled();
            try {
                resolved.put(entry.getKey(), entry.getValue().resolve(catalog, cancellation));
            } catch (final JsonDecodeException failure) {
                throw failure.within("1").within(Integer.toString(index)).within(member);
            }
            index++;
        }
        return resolved;
    }

    /**
     * Returns a copy that carries the keys the host's state removed by live changes.
     *
     * <p>The worker removes them from its own load before it answers, so that a script reads them as absent.
     *
     * @param removed removed keys, in any order; a repeated key counts once
     * @return new request with the removals, replacing earlier ones
     * @throws NullPointerException if {@code removed} or an element is {@code null}
     * @throws IllegalArgumentException if there are more than {@link ExecutionRequest#MAX_TARGETS} keys, a key is the
     *         root or a key is changed as well
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public WorkerRequest withRemoved(@NotNull final Collection<XiniPath> removed) {
        Objects.requireNonNull(removed, "removed");
        return new WorkerRequest(this.kind, this.targets, this.arguments, this.limits, this.overlay, this.files,
                this.settings, this.changes, new ArrayList<>(new TreeSet<>(removed)));
    }

    /**
     * Returns the keys the host's state removed by live changes.
     *
     * @return immutable keys in path order; empty when none was removed
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<XiniPath> removed() {
        return this.removed;
    }

    /**
     * Copies and bounds removed keys.
     *
     * @param values candidate keys
     * @return immutable copy in path order
     * @throws NullPointerException if a key is {@code null}
     * @throws IllegalArgumentException if a bound is exceeded, a key is the root or a key repeats
     */
    @NotNull
    private static List<XiniPath> copyRemoved(@NotNull final List<XiniPath> values) {
        Objects.requireNonNull(values, "removed");
        if (values.size() > ExecutionRequest.MAX_TARGETS) {
            throw new IllegalArgumentException("removals exceed the execution-request limit");
        }
        final TreeSet<XiniPath> sorted = new TreeSet<>();
        for (final XiniPath path : values) {
            if (Objects.requireNonNull(path, "removed key").isRoot() || !sorted.add(path)) {
                throw new IllegalArgumentException("removals must be distinct, non-root keys");
            }
        }
        return List.copyOf(sorted);
    }

    /**
     * Returns the loader settings of the host's state image.
     *
     * @return immutable settings in name order; empty when the host sent none
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable SequencedMap<String, String> settings() {
        return this.settings;
    }

    /**
     * Copies and bounds loader settings.
     *
     * @param settings settings by name
     * @return immutable copy in name order
     * @throws NullPointerException if a name or a value is {@code null}
     * @throws IllegalArgumentException if a bound is exceeded
     */
    @NotNull
    private static SequencedMap<String, String> copySettings(@NotNull final Map<String, String> settings) {
        if (settings.size() > XiniWire.MAX_SETTINGS) {
            throw new IllegalArgumentException("too many settings");
        }
        final TreeMap<String, String> copy = new TreeMap<>();
        for (final Map.Entry<String, String> entry : settings.entrySet()) {
            final String name = Objects.requireNonNull(entry.getKey(), "settings key");
            final String value = Objects.requireNonNull(entry.getValue(), "settings value");
            if (name.length() > XiniWire.MAX_LEXEME_CHARS || value.length() > XiniWire.MAX_LEXEME_CHARS) {
                throw new IllegalArgumentException("a setting is too long");
            }
            copy.put(name, value);
        }
        return Collections.unmodifiableSequencedMap(copy);
    }

    /**
     * Returns the requested operation.
     *
     * @return operation kind
     */
    @NotNull
    @Contract(pure = true)
    public ExecutionRequest.Kind kind() {
        return this.kind;
    }

    /**
     * Returns distinct targets in caller order.
     *
     * @return immutable target list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<XiniPath> targets() {
        return this.targets;
    }

    /**
     * Returns encoded revealed call arguments.
     *
     * @return immutable argument list, empty for evaluation and checks; {@code null} is an absent optional value
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<WireValue> arguments() {
        return this.arguments;
    }

    /**
     * Returns finite per-target script limits.
     *
     * @return immutable limit set
     */
    @NotNull
    @Contract(pure = true)
    public ScriptLimits limits() {
        return this.limits;
    }

    /**
     * Returns encoded overlay values in ascending path order.
     *
     * @return immutable sequenced map
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable SequencedMap<XiniPath, WireValue> overlay() {
        return this.overlay;
    }

    /**
     * Returns source metadata in load order.
     *
     * @return immutable source list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<WireFile> files() {
        return this.files;
    }

    /**
     * Resolves transported values and supplies the worker's cancellation token.
     *
     * @param catalog quantity declarations reconstructed for this load
     * @param cancellation worker-side cancellation token
     * @return validated runtime request
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     * @throws JsonDecodeException if a value cannot resolve or the resolved state violates runtime request invariants
     */
    @NotNull
    public ExecutionRequest toExecutionRequest(@NotNull final QuantityCatalog catalog,
                                               @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(catalog, "catalog");
        Objects.requireNonNull(cancellation, "cancellation");
        final List<XiniValue> resolvedArguments = new ArrayList<>(this.arguments.size());
        for (int index = 0; index < this.arguments.size(); index++) {
            cancellation.checkCancelled();
            try {
                final WireValue argument = this.arguments.get(index);
                resolvedArguments.add(argument == null ? null : argument.resolve(catalog, cancellation));
            } catch (final JsonDecodeException failure) {
                throw failure.within(Integer.toString(index)).within("arguments");
            }
        }
        final Map<XiniPath, XiniValue> resolvedOverlay = resolve(this.overlay, "overlay", catalog, cancellation);
        try {
            final ExecutionRequest base = switch (this.kind) {
                case EVALUATE -> ExecutionRequest.evaluate(this.targets);
                case CHECK -> ExecutionRequest.check(this.targets);
                case CALL -> ExecutionRequest.call(this.targets.getFirst(), resolvedArguments);
            };
            return base.withLimits(this.limits).withOverlay(resolvedOverlay).withCancellation(cancellation);
        } catch (final IllegalArgumentException failure) {
            throw new JsonDecodeException("the request does not form a valid execution request");
        }
    }

    /**
     * Copies and validates target paths.
     *
     * @param values candidate targets
     * @return immutable validated copy
     * @throws NullPointerException if the list or an element is {@code null}
     * @throws IllegalArgumentException if the list is too large, contains the root or a duplicate
     */
    @NotNull
    private static List<XiniPath> copyTargets(@NotNull final List<XiniPath> values) {
        Objects.requireNonNull(values, "targets");
        if (values.size() > ExecutionRequest.MAX_TARGETS) {
            throw new IllegalArgumentException("targets exceed the execution-request limit");
        }
        final List<XiniPath> copied = new ArrayList<>(values.size());
        final Set<XiniPath> unique = new HashSet<>(values.size());
        int index = 0;
        for (final XiniPath path : values) {
            final XiniPath checked = Objects.requireNonNull(path, "targets[" + index + "]");
            if (checked.equals(XiniPath.root())) {
                throw new IllegalArgumentException("target must not be the root path");
            }
            if (!unique.add(checked)) {
                throw new IllegalArgumentException("targets must be distinct");
            }
            copied.add(checked);
            index++;
        }
        return List.copyOf(copied);
    }

    /**
     * Copies and validates argument values.
     *
     * @param values candidate encoded arguments
     * @return immutable validated copy, {@code null} elements kept
     * @throws NullPointerException if the list is {@code null}
     * @throws IllegalArgumentException if there are too many arguments or one is secret
     */
    @NotNull
    private static List<WireValue> copyArguments(@NotNull final List<WireValue> values) {
        Objects.requireNonNull(values, "arguments");
        if (values.size() > MAX_ARGUMENTS) {
            throw new IllegalArgumentException("arguments exceed the wire limit");
        }
        final List<WireValue> copied = new ArrayList<>(values.size());
        int index = 0;
        for (final WireValue value : values) {
            final WireValue checked = value;
            if (checked != null && checked.isSecret()) {
                throw new IllegalArgumentException("call arguments must be revealed values");
            }
            copied.add(checked);
            index++;
        }
        // an absent optional argument stays null, which List.copyOf refuses
        return Collections.unmodifiableList(copied);
    }

    /**
     * Copies overlay entries into ascending path order.
     *
     * @param values candidate sequenced map
     * @return immutable ascending map
     * @throws NullPointerException if the map, a key or a value is {@code null}
     * @throws IllegalArgumentException if the map is too large, contains root or a secret value
     */
    @NotNull
    private static SequencedMap<XiniPath, WireValue> copyOverlay(
            @NotNull final SequencedMap<XiniPath, WireValue> values) {
        Objects.requireNonNull(values, "overlay");
        if (values.size() > ExecutionRequest.MAX_TARGETS) {
            throw new IllegalArgumentException("overlay exceeds the execution-request limit");
        }
        final NavigableMap<XiniPath, WireValue> copied = new TreeMap<>();
        int index = 0;
        for (final Map.Entry<XiniPath, WireValue> entry : values.entrySet()) {
            final XiniPath path = Objects.requireNonNull(entry.getKey(), "overlay key");
            final WireValue value = Objects.requireNonNull(entry.getValue(), "overlay value " + index);
            if (path.equals(XiniPath.root())) {
                throw new IllegalArgumentException("overlay key must not be the root path");
            }
            if (value.isSecret()) {
                throw new IllegalArgumentException("overlay must contain revealed values");
            }
            copied.put(path, value);
            index++;
        }
        return Collections.unmodifiableNavigableMap(copied);
    }

    /**
     * Copies and validates source metadata with unique keys and resources.
     *
     * @param values candidate sources
     * @return immutable validated copy
     * @throws NullPointerException if the list or an element is {@code null}
     * @throws IllegalArgumentException if there are too many sources or a key or resource repeats
     */
    @NotNull
    private static List<WireFile> copyFiles(@NotNull final List<WireFile> values) {
        Objects.requireNonNull(values, "files");
        if (values.size() > XiniWire.MAX_FILES) {
            throw new IllegalArgumentException("files exceed the wire limit");
        }
        final List<WireFile> copied = new ArrayList<>(values.size());
        final Set<String> keys = new HashSet<>(values.size());
        final Set<de.splatgames.aether.nodes.source.ResourceId> resources = new HashSet<>(values.size());
        int index = 0;
        for (final WireFile file : values) {
            final WireFile checked = Objects.requireNonNull(file, "files[" + index + "]");
            if (!keys.add(checked.key())) {
                throw new IllegalArgumentException("file keys must be unique");
            }
            if (!resources.add(checked.resource())) {
                throw new IllegalArgumentException("file resources must be unique");
            }
            copied.add(checked);
            index++;
        }
        return List.copyOf(copied);
    }

    /**
     * Compares complete transport state.
     *
     * @param other value to compare
     * @return whether both requests carry equal work
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof final WorkerRequest that)) {
            return false;
        }
        return this.kind == that.kind && this.targets.equals(that.targets)
                && this.arguments.equals(that.arguments) && this.limits.equals(that.limits)
                && this.overlay.equals(that.overlay) && this.files.equals(that.files)
                && this.settings.equals(that.settings) && this.removed.equals(that.removed)
                && List.copyOf(this.changes.entrySet()).equals(List.copyOf(that.changes.entrySet()));
    }

    /**
     * Hashes complete transport state.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() {
        final int hash = Objects.hash(this.kind.name(), this.targets, this.arguments, this.limits, this.overlay,
                this.files);
        final int withSettings = this.settings.isEmpty() ? hash : 31 * hash + this.settings.hashCode();
        final int withRemoved = this.removed.isEmpty() ? withSettings : 31 * withSettings + this.removed.hashCode();
        return this.changes.isEmpty() ? withRemoved : 31 * withRemoved + this.changes.hashCode();
    }

    /**
     * Returns collection counts and the first target without value payloads.
     *
     * @return bounded request summary
     */
    @NotNull
    @Override
    public String toString() {
        final String first = this.targets.isEmpty() ? "none" : this.targets.getFirst().toString();
        return "WorkerRequest[" + this.kind + ", targets=" + this.targets.size() + ", first=" + first
                + ", arguments=" + this.arguments.size() + ", overlay=" + this.overlay.size() + ", files="
                + this.files.size() + ']';
    }
}
