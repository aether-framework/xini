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

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Represents the closed set of outcomes from one script target.
 *
 * <p>A completed target has a value, no value, a declared returned error, or a trapped failure. Every outcome also
 * carries resource statistics, an ascending distinct dynamic read set, and secrecy and volatility properties. A value
 * stored here is revealed; {@link #isSecret()} controls whether a caller may expose it. Unevaluated script source and a
 * model {@link XiniValue.Secret} wrapper are rejected.
 *
 * <h2>Exhaustive handling</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=scriptOutcomeSwitch :
 * return switch (outcome) {
 *     case ScriptOutcome.Value value -> value.value().kind().name();
 *     case ScriptOutcome.Nothing ignored -> "NOTHING";
 *     case ScriptOutcome.ReturnedError ignored -> "ERROR";
 *     case ScriptOutcome.Trapped trapped -> trapped.failure().code().id();
 * };
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Memoisation</h2>
 * A value or nothing can be memoised unless volatile or carrying key writes. Returned function errors are never
 * memoised. A trapped outcome is memoised only when it is not volatile and its failure category is deterministic.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable. Read collections are immutable snapshots; thread safety of trapped host causes follows the
 * cause itself.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public sealed interface ScriptOutcome
        permits ScriptOutcome.Value, ScriptOutcome.Nothing, ScriptOutcome.ReturnedError, ScriptOutcome.Trapped {

    /**
     * Greatest accepted number of dynamic read paths before de-duplication.
     */
    int MAX_READS = 1_000_000;

    /**
     * Creates a completed outcome carrying a revealed value.
     *
     * @param value revealed result value
     * @param stats resource statistics
     * @return a new value outcome with no reads or flags
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code value} is secret or unevaluated script source
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static Value value(@NotNull final XiniValue value, @NotNull final ScriptStats stats) {
        requirePlain("value", value);
        return new Value(value, Objects.requireNonNull(stats, "stats"), List.of(), false, false, List.of());
    }

    /**
     * Creates a completed outcome without a value.
     *
     * @param stats resource statistics
     * @return a new nothing outcome with no reads or flags
     * @throws NullPointerException if {@code stats} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    static Nothing nothing(@NotNull final ScriptStats stats) {
        return new Nothing(Objects.requireNonNull(stats, "stats"), List.of(), false, false, List.of());
    }

    /**
     * Creates a completed function outcome carrying a declared error value.
     *
     * @param error revealed error value
     * @param stats resource statistics
     * @return a new returned-error outcome with no reads or flags
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code error} is secret or unevaluated script source
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static ReturnedError returnedError(@NotNull final XiniValue error, @NotNull final ScriptStats stats) {
        requirePlain("error", error);
        return new ReturnedError(error, Objects.requireNonNull(stats, "stats"), List.of(), false, false);
    }

    /**
     * Creates a trapped outcome.
     *
     * @param failure structured script failure
     * @param stats resource statistics observed before the failure
     * @return a new trapped outcome with no reads or flags
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    static Trapped trapped(@NotNull final ScriptFailure failure, @NotNull final ScriptStats stats) {
        return new Trapped(Objects.requireNonNull(failure, "failure"), Objects.requireNonNull(stats, "stats"),
                List.of(), false, false);
    }

    /**
     * Returns resource statistics for this target.
     *
     * <p>They are exact for a secret script as well. Its counters and its elapsed time can tell something about the
     * secret, for instance how often a loop ran whose bound is the secret, so a host treats them like the result and
     * does not log them. The string form of a secret outcome leaves them out.
     *
     * @return immutable statistics
     */
    @NotNull
    ScriptStats stats();

    /**
     * Returns ascending distinct paths read dynamically by this target.
     *
     * <p>Which paths a secret script has read can depend on the secret, like its {@link #stats()}.
     *
     * @return an immutable deterministic path list
     */
    @NotNull
    @Unmodifiable
    List<XiniPath> reads();

    /**
     * Reports whether exposing the result or failure could reveal a secret.
     *
     * @return the secrecy flag
     */
    boolean isSecret();

    /**
     * Reports whether the run statically used a volatile capability.
     *
     * <p>The mark covers computed keys, checks and calls of functions. A computed key or check is marked when its
     * script reads the clock, draws a random number or calls a volatile host function; a call is marked when the
     * program reports the function as volatile, which covers everything the function calls.
     *
     * @return the volatility flag
     */
    boolean isVolatile();

    /**
     * Reports whether an unchanged configuration may cache this outcome.
     *
     * <p>A value or nothing that is not volatile may be cached, also as the outcome of a call; a returned error never.
     *
     * @return the memoisation decision
     */
    boolean isMemoisable();

    /**
     * Returns a copy with another dynamic read set.
     *
     * @param reads paths to sort and de-duplicate
     * @return a new outcome of the same form
     * @throws NullPointerException if {@code reads} or an element is {@code null}
     * @throws IllegalArgumentException if the input has more than {@link #MAX_READS} elements
     */
    @NotNull
    ScriptOutcome withReads(@NotNull final Collection<XiniPath> reads);

    /**
     * Returns a copy with another secrecy flag.
     *
     * @param secret whether exposing this outcome could reveal a secret
     * @return a new outcome of the same form
     */
    @NotNull
    ScriptOutcome withSecret(final boolean secret);

    /**
     * Returns a copy with another volatility flag.
     *
     * @param volatileResult whether the run statically used a volatile capability
     * @return a new outcome of the same form
     */
    @NotNull
    ScriptOutcome withVolatile(final boolean volatileResult);

    /**
     * Returns the keys a completed mutating call wrote, in the order of their first write.
     *
     * <p>Only a {@link Value} or {@link Nothing} carries writes; the runtime attaches them when the outermost call
     * ended with a value that is not an error. A returned error or a trap never carries any, so the host has nothing
     * to roll back. The values in the list are revealed; {@link KeyWrite#secret()} marks the secret ones.
     *
     * @return an immutable list with at most one write per path; empty unless a call wrote keys
     */
    @NotNull
    @Unmodifiable
    default List<KeyWrite> writes() {
        return List.of();
    }

    /**
     * Returns a copy carrying other key writes.
     *
     * <p>Redaction, secrecy and volatility of this outcome stay as they are. A non-empty write list makes a value or
     * nothing outcome not memoisable, because the writes must reach the host on every call.
     *
     * @param writes writes in the order of their first write
     * @return a new outcome of the same form, or this outcome when it takes no writes and {@code writes} is empty
     * @throws NullPointerException if {@code writes} or an element is {@code null}
     * @throws IllegalArgumentException if two writes name one path, or this outcome is a returned error or a trap and
     *                                  {@code writes} is not empty
     */
    @NotNull
    ScriptOutcome withWrites(@NotNull final Collection<KeyWrite> writes);

    /**
     * Rejects a value wrapper inappropriate for a completed runtime outcome.
     *
     * @param name property name used in failures
     * @param value candidate model value
     * @throws NullPointerException if {@code name} or {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} is secret or script source
     */
    private static void requirePlain(@NotNull final String name, @NotNull final XiniValue value) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, name);
        if (value instanceof XiniValue.Secret) {
            throw new IllegalArgumentException(name + " must be revealed before creating a script outcome");
        }
        if (value instanceof XiniValue.Script) {
            throw new IllegalArgumentException(name + " must not be unevaluated script source");
        }
    }

    /**
     * Describes the marks and the work of an outcome for its string form.
     *
     * <p>How much a script did can depend on what it knows, for instance through the bound of a loop. So a secret
     * outcome shows no count at all.
     *
     * @param outcome outcome to describe
     * @return the marks, followed by the number of reads, steps and any writes unless the outcome is secret
     */
    @NotNull
    private static String summary(@NotNull final ScriptOutcome outcome) {
        final String marks = "secret=" + outcome.isSecret() + ", volatile=" + outcome.isVolatile();
        if (outcome.isSecret()) {
            return marks;
        }
        final String work = marks + ", reads=" + outcome.reads().size() + ", steps=" + outcome.stats().steps();
        return outcome.writes().isEmpty() ? work : work + ", writes=" + outcome.writes().size();
    }

    /**
     * Copies, orders and de-duplicates one bounded dynamic read collection.
     *
     * @param reads candidate paths
     * @return an immutable ascending distinct list
     * @throws NullPointerException if {@code reads} or an element is {@code null}
     * @throws IllegalArgumentException if more than {@link #MAX_READS} paths are supplied
     */
    @NotNull
    private static List<XiniPath> normalizedReads(@NotNull final Collection<XiniPath> reads) {
        Objects.requireNonNull(reads, "reads");
        if (reads.size() > MAX_READS) {
            throw new IllegalArgumentException("reads must contain at most 1000000 paths: " + reads.size());
        }
        final List<XiniPath> sorted = new ArrayList<>(reads.size());
        int index = 0;
        for (final XiniPath read : reads) {
            if (index >= MAX_READS) {
                throw new IllegalArgumentException("reads must contain at most 1000000 paths");
            }
            sorted.add(Objects.requireNonNull(read, "reads[" + index + "]"));
            index++;
        }
        sorted.sort(null);
        if (sorted.size() < 2) {
            return List.copyOf(sorted);
        }
        final List<XiniPath> distinct = new ArrayList<>(sorted.size());
        XiniPath previous = null;
        for (final XiniPath read : sorted) {
            if (!read.equals(previous)) {
                distinct.add(read);
                previous = read;
            }
        }
        return List.copyOf(distinct);
    }

    /**
     * Copies one write collection and rejects a second write of one path.
     *
     * @param writes candidate writes in their first-write order
     * @return an immutable list in the given order
     * @throws NullPointerException if {@code writes} or an element is {@code null}
     * @throws IllegalArgumentException if two writes name one path
     */
    @NotNull
    private static List<KeyWrite> normalizedWrites(@NotNull final Collection<KeyWrite> writes) {
        Objects.requireNonNull(writes, "writes");
        final List<KeyWrite> copy = new ArrayList<>(writes.size());
        final Set<XiniPath> paths = new HashSet<>();
        int index = 0;
        for (final KeyWrite write : writes) {
            Objects.requireNonNull(write, "writes[" + index + "]");
            if (!paths.add(write.path())) {
                throw new IllegalArgumentException("writes must name each path once: " + write.path());
            }
            copy.add(write);
            index++;
        }
        return List.copyOf(copy);
    }

    /**
     * Rejects writes for an outcome form that carries none.
     *
     * @param writes candidate writes
     * @throws NullPointerException if {@code writes} is {@code null}
     * @throws IllegalArgumentException if {@code writes} is not empty
     */
    private static void requireNoWrites(@NotNull final Collection<KeyWrite> writes) {
        if (!Objects.requireNonNull(writes, "writes").isEmpty()) {
            throw new IllegalArgumentException("only a value or nothing outcome carries writes");
        }
    }

    /**
     * Carries a successful revealed model value.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    final class Value implements ScriptOutcome {

        /**
         * Revealed result value.
         */
        @NotNull
        private final XiniValue value;

        /**
         * Resource statistics.
         */
        @NotNull
        private final ScriptStats stats;

        /**
         * Ascending distinct dynamic read paths.
         */
        @NotNull
        private final List<XiniPath> reads;

        /**
         * Secrecy flag.
         */
        private final boolean secret;

        /**
         * Volatility flag.
         */
        private final boolean volatileResult;

        /**
         * Key writes in the order of their first write.
         */
        @NotNull
        private final List<KeyWrite> writes;

        /**
         * Stores complete validated value-outcome state.
         *
         * @param value revealed result value
         * @param stats resource statistics
         * @param reads ascending distinct read paths
         * @param secret secrecy flag
         * @param volatileResult volatility flag
         * @param writes key writes in first-write order
         * @throws NullPointerException if {@code value}, {@code stats}, {@code reads} or {@code writes} is
         *                              {@code null}
         */
        private Value(@NotNull final XiniValue value, @NotNull final ScriptStats stats,
                      @NotNull final List<XiniPath> reads, final boolean secret, final boolean volatileResult,
                      @NotNull final List<KeyWrite> writes) {
            this.value = Objects.requireNonNull(value, "value");
            this.stats = Objects.requireNonNull(stats, "stats");
            this.reads = Objects.requireNonNull(reads, "reads");
            this.secret = secret;
            this.volatileResult = volatileResult;
            this.writes = Objects.requireNonNull(writes, "writes");
        }

        /**
         * Returns the revealed result value.
         *
         * @return the model value
         */
        @NotNull
        public XiniValue value() {
            return this.value;
        }

        /**
         * Returns resource statistics for this target, which can tell something about a secret script.
         *
         * @return immutable statistics
         */
        @NotNull
        @Override
        public ScriptStats stats() {
            return this.stats;
        }

        /**
         * Returns ascending distinct dynamic read paths.
         *
         * @return the immutable path list
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<XiniPath> reads() {
            return this.reads;
        }

        /**
         * Reports whether exposing the value could reveal a secret.
         *
         * @return the secrecy flag
         */
        @Override
        public boolean isSecret() {
            return this.secret;
        }

        /**
         * Reports whether the run used a volatile capability.
         *
         * @return the volatility flag
         */
        @Override
        public boolean isVolatile() {
            return this.volatileResult;
        }

        /**
         * Reports whether an unchanged configuration may cache the result.
         *
         * @return {@code true} unless volatile or carrying writes
         */
        @Override
        public boolean isMemoisable() {
            return !this.volatileResult && this.writes.isEmpty();
        }

        /**
         * Returns a copy with another normalized dynamic read set.
         *
         * @param reads paths to sort and de-duplicate
         * @return a new value outcome
         */
        @NotNull
        @Override
        public Value withReads(@NotNull final Collection<XiniPath> reads) {
            return new Value(this.value, this.stats, normalizedReads(reads), this.secret, this.volatileResult,
                    this.writes);
        }

        /**
         * Returns a copy with another secrecy flag.
         *
         * @param secret whether exposing the value could reveal a secret
         * @return a new value outcome
         */
        @NotNull
        @Override
        public Value withSecret(final boolean secret) {
            return new Value(this.value, this.stats, this.reads, secret, this.volatileResult, this.writes);
        }

        /**
         * Returns a copy with another volatility flag.
         *
         * @param volatileResult whether the run used a volatile capability
         * @return a new value outcome
         */
        @NotNull
        @Override
        public Value withVolatile(final boolean volatileResult) {
            return new Value(this.value, this.stats, this.reads, this.secret, volatileResult, this.writes);
        }

        /**
         * Returns the key writes in the order of their first write.
         *
         * @return an immutable list, empty unless a call wrote keys
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<KeyWrite> writes() {
            return this.writes;
        }

        /**
         * Returns a copy carrying other key writes.
         *
         * @param writes writes in the order of their first write
         * @return a new value outcome
         * @throws IllegalArgumentException if two writes name one path
         */
        @NotNull
        @Override
        public Value withWrites(@NotNull final Collection<KeyWrite> writes) {
            return new Value(this.value, this.stats, this.reads, this.secret, this.volatileResult,
                    normalizedWrites(writes));
        }

        /**
         * Compares value and all metadata.
         *
         * @param other value to compare
         * @return whether both outcomes are equal
         */
        @Override
        @Contract(value = "null -> false", pure = true)
        public boolean equals(@Nullable final Object other) {
            return this == other || (other instanceof final Value that && this.value.equals(that.value)
                    && this.stats.equals(that.stats) && this.reads.equals(that.reads) && this.secret == that.secret
                    && this.volatileResult == that.volatileResult && this.writes.equals(that.writes));
        }

        /**
         * Hashes value and all metadata.
         *
         * @return a deterministic structural hash
         */
        @Override
        public int hashCode() {
            int result = this.value.hashCode();
            result = 31 * result + this.stats.hashCode();
            result = 31 * result + this.reads.hashCode();
            result = 31 * result + Boolean.hashCode(this.secret);
            result = 31 * result + Boolean.hashCode(this.volatileResult);
            return 31 * result + this.writes.hashCode();
        }

        /**
         * Returns metadata and the value kind without rendering the payload.
         *
         * @return the payload-free outcome summary
         */
        @NotNull
        @Override
        public String toString() {
            return "ScriptOutcome.Value[kind=" + this.value.kind() + ", " + summary(this) + ']';
        }
    }

    /**
     * Represents successful completion without a value.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    final class Nothing implements ScriptOutcome {

        /**
         * Resource statistics.
         */
        @NotNull
        private final ScriptStats stats;

        /**
         * Ascending distinct dynamic read paths.
         */
        @NotNull
        private final List<XiniPath> reads;

        /**
         * Secrecy flag.
         */
        private final boolean secret;

        /**
         * Volatility flag.
         */
        private final boolean volatileResult;

        /**
         * Key writes in the order of their first write.
         */
        @NotNull
        private final List<KeyWrite> writes;

        /**
         * Stores complete validated nothing-outcome state.
         *
         * @param stats resource statistics
         * @param reads ascending distinct read paths
         * @param secret secrecy flag
         * @param volatileResult volatility flag
         * @param writes key writes in first-write order
         * @throws NullPointerException if {@code stats}, {@code reads} or {@code writes} is {@code null}
         */
        private Nothing(@NotNull final ScriptStats stats, @NotNull final List<XiniPath> reads, final boolean secret,
                        final boolean volatileResult, @NotNull final List<KeyWrite> writes) {
            this.stats = Objects.requireNonNull(stats, "stats");
            this.reads = Objects.requireNonNull(reads, "reads");
            this.secret = secret;
            this.volatileResult = volatileResult;
            this.writes = Objects.requireNonNull(writes, "writes");
        }

        /**
         * Returns resource statistics for this target, which can tell something about a secret script.
         *
         * @return immutable statistics
         */
        @NotNull
        @Override
        public ScriptStats stats() {
            return this.stats;
        }

        /**
         * Returns ascending distinct dynamic read paths.
         *
         * @return the immutable path list
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<XiniPath> reads() {
            return this.reads;
        }

        /**
         * Reports whether this empty outcome belongs to a secret script.
         *
         * @return the secrecy flag
         */
        @Override
        public boolean isSecret() {
            return this.secret;
        }

        /**
         * Reports whether the run used a volatile capability.
         *
         * @return the volatility flag
         */
        @Override
        public boolean isVolatile() {
            return this.volatileResult;
        }

        /**
         * Reports whether an unchanged configuration may cache the result.
         *
         * @return {@code true} unless volatile or carrying writes
         */
        @Override
        public boolean isMemoisable() {
            return !this.volatileResult && this.writes.isEmpty();
        }

        /**
         * Returns a copy with another normalized dynamic read set.
         *
         * @param reads paths to sort and de-duplicate
         * @return a new nothing outcome
         */
        @NotNull
        @Override
        public Nothing withReads(@NotNull final Collection<XiniPath> reads) {
            return new Nothing(this.stats, normalizedReads(reads), this.secret, this.volatileResult, this.writes);
        }

        /**
         * Returns a copy with another secrecy flag.
         *
         * @param secret whether this outcome belongs to a secret script
         * @return a new nothing outcome
         */
        @NotNull
        @Override
        public Nothing withSecret(final boolean secret) {
            return new Nothing(this.stats, this.reads, secret, this.volatileResult, this.writes);
        }

        /**
         * Returns a copy with another volatility flag.
         *
         * @param volatileResult whether the run used a volatile capability
         * @return a new nothing outcome
         */
        @NotNull
        @Override
        public Nothing withVolatile(final boolean volatileResult) {
            return new Nothing(this.stats, this.reads, this.secret, volatileResult, this.writes);
        }

        /**
         * Returns the key writes in the order of their first write.
         *
         * @return an immutable list, empty unless a call wrote keys
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<KeyWrite> writes() {
            return this.writes;
        }

        /**
         * Returns a copy carrying other key writes.
         *
         * @param writes writes in the order of their first write
         * @return a new nothing outcome
         * @throws IllegalArgumentException if two writes name one path
         */
        @NotNull
        @Override
        public Nothing withWrites(@NotNull final Collection<KeyWrite> writes) {
            return new Nothing(this.stats, this.reads, this.secret, this.volatileResult, normalizedWrites(writes));
        }

        /**
         * Compares all metadata.
         *
         * @param other value to compare
         * @return whether both outcomes are equal
         */
        @Override
        @Contract(value = "null -> false", pure = true)
        public boolean equals(@Nullable final Object other) {
            return this == other || (other instanceof final Nothing that && this.stats.equals(that.stats)
                    && this.reads.equals(that.reads) && this.secret == that.secret
                    && this.volatileResult == that.volatileResult && this.writes.equals(that.writes));
        }

        /**
         * Hashes all metadata.
         *
         * @return a deterministic structural hash
         */
        @Override
        public int hashCode() {
            int result = this.stats.hashCode();
            result = 31 * result + this.reads.hashCode();
            result = 31 * result + Boolean.hashCode(this.secret);
            result = 31 * result + Boolean.hashCode(this.volatileResult);
            return 31 * result + this.writes.hashCode();
        }

        /**
         * Returns metadata without rendering script data.
         *
         * @return the payload-free outcome summary
         */
        @NotNull
        @Override
        public String toString() {
            return "ScriptOutcome.Nothing[" + summary(this) + ']';
        }
    }

    /**
     * Carries the error branch of a function's declared result.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    final class ReturnedError implements ScriptOutcome {

        /**
         * Revealed returned error value.
         */
        @NotNull
        private final XiniValue error;

        /**
         * Resource statistics.
         */
        @NotNull
        private final ScriptStats stats;

        /**
         * Ascending distinct dynamic read paths.
         */
        @NotNull
        private final List<XiniPath> reads;

        /**
         * Secrecy flag.
         */
        private final boolean secret;

        /**
         * Volatility flag.
         */
        private final boolean volatileResult;

        /**
         * Stores complete validated returned-error state.
         *
         * @param error revealed returned error value
         * @param stats resource statistics
         * @param reads ascending distinct read paths
         * @param secret secrecy flag
         * @param volatileResult volatility flag
         * @throws NullPointerException if {@code error}, {@code stats} or {@code reads} is {@code null}
         */
        private ReturnedError(@NotNull final XiniValue error, @NotNull final ScriptStats stats,
                              @NotNull final List<XiniPath> reads, final boolean secret,
                              final boolean volatileResult) {
            this.error = Objects.requireNonNull(error, "error");
            this.stats = Objects.requireNonNull(stats, "stats");
            this.reads = Objects.requireNonNull(reads, "reads");
            this.secret = secret;
            this.volatileResult = volatileResult;
        }

        /**
         * Returns the revealed error value.
         *
         * @return the declared error value
         */
        @NotNull
        public XiniValue error() {
            return this.error;
        }

        /**
         * Returns resource statistics for this target, which can tell something about a secret script.
         *
         * @return immutable statistics
         */
        @NotNull
        @Override
        public ScriptStats stats() {
            return this.stats;
        }

        /**
         * Returns ascending distinct dynamic read paths.
         *
         * @return the immutable path list
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<XiniPath> reads() {
            return this.reads;
        }

        /**
         * Reports whether exposing the error could reveal a secret.
         *
         * @return the secrecy flag
         */
        @Override
        public boolean isSecret() {
            return this.secret;
        }

        /**
         * Reports whether the run used a volatile capability.
         *
         * @return the volatility flag
         */
        @Override
        public boolean isVolatile() {
            return this.volatileResult;
        }

        /**
         * Reports whether an unchanged configuration may cache the result.
         *
         * @return {@code false}; function calls are never memoised
         */
        @Override
        public boolean isMemoisable() {
            return false;
        }

        /**
         * Returns a copy with another normalized dynamic read set.
         *
         * @param reads paths to sort and de-duplicate
         * @return a new returned-error outcome
         */
        @NotNull
        @Override
        public ReturnedError withReads(@NotNull final Collection<XiniPath> reads) {
            return new ReturnedError(this.error, this.stats, normalizedReads(reads), this.secret,
                    this.volatileResult);
        }

        /**
         * Returns a copy with another secrecy flag.
         *
         * @param secret whether exposing the error could reveal a secret
         * @return a new returned-error outcome
         */
        @NotNull
        @Override
        public ReturnedError withSecret(final boolean secret) {
            return new ReturnedError(this.error, this.stats, this.reads, secret, this.volatileResult);
        }

        /**
         * Returns a copy with another volatility flag.
         *
         * @param volatileResult whether the run used a volatile capability
         * @return a new returned-error outcome
         */
        @NotNull
        @Override
        public ReturnedError withVolatile(final boolean volatileResult) {
            return new ReturnedError(this.error, this.stats, this.reads, this.secret, volatileResult);
        }

        /**
         * Returns this outcome, which carries no writes.
         *
         * @param writes writes to attach, which must be empty
         * @return this outcome
         * @throws IllegalArgumentException if {@code writes} is not empty
         */
        @NotNull
        @Override
        public ReturnedError withWrites(@NotNull final Collection<KeyWrite> writes) {
            requireNoWrites(writes);
            return this;
        }

        /**
         * Compares error and all metadata.
         *
         * @param other value to compare
         * @return whether both outcomes are equal
         */
        @Override
        @Contract(value = "null -> false", pure = true)
        public boolean equals(@Nullable final Object other) {
            return this == other || (other instanceof final ReturnedError that && this.error.equals(that.error)
                    && this.stats.equals(that.stats) && this.reads.equals(that.reads) && this.secret == that.secret
                    && this.volatileResult == that.volatileResult);
        }

        /**
         * Hashes error and all metadata.
         *
         * @return a deterministic structural hash
         */
        @Override
        public int hashCode() {
            int result = this.error.hashCode();
            result = 31 * result + this.stats.hashCode();
            result = 31 * result + this.reads.hashCode();
            result = 31 * result + Boolean.hashCode(this.secret);
            return 31 * result + Boolean.hashCode(this.volatileResult);
        }

        /**
         * Returns metadata and the error kind without rendering its payload.
         *
         * @return the payload-free outcome summary
         */
        @NotNull
        @Override
        public String toString() {
            return "ScriptOutcome.ReturnedError[kind=" + this.error.kind() + ", " + summary(this) + ']';
        }
    }

    /**
     * Carries a structured failed-run value.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    final class Trapped implements ScriptOutcome {

        /**
         * Structured failure.
         */
        @NotNull
        private final ScriptFailure failure;

        /**
         * Resource statistics observed before failure.
         */
        @NotNull
        private final ScriptStats stats;

        /**
         * Ascending distinct dynamic read paths.
         */
        @NotNull
        private final List<XiniPath> reads;

        /**
         * Secrecy flag.
         */
        private final boolean secret;

        /**
         * Volatility flag.
         */
        private final boolean volatileResult;

        /**
         * Stores complete validated trapped-outcome state.
         *
         * @param failure structured failure
         * @param stats resource statistics
         * @param reads ascending distinct read paths
         * @param secret secrecy flag
         * @param volatileResult volatility flag
         * @throws NullPointerException if {@code failure}, {@code stats} or {@code reads} is {@code null}
         */
        private Trapped(@NotNull final ScriptFailure failure, @NotNull final ScriptStats stats,
                        @NotNull final List<XiniPath> reads, final boolean secret,
                        final boolean volatileResult) {
            this.failure = Objects.requireNonNull(failure, "failure");
            this.stats = Objects.requireNonNull(stats, "stats");
            this.reads = Objects.requireNonNull(reads, "reads");
            this.secret = secret;
            this.volatileResult = volatileResult;
        }

        /**
         * Returns the structured failure.
         *
         * @return the immutable failed-run value
         */
        @NotNull
        public ScriptFailure failure() {
            return this.failure;
        }

        /**
         * Returns resource statistics observed before failure, which can tell something about a secret script.
         *
         * @return immutable statistics
         */
        @NotNull
        @Override
        public ScriptStats stats() {
            return this.stats;
        }

        /**
         * Returns ascending distinct dynamic read paths.
         *
         * @return the immutable path list
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<XiniPath> reads() {
            return this.reads;
        }

        /**
         * Reports whether exposing failure detail could reveal a secret.
         *
         * @return the secrecy flag
         */
        @Override
        public boolean isSecret() {
            return this.secret;
        }

        /**
         * Reports whether the run used a volatile capability.
         *
         * @return the volatility flag
         */
        @Override
        public boolean isVolatile() {
            return this.volatileResult;
        }

        /**
         * Reports whether an unchanged configuration may cache the failure.
         *
         * @return {@code true} exactly for a non-volatile deterministic failure
         */
        @Override
        public boolean isMemoisable() {
            return !this.volatileResult && this.failure.kind().isMemoisable();
        }

        /**
         * Returns a copy with another normalized dynamic read set.
         *
         * @param reads paths to sort and de-duplicate
         * @return a new trapped outcome
         */
        @NotNull
        @Override
        public Trapped withReads(@NotNull final Collection<XiniPath> reads) {
            return new Trapped(this.failure, this.stats, normalizedReads(reads), this.secret, this.volatileResult);
        }

        /**
         * Returns a copy with another secrecy flag.
         *
         * @param secret whether exposing failure detail could reveal a secret
         * @return a new trapped outcome
         */
        @NotNull
        @Override
        public Trapped withSecret(final boolean secret) {
            return new Trapped(this.failure, this.stats, this.reads, secret, this.volatileResult);
        }

        /**
         * Returns a copy with another volatility flag.
         *
         * @param volatileResult whether the run used a volatile capability
         * @return a new trapped outcome
         */
        @NotNull
        @Override
        public Trapped withVolatile(final boolean volatileResult) {
            return new Trapped(this.failure, this.stats, this.reads, this.secret, volatileResult);
        }

        /**
         * Returns this outcome, which carries no writes.
         *
         * @param writes writes to attach, which must be empty
         * @return this outcome
         * @throws IllegalArgumentException if {@code writes} is not empty
         */
        @NotNull
        @Override
        public Trapped withWrites(@NotNull final Collection<KeyWrite> writes) {
            requireNoWrites(writes);
            return this;
        }

        /**
         * Compares failure and all metadata.
         *
         * @param other value to compare
         * @return whether both outcomes are equal
         */
        @Override
        @Contract(value = "null -> false", pure = true)
        public boolean equals(@Nullable final Object other) {
            return this == other || (other instanceof final Trapped that && this.failure.equals(that.failure)
                    && this.stats.equals(that.stats) && this.reads.equals(that.reads) && this.secret == that.secret
                    && this.volatileResult == that.volatileResult);
        }

        /**
         * Hashes failure and all metadata.
         *
         * @return a deterministic structural hash
         */
        @Override
        public int hashCode() {
            int result = this.failure.hashCode();
            result = 31 * result + this.stats.hashCode();
            result = 31 * result + this.reads.hashCode();
            result = 31 * result + Boolean.hashCode(this.secret);
            return 31 * result + Boolean.hashCode(this.volatileResult);
        }

        /**
         * Returns metadata and the bounded failure summary without values.
         *
         * @return the payload-free trapped outcome summary
         */
        @NotNull
        @Override
        public String toString() {
            return "ScriptOutcome.Trapped[" + summary(this) + ", failure=" + this.failure + ']';
        }
    }
}
