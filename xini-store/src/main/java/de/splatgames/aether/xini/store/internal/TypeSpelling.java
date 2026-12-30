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

package de.splatgames.aether.xini.store.internal;

import de.splatgames.aether.xini.model.type.AnnotationNames;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Predicate;

/**
 * Spells a type as the annotation of a key.
 *
 * <p>An optional type is its inner type and {@code ?}, a list is {@code List<element>}, a map is
 * {@code Map<string, value>}, and a quantity type is written under the name the caller supplies, because the name that
 * means the type depends on the file: a flattened document renames equally named types, and an edited file can need a
 * module qualifier. The walk follows the element and value types in a loop with a stack of closing parts, so a type
 * nested as deep as the language allows needs no recursion.
 *
 * <p>The type has no state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class TypeSpelling {

    /**
     * The path of the built-in types, up to the name.
     *
     * @since 0.2.0
     */
    private static final String PATH = AnnotationNames.PRELUDE + "::";

    /**
     * Prevents construction of the stateless namespace.
     */
    private TypeSpelling() {
        throw new AssertionError("no instances");
    }

    /**
     * Spells a type.
     *
     * @param type the type to spell
     * @param quantityName the written name of a non-optional quantity type, called at most once; an exception it throws
     *                     reaches the caller
     * @return the annotation text, for example {@code Map<string, List<Ticks>>?}
     * @throws NullPointerException if an argument or the supplied name is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String spell(@NotNull final XiniType type,
                               @NotNull final Function<? super XiniType, String> quantityName) {
        return spell(type, quantityName, name -> false);
    }

    /**
     * Spells a type for a file that may give a name of the language another meaning.
     *
     * @param type the type to spell
     * @param quantityName the written name of a non-optional quantity type, called at most once; an exception it throws
     *                     reaches the caller
     * @param hidden tells whether {@code List} or {@code Map} means another type in the file; the built-in type is then
     *               written by its path
     * @return the annotation text, for example {@code xini.prelude::List<Ticks>}
     * @throws NullPointerException if an argument or the supplied name is {@code null}
     * @since 0.2.0
     */
    @NotNull
    @Contract(pure = true)
    public static String spell(@NotNull final XiniType type,
                               @NotNull final Function<? super XiniType, String> quantityName,
                               @NotNull final Predicate<? super String> hidden) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(quantityName, "quantityName");
        Objects.requireNonNull(hidden, "hidden");
        final StringBuilder head = new StringBuilder();
        final Deque<String> closing = new ArrayDeque<>();
        XiniType current = type;
        while (true) {
            if (current.isOptional()) {
                closing.push("?");
            }
            final XiniType inner = current.nonOptional();
            final XiniValueKind kind = inner.kind();
            final XiniType next;
            if (kind == XiniValueKind.LIST) {
                head.append(hidden.test("List") ? PATH : "").append("List<");
                closing.push(">");
                next = inner.elementType();
            } else if (kind == XiniValueKind.MAP) {
                head.append(hidden.test("Map") ? PATH : "").append("Map<string, ");
                closing.push(">");
                next = inner.valueType();
            } else if (kind == XiniValueKind.QUANTITY) {
                head.append(Objects.requireNonNull(quantityName.apply(inner), "quantity name"));
                next = null;
            } else {
                head.append(inner.name());
                next = null;
            }
            if (next == null) {
                break;
            }
            current = next;
        }
        while (!closing.isEmpty()) {
            head.append(closing.pop());
        }
        return head.toString();
    }
}
