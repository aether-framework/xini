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

import de.splatgames.aether.xini.XiniSection;
import de.splatgames.aether.xini.XiniTypeToken;
import de.splatgames.aether.xini.bind.XiniCodec;
import de.splatgames.aether.xini.bind.XiniCodecs;
import de.splatgames.aether.xini.bind.XiniDecodeException;
import de.splatgames.aether.xini.bind.XiniNode;
import de.splatgames.aether.xini.bind.XiniNodeWriter;
import de.splatgames.aether.xini.internal.read.JavaTarget;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.Type;
import java.util.Objects;
import java.util.Optional;

/**
 * Reads a value through a {@link XiniTypeToken} by turning its type into the facade's existing reads.
 *
 * <p>A plain class is read with {@code get(path, Class)}, so a token over a class behaves exactly as the class getter.
 * A collection type becomes a composed codec read with {@code get(path, XiniCodec)}, whose element nodes carry their
 * positions, so a mismatch names the element (for example {@code s.matrix[1][0]}) and a secret stays masked. An outer
 * {@code Optional} maps absence to {@link Optional#empty()}.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class TypeTokenReads {

    /**
     * Prevents construction of the static helper.
     */
    private TypeTokenReads() {
    }

    /**
     * Reads a value through a token.
     *
     * @param <T> captured type
     * @param section reading section
     * @param path relative dotted path
     * @param token captured type
     * @param required whether absence fails instead of yielding {@code null}
     * @return read value, or {@code null} when the value is absent and not required
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the path is malformed or the innermost class has no conversion
     */
    @Nullable
    @SuppressWarnings("unchecked")
    public static <T> T read(@NotNull final XiniSection section, @NotNull final String path,
                             @NotNull final XiniTypeToken<T> token, final boolean required) {
        Objects.requireNonNull(section, "section");
        Objects.requireNonNull(path, "path");
        final Type type = Objects.requireNonNull(token, "token").type();
        if (TypeCodecs.isOptional(type)) {
            return (T) Optional.ofNullable(plain(section, path, TypeCodecs.argument(type), false));
        }
        return (T) plain(section, path, type, required);
    }

    /**
     * Reads a type without an outer {@code Optional}.
     *
     * @param section reading section
     * @param path relative dotted path
     * @param type class or collection type
     * @param required whether absence fails
     * @return read value, or {@code null} for an absent optional read
     * @throws IllegalArgumentException if the innermost class has no conversion
     */
    @Nullable
    private static Object plain(@NotNull final XiniSection section, @NotNull final String path,
                                @NotNull final Type type, final boolean required) {
        if (type instanceof final Class<?> plain) {
            return required ? section.get(path, plain) : section.find(path, plain);
        }
        final XiniCodec<?> codec = TypeCodecs.compose(type, TypeTokenReads::leaf);
        if (codec == null) {
            throw new IllegalArgumentException("unsupported type: " + type.getTypeName());
        }
        return required ? section.get(path, codec) : section.find(path, codec);
    }

    /**
     * Returns the codec of an innermost class: an enum, a class with a Java target, or a record a loader registers.
     *
     * @param type innermost class
     * @return codec, or {@code null} when no class getter reads the class
     */
    @Nullable
    @SuppressWarnings({"rawtypes", "unchecked"})
    private static XiniCodec<?> leaf(@NotNull final Class<?> type) {
        if (type.isEnum()) {
            return XiniCodecs.enumOf((Class) type);
        }
        if (JavaTarget.of(type) != null) {
            return new TargetCodec<>(type);
        }
        return type.isRecord() ? new RegisteredLeaf<>(type) : null;
    }

    /**
     * Reads a record element through the quantity registration of the loader that made the node.
     *
     * <p>The registration belongs to the configuration state, which the codec meets only when it decodes, so the
     * lookup happens per element. The codec serves reads only; it writes a value unchanged.
     *
     * @param <T> record class
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private static final class RegisteredLeaf<T> implements XiniCodec<T> {

        /**
         * Record class of the elements.
         */
        @NotNull
        private final Class<T> type;

        /**
         * Creates one lookup codec.
         *
         * @param type record class
         */
        RegisteredLeaf(@NotNull final Class<T> type) {
            this.type = type;
        }

        /**
         * Decodes one element through the registration of its record class.
         *
         * @param node element node
         * @return decoded record
         * @throws NullPointerException if {@code node} is {@code null}
         * @throws XiniDecodeException if the node is foreign or no quantity type is registered for the class
         */
        @NotNull
        @Override
        public T decode(@NotNull final XiniNode node) {
            Objects.requireNonNull(node, "node");
            if (!(node instanceof final NodeView view)) {
                throw new XiniDecodeException("built-in codecs decode only nodes created by XINI");
            }
            final XiniCodec<T> registered = RegisteredQuantityCodec.find(view.quantityRecords(), this.type);
            if (registered == null) {
                throw new XiniDecodeException("no quantity type is registered for the record `"
                        + this.type.getSimpleName() + '`');
            }
            return registered.decode(node);
        }

        /**
         * Writes a value unchanged; token reads never encode.
         *
         * @param value value to write
         * @param out destination writer
         * @throws NullPointerException if an argument is {@code null}
         */
        @Override
        public void encode(@NotNull final T value, @NotNull final XiniNodeWriter out) {
            Objects.requireNonNull(value, "value");
            Objects.requireNonNull(out, "out").value(value);
        }

        /**
         * Names the record class.
         *
         * @return debugging text
         */
        @NotNull
        @Override
        public String toString() {
            return "RegisteredLeaf[" + this.type.getName() + "]";
        }
    }
}
