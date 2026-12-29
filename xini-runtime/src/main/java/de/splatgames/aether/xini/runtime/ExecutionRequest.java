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

package de.splatgames.aether.xini.runtime;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;

/**
 * Defines one bounded executor operation and its immutable inputs.
 *
 * <p>Evaluation and check requests carry one or more distinct non-root target paths in caller order. A call request
 * carries one function target and converted revealed arguments. Limits default to {@link ScriptLimits#defaults()}, the
 * overlay is empty, and cancellation defaults to {@link Cancellation#NONE}. An overlay replaces values at non-root
 * paths in the state evaluated by the request and may contain unevaluated script source.
 *
 * <p>All incoming collection sizes are checked before copying. Targets preserve request order; overlay iteration is in
 * ascending {@link XiniPath} order. Secret wrappers and root paths are rejected rather than exposed through ordinary
 * argument or overlay views. {@link #toString()} reports counts and the first target but never values or arguments.
 *
 * <h2>Value semantics</h2>
 * Cancellation tokens compare by identity because two independent tokens with equal implementation state are not the
 * same cancellation channel. The deterministic hash deliberately omits cancellation identity, so equal requests still
 * have equal hashes without introducing process-specific identity hashes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class ExecutionRequest {

    /**
     * Greatest accepted number of targets or overlay entries.
     */
    public static final int MAX_TARGETS = 1_000_000;

    /**
     * Greatest accepted number of function arguments.
     */
    public static final int MAX_ARGUMENTS = 65_536;

    /**
     * Operation requested from an executor.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Kind {
        /**
         * Evaluate one or more configuration keys.
         */
        EVALUATE,
        /**
         * Run one or more declared checks.
         */
        CHECK,
        /**
         * Invoke one declared function.
         */
        CALL
    }

    /**
     * Requested operation.
     */
    @NotNull
    private final Kind kind;

    /**
     * Distinct non-root targets in request order.
     */
    @NotNull
    private final List<XiniPath> targets;

    /**
     * Converted revealed call arguments.
     */
    @NotNull
    private final List<XiniValue> arguments;

    /**
     * Finite run limits.
     */
    @NotNull
    private final ScriptLimits limits;

    /**
     * Ascending replacement overlay.
     */
    @NotNull
    private final Map<XiniPath, XiniValue> overlay;

    /**
     * Cooperative cancellation channel.
     */
    @NotNull
    private final Cancellation cancellation;

    /**
     * Stores complete validated request state.
     *
     * @param kind operation kind
     * @param targets distinct targets in request order
     * @param arguments converted call arguments
     * @param limits finite run limits
     * @param overlay ascending replacement overlay
     * @param cancellation cooperative cancellation channel
     * @throws NullPointerException if an argument is {@code null}
     */
    private ExecutionRequest(@NotNull final Kind kind, @NotNull final List<XiniPath> targets,
                             @NotNull final List<XiniValue> arguments, @NotNull final ScriptLimits limits,
                             @NotNull final Map<XiniPath, XiniValue> overlay,
                             @NotNull final Cancellation cancellation) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.targets = Objects.requireNonNull(targets, "targets");
        this.arguments = Objects.requireNonNull(arguments, "arguments");
        this.limits = Objects.requireNonNull(limits, "limits");
        this.overlay = Objects.requireNonNull(overlay, "overlay");
        this.cancellation = Objects.requireNonNull(cancellation, "cancellation");
    }

    /**
     * Creates a request to evaluate one configuration key.
     *
     * @param key non-root key path
     * @return a new evaluation request
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalArgumentException if {@code key} is the root path
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ExecutionRequest evaluate(@NotNull final XiniPath key) {
        Objects.requireNonNull(key, "key");
        return evaluate(List.of(key));
    }

    /**
     * Creates a request to evaluate configuration keys in caller order.
     *
     * @param keys distinct non-root key paths
     * @return a new evaluation request
     * @throws NullPointerException if {@code keys} or an element is {@code null}
     * @throws IllegalArgumentException if the list is empty, too large, contains the root or contains a duplicate
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ExecutionRequest evaluate(@NotNull final List<XiniPath> keys) {
        return create(Kind.EVALUATE, keys, List.of());
    }

    /**
     * Creates a request to run checks in caller order.
     *
     * @param checks distinct non-root check paths
     * @return a new check request
     * @throws NullPointerException if {@code checks} or an element is {@code null}
     * @throws IllegalArgumentException if the list is empty, too large, contains the root or contains a duplicate
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ExecutionRequest check(@NotNull final List<XiniPath> checks) {
        return create(Kind.CHECK, checks, List.of());
    }

    /**
     * Creates a request to call one function with converted arguments.
     *
     * <p>Each argument is adapted to its parameter before anything runs: a value of exactly the parameter's type
     * passes; an integer or real number of another numeric type passes when strict conversion gives a value of the
     * parameter's type; lists and maps follow the same rule element by element. Text is never read as a number or a
     * quantity, and a quantity never gives up its unit. An argument that does not fit makes the executor throw an
     * {@link IllegalArgumentException}. A {@code null} element is the absent value {@code None} of an optional
     * parameter; for any other parameter the executor refuses it as an argument that does not fit. The outcome of a
     * call is marked as volatile when the function reads the clock, draws random numbers or calls a volatile host
     * function, and is then never memoised.
     *
     * @param function non-root function path
     * @param arguments converted revealed arguments in parameter order, {@code null} for an absent optional value
     * @return a new call request
     * @throws NullPointerException if {@code function} or the list is {@code null}
     * @throws IllegalArgumentException if the path is root, the argument list is too large, or an argument is secret or
     *         unevaluated script source
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static ExecutionRequest call(@NotNull final XiniPath function,
                                        @NotNull final List<XiniValue> arguments) {
        Objects.requireNonNull(function, "function");
        return create(Kind.CALL, List.of(function), arguments);
    }

    /**
     * Creates one request with defaults after bounded copying.
     *
     * @param kind operation kind
     * @param targets candidate targets
     * @param arguments candidate call arguments
     * @return a new validated request
     * @throws NullPointerException if an argument or collection element is {@code null}
     * @throws IllegalArgumentException if targets or arguments violate their documented bounds
     */
    @NotNull
    private static ExecutionRequest create(@NotNull final Kind kind, @NotNull final List<XiniPath> targets,
                                           @NotNull final List<XiniValue> arguments) {
        Objects.requireNonNull(kind, "kind");
        final List<XiniPath> copiedTargets = copyTargets(targets);
        final List<XiniValue> copiedArguments = copyArguments(arguments);
        if (kind != Kind.CALL && !copiedArguments.isEmpty()) {
            throw new IllegalArgumentException("arguments are permitted only for CALL");
        }
        return new ExecutionRequest(kind, copiedTargets, copiedArguments, ScriptLimits.defaults(), Map.of(),
                Cancellation.NONE);
    }

    /**
     * Boundedly copies and validates target paths.
     *
     * @param targets candidate targets
     * @return immutable targets in input order
     * @throws NullPointerException if {@code targets} or an element is {@code null}
     * @throws IllegalArgumentException if targets are empty, too numerous, root or repeated
     */
    @NotNull
    private static List<XiniPath> copyTargets(@NotNull final List<XiniPath> targets) {
        Objects.requireNonNull(targets, "targets");
        if (targets.isEmpty() || targets.size() > MAX_TARGETS) {
            throw new IllegalArgumentException("targets must contain between 1 and 1000000 paths: " + targets.size());
        }
        final List<XiniPath> copied = new ArrayList<>(targets.size());
        final Set<XiniPath> distinct = new HashSet<>(targets.size());
        int index = 0;
        for (final XiniPath target : targets) {
            if (index >= MAX_TARGETS) {
                throw new IllegalArgumentException("targets must contain at most 1000000 paths");
            }
            final XiniPath checked = Objects.requireNonNull(target, "targets[" + index + "]");
            if (checked.equals(XiniPath.root())) {
                throw new IllegalArgumentException("target must not be the root path");
            }
            if (!distinct.add(checked)) {
                throw new IllegalArgumentException("duplicate target: " + checked);
            }
            copied.add(checked);
            index++;
        }
        return List.copyOf(copied);
    }

    /**
     * Boundedly copies and validates call arguments.
     *
     * @param arguments candidate arguments
     * @return immutable arguments in input order, {@code null} elements kept
     * @throws NullPointerException if {@code arguments} is {@code null}
     * @throws IllegalArgumentException if arguments are too numerous, secret or unevaluated script source
     */
    @NotNull
    private static List<XiniValue> copyArguments(@NotNull final List<XiniValue> arguments) {
        Objects.requireNonNull(arguments, "arguments");
        if (arguments.size() > MAX_ARGUMENTS) {
            throw new IllegalArgumentException("arguments must contain at most 65536 values: " + arguments.size());
        }
        final List<XiniValue> copied = new ArrayList<>(arguments.size());
        int index = 0;
        for (final XiniValue argument : arguments) {
            if (index >= MAX_ARGUMENTS) {
                throw new IllegalArgumentException("arguments must contain at most 65536 values");
            }
            final XiniValue checked = argument;
            if (checked instanceof XiniValue.Secret) {
                throw new IllegalArgumentException("arguments must contain revealed values");
            }
            if (checked instanceof XiniValue.Script) {
                throw new IllegalArgumentException("arguments must not contain unevaluated script source");
            }
            copied.add(checked);
            index++;
        }
        // an element may be null, the absent value of an optional parameter, which List.copyOf refuses
        return Collections.unmodifiableList(copied);
    }

    /**
     * Returns the requested operation.
     *
     * @return the operation kind
     */
    @NotNull
    public Kind kind() {
        return this.kind;
    }

    /**
     * Returns distinct targets in request order.
     *
     * @return the immutable target list
     */
    @NotNull
    @Unmodifiable
    public List<XiniPath> targets() {
        return this.targets;
    }

    /**
     * Returns converted revealed call arguments.
     *
     * @return the immutable argument list, empty for evaluation and checks; a {@code null} element is an absent
     *         optional value
     */
    @NotNull
    @Unmodifiable
    public List<XiniValue> arguments() {
        return this.arguments;
    }

    /**
     * Returns finite limits applied independently to every top-level target.
     *
     * @return the immutable limit set
     */
    @NotNull
    public ScriptLimits limits() {
        return this.limits;
    }

    /**
     * Returns replacement values in ascending path iteration order.
     *
     * @return the immutable overlay
     */
    @NotNull
    @Unmodifiable
    public Map<XiniPath, XiniValue> overlay() {
        return this.overlay;
    }

    /**
     * Returns the cooperative cancellation channel.
     *
     * @return the token supplied by the caller
     */
    @NotNull
    public Cancellation cancellation() {
        return this.cancellation;
    }

    /**
     * Returns a copy with another finite limit set.
     *
     * @param limits finite per-target limits
     * @return a new request
     * @throws NullPointerException if {@code limits} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ExecutionRequest withLimits(@NotNull final ScriptLimits limits) {
        return new ExecutionRequest(this.kind, this.targets, this.arguments, Objects.requireNonNull(limits, "limits"),
                this.overlay, this.cancellation);
    }

    /**
     * Returns a copy with an ascending immutable replacement overlay.
     *
     * <p>A script value is accepted because an overlay may replace one computed value with another script. A secret
     * wrapper is rejected because ordinary overlay views must never expose secret payloads.
     *
     * @param overlay replacement values keyed by path
     * @return a new request
     * @throws NullPointerException if {@code overlay}, a key or a value is {@code null}
     * @throws IllegalArgumentException if the map is too large, contains the root path or contains a secret wrapper
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ExecutionRequest withOverlay(@NotNull final Map<XiniPath, XiniValue> overlay) {
        Objects.requireNonNull(overlay, "overlay");
        if (overlay.size() > MAX_TARGETS) {
            throw new IllegalArgumentException("overlay must contain at most 1000000 entries: " + overlay.size());
        }
        final TreeMap<XiniPath, XiniValue> copied = new TreeMap<>();
        int index = 0;
        for (final Map.Entry<XiniPath, XiniValue> entry : overlay.entrySet()) {
            if (index >= MAX_TARGETS) {
                throw new IllegalArgumentException("overlay must contain at most 1000000 entries");
            }
            final XiniPath path = Objects.requireNonNull(entry.getKey(), "overlay key");
            if (path.equals(XiniPath.root())) {
                throw new IllegalArgumentException("overlay key must not be the root path");
            }
            final XiniValue value = Objects.requireNonNull(entry.getValue(), "overlay[" + path + "]");
            if (value instanceof XiniValue.Secret) {
                throw new IllegalArgumentException("overlay must contain revealed values");
            }
            copied.put(path, value);
            index++;
        }
        final Map<XiniPath, XiniValue> immutable = Collections.unmodifiableSortedMap(copied);
        return new ExecutionRequest(this.kind, this.targets, this.arguments, this.limits, immutable,
                this.cancellation);
    }

    /**
     * Returns a copy observing another cooperative cancellation channel.
     *
     * @param cancellation cancellation token
     * @return a new request
     * @throws NullPointerException if {@code cancellation} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public ExecutionRequest withCancellation(@NotNull final Cancellation cancellation) {
        return new ExecutionRequest(this.kind, this.targets, this.arguments, this.limits, this.overlay,
                Objects.requireNonNull(cancellation, "cancellation"));
    }

    /**
     * Compares work and value inputs structurally and cancellation by identity.
     *
     * @param other value to compare
     * @return whether both requests represent the same operation and cancellation channel
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    @SuppressWarnings("ReferenceEquality")
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ExecutionRequest that && this.kind == that.kind
                && this.targets.equals(that.targets) && this.arguments.equals(that.arguments)
                && this.limits.equals(that.limits) && this.overlay.equals(that.overlay)
                && this.cancellation == that.cancellation);
    }

    /**
     * Hashes deterministic request content and omits cancellation identity.
     *
     * @return a deterministic structural hash
     */
    @Override
    public int hashCode() {
        int result = this.kind.name().hashCode();
        result = 31 * result + this.targets.hashCode();
        result = 31 * result + this.arguments.hashCode();
        result = 31 * result + this.limits.hashCode();
        return 31 * result + this.overlay.hashCode();
    }

    /**
     * Returns operation, target and input counts without rendering arguments or overlay values.
     *
     * @return the payload-free request summary
     */
    @NotNull
    @Override
    public String toString() {
        return "ExecutionRequest[" + this.kind + ", targets=" + this.targets.size() + ", first="
                + this.targets.getFirst() + ", arguments=" + this.arguments.size() + ", overlay="
                + this.overlay.size() + ']';
    }
}
