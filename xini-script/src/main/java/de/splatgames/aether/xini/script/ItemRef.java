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

package de.splatgames.aether.xini.script;

import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.script.name.ScriptIdentifiers;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Identifies one function, constant or method of the {@code script} blocks of a file within one model load.
 *
 * <p>The names are kept in normalization form C, the form in which script names are compared, so two spellings of one
 * identifier are equal keys and hit the same query memo. The key states neither the kind of the item nor that it
 * exists, and an empty name is a key without an item; the query that reads it decides. Values are immutable and
 * thread-safe.
 *
 * @param file file that declares the item
 * @param owner name of the type that a method belongs to, or {@code null} for an item of the file itself
 * @param name identifier of the item
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniScriptQueries#FUNCTION_BODY
 */
@ApiStatus.Experimental
public record ItemRef(@NotNull FileKey file, @Nullable String owner, @NotNull String name) {

    /**
     * Rejects null components and normalizes the names.
     *
     * @throws NullPointerException if {@code file} or {@code name} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ItemRef {
        Objects.requireNonNull(file, "file");
        name = ScriptIdentifiers.normalize(Objects.requireNonNull(name, "name"));
        owner = owner == null ? null : ScriptIdentifiers.normalize(owner);
    }

    /**
     * Creates the reference to a function or constant that belongs to no type.
     *
     * @param file file that declares the item
     * @param name identifier of the item
     * @throws NullPointerException if a parameter is {@code null}
     */
    public ItemRef(@NotNull final FileKey file, @NotNull final String name) {
        this(file, null, name);
    }
}
