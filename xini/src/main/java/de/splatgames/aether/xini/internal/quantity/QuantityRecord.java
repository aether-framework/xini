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

package de.splatgames.aether.xini.internal.quantity;

import de.splatgames.aether.xini.internal.bridge.NodeAccess;
import de.splatgames.aether.xini.internal.failure.Bounded;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.UndeclaredThrowableException;
import java.math.BigInteger;
import java.util.List;
import java.util.Objects;

/**
 * Pairs one quantity type name with an application record of exactly one integral component.
 *
 * <p>The pair is validated once, when it is made: the name must be one a quantity type can carry, the record must have
 * exactly one component of type {@code byte}, {@code short}, {@code int}, {@code long} or {@link BigInteger}, and its
 * canonical constructor and accessor must be reachable with the given lookup. Afterwards {@link #create(BigInteger)}
 * turns a count in base units into a record and {@link #count(Record)} turns it back.
 *
 * <p>Both codecs of the binding package and the registrations of a loader wrap a {@code QuantityRecord}, so a record
 * reads the same through either. {@link #toString()} shows the two names only: never a count.
 *
 * @param <T> record type
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class QuantityRecord<T extends Record> {

    /**
     * Java component types accepted, from narrowest to widest.
     */
    private static final List<Class<?>> COMPONENTS = List.of(
            byte.class, short.class, int.class, long.class, BigInteger.class);

    /**
     * Name of the quantity type.
     */
    @NotNull
    private final String typeName;

    /**
     * Application record class.
     */
    @NotNull
    private final Class<T> type;

    /**
     * Reflected single record component.
     */
    @NotNull
    private final RecordComponent component;

    /**
     * Canonical constructor taking the component.
     */
    @NotNull
    private final MethodHandle constructor;

    /**
     * Accessor of the component.
     */
    @NotNull
    private final MethodHandle accessor;

    /**
     * Stores an already validated pair.
     *
     * @param typeName quantity type name
     * @param type record class
     * @param component single component
     * @param constructor canonical constructor
     * @param accessor component accessor
     */
    private QuantityRecord(@NotNull final String typeName, @NotNull final Class<T> type,
                           @NotNull final RecordComponent component, @NotNull final MethodHandle constructor,
                           @NotNull final MethodHandle accessor) {
        this.typeName = typeName;
        this.type = type;
        this.component = component;
        this.constructor = constructor;
        this.accessor = accessor;
    }

    /**
     * Validates one pair of quantity type name and record.
     *
     * @param <T> record type
     * @param typeName name of the quantity type
     * @param type record class
     * @param lookup lookup that reaches the canonical constructor and the accessor
     * @return the validated pair
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the name is no quantity type name, the class is no record, the record has
     *                                  not exactly one component of an accepted type, or the constructor or accessor is
     *                                  not reachable with the lookup
     */
    @NotNull
    public static <T extends Record> QuantityRecord<T> of(@NotNull final String typeName,
                                                         @NotNull final Class<T> type,
                                                         @NotNull final MethodHandles.Lookup lookup) {
        Objects.requireNonNull(typeName, "typeName");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(lookup, "lookup");
        checkName(typeName);
        if (!type.isRecord()) {
            throw new IllegalArgumentException(Bounded.head(type.getName()) + " is not a record");
        }
        final RecordComponent[] components = type.getRecordComponents();
        if (components.length != 1 || !COMPONENTS.contains(components[0].getType())) {
            throw new IllegalArgumentException("record " + Bounded.head(type.getName())
                    + " must have exactly one component of type byte, short, int, long or java.math.BigInteger");
        }
        final RecordComponent single = components[0];
        try {
            final MethodHandle constructor = lookup.findConstructor(
                    type, MethodType.methodType(void.class, single.getType()));
            final MethodHandle accessor = lookup.findVirtual(
                    type, single.getName(), MethodType.methodType(single.getType()));
            return new QuantityRecord<>(typeName, type, single, constructor, accessor);
        } catch (final IllegalAccessException | NoSuchMethodException failure) {
            throw new IllegalArgumentException("record " + Bounded.head(type.getName())
                    + " is not reachable with the lookup; pass a lookup of its own package", failure);
        }
    }

    /**
     * Reports whether a class has the shape a quantity record needs, whatever its accessibility.
     *
     * @param type candidate class
     * @return whether it is a record with exactly one component of an accepted type
     * @throws NullPointerException if {@code type} is {@code null}
     */
    public static boolean fits(@NotNull final Class<?> type) {
        Objects.requireNonNull(type, "type");
        if (!type.isRecord()) {
            return false;
        }
        final RecordComponent[] components = type.getRecordComponents();
        return components.length == 1 && COMPONENTS.contains(components[0].getType());
    }

    /**
     * Checks that a text can name a quantity type.
     *
     * @param typeName candidate name
     * @throws NullPointerException if {@code typeName} is {@code null}
     * @throws IllegalArgumentException if the text cannot name a quantity type
     */
    public static void checkName(@NotNull final String typeName) {
        Objects.requireNonNull(typeName, "typeName");
        if (!QuantityDeclaration.isValidName(typeName)) {
            throw new IllegalArgumentException("not a quantity type name: "
                    + Bounded.head(Bounded.oneLine(typeName)));
        }
    }

    /**
     * Returns the name of the quantity type.
     *
     * @return type name
     */
    @NotNull
    public String typeName() {
        return this.typeName;
    }

    /**
     * Returns the record class.
     *
     * @return record class
     */
    @NotNull
    public Class<T> type() {
        return this.type;
    }

    /**
     * Returns the name of the single component.
     *
     * @return component name
     */
    @NotNull
    public String componentName() {
        return this.component.getName();
    }

    /**
     * Returns the Java type of the single component as source spells it.
     *
     * @return {@code byte}, {@code short}, {@code int}, {@code long} or {@code BigInteger}
     */
    @NotNull
    public String componentType() {
        return this.component.getType().getSimpleName();
    }

    /**
     * Reports whether the component holds every value of a quantity type's base type.
     *
     * @param quantity quantity type; an optional type stands for its non-optional form
     * @return whether every count of the type fits the component
     * @throws NullPointerException if {@code quantity} is {@code null}
     * @throws IllegalArgumentException if {@code quantity} is no quantity type
     */
    public boolean holds(@NotNull final XiniType quantity) {
        return COMPONENTS.indexOf(this.component.getType()) >= COMPONENTS.indexOf(narrowest(quantity));
    }

    /**
     * Returns the smallest Java component type that holds every value of a quantity type's base type.
     *
     * @param quantity quantity type; an optional type stands for its non-optional form
     * @return {@code byte}, {@code short}, {@code int}, {@code long} or {@code BigInteger}
     * @throws NullPointerException if {@code quantity} is {@code null}
     * @throws IllegalArgumentException if {@code quantity} is no quantity type
     */
    @NotNull
    public static String widerType(@NotNull final XiniType quantity) {
        return narrowest(quantity).getSimpleName();
    }

    /**
     * Returns the narrowest accepted Java type whose range covers the base type of a quantity type.
     *
     * @param quantity quantity type
     * @return accepted component class
     * @throws NullPointerException if {@code quantity} is {@code null}
     * @throws IllegalArgumentException if {@code quantity} is no quantity type
     */
    @NotNull
    private static Class<?> narrowest(@NotNull final XiniType quantity) {
        Objects.requireNonNull(quantity, "quantity");
        final XiniType plain = quantity.nonOptional();
        if (plain.kind() != XiniValueKind.QUANTITY) {
            throw new IllegalArgumentException("not a quantity type: " + Bounded.head(plain.name()));
        }
        final XiniType base = Objects.requireNonNull(plain.baseType(), "base type");
        final BigInteger min = base.minValue();
        final BigInteger max = base.maxValue();
        if (min == null || max == null) {
            return BigInteger.class;
        }
        for (int index = 0; index < COMPONENTS.size() - 1; index++) {
            final int bits = switch (index) {
                case 0 -> Byte.SIZE;
                case 1 -> Short.SIZE;
                case 2 -> Integer.SIZE;
                default -> Long.SIZE;
            };
            final BigInteger low = BigInteger.ONE.shiftLeft(bits - 1).negate();
            final BigInteger high = BigInteger.ONE.shiftLeft(bits - 1).subtract(BigInteger.ONE);
            if (min.compareTo(low) >= 0 && max.compareTo(high) <= 0) {
                return COMPONENTS.get(index);
            }
        }
        return BigInteger.class;
    }

    /**
     * Creates a record from a count in base units.
     *
     * @param count count in base units
     * @return new record
     * @throws NullPointerException if {@code count} is {@code null}
     * @throws ArithmeticException if the count does not fit the component
     * @throws RuntimeException if the record constructor throws; its exception is passed on unchanged
     */
    @NotNull
    public T create(@NotNull final BigInteger count) {
        Objects.requireNonNull(count, "count");
        final Class<?> carrier = this.component.getType();
        final Object argument;
        if (carrier == byte.class) {
            argument = count.byteValueExact();
        } else if (carrier == short.class) {
            argument = count.shortValueExact();
        } else if (carrier == int.class) {
            argument = count.intValueExact();
        } else if (carrier == long.class) {
            argument = count.longValueExact();
        } else {
            argument = count;
        }
        return this.type.cast(invoke(this.constructor, argument));
    }

    /**
     * Returns the count a record holds.
     *
     * @param value record of this pair's class
     * @return count in base units
     * @throws NullPointerException if {@code value} or its {@link BigInteger} component is {@code null}
     * @throws ClassCastException if {@code value} is not of this pair's class
     * @throws IllegalStateException if the accessor returns an object of another class than the component's
     * @throws RuntimeException if the accessor throws; its exception is passed on unchanged
     */
    @NotNull
    public BigInteger count(@NotNull final T value) {
        Objects.requireNonNull(value, "value");
        final Object component = invoke(this.accessor, this.type.cast(value));
        return switch (component) {
            case final BigInteger big -> big;
            case final Number number -> BigInteger.valueOf(number.longValue());
            case null -> throw new NullPointerException("the component of the record is null");
            default -> throw new IllegalStateException("unexpected component class");
        };
    }

    /**
     * Decodes one node that holds a quantity of this pair's type.
     *
     * @param node node created by XINI
     * @return new record
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws RuntimeException if the node holds no quantity of this type, the count does not fit or the constructor
     *                          throws
     */
    @NotNull
    public T decode(@NotNull final NodeAccess node) {
        return this.create(Objects.requireNonNull(node, "node").readQuantity(this.typeName).toBigInteger());
    }

    /**
     * Returns the value a codec writes for one record.
     *
     * @param value record of this pair's class
     * @return carrier of type name and count
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws ClassCastException if {@code value} is not of this pair's class
     */
    @NotNull
    public Carrier carrier(@NotNull final T value) {
        return new Carrier(this.typeName, this.count(value));
    }

    /**
     * Invokes one handle and passes unchecked exceptions on unchanged.
     *
     * @param handle constructor or accessor
     * @param argument single argument
     * @return result of the handle
     * @throws RuntimeException if the handle throws one
     * @throws UndeclaredThrowableException if the handle throws a checked exception
     */
    @Nullable
    private static Object invoke(@NotNull final MethodHandle handle, @NotNull final Object argument) {
        try {
            return handle.invoke(argument);
        } catch (final RuntimeException | Error failure) {
            throw failure;
        } catch (final Throwable failure) {
            throw new UndeclaredThrowableException(failure);
        }
    }

    /**
     * Compares the type name and the record class.
     *
     * @param other candidate
     * @return whether both pairs have the same name and class
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final QuantityRecord<?> that
                && this.typeName.equals(that.typeName) && this.type == that.type);
    }

    /**
     * Hashes the values compared by {@link #equals(Object)}.
     *
     * @return hash code
     */
    @Override
    public int hashCode() {
        return 31 * this.typeName.hashCode() + this.type.getName().hashCode();
    }

    /**
     * Returns the two names of the pair.
     *
     * @return type name and record class name
     */
    @NotNull
    @Override
    public String toString() {
        return "QuantityRecord[" + Bounded.head(this.typeName) + " -> " + Bounded.head(this.type.getName()) + ']';
    }

    /**
     * Marks a codec that reads and writes through one quantity record, whichever package declares it.
     *
     * <p>Binding asks for it to read a record map value through the codec instead of binding child sections, which it
     * does for every other record codec.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Wrapper {

        /**
         * Returns the wrapped pair.
         *
         * @return pair of type name and record
         */
        @NotNull
        QuantityRecord<?> quantityRecord();
    }

    /**
     * Carries a record's quantity from a codec to the writer, which resolves the type when the value is written.
     *
     * @param typeName name of the quantity type
     * @param count count in base units
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Carrier(@NotNull String typeName, @NotNull BigInteger count) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Carrier {
            Objects.requireNonNull(typeName, "typeName");
            Objects.requireNonNull(count, "count");
        }

        /**
         * Returns the type name only, since the count is a view of the value.
         *
         * @return value-free summary
         */
        @NotNull
        @Override
        public String toString() {
            return "QuantityRecord.Carrier[" + Bounded.head(this.typeName) + ']';
        }
    }
}
