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

package de.splatgames.aether.xini.model.modifier;

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Holds modifier flags, their first source sites, and the arguments of argument-bearing modifiers.
 *
 * <p>The first occurrence of a modifier wins. A malformed {@code deprecated} occurrence can have no message; a later
 * readable occurrence supplies its message and site. An {@code open} occurrence retains its targets in written order,
 * including duplicates. All returned collections are unmodifiable.
 *
 * <h2>Combining sets</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=modifierSetUnion :
 * final ModifierSet inherited = ModifierSet.empty().with(XiniModifier.SECRET, header);
 * final ModifierSet written = ModifierSet.empty().with(XiniModifier.READ_ONLY, entry);
 * final ModifierSet effective = written.union(inherited);
 * return effective.asSet();
 * }
 * <!-- @formatter:on -->
 *
 * <p>Sites remain available for diagnostics.
 * <!-- @formatter:off -->
 * {@snippet lang=java id=modifierSetSites :
 * final ModifierSet modifiers = ModifierSet.empty().with(XiniModifier.SECRET, site);
 * return modifiers.site(XiniModifier.SECRET).equals(site);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Copy operations take constant space apart from the bounded nine-element
 * site array and an {@code open} target list supplied by the caller.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniModifier
 * @see OpenTarget
 */
@ApiStatus.Experimental
public final class ModifierSet {

    /**
     * Shared empty site storage.
     */
    @NotNull
    private static final Span[] NO_SITES = new Span[0];
    /**
     * Shared empty modifier set.
     */
    @NotNull
    private static final ModifierSet EMPTY = new ModifierSet(0, NO_SITES, null, List.of());
    /**
     * Formatter order independent of enum iteration order.
     */
    @NotNull
    private static final XiniModifier[] FORMAT_ORDER = {
            XiniModifier.DEPRECATED, XiniModifier.REQUIRED, XiniModifier.LOCAL, XiniModifier.OVERRIDE,
            XiniModifier.OPEN, XiniModifier.FINAL, XiniModifier.SECRET, XiniModifier.READ_ONLY, XiniModifier.VOLATILE
    };

    /**
     * One bit per modifier ordinal.
     */
    private final int bits;
    /**
     * First source site per ordinal, or shared empty storage.
     */
    @NotNull
    private final Span[] sites;
    /**
     * Decoded deprecation message, when readable.
     */
    @Nullable
    private final String deprecation;
    /**
     * Written open targets.
     */
    @NotNull
    private final List<OpenTarget> openTargets;
    /**
     * Cached structural hash.
     */
    private final int hash;

    /**
     * Stores one trusted immutable set.
     *
     * @param bits modifier bits
     * @param sites source sites by modifier ordinal
     * @param deprecation decoded deprecation message
     * @param openTargets copied open targets
     */
    private ModifierSet(final int bits, @NotNull final Span[] sites, @Nullable final String deprecation,
                        @NotNull final List<OpenTarget> openTargets) {
        this.bits = bits;
        this.sites = sites;
        this.deprecation = deprecation;
        this.openTargets = openTargets;
        this.hash = 31 * (31 * (31 * bits + Arrays.hashCode(sites)) + Objects.hashCode(deprecation))
                + openTargets.hashCode();
    }

    /**
     * Returns the shared set with no modifiers.
     *
     * @return shared empty instance
     */
    @NotNull
    @Contract(pure = true)
    public static ModifierSet empty() {
        return EMPTY;
    }

    /**
     * Reports whether no modifier is present.
     *
     * @return whether the set has size zero
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.bits == 0;
    }

    /**
     * Returns the number of distinct modifiers.
     *
     * @return value from zero through nine
     */
    @Contract(pure = true)
    public @Range(from = 0, to = 9) int size() {
        return Integer.bitCount(this.bits);
    }

    /**
     * Reports whether a modifier is present.
     *
     * @param modifier modifier to inspect
     * @return whether the corresponding flag is set
     * @throws NullPointerException if {@code modifier} is {@code null}
     */
    @Contract(pure = true)
    public boolean contains(@NotNull final XiniModifier modifier) {
        Objects.requireNonNull(modifier, "modifier");
        return (this.bits & bit(modifier)) != 0;
    }

    /**
     * Returns the flags in enum declaration order.
     *
     * @return an unmodifiable ordered set, or {@link Set#of()} when empty
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable Set<XiniModifier> asSet() {
        if (this.isEmpty()) {
            return Set.of();
        }
        final EnumSet<XiniModifier> result = EnumSet.noneOf(XiniModifier.class);
        for (final XiniModifier modifier : XiniModifier.values()) {
            if (this.contains(modifier)) {
                result.add(modifier);
            }
        }
        return Collections.unmodifiableSet(result);
    }

    /**
     * Returns every modifier in the order in which XINI text writes them.
     *
     * <p>The order is {@code deprecated}, {@code required}, {@code local}, {@code override}, {@code open},
     * {@code final}, {@code secret}, {@code read-only}, {@code volatile}. A writer that follows it produces text that
     * the XINI formatter leaves as it is.
     *
     * @return an unmodifiable list of all modifiers
     * @since 0.2.0
     */
    @NotNull
    @Contract(pure = true)
    public static @Unmodifiable List<XiniModifier> writtenOrder() {
        return List.of(FORMAT_ORDER);
    }

    /**
     * Returns the flags in the order in which XINI text writes them.
     *
     * <p>The order is that of {@link #writtenOrder()}.
     *
     * @return an unmodifiable list, empty when no flag is set
     * @since 0.2.0
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<XiniModifier> inWrittenOrder() {
        if (this.isEmpty()) {
            return List.of();
        }
        final List<XiniModifier> result = new ArrayList<>(this.size());
        for (final XiniModifier modifier : FORMAT_ORDER) {
            if (this.contains(modifier)) {
                result.add(modifier);
            }
        }
        return Collections.unmodifiableList(result);
    }

    /**
     * Returns the first retained source site of a modifier.
     *
     * @param modifier modifier to inspect
     * @return its source site, or {@code null} when absent
     * @throws NullPointerException if {@code modifier} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public Span site(@NotNull final XiniModifier modifier) {
        Objects.requireNonNull(modifier, "modifier");
        return this.contains(modifier) ? this.sites[modifier.ordinal()] : null;
    }

    /**
     * Returns the decoded deprecation message.
     *
     * @return non-empty message, or {@code null} when absent or unreadable
     */
    @Nullable
    @Contract(pure = true)
    public String deprecation() {
        return this.deprecation;
    }

    /**
     * Returns targets of {@code open(...)} in written order.
     *
     * @return immutable targets, empty for bare, absent, or unreadable {@code open}
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<OpenTarget> openTargets() {
        return this.openTargets;
    }

    /**
     * Adds one modifier while retaining the first occurrence.
     *
     * <p>Adding {@code deprecated} through {@code with} retains no message; adding {@code open} retains no targets.
     *
     * @param modifier modifier to add
     * @param site complete modifier span
     * @return the receiver when already present, otherwise a new set
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @CheckReturnValue
    public ModifierSet with(@NotNull final XiniModifier modifier, @NotNull final Span site) {
        Objects.requireNonNull(modifier, "modifier");
        Objects.requireNonNull(site, "site");
        if (this.contains(modifier)) {
            return this;
        }
        final Span[] updated = this.copySites();
        updated[modifier.ordinal()] = site;
        return new ModifierSet(this.bits | bit(modifier), updated, this.deprecation, this.openTargets);
    }

    /**
     * Adds a readable deprecation message.
     *
     * <p>An existing readable message wins. An existing flag without a message is repaired with the supplied message
     * and site.
     *
     * @param message decoded non-empty message
     * @param site complete modifier span
     * @return the receiver when a readable deprecation is present, otherwise a new set
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code message} is empty
     */
    @NotNull
    @CheckReturnValue
    public ModifierSet withDeprecation(@NotNull final String message, @NotNull final Span site) {
        Objects.requireNonNull(message, "message");
        Objects.requireNonNull(site, "site");
        if (message.isEmpty()) {
            throw new IllegalArgumentException("deprecation message must not be empty");
        }
        if (this.deprecation != null) {
            return this;
        }
        final Span[] updated = this.copySites();
        updated[XiniModifier.DEPRECATED.ordinal()] = site;
        return new ModifierSet(this.bits | bit(XiniModifier.DEPRECATED), updated, message, this.openTargets);
    }

    /**
     * Adds {@code open} with a defensively copied target list.
     *
     * @param targets targets in written order; empty represents bare {@code open}
     * @param site complete modifier span
     * @return the receiver when {@code open} is already present, otherwise a new set
     * @throws NullPointerException if an argument or target is {@code null}
     */
    @NotNull
    @CheckReturnValue
    public ModifierSet withOpen(@NotNull final List<OpenTarget> targets, @NotNull final Span site) {
        Objects.requireNonNull(targets, "targets");
        Objects.requireNonNull(site, "site");
        final List<OpenTarget> copied = List.copyOf(targets);
        if (this.contains(XiniModifier.OPEN)) {
            return this;
        }
        final Span[] updated = this.copySites();
        updated[XiniModifier.OPEN.ordinal()] = site;
        return new ModifierSet(this.bits | bit(XiniModifier.OPEN), updated, this.deprecation, copied);
    }

    /**
     * Removes one modifier together with its site and argument.
     *
     * @param modifier modifier to remove
     * @return the receiver when absent, the shared empty set when last, otherwise a new set
     * @throws NullPointerException if {@code modifier} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    public ModifierSet without(@NotNull final XiniModifier modifier) {
        Objects.requireNonNull(modifier, "modifier");
        if (!this.contains(modifier)) {
            return this;
        }
        final int updatedBits = this.bits & ~bit(modifier);
        if (updatedBits == 0) {
            return EMPTY;
        }
        final Span[] updated = this.copySites();
        updated[modifier.ordinal()] = null;
        final String message = modifier == XiniModifier.DEPRECATED ? null : this.deprecation;
        final List<OpenTarget> targets = modifier == XiniModifier.OPEN ? List.of() : this.openTargets;
        return new ModifierSet(updatedBits, updated, message, targets);
    }

    /**
     * Unites two sets with receiver precedence.
     *
     * <p>Sites and arguments of the receiver win. The sole exception is an unreadable receiver deprecation: a readable
     * message of {@code other} supplies both its message and site.
     *
     * @param other set to add
     * @return identity-preserving union where possible
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    public ModifierSet union(@NotNull final ModifierSet other) {
        Objects.requireNonNull(other, "other");
        if (other.isEmpty()) {
            return this;
        }
        if (this.isEmpty()) {
            return other;
        }
        ModifierSet result = this;
        for (final XiniModifier modifier : XiniModifier.values()) {
            if (!result.contains(modifier) && other.contains(modifier)) {
                if (modifier == XiniModifier.DEPRECATED && other.deprecation != null) {
                    result = result.withDeprecation(other.deprecation,
                            Objects.requireNonNull(other.site(modifier), "other site"));
                } else if (modifier == XiniModifier.OPEN) {
                    result = result.withOpen(other.openTargets,
                            Objects.requireNonNull(other.site(modifier), "other site"));
                } else {
                    result = result.with(modifier, Objects.requireNonNull(other.site(modifier), "other site"));
                }
            }
        }
        if (result.deprecation == null && other.deprecation != null) {
            result = result.withDeprecation(other.deprecation,
                    Objects.requireNonNull(other.site(XiniModifier.DEPRECATED), "other deprecation site"));
        }
        return result;
    }

    /**
     * Retains only modifiers named by the supplied set.
     *
     * @param kept modifiers to retain
     * @return the receiver when unchanged, the shared empty set when none remain, otherwise a new set
     * @throws NullPointerException if {@code kept} or an element is {@code null}
     */
    @NotNull
    @CheckReturnValue
    public ModifierSet retain(@NotNull final Set<XiniModifier> kept) {
        Objects.requireNonNull(kept, "kept");
        for (final XiniModifier modifier : kept) {
            Objects.requireNonNull(modifier, "kept element");
        }
        ModifierSet result = this;
        for (final XiniModifier modifier : XiniModifier.values()) {
            if (result.contains(modifier) && !kept.contains(modifier)) {
                result = result.without(modifier);
            }
        }
        return result;
    }

    /**
     * Retains only protective modifiers.
     *
     * @return subset containing {@code read-only}, {@code volatile}, {@code secret}, and {@code deprecated}
     */
    @NotNull
    @CheckReturnValue
    public ModifierSet protective() {
        ModifierSet result = this;
        for (final XiniModifier modifier : XiniModifier.values()) {
            if (result.contains(modifier) && !modifier.isProtective()) {
                result = result.without(modifier);
            }
        }
        return result;
    }

    /**
     * Compares flags, sites, message, and targets.
     *
     * @param other value to compare
     * @return whether all modifier facts are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ModifierSet that && this.bits == that.bits
                && Arrays.equals(this.sites, that.sites) && Objects.equals(this.deprecation, that.deprecation)
                && this.openTargets.equals(that.openTargets));
    }

    /**
     * Returns the cached structural hash including sites and arguments.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() {
        return this.hash;
    }

    /**
     * Returns modifiers in canonical formatter order without any key value.
     *
     * @return bounded modifier summary
     */
    @NotNull
    @Override
    public String toString() {
        if (this.isEmpty()) {
            return "[]";
        }
        final List<String> parts = new ArrayList<>(this.size());
        for (final XiniModifier modifier : this.inWrittenOrder()) {
            if (modifier == XiniModifier.DEPRECATED && this.deprecation != null) {
                parts.add("deprecated(\"" + bounded(this.deprecation) + "\")");
            } else if (modifier == XiniModifier.OPEN && !this.openTargets.isEmpty()) {
                final List<String> targets = new ArrayList<>(Math.min(5, this.openTargets.size()));
                for (int index = 0; index < this.openTargets.size() && index < 4; index++) {
                    targets.add(this.openTargets.get(index).toString());
                }
                if (this.openTargets.size() > 4) {
                    targets.add("...");
                }
                parts.add("open(" + String.join(", ", targets) + ")");
            } else {
                parts.add(modifier.keyword());
            }
        }
        return '[' + String.join(" ", parts) + ']';
    }

    /**
     * Returns a mutable nine-slot copy of source sites.
     *
     * @return fresh site storage
     */
    @NotNull
    private Span[] copySites() {
        return this.sites.length == 0 ? new Span[XiniModifier.values().length]
                : Arrays.copyOf(this.sites, this.sites.length);
    }

    /**
     * Returns the bit assigned to one modifier.
     *
     * @param modifier modifier whose enum ordinal selects the bit
     * @return one-bit mask
     */
    private static int bit(@NotNull final XiniModifier modifier) {
        return 1 << modifier.ordinal();
    }

    /**
     * Bounds argument text without splitting a surrogate pair.
     *
     * @param value unbounded argument text
     * @return text of at most 63 UTF-16 units including an ellipsis
     */
    @NotNull
    private static String bounded(@NotNull final String value) {
        if (value.length() <= 60) {
            return value;
        }
        int end = 60;
        if (Character.isHighSurrogate(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }
}
