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

import de.splatgames.aether.xini.model.internal.entry.ModelReports;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.XiniType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Resolves the type annotation shared by every occurrence of one path.
 *
 * <p>The first annotated occurrence in rank order is the declaring site. An invalid annotation poisons the path so no
 * occurrence is conformed against a guessed type. Later malformed, unresolved or different annotations are retained in
 * deterministic rank order as dissenting sites.
 *
 * <h2>Thread safety</h2>
 * Instances and returned lists are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class DeclaredType {

    /**
     * Names the resolution status of a path.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Status {
        /**
         * No occurrence carries a type annotation.
         */
        UNDECLARED,
        /**
         * The declaring annotation resolved to a usable type.
         */
        DECLARED,
        /**
         * The declaring annotation is malformed or unresolved.
         */
        INVALID
    }

    /**
     * Queried path.
     */
    @NotNull private final XiniPath path;
    /**
     * Resolution status.
     */
    @NotNull private final Status status;
    /**
     * Resolved type for a declared status.
     */
    @Nullable private final XiniType type;
    /**
     * Declaration of the quantity type named by the declaring annotation.
     */
    @Nullable private final QuantityDeclaration quantity;
    /**
     * First annotated occurrence.
     */
    @Nullable private final Declaration site;
    /**
     * Later incompatible annotation sites.
     */
    @NotNull private final List<Declaration> dissenting;
    /**
     * Membership index for applying conformance to many occurrences of one path.
     */
    @NotNull private final Set<Declaration> dissentingSet;

    /**
     * Stores one validated result.
     *
     * @param path queried path
     * @param status resolution status
     * @param type resolved type
     * @param quantity declaration of the quantity type the annotation names, or {@code null}
     * @param site first annotated occurrence
     * @param dissenting incompatible later occurrences
     */
    private DeclaredType(@NotNull final XiniPath path, @NotNull final Status status,
                         @Nullable final XiniType type, @Nullable final QuantityDeclaration quantity,
                         @Nullable final Declaration site, @NotNull final List<Declaration> dissenting) {
        this.path = path;
        this.status = status;
        this.type = type;
        this.quantity = quantity;
        this.site = site;
        this.dissenting = dissenting;
        this.dissentingSet = Set.copyOf(dissenting);
    }

    /**
     * Creates an undeclared result.
     *
     * @param path queried path
     * @return new undeclared result
     * @throws NullPointerException if {@code path} is {@code null}
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    @NotNull
    @Contract(value = "null -> fail; _ -> new", pure = true)
    public static DeclaredType undeclared(@NotNull final XiniPath path) {
        return new DeclaredType(Objects.requireNonNull(path, "path"), Status.UNDECLARED,
                null, null, null, List.of());
    }

    /**
     * Creates a successfully declared result.
     *
     * @param path queried path
     * @param type resolved type including optionality
     * @param quantity declaration of the quantity type the annotation names at any depth, or {@code null}
     * @param site first annotated occurrence
     * @param dissenting incompatible later occurrences
     * @return new declared result
     * @throws NullPointerException if a required argument or list element is {@code null}
     * @throws IllegalArgumentException if a declaration has another path
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    @NotNull
    @Contract(value = "_, _, _, _, _ -> new", pure = true)
    public static DeclaredType declared(@NotNull final XiniPath path, @NotNull final XiniType type,
                                 @Nullable final QuantityDeclaration quantity, @NotNull final Declaration site,
                                 @NotNull final List<Declaration> dissenting) {
        return create(path, Status.DECLARED, Objects.requireNonNull(type, "type"), quantity, site, dissenting);
    }

    /**
     * Creates an invalid declared result.
     *
     * @param path queried path
     * @param site first malformed or unresolved annotated occurrence
     * @param dissenting incompatible later occurrences
     * @return new invalid result
     * @throws NullPointerException if an argument or list element is {@code null}
     * @throws IllegalArgumentException if a declaration has another path
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static DeclaredType invalid(@NotNull final XiniPath path, @NotNull final Declaration site,
                                @NotNull final List<Declaration> dissenting) {
        return create(path, Status.INVALID, null, null, site, dissenting);
    }

    /**
     * Validates declaration paths and copies a declared or invalid result.
     *
     * @param path queried path
     * @param status declared or invalid status
     * @param type resolved type
     * @param quantity declaration of the named quantity type, or {@code null}
     * @param site first annotated occurrence
     * @param dissenting later incompatible sites
     * @return validated result
     * @throws NullPointerException if a required argument or list element is {@code null}
     * @throws IllegalArgumentException if a declaration has another path
     */
    @NotNull
    private static DeclaredType create(@NotNull final XiniPath path, @NotNull final Status status,
                                       @Nullable final XiniType type,
                                       @Nullable final QuantityDeclaration quantity,
                                       @NotNull final Declaration site,
                                       @NotNull final List<Declaration> dissenting) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(site, "site");
        Objects.requireNonNull(dissenting, "dissenting");
        if (!path.equals(site.path())) {
            throw new IllegalArgumentException("the declaring site must have path " + path);
        }
        final List<Declaration> copy = List.copyOf(dissenting);
        for (final Declaration declaration : copy) {
            if (!path.equals(declaration.path())) {
                throw new IllegalArgumentException("every dissenting site must have path " + path);
            }
        }
        return new DeclaredType(path, status, type, quantity, site, copy);
    }

    /**
     * Returns the queried path.
     *
     * @return normalized path
     */
    @NotNull
    @Contract(pure = true)
    public XiniPath path() { return this.path; }

    /**
     * Returns the resolution status.
     *
     * @return undeclared, declared or invalid
     */
    @NotNull
    @Contract(pure = true)
    public Status status() { return this.status; }

    /**
     * Returns the resolved type.
     *
     * @return type including optionality exactly for {@link Status#DECLARED}, otherwise {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public XiniType type() { return this.type; }

    /**
     * Returns the declaration of the quantity type that the declaring annotation names.
     *
     * <p>Quantity types are nominal: a type is its declaration, not its name, base type and units. Two paths whose
     * {@link #type()} values are equal can therefore still name two different types, and a path annotated in two
     * files is declared once only when both annotations name the same declaration. The quantity type may be the
     * whole annotation or sit at any depth of it ({@code Q?}, {@code List<Q>}, {@code Map<string, Q>}).
     *
     * @return declaration of the named quantity type, or {@code null} when the annotation names none or the path is
     *         not declared
     */
    @Nullable
    @Contract(pure = true)
    public QuantityDeclaration quantity() { return this.quantity; }

    /**
     * Returns the first annotated occurrence.
     *
     * @return declaring site, or {@code null} exactly for {@link Status#UNDECLARED}
     */
    @Nullable
    @Contract(pure = true)
    public Declaration site() { return this.site; }

    /**
     * Returns later annotations that are malformed, unresolved or different.
     *
     * @return immutable rank-ordered list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<Declaration> dissenting() { return this.dissenting; }

    /**
     * Tests whether one occurrence carries a later incompatible annotation.
     *
     * <p>The private membership index keeps conformance linear in the number of occurrences while
     * {@link #dissenting()} preserves their deterministic rank order for callers.
     *
     * @param declaration occurrence to test
     * @return whether the occurrence is a dissenting annotation site
     * @throws NullPointerException if {@code declaration} is {@code null}
     * @deprecated internal to XINI and not meant for applications; it will be removed in 1.0
     */
    @ApiStatus.Internal
    @Deprecated(since = "0.2.0", forRemoval = true)
    public boolean isDissenting(@NotNull final Declaration declaration) {
        return this.dissentingSet.contains(Objects.requireNonNull(declaration, "declaration"));
    }

    /**
     * Reports whether the path has a usable declared type.
     *
     * @return whether {@link #status()} is {@link Status#DECLARED}
     */
    @Contract(pure = true)
    public boolean isDeclared() { return this.status == Status.DECLARED; }

    /**
     * Compares every result fact structurally.
     *
     * @param other value to compare
     * @return whether all facts are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final DeclaredType that && this.path.equals(that.path)
                && this.status == that.status && Objects.equals(this.type, that.type)
                && Objects.equals(this.quantity, that.quantity) && Objects.equals(this.site, that.site)
                && this.dissenting.equals(that.dissenting));
    }

    /**
     * Hashes the path, status, type, quantity declaration and declaring site.
     *
     * @return deterministic distributed hash
     */
    @Override
    public int hashCode() {
        int hash = this.path.hashCode();
        hash = 31 * hash + this.status.name().hashCode();
        hash = 31 * hash + Objects.hashCode(this.type);
        hash = 31 * hash + Objects.hashCode(this.quantity);
        return 31 * hash + Objects.hashCode(this.site);
    }

    /**
     * Returns a bounded path and its resolved state.
     *
     * @return bounded source-text-free summary
     */
    @NotNull
    @Override
    public String toString() {
        final String pathText = ModelReports.bounded(this.path.toString());
        return this.status == Status.DECLARED
                ? "DeclaredType[" + pathText + ": " + Objects.requireNonNull(this.type, "type").name() + ']'
                : "DeclaredType[" + pathText + ' ' + this.status.name().toLowerCase(java.util.Locale.ROOT) + ']';
    }
}
