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

package de.splatgames.aether.xini.script.name;

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Lists every path of one script body, resolved against the keys and sections of the load.
 *
 * <p>The set is complete: a path that could not be resolved is listed among the failed spans, and a diagnostic was
 * reported for it unless an earlier one or the check of the types explains it. A body that uses a section as a value
 * can read keys that no site names; {@link #hasDynamicReads()} tells so.
 *
 * <p>The places that the body assigns are listed on their own in {@link #writes()}. An assignment that also needs the
 * old value, such as {@code +=}, is listed in both.
 *
 * <p>A plain name is no path. When a key has that name, {@link #keyNamedAt(Span)} tells how the script reaches the key,
 * for the help of a report that the name does not exist.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and may be shared.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReadSite
 * @see WriteSite
 */
@ApiStatus.Experimental
public final class ReadSet {

    /**
     * Resolved places in source order.
     */
    @NotNull private final List<ReadSite> sites;
    /**
     * Assigned places in source order.
     */
    @NotNull private final List<WriteSite> writes;
    /**
     * Spans of unresolved paths in source order.
     */
    @NotNull private final List<Span> failed;
    /**
     * Targets by the exact span of their path.
     */
    @NotNull private final Map<Span, ConfigurationTarget> targets;
    /**
     * Assigned targets by the exact span of their path.
     */
    @NotNull private final Map<Span, ConfigurationTarget> written;
    /**
     * Unresolved spans for lookup.
     */
    @NotNull private final Set<Span> failures;
    /**
     * Paths of the keys that plain names of the body also name, by the exact span of the name.
     *
     * @since 0.2.0
     */
    @NotNull private final Map<Span, String> named;
    /**
     * Whether a section is among the targets.
     */
    private final boolean dynamicReads;

    /**
     * Sorts the places and builds the lookup tables.
     *
     * @param sites resolved places that are read
     * @param writes resolved places that are assigned
     * @param failed spans of unresolved paths
     * @param named paths of the keys that plain names also name
     * @throws IllegalArgumentException if two places of one list have the same span
     */
    private ReadSet(@NotNull final List<ReadSite> sites, @NotNull final List<WriteSite> writes,
                    @NotNull final List<Span> failed, @NotNull final Map<Span, String> named) {
        this.named = named;
        this.sites = sites.stream().sorted(Comparator.comparing(ReadSite::span, ReadSet::order)).toList();
        this.writes = writes.stream().sorted(Comparator.comparing(WriteSite::span, ReadSet::order)).toList();
        this.failed = failed.stream().sorted(ReadSet::order).toList();
        this.targets = HashMap.newHashMap(this.sites.size());
        boolean dynamic = false;
        for (final ReadSite site : this.sites) {
            if (this.targets.put(site.span(), site.target()) != null) {
                throw new IllegalArgumentException("two sites at " + site.span());
            }
            dynamic |= site.target() instanceof ConfigurationTarget.Section;
        }
        this.written = HashMap.newHashMap(this.writes.size());
        for (final WriteSite site : this.writes) {
            if (this.written.put(site.span(), site.target()) != null) {
                throw new IllegalArgumentException("two writes at " + site.span());
            }
        }
        this.failures = new HashSet<>(this.failed);
        this.dynamicReads = dynamic;
    }

    /**
     * Creates a set.
     *
     * @param sites the resolved places that are read, in any order, each with its own span
     * @param writes the resolved places that are assigned, in any order, each with its own span
     * @param failed the spans of the paths that could not be resolved, in any order
     * @return an immutable set
     * @throws NullPointerException if an argument or an element is {@code null}
     * @throws IllegalArgumentException if two places of one list have the same span
     */
    @NotNull
    public static ReadSet of(@NotNull final List<ReadSite> sites, @NotNull final List<WriteSite> writes,
                             @NotNull final List<Span> failed) {
        return of(sites, writes, failed, Map.of());
    }

    /**
     * Creates a set that also knows which plain names are names of keys.
     *
     * @param sites the resolved places that are read, in any order, each with its own span
     * @param writes the resolved places that are assigned, in any order, each with its own span
     * @param failed the spans of the paths that could not be resolved, in any order
     * @param named the paths of the keys that plain names of the body also name, by the span of the name
     * @return an immutable set
     * @throws NullPointerException if an argument or an element is {@code null}
     * @throws IllegalArgumentException if two places of one list have the same span
     * @since 0.2.0
     */
    @NotNull
    public static ReadSet of(@NotNull final List<ReadSite> sites, @NotNull final List<WriteSite> writes,
                             @NotNull final List<Span> failed, @NotNull final Map<Span, String> named) {
        return new ReadSet(List.copyOf(Objects.requireNonNull(sites, "sites")),
                List.copyOf(Objects.requireNonNull(writes, "writes")),
                List.copyOf(Objects.requireNonNull(failed, "failed")),
                Map.copyOf(Objects.requireNonNull(named, "named")));
    }

    /**
     * Orders spans by their position.
     *
     * @param left first span
     * @param right second span
     * @return the comparison of start and then end
     */
    private static int order(@NotNull final Span left, @NotNull final Span right) {
        final int start = Integer.compare(left.start(), right.start());
        return start != 0 ? start : Integer.compare(left.end(), right.end());
    }

    /**
     * Returns the resolved places that are read.
     *
     * @return an immutable list in source order
     */
    @NotNull
    @Unmodifiable
    public List<ReadSite> sites() {
        return this.sites;
    }

    /**
     * Returns the resolved places that are assigned.
     *
     * @return an immutable list in source order
     */
    @NotNull
    @Unmodifiable
    public List<WriteSite> writes() {
        return this.writes;
    }

    /**
     * Finds what the assigned place with an exact span refers to.
     *
     * @param span the span of an expression on the left side of an assignment
     * @return the target, or {@code null} if no assigned path ends with this span
     * @throws NullPointerException if {@code span} is {@code null}
     */
    @Nullable
    public ConfigurationTarget writtenAt(@NotNull final Span span) {
        return this.written.get(Objects.requireNonNull(span, "span"));
    }

    /**
     * Finds what the path with an exact span refers to.
     *
     * @param span the span of an expression
     * @return the target, or {@code null} if no path that is read ends with this span
     * @throws NullPointerException if {@code span} is {@code null}
     */
    @Nullable
    public ConfigurationTarget at(@NotNull final Span span) {
        return this.targets.get(Objects.requireNonNull(span, "span"));
    }

    /**
     * Reports whether a path with an exact span could not be resolved.
     *
     * @param span the span of an expression
     * @return {@code true} if the path is known to be bad
     * @throws NullPointerException if {@code span} is {@code null}
     */
    public boolean failedAt(@NotNull final Span span) {
        return this.failures.contains(Objects.requireNonNull(span, "span"));
    }

    /**
     * Finds the key that a plain name would mean if it were written as a path.
     *
     * <p>The name itself still means a local, an item or nothing; it never reads the key.
     *
     * @param span the span of a plain name in an expression
     * @return the path to write instead, such as {@code self.port}, or {@code null} if no key that the script can use
     *         there has the name
     * @throws NullPointerException if {@code span} is {@code null}
     * @since 0.2.0
     */
    @Nullable
    public String keyNamedAt(@NotNull final Span span) {
        return this.named.get(Objects.requireNonNull(span, "span"));
    }

    /**
     * Reports whether the body can read keys that no site names.
     *
     * @return {@code true} if a path ends on a section
     */
    public boolean hasDynamicReads() {
        return this.dynamicReads;
    }

    /**
     * Compares the places, the failed spans and the names of keys.
     *
     * @param other the other value
     * @return whether both sets are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ReadSet that && this.sites.equals(that.sites)
                && this.writes.equals(that.writes) && this.failed.equals(that.failed)
                && this.named.equals(that.named));
    }

    /**
     * Hashes the places, the failed spans and the names of keys.
     *
     * @return the structural hash
     */
    @Override
    public int hashCode() {
        return 31 * (31 * (31 * this.sites.hashCode() + this.writes.hashCode()) + this.failed.hashCode())
                + this.named.hashCode();
    }

    /**
     * Describes the set by its size.
     *
     * @return the number of sites, writes and failed paths
     */
    @NotNull
    @Override
    public String toString() {
        return "ReadSet[sites=" + this.sites.size() + ", writes=" + this.writes.size()
                + ", failed=" + this.failed.size() + "]";
    }
}
