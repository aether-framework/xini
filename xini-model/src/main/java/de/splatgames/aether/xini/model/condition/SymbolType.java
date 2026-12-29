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

package de.splatgames.aether.xini.model.condition;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Classifies values available to the restricted conditional language.
 *
 * <p>The three kinds are closed for language version 1. Keywords are lower-case spellings used in diagnostics. Enum
 * values are immutable and thread-safe.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SymbolValue
 */
@ApiStatus.Experimental
public enum SymbolType {
    /**
     * A boolean condition value.
     */
    BOOL("bool"),
    /**
     * A signed 64-bit integer value.
     */
    LONG("long"),
    /**
     * A Unicode string value.
     */
    STRING("string");

    /**
     * Language keyword printed for the type.
     */
    @NotNull
    private final String keyword;

    /**
     * Stores one diagnostic keyword.
     *
     * @param keyword lower-case type keyword
     */
    SymbolType(@NotNull final String keyword) {
        this.keyword = keyword;
    }

    /**
     * Returns the lower-case language keyword used in diagnostics.
     *
     * @return {@code bool}, {@code long}, or {@code string}
     */
    @NotNull
    @Contract(pure = true)
    public String keyword() {
        return this.keyword;
    }
}
