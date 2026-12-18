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


package de.splatgames.aether.xini.script.type;

import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collection;
import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Holds what a host application grants to the scripts of one load.
 *
 * <p>A grant alone gives a script nothing: the file that uses a host function or a capability declares it with an
 * {@code extern} item as well. Everything that is not granted is denied, so {@link #NONE} is both the starting point
 * and the meaning of a missing grant.
 *
 * <p>Names match exactly, upper and lower case included. The names of variables are granted here, never their values.
 *
 * <p>A {@code mut fn} writes keys only with the write capability: {@link #withWrites()} grants every path,
 * {@link #withWritesBelow(Collection)} the paths below some prefixes. A prefix covers itself and every longer path that
 * starts with all of its segments, so {@code a} covers {@code a.b} but not {@code ab}.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Every {@code with} method returns another instance.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExternBindings
 */
@ApiStatus.Experimental
public final class HostGrants {

    /**
     * Grants nothing.
     */
    @NotNull
    public static final HostGrants NONE =
            new HostGrants(HostSignatures.EMPTY, false, false, Collections.emptySortedSet(), false,
                    Collections.emptySortedSet());

    /**
     * Registered host functions.
     */
    @NotNull
    private final HostSignatures functions;
    /**
     * Whether a file may read the clock.
     */
    private final boolean clock;
    /**
     * Whether a file may draw random numbers.
     */
    private final boolean random;
    /**
     * Sorted names of the readable environment variables.
     */
    @NotNull
    private final @Unmodifiable Set<String> variables;
    /**
     * Whether every path may be written.
     */
    private final boolean allWrites;
    /**
     * Sorted prefixes below which keys may be written; empty when {@link #allWrites} is set.
     */
    @NotNull
    private final @Unmodifiable Set<XiniPath> writes;

    /**
     * Stores checked, immutable parts.
     *
     * @param functions registered host functions
     * @param clock whether the clock is granted
     * @param random whether random numbers are granted
     * @param variables sorted, immutable variable names
     * @param allWrites whether every path may be written
     * @param writes sorted, immutable prefixes that may be written
     */
    private HostGrants(@NotNull final HostSignatures functions, final boolean clock, final boolean random,
                       @NotNull final Set<String> variables, final boolean allWrites,
                       @NotNull final Set<XiniPath> writes) {
        this.functions = functions;
        this.clock = clock;
        this.random = random;
        this.variables = variables;
        this.allWrites = allWrites;
        this.writes = writes;
    }

    /**
     * Returns these grants with another set of host functions.
     *
     * @param functions host functions that replace the present ones
     * @return new grants
     * @throws NullPointerException if {@code functions} is {@code null}
     */
    @NotNull
    public HostGrants withFunctions(@NotNull final HostSignatures functions) {
        return new HostGrants(Objects.requireNonNull(functions, "functions"), this.clock, this.random,
                this.variables, this.allWrites, this.writes);
    }

    /**
     * Returns these grants with the clock granted.
     *
     * @return new grants
     */
    @NotNull
    public HostGrants withClock() {
        return new HostGrants(this.functions, true, this.random, this.variables, this.allWrites, this.writes);
    }

    /**
     * Returns these grants with random numbers granted.
     *
     * @return new grants
     */
    @NotNull
    public HostGrants withRandom() {
        return new HostGrants(this.functions, this.clock, true, this.variables, this.allWrites, this.writes);
    }

    /**
     * Returns these grants with another set of environment variables.
     *
     * @param variables exact names that replace the present ones; a repeated name counts once
     * @return new grants
     * @throws NullPointerException if the collection or an element is {@code null}
     * @throws IllegalArgumentException if a name is empty or contains {@code =} or the NUL character
     */
    @NotNull
    public HostGrants withVariables(@NotNull final Collection<String> variables) {
        Objects.requireNonNull(variables, "variables");
        final TreeSet<String> names = new TreeSet<>();
        for (final String variable : variables) {
            final String name = Objects.requireNonNull(variable, "variables element");
            if (name.isEmpty() || name.indexOf('=') >= 0 || name.indexOf('\0') >= 0) {
                throw new IllegalArgumentException(
                        "the name of a variable must not be empty and must not contain '=' or NUL");
            }
            names.add(name);
        }
        return new HostGrants(this.functions, this.clock, this.random, Collections.unmodifiableSortedSet(names),
                this.allWrites, this.writes);
    }

    /**
     * Returns these grants with every path writable.
     *
     * @return new grants
     */
    @NotNull
    public HostGrants withWrites() {
        return new HostGrants(this.functions, this.clock, this.random, this.variables, true,
                Collections.emptySortedSet());
    }

    /**
     * Returns these grants with the paths below some prefixes writable; they replace every earlier write grant.
     *
     * <p>An empty collection grants no write. The root path is a prefix of every path.
     *
     * @param prefixes the prefixes
     * @return new grants
     * @throws NullPointerException if {@code prefixes} or an element is {@code null}
     */
    @NotNull
    public HostGrants withWritesBelow(@NotNull final Collection<XiniPath> prefixes) {
        Objects.requireNonNull(prefixes, "prefixes");
        final TreeSet<XiniPath> paths = new TreeSet<>();
        for (final XiniPath prefix : prefixes) {
            paths.add(Objects.requireNonNull(prefix, "prefixes element"));
        }
        return new HostGrants(this.functions, this.clock, this.random, this.variables, false,
                Collections.unmodifiableSortedSet(paths));
    }

    /**
     * Reports whether a {@code mut fn} may write a key.
     *
     * @param path path of the key
     * @return whether every path is writable, or a prefix covers the path by whole segments
     * @throws NullPointerException if {@code path} is {@code null}
     */
    public boolean grantsWrite(@NotNull final XiniPath path) {
        Objects.requireNonNull(path, "path");
        if (this.allWrites) {
            return true;
        }
        for (final XiniPath prefix : this.writes) {
            if (path.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Reports whether any key may be written.
     *
     * @return whether a write grant exists
     */
    public boolean grantsAnyWrite() {
        return this.allWrites || !this.writes.isEmpty();
    }

    /**
     * Returns the registered host functions.
     *
     * @return host functions; empty when none is granted
     */
    @NotNull
    public HostSignatures functions() {
        return this.functions;
    }

    /**
     * Reports whether a file that declares {@code extern clock} may read the clock.
     *
     * @return whether the clock is granted
     */
    public boolean grantsClock() {
        return this.clock;
    }

    /**
     * Reports whether a file that declares {@code extern random} may draw random numbers.
     *
     * @return whether random numbers are granted
     */
    public boolean grantsRandom() {
        return this.random;
    }

    /**
     * Reports whether a file that declares an environment variable may read it.
     *
     * @param name exact variable name
     * @return whether the variable is granted
     * @throws NullPointerException if {@code name} is {@code null}
     */
    public boolean grantsVariable(@NotNull final String name) {
        return this.variables.contains(Objects.requireNonNull(name, "name"));
    }

    /**
     * Returns the names of the granted environment variables.
     *
     * @return immutable names in ascending order
     */
    @NotNull
    public @Unmodifiable Set<String> variables() {
        return this.variables;
    }

    /**
     * Compares every grant.
     *
     * @param other value to compare
     * @return whether both values grant the same
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final HostGrants that && this.clock == that.clock
                && this.random == that.random && this.functions.equals(that.functions)
                && this.variables.equals(that.variables) && this.allWrites == that.allWrites
                && this.writes.equals(that.writes));
    }

    /**
     * Returns a structural hash.
     *
     * @return hash of every grant
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.functions, this.clock, this.random, this.variables, this.allWrites, this.writes);
    }

    /**
     * Describes the grants without the names of functions or variables.
     *
     * @return bounded description
     */
    @NotNull
    @Override
    public String toString() {
        return "HostGrants[" + this.functions.size() + " functions, " + (this.clock ? "clock, " : "")
                + (this.random ? "random, " : "") + this.variables.size() + " variables"
                + (this.allWrites ? ", all writes" : this.writes.isEmpty() ? "" : ", " + this.writes.size()
                + " write prefixes") + "]";
    }
}
