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

package de.splatgames.aether.xini.model.type;

import de.splatgames.aether.nodes.source.ResourceId;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.text.Normalizer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Indexes the quantity-type declarations of one file.
 *
 * <p>Declarations remain in file order, including poisoned and duplicate declarations. Lookup normalizes a supplied
 * name to NFC and returns the first declaration of that name. A poisoned first declaration therefore shadows later
 * declarations and produces no fallback lookup. The index never resolves names from another file.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=quantityTypes :
 *         final ResourceId resource = ResourceId.parse("mem:/game.xini");
 *         final XiniType ticks = XiniType.quantity("Ticks", XiniType.LONG,
 *                 List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20)));
 *         final QuantityDeclaration declaration = new QuantityDeclaration(resource, "Ticks", false,
 *                 de.splatgames.aether.nodes.source.Span.of(0, 0, 32),
 *                 de.splatgames.aether.nodes.source.Span.of(0, 5, 10), XiniType.LONG,
 *                 List.of(new QuantityDeclaration.UnitSite("t",
 *                                 de.splatgames.aether.nodes.source.Span.of(0, 13, 14),
 *                                 de.splatgames.aether.nodes.source.Span.of(0, 17, 18), java.math.BigInteger.ONE),
 *                         new QuantityDeclaration.UnitSite("sec",
 *                                 de.splatgames.aether.nodes.source.Span.of(0, 20, 23),
 *                                 de.splatgames.aether.nodes.source.Span.of(0, 26, 29),
 *                                 java.math.BigInteger.valueOf(20))), ticks);
 *         final QuantityTypes quantities = QuantityTypes.of(resource, List.of(declaration));
 *         final QuantityDeclaration found = Objects.requireNonNull(quantities.find("Ticks"), "Ticks");
 *         return Objects.requireNonNull(found.type(), "Ticks.type").units();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Performance</h2>
 * Construction is linear in the declaration count. Name lookup is constant-time after NFC normalization, whose cost is
 * linear in the supplied name length.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Incoming declarations are copied and returned collections are immutable.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see QuantityDeclaration
 */
@ApiStatus.Experimental
public final class QuantityTypes {

    /**
     * Identity of the indexed file.
     */
    @NotNull
    private final ResourceId resource;

    /**
     * Declarations in source order.
     */
    @NotNull
    private final @Unmodifiable List<QuantityDeclaration> declarations;

    /**
     * First declaration by normalized name.
     */
    @NotNull
    private final Map<String, QuantityDeclaration> firstByName;

    /**
     * Stores validated immutable index state.
     *
     * @param resource indexed file
     * @param declarations copied declarations
     */
    private QuantityTypes(@NotNull final ResourceId resource,
                          @NotNull final List<QuantityDeclaration> declarations) {
        this.resource = resource;
        this.declarations = declarations;
        final Map<String, QuantityDeclaration> first = new HashMap<>();
        for (final QuantityDeclaration declaration : declarations) {
            first.putIfAbsent(declaration.name(), declaration);
        }
        this.firstByName = Map.copyOf(first);
    }

    /**
     * Returns an empty declaration index for one file.
     *
     * @param resource identity of the indexed file
     * @return a new empty index
     * @throws NullPointerException if {@code resource} is {@code null}
     */
    @NotNull
    @Contract(value = "null -> fail; _ -> new", pure = true)
    public static QuantityTypes empty(@NotNull final ResourceId resource) {
        return new QuantityTypes(Objects.requireNonNull(resource, "resource"), List.of());
    }

    /**
     * Builds a source-ordered declaration index for one file.
     *
     * <p>Duplicate names are retained. {@link #find(String)} returns their first occurrence, whether complete or
     * poisoned.
     *
     * @param resource identity of the indexed file
     * @param declarations declarations in source order
     * @return a new immutable index
     * @throws NullPointerException if an argument or declaration is {@code null}
     * @throws IllegalArgumentException if a declaration belongs to another resource
     */
    @NotNull
    @Contract(value = "null, _ -> fail; _, null -> fail; _, _ -> new", pure = true)
    public static QuantityTypes of(@NotNull final ResourceId resource,
                                   @NotNull final List<QuantityDeclaration> declarations) {
        Objects.requireNonNull(resource, "resource");
        final List<QuantityDeclaration> copied = List.copyOf(Objects.requireNonNull(declarations, "declarations"));
        for (final QuantityDeclaration declaration : copied) {
            if (!resource.equals(declaration.resource())) {
                throw new IllegalArgumentException("every declaration must belong to resource " + resource);
            }
        }
        return new QuantityTypes(resource, copied);
    }

    /**
     * Returns the identity of the indexed file.
     *
     * @return declaring resource identity
     */
    @NotNull
    @Contract(pure = true)
    public ResourceId resource() {
        return this.resource;
    }

    /**
     * Returns every declaration in file order, including poisoned duplicates.
     *
     * @return immutable declaration list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<QuantityDeclaration> declarations() {
        return this.declarations;
    }

    /**
     * Reports whether the file declares no quantity type.
     *
     * @return whether the declaration list is empty
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.declarations.isEmpty();
    }

    /**
     * Finds the first declaration of a name after normalizing the lookup spelling to NFC.
     *
     * <p>A poisoned declaration is returned rather than skipped. The result is {@code null} only when no declaration
     * has the normalized name.
     *
     * @param name exact name spelling in any Unicode normalization form
     * @return first matching declaration, or {@code null} when absent
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public QuantityDeclaration find(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return this.firstByName.get(Normalizer.normalize(name, Normalizer.Form.NFC));
    }

    /**
     * Compares the indexed resource and source-ordered declarations.
     *
     * @param other candidate object
     * @return whether both index values are equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof QuantityTypes that
                && this.resource.equals(that.resource) && this.declarations.equals(that.declarations));
    }

    /**
     * Hashes the indexed resource and source-ordered declarations.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.resource, this.declarations);
    }

    /**
     * Returns a bounded value-free index summary.
     *
     * @return resource identity and declaration count
     */
    @NotNull
    @Override
    public String toString() {
        return "QuantityTypes[resource=" + this.resource + ", declarations=" + this.declarations.size() + "]";
    }
}
