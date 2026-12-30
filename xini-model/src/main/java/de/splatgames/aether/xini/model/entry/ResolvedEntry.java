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

package de.splatgames.aether.xini.model.entry;

import de.splatgames.aether.xini.model.XiniOrigin;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Presents one resolved path, its winning value and every defining occurrence.
 *
 * <p>Provenance is non-empty and contains exactly one winner. The value and origin are derived from that winner. A
 * no-value key has a null value without being absent from the snapshot. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class ResolvedEntry {

    /**
     * Resolved non-root path.
     */
    @NotNull
    private final XiniPath path;
    /**
     * All occurrences in rank order.
     */
    @NotNull
    private final List<KeyProvenance> provenance;
    /**
     * Winning occurrence.
     */
    @NotNull
    private final KeyProvenance winner;
    /**
     * Type declared for the path, including optionality.
     */
    @Nullable
    private final XiniType declaredType;
    /**
     * Effective chain-level modifiers.
     */
    @NotNull
    private final ModifierSet modifiers;
    /**
     * Cached structural hash.
     */
    private final int hash;

    /**
     * Creates one resolved entry and validates its unique winner.
     *
     * @param path resolved path
     * @param provenance non-empty occurrences in rank order
     * @throws NullPointerException if an argument or occurrence is {@code null}
     * @throws IllegalArgumentException if the path is root, provenance is empty, a declaration path differs, or the
     * winner count is not one
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public ResolvedEntry(@NotNull final XiniPath path, @NotNull final List<KeyProvenance> provenance) {
        this(path, provenance, null, ModifierSet.empty());
    }

    /**
     * Creates one resolved entry with its declared path type.
     *
     * @param path resolved path
     * @param provenance non-empty occurrences in rank order
     * @param declaredType declared type including optionality, or {@code null}
     * @throws NullPointerException if a required argument or occurrence is {@code null}
     * @throws IllegalArgumentException if the path is root, provenance is empty, a declaration path differs, or the
     * winner count is not one
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public ResolvedEntry(@NotNull final XiniPath path, @NotNull final List<KeyProvenance> provenance,
                  @Nullable final XiniType declaredType) {
        this(path, provenance, declaredType, ModifierSet.empty());
    }

    /**
     * Creates one resolved entry with its declared type and effective modifiers.
     *
     * @param path resolved path
     * @param provenance non-empty occurrences in rank order
     * @param declaredType declared type including optionality, or {@code null}
     * @param modifiers effective chain-level modifier facts
     * @throws NullPointerException if a required argument or occurrence is {@code null}
     * @throws IllegalArgumentException if the path is root, provenance is empty, a declaration path differs, or the
     * winner count is not one
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public ResolvedEntry(@NotNull final XiniPath path, @NotNull final List<KeyProvenance> provenance,
                  @Nullable final XiniType declaredType, @NotNull final ModifierSet modifiers) {
        this.path = Objects.requireNonNull(path, "path");
        if (path.isRoot()) {
            throw new IllegalArgumentException("a resolved entry requires a non-root path");
        }
        Objects.requireNonNull(provenance, "provenance");
        final List<KeyProvenance> copy = new ArrayList<>();
        KeyProvenance found = null;
        for (final KeyProvenance item : provenance) {
            final KeyProvenance checked = Objects.requireNonNull(item, "provenance element");
            if (!path.equals(checked.declaration().path())) {
                throw new IllegalArgumentException("every occurrence must have path " + path);
            }
            if (checked.isWinner()) {
                if (found != null) {
                    throw new IllegalArgumentException("provenance must contain exactly one winner");
                }
                found = checked;
            }
            copy.add(checked);
        }
        if (copy.isEmpty() || found == null) {
            throw new IllegalArgumentException("provenance must be non-empty and contain exactly one winner");
        }
        this.provenance = List.copyOf(copy);
        this.winner = found;
        this.declaredType = declaredType;
        this.modifiers = Objects.requireNonNull(modifiers, "modifiers");
        this.hash = 31 * (31 * (31 * this.path.hashCode() + this.provenance.hashCode())
                + Objects.hashCode(this.declaredType)) + this.modifiers.hashCode();
    }

    /**
     * Returns the resolved path.
     *
     * @return the normalized non-root path
     */
    @NotNull
    public XiniPath path() { return this.path; }
    /**
     * Returns the winning value.
     *
     * <p>At XINI level a null value is a declaration without a value and is absent to configuration readers. At INI
     * level it is a key without a delimiter. Typed access to INI-level text classifies through
     * {@link de.splatgames.aether.xini.model.value.LiteralClassifier#accessValue(XiniValue)}.
     *
     * @return the value, or {@code null} for a no-value key
     */
    @Nullable
    public XiniValue value() { return this.winner.value(); }
    /**
     * Reports whether the winner has a value.
     *
     * @return whether {@link #value()} is non-null
     */
    public boolean hasValue() { return this.value() != null; }
    /**
     * Returns the winning defining site.
     *
     * @return the winner's origin
     */
    @NotNull
    public XiniOrigin origin() { return this.winner.origin(); }
    /**
     * Returns the winning occurrence.
     *
     * @return the unique winner
     */
    @NotNull
    public KeyProvenance winner() { return this.winner; }
    /**
     * Returns every occurrence in rank order.
     *
     * @return the immutable non-empty provenance list
     */
    @NotNull
    public @Unmodifiable List<KeyProvenance> provenance() { return this.provenance; }
    /**
     * Returns the type declared for the path.
     *
     * @return the resolved type including optionality, or {@code null} when undeclared or invalid
     */
    @Nullable
    public XiniType declaredType() { return this.declaredType; }

    /**
     * Returns effective modifiers of the resolved declaration chain.
     *
     * @return immutable chain-level modifier facts
     */
    @NotNull
    @Contract(pure = true)
    public ModifierSet modifiers() {
        return this.modifiers;
    }

    /**
     * Reports whether untyped views of the winning value must be masked.
     *
     * @return whether {@link #modifiers()} contains {@link XiniModifier#SECRET}
     */
    @Contract(pure = true)
    public boolean isSecret() {
        return this.modifiers.contains(XiniModifier.SECRET);
    }

    /**
     * Compares path, full provenance, declared type, and modifiers.
     *
     * @param other value to compare
     * @return structural equality
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ResolvedEntry that
                && this.path.equals(that.path) && this.provenance.equals(that.provenance)
                && Objects.equals(this.declaredType, that.declaredType) && this.modifiers.equals(that.modifiers));
    }

    /**
     * Returns the cached path-and-provenance hash.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() { return this.hash; }

    /**
     * Returns path, origin and occurrence count without a value.
     *
     * @return bounded resolved-entry summary
     */
    @NotNull
    @Override
    public String toString() {
        return "ResolvedEntry[" + bounded(this.path.toString()) + ", " + this.origin() + ", " + this.provenance.size()
                + (this.provenance.size() == 1 ? " occurrence]" : " occurrences]");
    }

    /**
     * Bounds path text without splitting a surrogate pair.
     *
     * @param value path text
     * @return bounded text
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
