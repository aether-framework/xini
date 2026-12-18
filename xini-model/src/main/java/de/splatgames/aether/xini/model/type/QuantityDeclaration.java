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
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.math.BigInteger;
import java.text.Normalizer;
import java.util.List;
import java.util.Objects;

/**
 * Describes one source declaration of a file-scoped quantity type.
 *
 * <p>A declaration retains source order and source spans even when an error prevents construction of its
 * {@link #type()}. Such a declaration is poisoned and remains discoverable by name, so a key annotation that uses it
 * does not produce a second unknown-type diagnostic. A null unit factor likewise means that factor resolution failed.
 * Names are normalized before instances are created and therefore always use NFC.
 *
 * <h2>Identity</h2>
 * The resource and normalized name identify where the nominal type was declared. The represented {@link XiniType}
 * remains structurally equal by its own contract; callers that need nominal identity retain the declaration.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. The unit list is copied on construction and is immutable.
 *
 * @param resource identity of the declaring file
 * @param name normalized quantity-type name
 * @param isPublic whether the declaration carries {@code pub}
 * @param span complete declaration span
 * @param nameSpan declaration-name span
 * @param baseType resolved integer base type, or {@code null} after an invalid base annotation
 * @param units source-ordered unit sites
 * @param type complete quantity type, or {@code null} when the declaration is poisoned
 * @author Erik Pförtner
 * @since 0.1.0
 * @see QuantityTypes
 */
@ApiStatus.Experimental
public record QuantityDeclaration(@NotNull ResourceId resource, @NotNull String name, boolean isPublic,
                                  @NotNull Span span, @NotNull Span nameSpan, @Nullable XiniType baseType,
                                  @NotNull @Unmodifiable List<UnitSite> units, @Nullable XiniType type) {

    /**
     * Copies source sites and validates the relation between a complete type and its declaration.
     *
     * @throws NullPointerException if a required component or unit site is {@code null}
     * @throws IllegalArgumentException if the name is empty or not NFC, or a non-null type does not represent the
     *         declaration exactly
     */
    @SuppressWarnings("RequireJavadocComplete")
    public QuantityDeclaration {
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(nameSpan, "nameSpan");
        units = List.copyOf(Objects.requireNonNull(units, "units"));
        if (name.isEmpty() || !Normalizer.isNormalized(name, Normalizer.Form.NFC)) {
            throw new IllegalArgumentException("name must be non-empty NFC text");
        }
        if (type != null) {
            if (type.kind() != XiniValueKind.QUANTITY || type.isOptional() || !type.name().equals(name)
                    || !Objects.equals(baseType, type.baseType()) || !matches(units, type.units())) {
                throw new IllegalArgumentException("type must represent the declaration exactly");
            }
        }
    }

    /**
     * Reports whether declaration errors prevented construction of a quantity type.
     *
     * @return {@code true} exactly when {@link #type()} is {@code null}
     */
    @Contract(pure = true)
    public boolean isPoisoned() {
        return this.type == null;
    }

    /**
     * Reports whether a name can be passed to {@link XiniType#quantity(String, XiniType, List)}.
     *
     * <p>The name must be a non-wildcard NFC script identifier and must not be a built-in spelling, {@code List} or
     * {@code Map}. Script prelude names and reserved words are declaration-context rules and are checked separately.
     *
     * @param name name to inspect
     * @return whether the quantity-type factory accepts the name itself
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isValidName(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return XiniType.isTypeName(name) && XiniType.builtIn(name) == null
                && !"List".equals(name) && !"Map".equals(name);
    }

    /**
     * Returns a bounded source-value-free declaration summary.
     *
     * @return normalized name, visibility, unit count and poison state
     */
    @NotNull
    @Override
    public String toString() {
        return "QuantityDeclaration[name=" + preview(this.name) + ", public=" + this.isPublic
                + ", units=" + this.units.size() + ", poisoned=" + this.isPoisoned() + "]";
    }

    /**
     * Compares source sites with a complete type's unit sequence.
     *
     * @param sites declaration sites
     * @param represented represented units
     * @return whether every name and non-null factor agrees in order
     */
    private static boolean matches(@NotNull final List<UnitSite> sites,
                                   @NotNull final List<XiniUnit> represented) {
        if (sites.size() != represented.size()) {
            return false;
        }
        for (int index = 0; index < sites.size(); index++) {
            final UnitSite site = sites.get(index);
            final XiniUnit unit = represented.get(index);
            if (site.factor == null || !site.name.equals(unit.name()) || !site.factor.equals(unit.factor())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Bounds a normalized name without splitting a surrogate pair.
     *
     * @param text normalized name
     * @return at most 64 UTF-16 units followed by an omission marker when shortened
     */
    @NotNull
    private static String preview(@NotNull final String text) {
        if (text.length() <= 64) {
            return text;
        }
        int end = 64;
        if (Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end) + "...";
    }

    /**
     * Retains the source location and resolved factor of one declared unit.
     *
     * <p>A null factor denotes a failed or dependency-poisoned factor. It is not a sentinel numeric value. Unit names
     * come from syntax that admits ASCII letters and are retained case-exactly.
     *
     * @param name case-exact unit name
     * @param nameSpan unit-name span
     * @param factorSpan factor-token span
     * @param factor positive factor in base units, or {@code null} when unresolved
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public record UnitSite(@NotNull String name, @NotNull Span nameSpan, @NotNull Span factorSpan,
                           @Nullable BigInteger factor) {

        /**
         * Validates the retained name, spans and optional positive factor.
         *
         * @throws NullPointerException if {@code name}, {@code nameSpan} or {@code factorSpan} is {@code null}
         * @throws IllegalArgumentException if {@code name} is empty or {@code factor} is not positive
         */
        @SuppressWarnings("RequireJavadocComplete")
        public UnitSite {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(nameSpan, "nameSpan");
            Objects.requireNonNull(factorSpan, "factorSpan");
            if (name.isEmpty()) {
                throw new IllegalArgumentException("name must not be empty");
            }
            if (factor != null && factor.signum() <= 0) {
                throw new IllegalArgumentException("factor must be positive");
            }
        }
    }
}
