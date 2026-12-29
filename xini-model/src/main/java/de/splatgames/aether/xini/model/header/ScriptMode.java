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

package de.splatgames.aether.xini.model.header;

import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Selects how a file exposes and executes the script forms it defines.
 *
 * <p>The declaration order is the strictness order {@link #DENY} before {@link #TEXT} before {@link #ALLOW}. A file
 * requests a mode and its host grants a ceiling; the stricter mode applies.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=stricterMode :
 * final String effective = ScriptMode.stricter(ScriptMode.ALLOW, ScriptMode.TEXT).keyword();
 * return effective;
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Enum values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum ScriptMode {

    /**
     * Withholds script text and prevents execution.
     */
    DENY("deny"),

    /**
     * Retains script text for explicit script-text access but prevents execution.
     */
    TEXT("text"),

    /**
     * Retains script text and permits execution when every other policy also permits it.
     */
    ALLOW("allow");

    /**
     * Exact lower-case header keyword.
     */
    @NotNull
    private final String keyword;

    /**
     * Stores one exact header keyword.
     *
     * @param keyword exact lower-case keyword
     */
    ScriptMode(@NotNull final String keyword) {
        this.keyword = keyword;
    }

    /**
     * Returns the stricter of two modes.
     *
     * <p>The result is never more permissive than either argument. The operation is commutative.
     *
     * @param first first mode
     * @param second second mode
     * @return the lower mode in the declaration order
     * @throws NullPointerException if {@code first} or {@code second} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static ScriptMode stricter(@NotNull final ScriptMode first, @NotNull final ScriptMode second) {
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(second, "second");
        return first.compareTo(second) <= 0 ? first : second;
    }

    /**
     * Interprets an exact script-mode keyword.
     *
     * <p>Matching is case-sensitive and does not trim the input. Any spelling other than {@code deny}, {@code text} or
     * {@code allow} returns {@code null}.
     *
     * @param keyword candidate keyword
     * @return the matching mode, or {@code null} when the spelling is not a mode keyword
     * @throws NullPointerException if {@code keyword} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static ScriptMode ofKeyword(@NotNull final String keyword) {
        Objects.requireNonNull(keyword, "keyword");
        if (DENY.keyword.equals(keyword)) {
            return DENY;
        }
        if (TEXT.keyword.equals(keyword)) {
            return TEXT;
        }
        return ALLOW.keyword.equals(keyword) ? ALLOW : null;
    }

    /**
     * Returns the exact lower-case header keyword.
     *
     * @return {@code deny}, {@code text} or {@code allow}
     */
    @NotNull
    @Contract(pure = true)
    public String keyword() {
        return this.keyword;
    }
}
