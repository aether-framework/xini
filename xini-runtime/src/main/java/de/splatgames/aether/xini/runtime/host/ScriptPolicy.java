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

package de.splatgames.aether.xini.runtime.host;

import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.script.type.HostGrants;
import de.splatgames.aether.xini.script.type.HostSignature;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedMap;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * States what a host grants to scripts: the most permissive script mode and the capabilities of an {@code allow}
 * file.
 *
 * <p>The ceiling is the most permissive mode a file may run in, whatever its header asks for: {@link #deny()} runs no
 * script, {@link #text()} keeps every script as text, {@link #allow()} lets a file that asks for {@code allow} run its
 * scripts. The grants apply wherever a file runs in mode {@code allow}:
 * <ul>
 *   <li>{@link Builder#function} registers a host function, which a file declares as
 *   {@code extern fn name(params) -> T;} and calls as {@code host::name(..)};</li>
 *   <li>{@link Builder#clock} grants the clock a file declares with {@code extern clock;};</li>
 *   <li>{@link Builder#random} grants random numbers from a seed, declared with {@code extern random;};</li>
 *   <li>{@link Builder#environment(Set)} and {@link Builder#environment(Map)} grant environment variables by name,
 *   declared with {@code extern env("NAME", ...);}.</li>
 *   <li>{@link Builder#allowWrites()} and {@link Builder#allowWritesBelow(String)} let a {@code mut fn} write keys;
 *   without them every call of a {@code mut fn} is refused before it runs.</li>
 * </ul>
 * A file that declares nothing gets nothing, whatever the policy grants; a grant no file declares is unused and no
 * error. A file that declares what the policy does not grant fails to load.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=scriptPolicy :
 * final ScriptPolicy policy = ScriptPolicy.allow()
 *         .clock(Clock.systemUTC())
 *         .random(42L)
 *         .environment(Set.of("APP_REGION"))
 *         .build();
 * return policy;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>The values of variables named with {@link Builder#environment(Set)} are read from the process once, when
 *   {@link Builder#build()} runs; a variable the process does not define is granted and absent. A script reads
 *   granted names only.</li>
 *   <li>Every load of a file starts a new random stream at the seed, so a fixed seed gives the same numbers in every
 *   load; the stream of one load is shared by the scripts of that load on every thread.</li>
 *   <li>Scripts run on a shared pool of the runtime, or on the calling thread after {@link Builder#callerThread()}.
 *   </li>
 *   <li>Equality is identity. {@link #toString()} names the ceiling, the number of functions and variables and which
 *   of clock and random are granted, and whether writes are granted to every key or below a number of prefixes; it
 *   never names a function, a variable, a prefix or a value.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe; {@link #deny()} and {@link #text()} return shared instances. A
 * {@link Builder} is confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniCapabilities
 */
@ApiStatus.Experimental
public final class ScriptPolicy {

    /**
     * Shared policy with ceiling {@code deny}.
     */
    @NotNull
    private static final ScriptPolicy DENY = new Builder(ScriptMode.DENY).build();

    /**
     * Shared policy with ceiling {@code text}.
     */
    @NotNull
    private static final ScriptPolicy TEXT = new Builder(ScriptMode.TEXT).build();

    /**
     * Most permissive mode a file may run in.
     */
    @NotNull
    private final ScriptMode ceiling;

    /**
     * Whether scripts run on the calling thread instead of the shared pool.
     */
    private final boolean callerThread;

    /**
     * Registered host functions.
     */
    @NotNull
    private final RegisteredFunctions functions;

    /**
     * Granted clock, or {@code null} when no clock is granted.
     */
    @Nullable
    private final Clock clock;

    /**
     * Whether random numbers are granted.
     */
    private final boolean random;

    /**
     * Seed of every random stream; meaningless when {@link #random} is {@code false}.
     */
    private final long seed;

    /**
     * Names of all granted variables, sorted.
     */
    @NotNull
    private final @Unmodifiable SortedSet<String> variables;

    /**
     * Values of the granted variables that have one, sorted by name.
     */
    @NotNull
    private final @Unmodifiable SortedMap<String, String> values;

    /**
     * Whether every key may be written.
     */
    private final boolean allWrites;

    /**
     * Prefixes below which keys may be written, sorted; empty when {@link #allWrites} is set.
     */
    @NotNull
    private final @Unmodifiable SortedSet<XiniPath> writePrefixes;

    /**
     * Resolves a builder into an immutable policy, reading process variables now.
     *
     * @param builder the builder to resolve
     */
    private ScriptPolicy(@NotNull final Builder builder) {
        this.ceiling = builder.ceiling;
        this.callerThread = builder.callerThread;
        this.functions = RegisteredFunctions.of(builder.functions.values());
        this.clock = builder.clock;
        this.random = builder.random;
        this.seed = builder.seed;
        this.allWrites = builder.allWrites;
        this.writePrefixes = builder.allWrites ? Collections.emptySortedSet()
                : Collections.unmodifiableSortedSet(new TreeSet<>(builder.writePrefixes));
        final TreeSet<String> names = new TreeSet<>();
        final TreeMap<String, String> resolved = new TreeMap<>();
        for (final Map.Entry<String, Variable> entry : builder.variables.entrySet()) {
            final String name = entry.getKey();
            final String value = entry.getValue().fromProcess() ? System.getenv(name) : entry.getValue().value();
            names.add(name);
            if (value != null) {
                resolved.put(name, value);
            }
        }
        this.variables = Collections.unmodifiableSortedSet(names);
        this.values = Collections.unmodifiableSortedMap(resolved);
    }

    /**
     * Returns the shared policy with ceiling {@code deny}: no file runs a script.
     *
     * @return the shared deny policy, without grants
     */
    @NotNull
    @Contract(pure = true)
    public static ScriptPolicy deny() {
        return DENY;
    }

    /**
     * Returns the shared policy with ceiling {@code text}: scripts are kept as text and never run.
     *
     * @return the shared text policy, without grants
     */
    @NotNull
    @Contract(pure = true)
    public static ScriptPolicy text() {
        return TEXT;
    }

    /**
     * Starts a policy with ceiling {@code allow} and nothing granted.
     *
     * @return a new builder
     */
    @NotNull
    @CheckReturnValue
    @Contract(value = "-> new", pure = true)
    public static Builder allow() {
        return new Builder(ScriptMode.ALLOW);
    }

    /**
     * Returns the most permissive mode a file may run in.
     *
     * @return the ceiling
     */
    @NotNull
    @Contract(pure = true)
    public ScriptMode ceiling() {
        return this.ceiling;
    }

    /**
     * Reports whether scripts run on the thread that reads the key instead of the shared pool of the runtime.
     *
     * @return {@code true} after {@link Builder#callerThread()}
     */
    @Contract(pure = true)
    public boolean isCallerThread() {
        return this.callerThread;
    }

    /**
     * Returns the registered host functions.
     *
     * @return the registrations; {@link HostBindings#EMPTY} when none is registered
     */
    @NotNull
    @Contract(pure = true)
    public HostBindings functions() {
        return this.functions;
    }

    /**
     * Starts a builder holding the ceiling and every grant of this policy.
     *
     * <p>Variables keep the values read when this policy was built; the process is not read again. A builder of
     * {@link #deny()} or {@link #text()} keeps its ceiling and refuses every grant, as no script runs under it.
     *
     * @return a new builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public Builder toBuilder() {
        final Builder builder = new Builder(this.ceiling);
        for (final HostSignature signature : this.functions.signatures().all()) {
            final HostBindings.Registration registration =
                    Objects.requireNonNull(this.functions.find(signature.name()), "registration");
            builder.functions.put(signature.name(), registration);
        }
        builder.clock = this.clock;
        builder.random = this.random;
        builder.seed = this.seed;
        builder.callerThread = this.callerThread;
        builder.allWrites = this.allWrites;
        builder.writePrefixes.addAll(this.writePrefixes);
        for (final String name : this.variables) {
            builder.variables.put(name, new Variable(false, this.values.get(name)));
        }
        return builder;
    }

    /**
     * Returns the granted clock.
     *
     * @return the clock, or {@code null} when none is granted
     */
    @Nullable
    Clock clockOrNull() {
        return this.clock;
    }

    /**
     * Reports whether random numbers are granted.
     *
     * @return {@code true} after {@link Builder#random(long)}
     */
    boolean grantsRandom() {
        return this.random;
    }

    /**
     * Returns the seed of every random stream.
     *
     * @return the seed; meaningless when {@link #grantsRandom()} is {@code false}
     */
    long seed() {
        return this.seed;
    }

    /**
     * Returns the names of all granted variables.
     *
     * @return the sorted names, also of variables without a value
     */
    @NotNull
    @Unmodifiable SortedSet<String> variables() {
        return this.variables;
    }

    /**
     * Returns the values of the granted variables that have one.
     *
     * @return the values, sorted by name
     */
    @NotNull
    @Unmodifiable SortedMap<String, String> values() {
        return this.values;
    }

    /**
     * Reports whether every key may be written.
     *
     * @return {@code true} after {@link Builder#allowWrites()}
     */
    boolean grantsAllWrites() {
        return this.allWrites;
    }

    /**
     * Returns the prefixes below which keys may be written.
     *
     * @return the sorted prefixes; empty when every key or no key may be written
     */
    @NotNull
    @Unmodifiable SortedSet<XiniPath> writePrefixes() {
        return this.writePrefixes;
    }

    /**
     * Reports whether any key may be written.
     *
     * @return {@code true} after {@link Builder#allowWrites()} or {@link Builder#allowWritesBelow(String)}
     */
    boolean grantsWrites() {
        return this.allWrites || !this.writePrefixes.isEmpty();
    }

    /**
     * Reports whether this policy grants anything a run could reach.
     *
     * @return {@code true} when a function, the clock, random numbers, a variable or a write is granted
     */
    boolean grantsAnything() {
        return !this.functions.signatures().isEmpty() || this.clock != null || this.random
                || !this.variables.isEmpty() || this.grantsWrites();
    }

    /**
     * Names the ceiling and what is granted, never a name or a value.
     *
     * @return for example {@code ScriptPolicy[ALLOW, 1 functions, clock, random, 2 variables, writes below 1 prefixes]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ScriptPolicy[" + this.ceiling.name() + ", " + this.functions.signatures().size() + " functions, "
                + (this.clock != null ? "clock, " : "") + (this.random ? "random, " : "") + this.variables.size()
                + " variables" + (this.allWrites ? ", writes" : this.writePrefixes.isEmpty() ? ""
                : ", writes below " + this.writePrefixes.size() + " prefixes")
                + (this.callerThread ? ", caller thread" : "") + "]";
    }

    /**
     * Describes where the value of one granted variable comes from.
     *
     * @param fromProcess whether the value is read from the process at {@link Builder#build()}
     * @param value the given value, or {@code null} when it is read from the process or absent
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Variable(boolean fromProcess, @Nullable String value) {
    }

    /**
     * Collects the grants of a policy.
     *
     * <p>Every method changes this builder and returns it. {@link #build()} may be called more than once; each call
     * builds an independent policy, and later changes of the builder do not reach a built policy.
     *
     * <h2>Thread safety</h2>
     * A builder is confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * Ceiling of the built policy.
         */
        @NotNull
        private final ScriptMode ceiling;

        /**
         * Registrations by normalized name, in registration order.
         */
        @NotNull
        private final LinkedHashMap<String, HostBindings.Registration> functions = new LinkedHashMap<>();

        /**
         * Granted variables by name.
         */
        @NotNull
        private final TreeMap<String, Variable> variables = new TreeMap<>();

        /**
         * Granted clock, or {@code null}.
         */
        @Nullable
        private Clock clock;

        /**
         * Whether random numbers are granted.
         */
        private boolean random;

        /**
         * Seed of the random streams.
         */
        private long seed;

        /**
         * Whether scripts run on the calling thread.
         */
        private boolean callerThread;

        /**
         * Whether every key may be written.
         */
        private boolean allWrites;

        /**
         * Prefixes below which keys may be written.
         */
        @NotNull
        private final TreeSet<XiniPath> writePrefixes = new TreeSet<>();

        /**
         * Starts an empty builder.
         *
         * @param ceiling ceiling of the built policy
         */
        private Builder(@NotNull final ScriptMode ceiling) {
            this.ceiling = ceiling;
        }

        /**
         * Registers a host function.
         *
         * <p>A file that declares {@code extern fn} with the same name must declare the same parameter types and
         * result type; otherwise it fails to load. Names are compared as the script language compares identifiers.
         *
         * @param signature the signature a file has to declare
         * @param function the implementation
         * @return this builder
         * @throws NullPointerException if {@code signature} or {@code function} is {@code null}
         * @throws IllegalArgumentException if a function of the same name is already registered
         * @throws IllegalStateException if the ceiling of the policy is not {@code allow}
         */
        @NotNull
        @Contract(value = "_, _ -> this", mutates = "this")
        public Builder function(@NotNull final HostSignature signature, @NotNull final HostFunction function) {
            this.grantable();
            final HostBindings.Registration registration = new HostBindings.Registration(signature, function);
            if (this.functions.containsKey(signature.name())) {
                throw new IllegalArgumentException("host function " + signature.name() + " is registered twice");
            }
            this.functions.put(signature.name(), registration);
            return this;
        }

        /**
         * Grants environment variables whose values are read from the process when {@link #build()} runs.
         *
         * <p>A variable the process does not define is granted and absent: a script reads {@code None}. A later
         * grant of the same name replaces this one.
         *
         * @param names the names of the variables
         * @return this builder
         * @throws NullPointerException if {@code names} or one of its elements is {@code null}
         * @throws IllegalArgumentException if a name is empty or contains {@code '='} or NUL
         * @throws IllegalStateException if the ceiling of the policy is not {@code allow}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder environment(@NotNull final Set<String> names) {
            this.grantable();
            final List<String> copied = new ArrayList<>(Objects.requireNonNull(names, "names"));
            HostGrants.NONE.withVariables(copied);
            for (final String name : copied) {
                this.variables.put(name, new Variable(true, null));
            }
            return this;
        }

        /**
         * Grants environment variables with the given values instead of those of the process.
         *
         * <p>A later grant of the same name replaces this one.
         *
         * @param variables the values by name
         * @return this builder
         * @throws NullPointerException if {@code variables}, a name or a value is {@code null}
         * @throws IllegalArgumentException if a name is empty or contains {@code '='} or NUL
         * @throws IllegalStateException if the ceiling of the policy is not {@code allow}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder environment(@NotNull final Map<String, String> variables) {
            this.grantable();
            final List<Map.Entry<String, String>> copied =
                    new ArrayList<>(Objects.requireNonNull(variables, "variables").entrySet());
            final List<String> names = new ArrayList<>(copied.size());
            for (final Map.Entry<String, String> entry : copied) {
                names.add(entry.getKey());
                Objects.requireNonNull(entry.getValue(), "value of a variable");
            }
            HostGrants.NONE.withVariables(names);
            for (final Map.Entry<String, String> entry : copied) {
                this.variables.put(entry.getKey(), new Variable(false, entry.getValue()));
            }
            return this;
        }

        /**
         * Grants a clock; a script reads its instant.
         *
         * @param clock the clock, called on the thread of the script for every reading
         * @return this builder
         * @throws NullPointerException if {@code clock} is {@code null}
         * @throws IllegalStateException if the ceiling of the policy is not {@code allow}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder clock(@NotNull final Clock clock) {
            this.grantable();
            this.clock = Objects.requireNonNull(clock, "clock");
            return this;
        }

        /**
         * Grants random numbers; every load starts a new stream at the seed.
         *
         * @param seed the seed
         * @return this builder
         * @throws IllegalStateException if the ceiling of the policy is not {@code allow}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder random(final long seed) {
            this.grantable();
            this.random = true;
            this.seed = seed;
            return this;
        }

        /**
         * Lets every {@code mut fn} write every key.
         *
         * <p>Write grants add up: after this call every key may be written, whatever prefixes were granted before or
         * are granted afterwards. A key is written only through the result of a call, which the host applies; a script
         * never changes a file itself.
         *
         * @return this builder
         * @throws IllegalStateException if the ceiling of the policy is not {@code allow}
         */
        @NotNull
        @Contract(value = "-> this", mutates = "this")
        public Builder allowWrites() {
            this.grantable();
            this.allWrites = true;
            return this;
        }

        /**
         * Lets every {@code mut fn} write the keys below a prefix.
         *
         * <p>The prefix covers itself and every longer path by whole segments: {@code "a"} covers {@code a} and
         * {@code a.b}, not {@code ab}. Prefixes add up, a prefix granted twice counts once, and
         * {@link #allowWrites()} covers every key whatever the order of the calls. A call of a {@code mut fn} is
         * refused before it runs when a key that it, or a {@code mut fn} it calls, can write is not covered.
         *
         * @param pathPrefix the dotted path of the prefix
         * @return this builder
         * @throws NullPointerException if {@code pathPrefix} is {@code null}
         * @throws IllegalArgumentException if the text is empty, names the root or is not a well-formed path
         * @throws IllegalStateException if the ceiling of the policy is not {@code allow}
         */
        @NotNull
        @Contract(value = "_ -> this", mutates = "this")
        public Builder allowWritesBelow(@NotNull final String pathPrefix) {
            this.grantable();
            final XiniPath prefix = XiniPath.parse(Objects.requireNonNull(pathPrefix, "pathPrefix"));
            if (prefix.isRoot()) {
                throw new IllegalArgumentException("a write prefix must name a section or a key, not the root");
            }
            this.writePrefixes.add(prefix);
            return this;
        }

        /**
         * Refuses a grant when the ceiling lets no script run.
         *
         * <p>Nothing runs below {@code allow}, so a grant there could never be used and would only suggest that it is.
         *
         * @throws IllegalStateException if the ceiling of the policy is not {@code allow}
         */
        private void grantable() {
            if (this.ceiling != ScriptMode.ALLOW) {
                throw new IllegalStateException("nothing can be granted below the ceiling allow, this one is "
                        + this.ceiling.name());
            }
        }

        /**
         * Runs scripts on the thread that reads the key instead of the shared pool of the runtime.
         *
         * @return this builder
         */
        @NotNull
        @Contract(value = "-> this", mutates = "this")
        public Builder callerThread() {
            this.callerThread = true;
            return this;
        }

        /**
         * Builds the policy and reads the values of process variables now.
         *
         * @return a new immutable policy
         */
        @NotNull
        @CheckReturnValue
        @Contract("-> new")
        public ScriptPolicy build() {
            return new ScriptPolicy(this);
        }
    }
}
