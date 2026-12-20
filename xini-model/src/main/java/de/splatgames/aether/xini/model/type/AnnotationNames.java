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

package de.splatgames.aether.xini.model.type;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Map;
import java.util.Objects;

/**
 * Tells what the names of one file mean in the type annotations of its keys, where the file declares or imports them.
 *
 * <p>A name without an entry has the meaning of the language: {@code List} and {@code Map} are the built-in types, and
 * any other name is looked up as written.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @param meanings meanings by normalized name
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public record AnnotationNames(@NotNull @Unmodifiable Map<String, Meaning> meanings) {

    /**
     * Module of the built-in types, as it is written before {@code ::}. The script module has the same constant in
     * {@code ScriptModuleNames}.
     */
    @NotNull
    public static final String PRELUDE = "xini.prelude";

    /**
     * The answer of a file that gives no name a meaning of its own.
     */
    @NotNull
    public static final AnnotationNames NONE = new AnnotationNames(Map.of());

    /**
     * Copies the meanings.
     *
     * @throws NullPointerException if the map or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AnnotationNames {
        meanings = Map.copyOf(Objects.requireNonNull(meanings, "meanings"));
    }

    /**
     * Finds the meaning of one name.
     *
     * @param name normalized name
     * @return its meaning, or {@code null} when the file does not give it one
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @Nullable
    public Meaning find(@NotNull final String name) {
        return this.meanings.get(Objects.requireNonNull(name, "name"));
    }

    /**
     * Names the type that a local name stands for.
     *
     * @param module module of the type, {@value AnnotationNames#PRELUDE} for a built-in type, or {@code null} for a
     *         type of the file itself
     * @param name name of the type in that module
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @ApiStatus.Experimental
    public record Meaning(@Nullable String module, @NotNull String name) {

        /**
         * Rejects a missing name.
         *
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Meaning {
            Objects.requireNonNull(name, "name");
        }
    }
}
