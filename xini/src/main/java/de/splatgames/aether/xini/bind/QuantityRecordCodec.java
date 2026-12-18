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

package de.splatgames.aether.xini.bind;

import de.splatgames.aether.xini.internal.failure.Bounded;
import de.splatgames.aether.xini.internal.quantity.QuantityRecord;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Reads and writes an application record that holds the count of one named quantity type.
 *
 * <p>Writing produces a carrier of type name and count; the writer resolves the quantity type when the value is
 * written to a key.
 *
 * @param <T> record type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class QuantityRecordCodec<T extends Record> implements XiniCodec<T>, QuantityRecord.Wrapper {

    /**
     * Validated pair of type name and record.
     */
    @NotNull
    private final QuantityRecord<T> record;

    /**
     * Wraps a validated pair.
     *
     * @param record pair of type name and record
     * @throws NullPointerException if {@code record} is {@code null}
     */
    QuantityRecordCodec(@NotNull final QuantityRecord<T> record) {
        this.record = Objects.requireNonNull(record, "record");
    }

    /**
     * Reads the node as a quantity of the pair's type and creates the record from its count.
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
        return this.record.decode(XiniCodecs.access(node));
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
     * Returns the wrapped pair.
     *
     * @return pair of type name and record
     */
    @NotNull
    @Override
    public QuantityRecord<?> quantityRecord() {
        return this.record;
    }

    /**
     * Returns the codec factory and the two names.
     *
     * @return value-free summary
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniCodecs.quantityOf(" + Bounded.head(this.record.typeName()) + ", "
                + Bounded.head(this.record.type().getName()) + ')';
    }
}
