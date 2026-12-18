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

package de.splatgames.aether.xini.script.type;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Provides exact help text for familiar names that are not XINI types.
 *
 * <p>Lookup is case-sensitive and has no fuzzy matching. The class holds no mutable state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TypeNames {

    /**
     * Prevents instantiation of the static namespace.
     */
    private TypeNames() {
    }

    /**
     * Finds guidance for a familiar non-type name.
     *
     * @param name exact spelling
     * @return literal guidance, or {@code null} for every other name
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static String hint(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return switch (name) {
            case "byte" -> "`i8` is the signed 8-bit type, `u8` the unsigned one";
            case "short" -> "`i16` is the signed 16-bit type, `u16` the unsigned one";
            case "String", "str" -> "the text type is `string`";
            case "Integer" -> "`int` is the signed 32-bit type";
            case "Boolean" -> "the truth type is `boolean`";
            case "uint" -> "`u32` is the unsigned 32-bit type";
            case "usize" -> "`u64` is the unsigned 64-bit type; a list index is an `int`";
            default -> null;
        };
    }
}
