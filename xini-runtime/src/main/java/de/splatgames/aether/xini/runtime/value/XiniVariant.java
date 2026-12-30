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

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Stores an immutable struct, enum variant, option, result or tuple carrier.
 *
 * <p>Factories charge the composite allocation before copying fields. The two fieldless structural values,
 * {@link #none()} and {@link #unit()}, are shared and uncharged. Cached depth and expanded weight let the model
 * boundary reject an oversized result before walking it.
 *
 * <h2>Thread safety</h2>
 * Instances own their field storage, are immutable and are safe to share between threads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class XiniVariant {

    /**
     * Classifies the six closed runtime variant representations.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Family {
        /**
         * A declared struct whose fields follow declaration order.
         */
        STRUCT,
        /**
         * A declared enum variant with a stable tag.
         */
        ENUM,
        /**
         * The built-in {@code Option} representation.
         */
        OPTION,
        /**
         * The built-in {@code Result} representation.
         */
        RESULT,
        /**
         * Unit or a positional tuple.
         */
        TUPLE,
        /**
         * A variant of the built-in enum {@code Value}, which {@code Section.get} builds: no type, the tag of the
         * variant and one field, its payload.
         */
        DYNAMIC
    }

    /**
     * Maximum number of fields in one runtime variant.
     */
    public static final int MAX_FIELDS = 65_536;

    /**
     * Stable tag of {@code None}.
     */
    public static final int NONE_TAG = 0;

    /**
     * Stable tag of {@code Some}.
     */
    public static final int SOME_TAG = 1;

    /**
     * Stable tag of {@code Ok}.
     */
    public static final int OK_TAG = 0;

    /**
     * Stable tag of {@code Err}.
     */
    public static final int ERR_TAG = 1;

    /**
     * Shared uncharged absent option.
     */
    @NotNull
    private static final XiniVariant NONE = new XiniVariant(
            Family.OPTION, null, NONE_TAG, "None", Elements.of(new Object[0], null));

    /**
     * Shared uncharged unit tuple.
     */
    @NotNull
    private static final XiniVariant UNIT = new XiniVariant(
            Family.TUPLE, null, 0, "", Elements.of(new Object[0], null));

    /**
     * Representation family.
     */
    @NotNull
    private final Family family;

    /**
     * Declared type of a struct or enum, otherwise {@code null}.
     */
    @Nullable
    private final XiniType type;

    /**
     * Stable variant tag.
     */
    private final int tag;

    /**
     * Struct type name, variant name or built-in constructor name.
     */
    @NotNull
    private final String name;

    /**
     * Fields, which are the field view as well.
     */
    @NotNull
    private final Elements fields;

    /**
     * Cached deterministic structural hash.
     */
    private final int hash;

    /**
     * Creates the carrier of validated representation state and computes its hash.
     *
     * @param family representation family
     * @param type declared type for structs and enums, otherwise {@code null}
     * @param tag stable tag
     * @param name constructor name
     * @param fields field storage
     */
    private XiniVariant(@NotNull final Family family, @Nullable final XiniType type, final int tag,
                        @NotNull final String name, @NotNull final Elements fields) {
        this.family = family;
        this.type = type;
        this.tag = tag;
        this.name = name;
        this.fields = fields;
        int accumulatedHash = Hashes.mix(0x73D2_A19B, family.name().hashCode());
        accumulatedHash = Hashes.mix(accumulatedHash, type == null ? 0 : type.hashCode());
        accumulatedHash = Hashes.mix(accumulatedHash, tag);
        accumulatedHash = Hashes.mix(accumulatedHash, name.hashCode());
        accumulatedHash = Hashes.mix(accumulatedHash, fields.structuralHash());
        this.hash = Hashes.finish(accumulatedHash, fields.size());
    }

    /**
     * Returns the shared uncharged absent option carrier.
     *
     * @return {@code None}
     */
    @NotNull
    @Contract(pure = true)
    public static XiniVariant none() {
        return NONE;
    }

    /**
     * Returns the shared uncharged unit tuple carrier.
     *
     * @return the zero-field tuple {@code ()}
     */
    @NotNull
    @Contract(pure = true)
    public static XiniVariant unit() {
        return UNIT;
    }

    /**
     * Validates and charges an option value.
     *
     * @param context active execution context
     * @param value present payload
     * @return a new {@code Some} carrier
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.runtime.AllocationLimitExceeded if allocation units are exhausted
     */
    @NotNull
    public static XiniVariant some(@NotNull final ExecutionContext context, @NotNull final Object value) {
        Objects.requireNonNull(value, "value");
        Charges.composite(context, 1L);
        context.checkpoint();
        return new XiniVariant(Family.OPTION, null, SOME_TAG, "Some", Elements.of(new Object[]{value}, context));
    }

    /**
     * Validates and charges a successful result value.
     *
     * @param context active execution context
     * @param value success payload
     * @return a new {@code Ok} carrier
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.runtime.AllocationLimitExceeded if allocation units are exhausted
     */
    @NotNull
    public static XiniVariant ok(@NotNull final ExecutionContext context, @NotNull final Object value) {
        Objects.requireNonNull(value, "value");
        Charges.composite(context, 1L);
        context.checkpoint();
        return new XiniVariant(Family.RESULT, null, OK_TAG, "Ok", Elements.of(new Object[]{value}, context));
    }

    /**
     * Validates and charges an unsuccessful result value.
     *
     * @param context active execution context
     * @param value error payload
     * @return a new {@code Err} carrier
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.runtime.AllocationLimitExceeded if allocation units are exhausted
     */
    @NotNull
    public static XiniVariant err(@NotNull final ExecutionContext context, @NotNull final Object value) {
        Objects.requireNonNull(value, "value");
        Charges.composite(context, 1L);
        context.checkpoint();
        return new XiniVariant(Family.RESULT, null, ERR_TAG, "Err", Elements.of(new Object[]{value}, context));
    }

    /**
     * Validates, charges and copies a positional tuple.
     *
     * @param context active execution context
     * @param elements tuple elements in positional order
     * @return a new tuple carrier
     * @throws NullPointerException if an argument or element is {@code null}
     * @throws IllegalArgumentException if the arity is below two, above {@link #MAX_FIELDS}, or changes while copied
     * @throws de.splatgames.aether.nodes.runtime.AllocationLimitExceeded if allocation units are exhausted
     */
    @NotNull
    public static XiniVariant tuple(@NotNull final ExecutionContext context, @NotNull final List<?> elements) {
        Objects.requireNonNull(elements, "elements");
        final int size = elements.size();
        if (size < 2 || size > MAX_FIELDS) {
            throw new IllegalArgumentException("tuple arity must be between 2 and " + MAX_FIELDS);
        }
        Charges.composite(context, size);
        context.checkpoint();
        return new XiniVariant(
                Family.TUPLE, null, 0, "", Elements.of(XiniList.copy(elements, size, "elements", context), context));
    }

    /**
     * Validates, charges and copies fields of a declared struct.
     *
     * @param context active execution context
     * @param type non-optional declared struct type
     * @param fields fields in declaration order
     * @return a new struct carrier
     * @throws NullPointerException if an argument or field is {@code null}
     * @throws IllegalArgumentException if the type or field count is invalid, or the source changes while copied
     * @throws de.splatgames.aether.nodes.runtime.AllocationLimitExceeded if allocation units are exhausted
     */
    @NotNull
    public static XiniVariant struct(@NotNull final ExecutionContext context, @NotNull final XiniType type,
                                     @NotNull final List<?> fields) {
        requireDeclaredType(type);
        Objects.requireNonNull(fields, "fields");
        final int size = fields.size();
        requireFieldCount(size);
        Charges.composite(context, size);
        context.checkpoint();
        return new XiniVariant(
                Family.STRUCT, type, 0, type.name(),
                Elements.of(XiniList.copy(fields, size, "fields", context), context));
    }

    /**
     * Validates, charges and copies fields of a declared enum variant.
     *
     * @param context active execution context
     * @param type non-optional declared enum type
     * @param tag non-negative stable variant tag
     * @param name non-empty variant name without an unpaired surrogate
     * @param fields payload fields in declaration order
     * @return a new enum-variant carrier
     * @throws NullPointerException if an argument or field is {@code null}
     * @throws IllegalArgumentException if type, tag, name or field count is invalid, or the source changes while copied
     * @throws de.splatgames.aether.nodes.runtime.AllocationLimitExceeded if allocation units are exhausted
     */
    @NotNull
    public static XiniVariant variant(@NotNull final ExecutionContext context, @NotNull final XiniType type,
                                      @Range(from = 0, to = MAX_FIELDS) final int tag, @NotNull final String name,
                                      @NotNull final List<?> fields) {
        requireDeclaredType(type);
        requireTag(tag);
        requireName(name);
        Objects.requireNonNull(fields, "fields");
        final int size = fields.size();
        requireFieldCount(size);
        Charges.composite(context, size);
        context.checkpoint();
        return new XiniVariant(
                Family.ENUM, type, tag, name, Elements.of(XiniList.copy(fields, size, "fields", context), context));
    }

    /**
     * Adopts fields produced by a boundary conversion without charging or copying.
     *
     * @param family representation family
     * @param type declared type, or {@code null} for a built-in family
     * @param tag stable tag
     * @param name constructor name
     * @param owned exclusively owned field storage
     * @return an immutable variant carrier
     */
    @NotNull
    static XiniVariant adopt(@NotNull final Family family, @Nullable final XiniType type, final int tag,
                             @NotNull final String name, @NotNull final Object[] owned) {
        return new XiniVariant(family, type, tag, name, Elements.of(owned, null));
    }

    /**
     * Returns the representation family.
     *
     * @return the family
     */
    @NotNull
    @Contract(pure = true)
    public Family family() {
        return this.family;
    }

    /**
     * Returns the declared type of a struct or enum.
     *
     * @return declared type, or {@code null} for option, result and tuple
     */
    @Nullable
    @Contract(pure = true)
    public XiniType type() {
        return this.type;
    }

    /**
     * Returns the stable constructor tag.
     *
     * @return family-specific tag
     */
    @Contract(pure = true)
    public int tag() {
        return this.tag;
    }

    /**
     * Returns the struct type, enum variant or built-in constructor name.
     *
     * @return the name, or the empty string for a tuple
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Returns the field count.
     *
     * @return number of fields
     */
    @Contract(pure = true)
    public int arity() {
        return this.fields.size();
    }

    /**
     * Returns a field for trusted Java-side indexing.
     *
     * @param index zero-based field index
     * @return stored carrier
     * @throws IndexOutOfBoundsException if {@code index} is outside the fields
     */
    @NotNull
    @Contract(pure = true)
    public Object field(final int index) {
        return this.fields.get(index);
    }

    /**
     * Returns a variant of the same constructor in which one field is replaced.
     *
     * <p>This variant does not change. The copy shares its storage with this variant except for one path of the storage
     * tree, so the cost grows with the logarithm of the field count. Nothing is charged: the caller charges the change
     * with {@link Charges#change(ExecutionContext, List)} first.
     *
     * @param index zero-based field index
     * @param value new field
     * @return the changed copy
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IndexOutOfBoundsException if {@code index} is outside the fields
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public XiniVariant with(final int index, @NotNull final Object value) {
        return new XiniVariant(this.family, this.type, this.tag, this.name, this.fields.with(index, value));
    }

    /**
     * Returns a constant-time unmodifiable field view.
     *
     * @return fields in declaration or positional order
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<Object> fields() {
        return this.fields;
    }

    /**
     * Reports whether this carrier is {@code None}.
     *
     * @return {@code true} exactly for the absent option
     */
    @Contract(pure = true)
    public boolean isNone() {
        return this.family == Family.OPTION && this.tag == NONE_TAG;
    }

    /**
     * Reports whether this carrier is {@code Some}.
     *
     * @return {@code true} exactly for a present option
     */
    @Contract(pure = true)
    public boolean isSome() {
        return this.family == Family.OPTION && this.tag == SOME_TAG;
    }

    /**
     * Reports whether this carrier is {@code Ok}.
     *
     * @return {@code true} exactly for a successful result
     */
    @Contract(pure = true)
    public boolean isOk() {
        return this.family == Family.RESULT && this.tag == OK_TAG;
    }

    /**
     * Reports whether this carrier is {@code Err}.
     *
     * @return {@code true} exactly for an unsuccessful result
     */
    @Contract(pure = true)
    public boolean isErr() {
        return this.family == Family.RESULT && this.tag == ERR_TAG;
    }

    /**
     * Returns the saturated expanded node count.
     *
     * @return one plus the expanded weights of all fields
     */
    @Contract(pure = true)
    public long weight() {
        return this.fields.compositeWeight();
    }

    /**
     * Returns the maximum carrier nesting depth.
     *
     * @return one plus the deepest field, or one for a fieldless value
     */
    @Contract(pure = true)
    public int depth() {
        return this.fields.compositeDepth();
    }

    /**
     * Compares representation metadata and fields without recursion.
     *
     * @param other value to compare
     * @return {@code true} for an equal carrier structure
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final XiniVariant that && this.hash == that.hash
                && Walk.javaEqual(this, that));
    }

    /**
     * Returns the cached deterministic structural hash.
     *
     * @return variant hash
     */
    @Override
    public int hashCode() {
        return this.hash;
    }

    /**
     * Returns a payload-free representation summary.
     *
     * @return family, constructor and field count without field values
     */
    @NotNull
    @Override
    public String toString() {
        final String constructor = switch (this.family) {
            case STRUCT -> this.name;
            case ENUM -> this.type.name() + "::" + this.name;
            case OPTION, RESULT -> this.name;
            case TUPLE -> "";
            case DYNAMIC -> "Value::" + this.name;
        };
        final String separator = constructor.isEmpty() ? "" : " " + constructor;
        final String fieldWord = this.fields.size() == 1 ? "field" : "fields";
        return "XiniVariant[" + this.family + separator + ", " + this.fields.size() + ' ' + fieldWord + ']';
    }

    /**
     * Validates a model type used by a struct or enum carrier.
     *
     * @param type candidate declared type
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if the type cannot represent a declared struct or enum
     */
    private static void requireDeclaredType(@NotNull final XiniType type) {
        Objects.requireNonNull(type, "type");
        if (type.isOptional() || type.kind() != XiniValueKind.TYPED
                || XiniType.PATH.equals(type) || XiniType.URI.equals(type)) {
            throw new IllegalArgumentException("type must be a non-optional declared struct or enum type");
        }
    }

    /**
     * Validates one stable enum tag.
     *
     * @param tag candidate tag
     * @throws IllegalArgumentException if {@code tag} is outside the supported range
     */
    private static void requireTag(final int tag) {
        if (tag < 0 || tag > MAX_FIELDS) {
            throw new IllegalArgumentException("tag must be between 0 and " + MAX_FIELDS);
        }
    }

    /**
     * Validates a non-empty name and its UTF-16 structure.
     *
     * @param name candidate name
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the name is empty or contains an unpaired surrogate
     */
    private static void requireName(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        if (name.isEmpty()) {
            throw new IllegalArgumentException("name must not be empty");
        }
        for (int index = 0; index < name.length(); index++) {
            final char current = name.charAt(index);
            if (Character.isHighSurrogate(current)) {
                if (index + 1 >= name.length() || !Character.isLowSurrogate(name.charAt(index + 1))) {
                    throw new IllegalArgumentException("name must not contain an unpaired surrogate");
                }
                index++;
            } else if (Character.isLowSurrogate(current)) {
                throw new IllegalArgumentException("name must not contain an unpaired surrogate");
            }
        }
    }

    /**
     * Validates one field count.
     *
     * @param fields field count
     * @throws IllegalArgumentException if the count exceeds {@link #MAX_FIELDS}
     */
    private static void requireFieldCount(final int fields) {
        if (fields > MAX_FIELDS) {
            throw new IllegalArgumentException("field count must not exceed " + MAX_FIELDS);
        }
    }
}
