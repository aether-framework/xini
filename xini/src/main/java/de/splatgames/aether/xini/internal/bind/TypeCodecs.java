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
import de.splatgames.aether.xini.bind.XiniCodecs;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Checks generic Java types that a read or a binding accepts and composes their codecs.
 *
 * <p>An accepted type is a chain: {@code List<E>} and {@code Map<String, V>} wrap one inner type each, and the chain
 * ends in a class without type parameters. {@code Optional<E>} may stand only at the outermost place of a type token,
 * where it maps absence; inside a collection an absent element has no meaning. Type variables, wildcards, generic
 * arrays, raw collections and other parameterized types are refused, because none of them names one conversion.
 *
 * <p>Because the chain has one inner type per level, both the check and the composition are loops bounded by
 * {@link #MAX_DEPTH} collections, which lies below the binder's record depth.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class TypeCodecs {

    /**
     * Maximum number of nested collections in one type.
     */
    public static final int MAX_DEPTH = 16;

    /**
     * Prevents construction of the static helper.
     */
    private TypeCodecs() {
    }

    /**
     * Checks that a type token may name the type.
     *
     * @param type captured type
     * @throws NullPointerException if {@code type} is {@code null}
     * @throws IllegalArgumentException if the type is no accepted chain, naming the offending part
     */
    public static void check(@NotNull final Type type) {
        final String problem = walk(Objects.requireNonNull(type, "type"), true, new ArrayList<>());
        if (problem != null) {
            throw new IllegalArgumentException("unsupported type `" + type.getTypeName() + "`: " + problem);
        }
    }

    /**
     * Reports whether a type is {@code Optional<E>}.
     *
     * @param type checked type
     * @return whether the outermost class is {@link Optional}
     */
    public static boolean isOptional(@NotNull final Type type) {
        return type instanceof final ParameterizedType parameterized && parameterized.getRawType() == Optional.class;
    }

    /**
     * Returns the only type argument of a checked parameterized type.
     *
     * @param type checked {@code Optional<E>} or {@code List<E>}
     * @return the type argument
     * @throws IllegalArgumentException if the type is not parameterized
     */
    @NotNull
    public static Type argument(@NotNull final Type type) {
        if (type instanceof final ParameterizedType parameterized) {
            return parameterized.getActualTypeArguments()[0];
        }
        throw new IllegalArgumentException("not a parameterized type: " + type.getTypeName());
    }

    /**
     * Composes the codec of a collection chain.
     *
     * @param type collection type without {@code Optional}
     * @param leaf codec of the innermost class, returning {@code null} for a class it does not read
     * @return composed codec, or {@code null} when the type is no accepted chain or the leaf is not read
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static XiniCodec<?> compose(@NotNull final Type type,
                                       @NotNull final Function<Class<?>, XiniCodec<?>> leaf) {
        Objects.requireNonNull(leaf, "leaf");
        final List<Class<?>> chain = new ArrayList<>();
        if (walk(Objects.requireNonNull(type, "type"), false, chain) != null) {
            return null;
        }
        final XiniCodec<?> innermost = leaf.apply(chain.getLast());
        if (innermost == null) {
            return null;
        }
        XiniCodec<?> codec = innermost;
        for (int index = chain.size() - 2; index >= 0; index--) {
            codec = chain.get(index) == List.class ? XiniCodecs.listOf((XiniCodec) codec)
                    : XiniCodecs.mapOf((XiniCodec) codec);
        }
        return codec;
    }

    /**
     * Walks the chain of a type from the outside in.
     *
     * @param type walked type
     * @param token whether the type is the argument of a type token, where an outer {@code Optional} is allowed
     * @param chain receives {@link List} or {@link Map} per collection level, then the innermost class
     * @return why the type is refused, or {@code null} when it is accepted
     */
    @Nullable
    private static String walk(@NotNull final Type type, final boolean token, @NotNull final List<Class<?>> chain) {
        Type current = type;
        boolean outermost = true;
        int depth = 0;
        while (true) {
            if (current instanceof final Class<?> leaf) {
                if (leaf == List.class || leaf == Map.class || leaf == Optional.class
                        || leaf.getTypeParameters().length > 0) {
                    return "the raw class `" + leaf.getName() + "` names no element type";
                }
                chain.add(leaf);
                return null;
            }
            if (!(current instanceof final ParameterizedType parameterized)) {
                return "`" + current.getTypeName() + "` is no concrete type";
            }
            final Type raw = parameterized.getRawType();
            final Type[] arguments = parameterized.getActualTypeArguments();
            if (raw == Optional.class) {
                if (!token || !outermost) {
                    return "`Optional` is allowed only as the outermost type";
                }
                current = arguments[0];
            } else if (raw == List.class) {
                chain.add(List.class);
                depth++;
                current = arguments[0];
            } else if (raw == Map.class) {
                if (arguments[0] != String.class) {
                    return "a map key must be `String`";
                }
                chain.add(Map.class);
                depth++;
                current = arguments[1];
            } else {
                return "only `List`, `Map` and `Optional` may carry type arguments";
            }
            if (depth > MAX_DEPTH) {
                return "more than " + MAX_DEPTH + " nested collections";
            }
            outermost = false;
        }
    }
}
