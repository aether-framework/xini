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

package de.splatgames.aether.xini.intellij.overrides;

import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Keys of one file that override an entry of another place or are overridden by one, as the language server knows them.
 *
 * <p>Positions are zero-based lines and columns of the text the server has read. Nothing here is checked against a
 * document, which may have changed since.
 *
 * @param complete whether the server has read every file that matters; otherwise there may be more places
 * @param keys the keys in the order of the file
 * @author Erik Pförtner
 * @since 0.2.0
 */
record KeyOverrides(boolean complete, @NotNull List<Key> keys) {

    /**
     * Creates an answer.
     *
     * @param complete whether the server has read every file that matters
     * @param keys the keys in the order of the file
     * @throws NullPointerException if {@code keys} is or contains {@code null}
     */
    KeyOverrides {
        keys = List.copyOf(keys);
    }

    /**
     * Returns the number of places that all keys lead to, which tells the fuller of two answers.
     *
     * @return the number of places
     */
    int places() {
        int places = 0;
        for (final Key key : this.keys) {
            places += key.overrides().size() + key.overriddenBy().size();
        }
        return places;
    }

    /**
     * One key with the places it leads to, each list with the nearest place first.
     *
     * @param name full name of the key
     * @param range last part of the name in the file
     * @param overrides places that the key overrides
     * @param overriddenBy places that override the key
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Key(@NotNull String name, @NotNull Place range, @NotNull List<Target> overrides,
               @NotNull List<Target> overriddenBy) {

        /**
         * Creates a key.
         *
         * @param name full name of the key
         * @param range last part of the name in the file
         * @param overrides places that the key overrides
         * @param overriddenBy places that override the key
         * @throws NullPointerException if an argument is or contains {@code null}
         */
        Key {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(range, "range");
            overrides = List.copyOf(overrides);
            overriddenBy = List.copyOf(overriddenBy);
        }
    }

    /**
     * Part of a file.
     *
     * @param startLine zero-based line of the start
     * @param startColumn zero-based column of the start
     * @param endLine zero-based line of the end
     * @param endColumn zero-based column of the end
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Place(int startLine, int startColumn, int endLine, int endColumn) {
    }

    /**
     * Place that a key leads to.
     *
     * @param uri address of the file, as the server writes it
     * @param line zero-based line
     * @param column zero-based column
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Target(@NotNull String uri, int line, int column) {

        /**
         * Creates a place.
         *
         * @param uri address of the file
         * @param line zero-based line
         * @param column zero-based column
         * @throws NullPointerException if {@code uri} is {@code null}
         */
        Target {
            Objects.requireNonNull(uri, "uri");
        }
    }
}
