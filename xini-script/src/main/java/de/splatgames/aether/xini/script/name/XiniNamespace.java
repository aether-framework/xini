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

package de.splatgames.aether.xini.script.name;

import de.splatgames.aether.nodes.analysis.Namespace;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Identifies the disjoint namespaces used by XINI script declarations.
 *
 * <p>No namespace permits overloads. A value name may equal a type name, while two accepted declarations of the same
 * name in one namespace are duplicates. External functions are reached through the host namespace and do not collide
 * with ordinary function or constant names except where a file-local conditional symbol uses the same name.
 *
 * <p>Enum values are immutable and thread-safe.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public enum XiniNamespace implements Namespace {
    /**
     * Functions, constants, and conditional symbols.
     */
    VALUE("value"),
    /**
     * Structures, enumerations, and transparent type aliases.
     */
    TYPE("type"),
    /**
     * Functions declared for an explicitly registered host.
     */
    EXTERN("host function");

    /**
     * Stable phrase used in diagnostics.
     */
    @NotNull
    private final String displayName;

    /**
     * Stores the diagnostic phrase of one namespace.
     *
     * @param displayName stable non-empty phrase
     */
    XiniNamespace(@NotNull final String displayName) {
        this.displayName = displayName;
    }

    /**
     * Returns the stable human-readable namespace phrase.
     *
     * @return {@code value}, {@code type}, or {@code host function}
     */
    @NotNull
    @Override
    public String displayName() {
        return this.displayName;
    }
}
