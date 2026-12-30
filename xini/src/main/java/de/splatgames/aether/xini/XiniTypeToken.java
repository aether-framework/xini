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

package de.splatgames.aether.xini;

import de.splatgames.aether.xini.internal.bind.TypeCodecs;
import org.jetbrains.annotations.NotNull;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;

/**
 * Captures a generic Java type for a read, for example {@code new XiniTypeToken<List<List<Integer>>>() { }}.
 *
 * <p>A {@link Class} cannot say {@code List<List<Integer>>}. A token can: an anonymous subclass names the type as its
 * type argument, and the constructor reads it back from the subclass's generic signature. The token calls no
 * constructor, opens no member and keeps no reference to a value; it holds only the captured {@link Type}.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=readTypeToken :
 * final XiniConfig config = Xini.parse("#xini 1\n[s]\nmatrix: List<List<int>> = [[1], [2, 3]]\n");
 * final List<List<Integer>> matrix = config.get("s.matrix",
 *         new XiniTypeToken<List<List<Integer>>>() { });
 * return matrix;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Accepted types</h2>
 * <ul>
 *   <li>every class that {@link XiniSection#get(String, Class)} accepts; a token over a class reads exactly as that
 *   getter does;</li>
 *   <li>{@code List<E>} and {@code Map<String, V>} of accepted types, nested to a depth of 16 collections; the
 *   innermost class is an enum, a class with a typed getter, or a record the loader registers for a quantity
 *   type, raw if it is generic. A {@code long} inside a collection also reads a {@code size}, in bytes;</li>
 *   <li>{@code Optional<E>} as the outermost type only: {@link XiniSection#get(String, XiniTypeToken)} returns
 *   {@code Optional.empty()} for an absent key instead of failing.</li>
 * </ul>
 * <p>A type variable, a wildcard, a generic array, a raw collection, a map whose key is not {@code String}, an
 * {@code Optional} inside a collection, another parameterized type, or more than 16 nested collections are refused
 * with {@link IllegalArgumentException} when the token is made. A subclass that gives no type argument, or that is not
 * a direct subclass of the token, is refused with {@link IllegalStateException}.
 *
 * <h2>Equality</h2>
 * <p>A token has no value equality: two tokens over one type are not equal. Compare {@link #type()} instead.
 *
 * <h2>Thread safety</h2>
 * <p>A token is immutable and thread-safe; one instance may be kept in a constant and reused for every read.
 *
 * @param <T> the captured type
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniSection#get(String, XiniTypeToken)
 * @see XiniSection#find(String, XiniTypeToken)
 */
public abstract class XiniTypeToken<T> {

    /**
     * Captured type argument.
     */
    @NotNull
    private final Type type;

    /**
     * Captures the type argument of the anonymous subclass.
     *
     * @throws IllegalStateException if the subclass is not a direct subclass that gives a type argument
     * @throws IllegalArgumentException if the captured type is no accepted type
     */
    protected XiniTypeToken() {
        final Type superclass = this.getClass().getGenericSuperclass();
        if (!(superclass instanceof final ParameterizedType parameterized)
                || parameterized.getRawType() != XiniTypeToken.class) {
            throw new IllegalStateException("a type token is made as `new XiniTypeToken<Type>() { }`; "
                    + this.getClass().getName() + " gives no type argument");
        }
        final Type captured = parameterized.getActualTypeArguments()[0];
        TypeCodecs.check(captured);
        this.type = captured;
    }

    /**
     * Returns the captured type.
     *
     * @return a parameterized type or a class
     */
    @NotNull
    public final Type type() {
        return this.type;
    }

    /**
     * Names the captured type.
     *
     * @return {@code XiniTypeToken<}, the type name and {@code >}
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniTypeToken<" + this.type.getTypeName() + '>';
    }
}
