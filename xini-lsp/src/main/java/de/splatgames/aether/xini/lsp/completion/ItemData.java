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

package de.splatgames.aether.xini.lsp.completion;

import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.source.ResourceId;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.Objects;

/**
 * What an item carries so that its documentation can be found later: the names of its declaration, no text of a file.
 *
 * @param kind what the item names
 * @param file the declaring file, or {@code null} for what the language declares
 * @param name the name of the declaration, for a key its path
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
record ItemData(@NotNull Kind kind, @Nullable ResourceId file, @NotNull String name) {

    /**
     * Order of names in a list: ignoring case, then exactly.
     */
    @NotNull
    static final Comparator<String> BY_NAME =
            String.CASE_INSENSITIVE_ORDER.thenComparing(Comparator.naturalOrder());

    /**
     * Rejects a missing component.
     *
     * @throws NullPointerException if {@code kind} or {@code name} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    ItemData {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(name, "name");
    }

    /**
     * Reads the data of an item.
     *
     * @param data the text that an editor sent back
     * @return the data, or {@code null} when the text is no data of an item
     */
    @Nullable
    static ItemData parse(@NotNull final String data) {
        final String[] parts = data.split("\n", 3);
        if (parts.length != 3 || parts[2].isEmpty()) {
            return null;
        }
        for (final Kind kind : Kind.values()) {
            if (kind.name().equals(parts[0])) {
                try {
                    return new ItemData(kind, parts[1].isEmpty() ? null : ResourceId.parse(parts[1]), parts[2]);
                } catch (final IllegalArgumentException malformed) {
                    return null;
                }
            }
        }
        return null;
    }

    /**
     * Adds the data to an item, unless it is longer than an item may carry.
     *
     * @param item the item
     * @return the item to offer
     */
    @NotNull
    CompletionItem addTo(@NotNull final CompletionItem item) {
        final String data = this.kind.name() + '\n' + (this.file == null ? "" : this.file.canonical()) + '\n'
                + this.name;
        return data.length() > CompletionItem.MAX_DATA_LENGTH ? item : item.withData(data);
    }

    /**
     * What an item can name.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    enum Kind {
        /**
         * A type that a file declares.
         */
        TYPE,
        /**
         * A type of the language.
         */
        BUILT_IN_TYPE,
        /**
         * A key of a file.
         */
        KEY,
        /**
         * A function or constant that a script declares.
         */
        ITEM,
        /**
         * A field, method or variant, named behind the type that declares it.
         */
        MEMBER,
        /**
         * A function, method, constant or constructor of the language.
         */
        BUILT_IN
    }
}
