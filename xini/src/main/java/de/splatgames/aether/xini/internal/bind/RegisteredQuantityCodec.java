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


package de.splatgames.aether.xini.internal.bind;

import de.splatgames.aether.xini.bind.XiniCodec;
import de.splatgames.aether.xini.bind.XiniDecodeException;
import de.splatgames.aether.xini.bind.XiniNode;
import de.splatgames.aether.xini.bind.XiniNodeWriter;
import de.splatgames.aether.xini.internal.failure.Bounded;
import de.splatgames.aether.xini.internal.bridge.NodeAccess;
import de.splatgames.aether.xini.internal.quantity.QuantityRecord;
import de.splatgames.aether.xini.internal.quantity.QuantityRecords;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Reads and writes a record that a loader registered for a quantity type.
 *
 * <p>The codecs that {@link de.splatgames.aether.xini.bind.XiniCodecs#quantityOf(String, Class)} creates wrap the same
 * {@link QuantityRecord}, so a registered record reads exactly as one given through binding options; only this
 * wrapper lives in the facade package, because the binding package keeps its codec classes to itself.
 *
 * @param <T> record type
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class RegisteredQuantityCodec<T extends Record> implements XiniCodec<T>, QuantityRecord.Wrapper {

    /**
     * Registered pair of type name and record.
     */
    @NotNull
    private final QuantityRecord<T> record;

    /**
     * Wraps one registration.
     *
     * @param record registered pair
     */
    private RegisteredQuantityCodec(@NotNull final QuantityRecord<T> record) {
        this.record = record;
    }

    /**
     * Returns the codec of the registration of one class.
     *
     * @param <T> requested class
     * @param records registrations of a state
     * @param type exact class
     * @return codec, or {@code null} when the class is not registered
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    @SuppressWarnings({"unchecked", "rawtypes"})
    public static <T> XiniCodec<T> find(@NotNull final QuantityRecords records, @NotNull final Class<T> type) {
        final QuantityRecord<?> record = Objects.requireNonNull(records, "records")
                .find(Objects.requireNonNull(type, "type"));
        return record == null ? null : (XiniCodec<T>) new RegisteredQuantityCodec(record);
    }

    /**
     * Reads the node as a quantity of the registered type and creates the record from its count.
     *
     * @param node node created by XINI
     * @return new record
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws XiniDecodeException if the node was not created by XINI
     * @throws RuntimeException if the node holds no quantity of the type, the count does not fit or the record
     *                          constructor throws
     */
    @NotNull
    @Override
    public T decode(@NotNull final XiniNode node) {
        Objects.requireNonNull(node, "node");
        if (!(node instanceof final NodeAccess access)) {
            throw new XiniDecodeException("built-in codecs decode only nodes created by XINI");
        }
        return this.record.decode(access);
    }

    /**
     * Writes the carrier of one record.
     *
     * @param value record to write
     * @param out node writer
     * @throws NullPointerException if an argument is {@code null}
     */
    @Override
    public void encode(@NotNull final T value, @NotNull final XiniNodeWriter out) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(out, "out").value(this.record.carrier(value));
    }

    /**
     * Returns the registered pair.
     *
     * @return pair of type name and record
     */
    @NotNull
    @Override
    public QuantityRecord<?> quantityRecord() {
        return this.record;
    }

    /**
     * Returns the two names of the registration.
     *
     * @return value-free summary
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniLoader.quantity(" + Bounded.head(this.record.typeName()) + ", "
                + Bounded.head(this.record.type().getName()) + ')';
    }
}
