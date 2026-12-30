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

package de.splatgames.aether.xini.model.internal.entry;

import de.splatgames.aether.xini.model.type.AnnotationNames;
import de.splatgames.aether.xini.model.type.TypeRef;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;

/**
 * Writes types in messages about a file that may have a type of its own with the name of a built-in one.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class TypeTexts {

    /**
     * Prevents construction of the static helper.
     */
    private TypeTexts() {
        throw new AssertionError("no instances");
    }

    /**
     * Writes a type with the path of the library before {@code List} and {@code Map} where these names mean something
     * else in the file, and a built-in type by the name that the declaration writes, such as {@code bool}. The walk is
     * a loop, so a deeply nested type needs no recursion.
     *
     * @param type the type, which is the declared one or a part of it
     * @param names the meanings that the file gives to the type names of its keys
     * @param written the type as the declaration writes it, or {@code null} when it is not known
     * @return {@link XiniType#name()} with the written name, and with the path where it is needed
     * @throws NullPointerException if {@code type} or {@code names} is {@code null}
     */
    @NotNull
    public static String of(@NotNull final XiniType type, @NotNull final AnnotationNames names,
                            @Nullable final TypeRef written) {
        Objects.requireNonNull(type, "type");
        final String list = prefix("List", names);
        final String map = prefix("Map", names);
        final StringBuilder text = new StringBuilder();
        final Deque<String> closing = new ArrayDeque<>();
        XiniType current = type;
        while (true) {
            if (current.isOptional()) {
                closing.push("?");
            }
            final XiniType inner = current.nonOptional();
            if (inner.kind() == XiniValueKind.LIST) {
                text.append(list).append("List<");
                current = inner.elementType();
            } else if (inner.kind() == XiniValueKind.MAP) {
                text.append(map).append("Map<string, ");
                current = inner.valueType();
            } else {
                text.append(name(inner, written));
                break;
            }
            closing.push(">");
        }
        closing.forEach(text::append);
        return text.toString();
    }

    /**
     * Writes a type without parts by the name that the declaration writes. A list and a map have one type at their end,
     * so the name there belongs to every part.
     *
     * @param type the type
     * @param written the whole type as the declaration writes it, or {@code null} when it is not known
     * @return the written name when it means the type, otherwise {@link XiniType#name()}
     */
    @NotNull
    private static String name(@NotNull final XiniType type, @Nullable final TypeRef written) {
        TypeRef end = written;
        while (end != null && !end.arguments().isEmpty()) {
            end = end.arguments().getLast();
        }
        return end != null && end.module() == null && type.equals(XiniType.builtIn(end.name())) ? end.name()
                : type.name();
    }

    /**
     * Finds what a message writes before the name of a built-in type.
     *
     * @param name the name of the built-in type
     * @param names the meanings that the file gives to the type names of its keys
     * @return the path up to the name, or an empty text when the plain name means the built-in type
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    private static String prefix(@NotNull final String name, @NotNull final AnnotationNames names) {
        final AnnotationNames.Meaning meaning = Objects.requireNonNull(names, "names").find(name);
        return meaning == null || AnnotationNames.PRELUDE.equals(meaning.module()) && meaning.name().equals(name)
                ? "" : AnnotationNames.PRELUDE + "::";
    }
}
