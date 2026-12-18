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
import de.splatgames.aether.xini.internal.quantity.QuantityTyped;
import de.splatgames.aether.xini.model.value.XiniQuantity;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Reads and writes quantities of one named quantity type.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class QuantityCodec implements XiniCodec<XiniQuantity>, QuantityTyped {

    /**
     * Name of the quantity type.
     */
    @NotNull
    private final String typeName;

    /**
     * Stores a validated type name.
     *
     * @param typeName name of the quantity type
     * @throws NullPointerException if {@code typeName} is {@code null}
     * @throws IllegalArgumentException if the text cannot name a quantity type
     */
    QuantityCodec(@NotNull final String typeName) {
        QuantityRecord.checkName(typeName);
        this.typeName = typeName;
    }

    /**
     * Reads the node as a quantity of this codec's type.
     *
     * @param node node created by XINI
     * @return the quantity
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws XiniDecodeException if the node was not created by XINI
     * @throws RuntimeException if the node holds no quantity of this type
     */
    @NotNull
    @Override
    public XiniQuantity decode(@NotNull final XiniNode node) {
        Objects.requireNonNull(node, "node");
        return XiniCodecs.access(node).readQuantity(this.typeName);
    }

    /**
     * Writes one quantity of this codec's type.
     *
     * @param value quantity to write
     * @param out node writer
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the quantity has another type name
     */
    @Override
    public void encode(@NotNull final XiniQuantity value, @NotNull final XiniNodeWriter out) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(out, "out");
        if (!value.type().name().equals(this.typeName)) {
            throw new IllegalArgumentException("the quantity has type " + Bounded.head(value.type().name())
                    + ", not " + Bounded.head(this.typeName));
        }
        out.value(value);
    }

    /**
     * Returns the name of the quantity type.
     *
     * @return quantity type name
     */
    @NotNull
    @Override
    public String quantityTypeName() {
        return this.typeName;
    }

    /**
     * Returns the codec factory and the type name.
     *
     * @return value-free summary
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniCodecs.quantity(" + Bounded.head(this.typeName) + ')';
    }
}
