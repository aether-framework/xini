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

import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Lists the types that the script blocks of one file declare, export and import, by name only.
 *
 * <p>The names decide what a type annotation of a key means, and an annotation means the same whether the scripts of
 * the file run or not. The list is therefore read from the syntax of the blocks, without the analysis of scripts.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @param declared normalized names of the structs, enums and aliases
 * @param exported the names among them that other files see
 * @param imports imports by normalized local name; a target may be no type, or not exist
 * @author Erik Pförtner
 * @since 0.2.0
 */
public record ScriptTypeNames(@NotNull @Unmodifiable Set<String> declared,
                              @NotNull @Unmodifiable Set<String> exported,
                              @NotNull @Unmodifiable Map<String, Import> imports) {

    /**
     * The answer of a file whose scripts name no type.
     */
    @NotNull
    public static final ScriptTypeNames NONE = new ScriptTypeNames(Set.of(), Set.of(), Map.of());

    /**
     * Copies the collections.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ScriptTypeNames {
        declared = Set.copyOf(Objects.requireNonNull(declared, "declared"));
        exported = Set.copyOf(Objects.requireNonNull(exported, "exported"));
        imports = Map.copyOf(Objects.requireNonNull(imports, "imports"));
    }

    /**
     * Carries the target of one import.
     *
     * @param module module name as written, which may be
     *               {@value de.splatgames.aether.xini.model.type.AnnotationNames#PRELUDE}
     * @param name normalized name of the imported item
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Import(@NotNull String module, @NotNull String name) {

        /**
         * Rejects null components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Import {
            Objects.requireNonNull(module, "module");
            Objects.requireNonNull(name, "name");
        }
    }
}
