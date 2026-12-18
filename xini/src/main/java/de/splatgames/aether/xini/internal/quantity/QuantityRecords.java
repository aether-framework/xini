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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.xini.diagnostic.XiniBindCodes;
import de.splatgames.aether.xini.internal.failure.Bounded;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.XiniType;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Holds the quantity records a loader registered, unique by type name and by record class, in registration order.
 *
 * <p>The set is immutable; {@link #with(QuantityRecord)} returns a copy. It travels from the loader settings into every
 * published state, so that a read from a snapshot finds the same registrations as a read from the configuration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class QuantityRecords {

    /**
     * Largest number of registrations of one loader.
     */
    public static final int MAX_RECORDS = 1_024;

    /**
     * Set without registrations.
     */
    @NotNull
    private static final QuantityRecords EMPTY = new QuantityRecords(List.of());

    /**
     * Registrations in registration order.
     */
    @NotNull
    private final @Unmodifiable List<QuantityRecord<?>> records;

    /**
     * Stores an already validated list.
     *
     * @param records registrations
     */
    private QuantityRecords(@NotNull final List<QuantityRecord<?>> records) {
        this.records = List.copyOf(records);
    }

    /**
     * Returns the set without registrations.
     *
     * @return empty set
     */
    @NotNull
    public static QuantityRecords empty() {
        return EMPTY;
    }

    /**
     * Returns a copy with one more registration.
     *
     * @param record new registration
     * @return a new set
     * @throws NullPointerException if {@code record} is {@code null}
     * @throws IllegalArgumentException if its type name or its record class is registered already, or the set holds
     *                                  {@value #MAX_RECORDS} registrations
     */
    @NotNull
    public QuantityRecords with(@NotNull final QuantityRecord<?> record) {
        Objects.requireNonNull(record, "record");
        if (this.find(record.typeName()) != null) {
            throw new IllegalArgumentException("quantity type " + Bounded.head(record.typeName())
                    + " is registered already");
        }
        if (this.find(record.type()) != null) {
            throw new IllegalArgumentException("record " + Bounded.head(record.type().getName())
                    + " is registered already");
        }
        if (this.records.size() == MAX_RECORDS) {
            throw new IllegalArgumentException("at most " + MAX_RECORDS + " quantity records may be registered");
        }
        final List<QuantityRecord<?>> copy = new ArrayList<>(this.records);
        copy.add(record);
        return new QuantityRecords(copy);
    }

    /**
     * Finds the registration of one exact record class.
     *
     * @param type class
     * @return registration, or {@code null}
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @Nullable
    public QuantityRecord<?> find(@NotNull final Class<?> type) {
        Objects.requireNonNull(type, "type");
        for (final QuantityRecord<?> record : this.records) {
            if (record.type() == type) {
                return record;
            }
        }
        return null;
    }

    /**
     * Finds the registration of one quantity type name.
     *
     * @param typeName type name
     * @return registration, or {@code null}
     * @throws NullPointerException if {@code typeName} is {@code null}
     */
    @Nullable
    public QuantityRecord<?> find(@NotNull final String typeName) {
        Objects.requireNonNull(typeName, "typeName");
        for (final QuantityRecord<?> record : this.records) {
            if (record.typeName().equals(typeName)) {
                return record;
            }
        }
        return null;
    }

    /**
     * Reports whether nothing is registered.
     *
     * @return whether the set is empty
     */
    public boolean isEmpty() {
        return this.records.isEmpty();
    }

    /**
     * Returns the registrations in registration order.
     *
     * @return unmodifiable list
     */
    @NotNull
    public @Unmodifiable List<QuantityRecord<?>> all() {
        return this.records;
    }

    /**
     * Reports every quantity type of a state whose base type a registered record cannot hold.
     *
     * <p>Declarations are visited in the order of {@link PublishedState#declaredQuantities(Cancellation)}: the root
     * file first, then the graph order. Two declarations of one name give two errors. Cancellation is checked once per
     * declaration.
     *
     * @param state provisional state of a load
     * @param cancellation cooperative cancellation token
     * @return errors {@code XINI5056}, possibly none
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public List<Diagnostic> check(@NotNull final PublishedState state, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(cancellation, "cancellation");
        if (this.records.isEmpty()) {
            return List.of();
        }
        final List<Diagnostic> errors = new ArrayList<>();
        for (final QuantityDeclaration declaration : state.declaredQuantities(cancellation).declarations()) {
            cancellation.checkCancelled();
            final XiniType type = Objects.requireNonNull(declaration.type(), "type");
            final QuantityRecord<?> record = this.find(type.name());
            if (record != null && !record.holds(type)) {
                errors.add(tooNarrow(declaration, type, record));
            }
        }
        return List.copyOf(errors);
    }

    /**
     * Creates the error of one declaration that a registered record cannot hold.
     *
     * @param declaration declaration of the quantity type
     * @param type its type
     * @param record registered record
     * @return one error at the type's name
     */
    @NotNull
    private static Diagnostic tooNarrow(@NotNull final QuantityDeclaration declaration, @NotNull final XiniType type,
                                        @NotNull final QuantityRecord<?> record) {
        final XiniType base = Objects.requireNonNull(type.baseType(), "base type");
        return Diagnostic.builder(XiniBindCodes.QUANTITY_RECORD_TOO_NARROW,
                        XiniBindCodes.QUANTITY_RECORD_TOO_NARROW.message(
                                Arg.type("record", Bounded.head(record.type().getName())),
                                Arg.type("type", Bounded.head(type.name())),
                                Arg.code("component", Bounded.head(record.componentName())),
                                Arg.type("java", record.componentType()),
                                Arg.type("base", Bounded.head(base.name()))))
                .primary(declaration.nameSpan(), "declared here")
                .help("declare the component as `" + QuantityRecord.widerType(type) + '`')
                .build();
    }

    /**
     * Compares the registrations in order.
     *
     * @param other candidate
     * @return whether both sets hold equal registrations in the same order
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final QuantityRecords that && this.records.equals(that.records));
    }

    /**
     * Hashes the registrations in order.
     *
     * @return hash code
     */
    @Override
    public int hashCode() {
        return this.records.hashCode();
    }

    /**
     * Returns the number of registrations.
     *
     * @return value-free summary
     */
    @NotNull
    @Override
    public String toString() {
        return "QuantityRecords[" + this.records.size() + ']';
    }
}
