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

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.Objects;

/**
 * Holds all active occurrences of one path in rank order and identifies the winner.
 *
 * <p>An empty chain is the poison value for an undefined path and has winner index {@code -1}. A non-empty chain copies
 * the supplied occurrences by iteration. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class DeclarationChain {

    /**
     * Shared path of every occurrence.
     */
    @NotNull
    private final XiniPath path;
    /**
     * Occurrences in deterministic rank order.
     */
    @NotNull
    private final List<Declaration> occurrences;
    /**
     * Winning occurrence index, or -1 when empty or every layer was refused.
     */
    private final int winnerIndex;
    /**
     * Declared path type, including optionality.
     */
    @Nullable
    private final XiniType declaredType;
    /**
     * Refused representatives in occurrence order.
     */
    @NotNull
    private final List<Declaration> refused;
    /**
     * Winner modifiers united with protective facts of every occurrence.
     */
    @NotNull
    private final ModifierSet modifiers;

    /**
     * The conformed {@code local} definitions of the path, in rank order; they are no occurrences of the chain.
     */
    @NotNull
    private final List<Declaration> locals;

    /**
     * Stores one validated immutable chain.
     *
     * @param path shared path
     * @param occurrences copied occurrences
     * @param winnerIndex winner index or -1
     * @param declaredType declared path type
     * @param refused refused representatives in occurrence order
     * @param locals conformed local definitions in rank order
     */
    private DeclarationChain(@NotNull final XiniPath path, @NotNull final List<Declaration> occurrences,
                             final int winnerIndex, @Nullable final XiniType declaredType,
                             @NotNull final List<Declaration> refused, @NotNull final List<Declaration> locals) {
        this.path = path;
        this.locals = locals;
        this.occurrences = occurrences;
        this.winnerIndex = winnerIndex;
        this.declaredType = declaredType;
        this.refused = refused;
        ModifierSet combined = winnerIndex < 0 ? ModifierSet.empty()
                : occurrences.get(winnerIndex).effectiveModifiers();
        for (int index = 0; index < occurrences.size(); index++) {
            if (index != winnerIndex) {
                combined = combined.union(occurrences.get(index).effectiveModifiers().protective());
            }
        }
        this.modifiers = combined;
    }

    /**
     * Creates a non-empty chain and validates every occurrence path.
     *
     * @param path shared non-root path
     * @param occurrences occurrences in rank order
     * @param winner winning index in the supplied list
     * @return a new immutable chain
     * @throws NullPointerException if an argument or occurrence is {@code null}
     * @throws IllegalArgumentException if the list is empty, a path differs or the winner is outside the list
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static DeclarationChain of(@NotNull final XiniPath path,
                                      @NotNull final List<Declaration> occurrences,
                                      @Range(from = 0, to = Integer.MAX_VALUE) final int winner) {
        return of(path, occurrences, winner, null, List.of());
    }

    /**
     * Creates a non-empty chain with the declared type of its path.
     *
     * @param path shared non-root path
     * @param occurrences occurrences in rank order
     * @param winner winning index in the supplied list
     * @param declaredType resolved type including optionality, or {@code null}
     * @return a new immutable chain
     * @throws NullPointerException if a required argument or occurrence is {@code null}
     * @throws IllegalArgumentException if the list is empty, a path differs or the winner is outside the list
     */
    @NotNull
    @Contract(value = "_, _, _, _ -> new", pure = true)
    public static DeclarationChain of(@NotNull final XiniPath path,
                                      @NotNull final List<Declaration> occurrences,
                                      @Range(from = 0, to = Integer.MAX_VALUE) final int winner,
                                      @Nullable final XiniType declaredType) {
        return of(path, occurrences, winner, declaredType, List.of());
    }

    /**
     * Creates a non-empty chain with the refused layer representatives retained for inspection.
     *
     * <p>Each refused declaration must occur exactly once in the supplied occurrence list, in the same order, and the
     * winning declaration cannot be refused. A winner of {@code -1} represents a path whose every candidate layer was
     * refused. Refused occurrences continue to contribute protective modifier facts.
     *
     * @param path shared non-root path
     * @param occurrences occurrences in rank order
     * @param winner winning index in the supplied list, or {@code -1} when every layer was refused
     * @param declaredType resolved type including optionality, or {@code null}
     * @param refused refused representatives in occurrence order
     * @return a new immutable chain
     * @throws NullPointerException if a required argument, occurrence or refused entry is {@code null}
     * @throws IllegalArgumentException if a path differs, an index is invalid, or refused entries are invalid
     */
    @NotNull
    @Contract(value = "_, _, _, _, _ -> new", pure = true)
    public static DeclarationChain of(@NotNull final XiniPath path,
                                      @NotNull final List<Declaration> occurrences,
                                      @Range(from = -1, to = Integer.MAX_VALUE) final int winner,
                                      @Nullable final XiniType declaredType,
                                      @NotNull final List<Declaration> refused) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(occurrences, "occurrences");
        Objects.requireNonNull(refused, "refused");
        final List<Declaration> copy = new ArrayList<>();
        for (final Declaration declaration : occurrences) {
            final Declaration checked = Objects.requireNonNull(declaration, "occurrences element");
            if (!path.equals(checked.path())) {
                throw new IllegalArgumentException("every occurrence must have path " + path);
            }
            copy.add(checked);
        }
        if (copy.isEmpty()) {
            throw new IllegalArgumentException("a non-empty declaration chain needs an occurrence");
        }
        if (winner < -1 || winner >= copy.size()) {
            throw new IllegalArgumentException("winner must be in [-1, " + (copy.size() - 1) + "]: " + winner);
        }
        final List<Declaration> refusedCopy = new ArrayList<>();
        final Set<Declaration> refusedSet = new HashSet<>();
        int previous = -1;
        for (final Declaration declaration : refused) {
            final Declaration checked = Objects.requireNonNull(declaration, "refused element");
            if (!refusedSet.add(checked)) {
                throw new IllegalArgumentException("a refused representative cannot be repeated");
            }
            int found = -1;
            for (int index = previous + 1; index < copy.size(); index++) {
                if (copy.get(index).equals(checked)) {
                    found = index;
                    break;
                }
            }
            if (found < 0) {
                throw new IllegalArgumentException("refused entries must occur once in occurrence order");
            }
            if (found == winner) {
                throw new IllegalArgumentException("winner cannot be refused");
            }
            refusedCopy.add(copy.get(found));
            previous = found;
        }
        if (winner < 0 && refusedCopy.isEmpty()) {
            throw new IllegalArgumentException("a non-empty chain without a winner needs a refused layer");
        }
        return new DeclarationChain(path, List.copyOf(copy), winner, declaredType, List.copyOf(refusedCopy),
                List.of());
    }

    /**
     * Creates the poison value for an undefined path.
     *
     * @param path queried path
     * @return a new empty chain
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static DeclarationChain empty(@NotNull final XiniPath path) {
        return new DeclarationChain(Objects.requireNonNull(path, "path"), List.of(), -1, null, List.of(), List.of());
    }

    /**
     * Returns a chain with the same occurrences that also carries the {@code local} definitions of the path.
     *
     * <p>A {@code local} definition is conformed to the type its own file declares for it, like every occurrence, but
     * it takes no part in the winner, the override rules or the published value; a runtime that serves the helpers of
     * a file reads them here.
     *
     * @param definitions the conformed local definitions in rank order, each with this chain's path
     * @return a new chain
     * @throws NullPointerException if the list or an element is {@code null}
     * @throws IllegalArgumentException if an element has another path
     */
    @NotNull
    @Contract(pure = true)
    public DeclarationChain withLocals(@NotNull final List<Declaration> definitions) {
        final List<Declaration> copy = new ArrayList<>();
        for (final Declaration declaration : Objects.requireNonNull(definitions, "definitions")) {
            final Declaration checked = Objects.requireNonNull(declaration, "definitions element");
            if (!this.path.equals(checked.path())) {
                throw new IllegalArgumentException("every definition must have path " + this.path);
            }
            copy.add(checked);
        }
        return new DeclarationChain(this.path, this.occurrences, this.winnerIndex, this.declaredType, this.refused,
                List.copyOf(copy));
    }

    /**
     * Returns the {@code local} definitions of the path, conformed to the type of their own file.
     *
     * @return the immutable list in rank order, empty when the path has no local definition
     */
    @NotNull
    public @Unmodifiable List<Declaration> locals() { return this.locals; }

    /**
     * Returns the shared path.
     *
     * @return the queried path
     */
    @NotNull
    public XiniPath path() { return this.path; }
    /**
     * Returns occurrences in rank order.
     *
     * @return the immutable occurrence list
     */
    @NotNull
    public @Unmodifiable List<Declaration> occurrences() { return this.occurrences; }
    /**
     * Returns representatives of refused file layers in occurrence order.
     *
     * @return immutable refused representative list
     */
    @NotNull
    public @Unmodifiable List<Declaration> refused() { return this.refused; }
    /**
     * Reports whether a declaration is a refused representative.
     *
     * @param declaration declaration to inspect
     * @return whether the declaration is retained as refused
     * @throws NullPointerException if {@code declaration} is {@code null}
     */
    public boolean isRefused(@NotNull final Declaration declaration) {
        return this.refused.contains(Objects.requireNonNull(declaration, "declaration"));
    }
    /**
     * Returns the occurrence that supplies the value.
     *
     * @return the winner, or {@code null} when the chain is empty or every layer was refused
     */
    @Nullable
    public Declaration winner() {
        return this.winnerIndex < 0 ? null : this.occurrences.get(this.winnerIndex);
    }
    /**
     * Returns the winner's index.
     *
     * @return {@code -1} when empty or wholly refused, otherwise a valid occurrence index
     */
    public @Range(from = -1, to = Integer.MAX_VALUE) int winnerIndex() { return this.winnerIndex; }
    /**
     * Reports whether no path occurrence exists.
     *
     * @return whether the chain is empty
     */
    public boolean isEmpty() { return this.occurrences.isEmpty(); }
    /**
     * Returns the occurrence count.
     *
     * @return the list size
     */
    public @Range(from = 0, to = Integer.MAX_VALUE) int size() { return this.occurrences.size(); }
    /**
     * Reports whether the path occurs more than once.
     *
     * @return whether at least two occurrences exist
     */
    public boolean isDuplicated() { return this.occurrences.size() > 1; }
    /**
     * Returns the type declared for the path.
     *
     * @return the resolved type including optionality, or {@code null} when undeclared or invalid
     */
    @Nullable
    public XiniType declaredType() { return this.declaredType; }

    /**
     * Returns the winning effective set united with protective facts of every other occurrence.
     *
     * @return immutable chain-level modifier facts, empty for an undefined path
     */
    @NotNull
    @Contract(pure = true)
    public ModifierSet modifiers() {
        return this.modifiers;
    }

    /**
     * Reports whether untyped views of the resolved path must be masked.
     *
     * @return whether the chain-level set contains {@link XiniModifier#SECRET}
     */
    @Contract(pure = true)
    public boolean isSecret() {
        return this.modifiers.contains(XiniModifier.SECRET);
    }

    /**
     * Compares path, occurrences, winner index, declared type and refused representatives.
     *
     * @param other value to compare
     * @return structural equality
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final DeclarationChain that
                && this.winnerIndex == that.winnerIndex && this.path.equals(that.path)
                && this.occurrences.equals(that.occurrences)
                && Objects.equals(this.declaredType, that.declaredType)
                && this.refused.equals(that.refused) && this.locals.equals(that.locals));
    }

    /**
     * Hashes path, occurrences, winner index, declared type and refused representatives.
     *
     * @return a deterministic structural hash
     */
    @Override
    public int hashCode() {
        final int base = 31 * (31 * (31 * this.path.hashCode() + this.occurrences.hashCode()) + this.winnerIndex)
                + Objects.hashCode(this.declaredType);
        return 31 * (31 * base + this.refused.hashCode()) + this.locals.hashCode();
    }

    /**
     * Returns a bounded summary without values.
     *
     * @return the chain summary
     */
    @NotNull
    @Override
    public String toString() {
        if (this.isEmpty()) {
            return "DeclarationChain[" + bounded(this.path.toString()) + ", empty]";
        }
        final String refusedSummary = this.refused.isEmpty()
                ? "" : ", " + this.refused.size() + " refused";
        return "DeclarationChain[" + bounded(this.path.toString()) + ", " + this.size()
                + (this.size() == 1 ? " occurrence, winner #" : " occurrences, winner #") + this.winnerIndex
                + refusedSummary + ']';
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
