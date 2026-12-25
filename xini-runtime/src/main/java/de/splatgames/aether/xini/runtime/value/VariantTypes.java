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

package de.splatgames.aether.xini.runtime.value;

import de.splatgames.aether.xini.model.type.XiniType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Resolves field layouts at the boundary between declared model types and runtime variants.
 *
 * <p>The runtime remains independent of declaration storage. Hosts provide a resolver built from checked declarations;
 * callers that have no declared layouts use {@link #NONE}. A {@code null} result means that the declared type or
 * variant name is unknown.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@FunctionalInterface
public interface VariantTypes {

    /**
     * Resolver that recognizes no declared layout.
     */
    @NotNull
    VariantTypes NONE = (@NotNull final XiniType declared, @NotNull final String variant) -> {
        Objects.requireNonNull(declared, "declared");
        Objects.requireNonNull(variant, "variant");
        return null;
    };

    /**
     * Resolves one struct or enum-variant layout.
     *
     * @param declared non-optional declared type
     * @param variant struct type name or enum variant name
     * @return immutable layout, or {@code null} when unknown
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    Layout layout(@NotNull final XiniType declared, @NotNull final String variant);

    /**
     * Returns the resolver for the type of one field.
     *
     * <p>A key type names a declared type without the file that declares it, and two files may use one name for
     * different types. A resolver that answers for one declaration returns here the one for the declaration its field
     * names. A resolver that looks types up by name alone answers for its fields as well and need not override this.
     *
     * <p>An override returns the same object for the same field every time: a value that occurs several times in one
     * conversion is converted once for each resolver.
     *
     * @param declared non-optional declared type, for which {@link #layout} knows {@code variant}
     * @param variant struct type name or enum variant name
     * @param index number of the field, beginning with zero
     * @return resolver for the declared type the field contains, by default this resolver
     * @since 0.2.0
     */
    @NotNull
    default VariantTypes field(@NotNull final XiniType declared, @NotNull final String variant, final int index) {
        return this;
    }

    /**
     * Describes the ordered field types and stable tag of a declared layout.
     *
     * @param isStruct whether the layout is the declared struct itself
     * @param tag stable enum tag, or zero for a struct
     * @param fieldTypes non-optional field types in declaration order
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Layout(boolean isStruct, @Range(from = 0, to = XiniVariant.MAX_FIELDS) int tag,
                  @NotNull @Unmodifiable List<XiniType> fieldTypes) {

        /**
         * Validates and defensively copies a declared layout.
         *
         * @throws NullPointerException if {@code fieldTypes} or an element is {@code null}
         * @throws IllegalArgumentException if the tag or field count is out of range or a field type is optional
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Layout {
            Objects.requireNonNull(fieldTypes, "fieldTypes");
            if (tag < 0 || tag > XiniVariant.MAX_FIELDS) {
                throw new IllegalArgumentException("tag must be between 0 and " + XiniVariant.MAX_FIELDS);
            }
            if (fieldTypes.size() > XiniVariant.MAX_FIELDS) {
                throw new IllegalArgumentException("field type count must not exceed " + XiniVariant.MAX_FIELDS);
            }
            final List<XiniType> copied = new ArrayList<>(fieldTypes.size());
            int index = 0;
            for (final XiniType fieldType : fieldTypes) {
                final XiniType checked = Objects.requireNonNull(fieldType, "fieldTypes[" + index + "]");
                if (checked.isOptional()) {
                    throw new IllegalArgumentException("fieldTypes[" + index + "] must not be optional");
                }
                copied.add(checked);
                index++;
            }
            if (copied.size() != fieldTypes.size()) {
                throw new IllegalArgumentException("fieldTypes changed while copied");
            }
            fieldTypes = List.copyOf(copied);
        }
    }
}
