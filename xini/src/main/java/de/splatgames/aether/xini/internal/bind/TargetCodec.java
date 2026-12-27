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
import de.splatgames.aether.xini.internal.bridge.NodeAccess;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Reads one element of a nested list with the same conversion that a single list uses.
 *
 * <p>The codec takes every class that {@link de.splatgames.aether.xini.internal.read.JavaTarget#of} knows, so that a
 * list of lists binds every element type that a list binds. It is used for list elements only.
 *
 * @param <T> element type
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class TargetCodec<T> implements XiniCodec<T> {

    /**
     * The element class.
     */
    @NotNull
    private final Class<T> type;

    /**
     * Whether the lenient conversion rule applies, which binding uses for enums under relaxed enum matching.
     */
    private final boolean lenient;

    /**
     * Creates one strict element codec.
     *
     * @param type element class
     * @throws NullPointerException if {@code type} is {@code null}
     */
    TargetCodec(@NotNull final Class<T> type) {
        this(type, false);
    }

    /**
     * Creates one element codec.
     *
     * @param type element class
     * @param lenient whether the lenient conversion rule applies
     * @throws NullPointerException if {@code type} is {@code null}
     */
    TargetCodec(@NotNull final Class<T> type, final boolean lenient) {
        this.type = Objects.requireNonNull(type, "type");
        this.lenient = lenient;
    }

    /**
     * Reads the element through the node of this library.
     *
     * @param node the node
     * @return the converted element
     * @throws NullPointerException if {@code node} is {@code null}
     * @throws XiniDecodeException if the node was not created by this library
     */
    @NotNull
    @Override
    public T decode(@NotNull final XiniNode node) {
        Objects.requireNonNull(node, "node");
        if (node instanceof final NodeAccess access) {
            return access.read(this.type, this.lenient);
        }
        throw new XiniDecodeException("built-in codecs decode only nodes created by XINI");
    }

    /**
     * Writes the element unchanged.
     *
     * @param value the element
     * @param out the destination
     * @throws NullPointerException if an argument is {@code null}
     */
    @Override
    public void encode(@NotNull final T value, @NotNull final XiniNodeWriter out) {
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(out, "out").value(value);
    }

    /**
     * Describes the codec.
     *
     * @return the element class
     */
    @NotNull
    @Override
    public String toString() {
        return "TargetCodec[" + this.type.getName() + "]";
    }
}
