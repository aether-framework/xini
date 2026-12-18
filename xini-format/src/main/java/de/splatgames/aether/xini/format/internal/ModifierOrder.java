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

package de.splatgames.aether.xini.format.internal;

import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Assigns the canonical stable-sort group of one modifier token.
 *
 * <p>Open and final share a group, as do read-only and volatile. A stable sort therefore preserves source order within
 * each mutually exclusive group. Unknown or recovered kinds sort after every recognized modifier. Operations are
 * stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ModifierOrder {

    /**
     * Prevents construction of the stateless operation container.
     *
     * @throws AssertionError always
     */
    private ModifierOrder() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the canonical ordering group of one modifier keyword token.
     *
     * @param token modifier keyword token
     * @return a group in {@code [0, 7]}, where 7 means unrecognized
     * @throws NullPointerException if {@code token} is {@code null}
     */
    @Contract(pure = true)
    public static @Range(from = 0, to = 7) int rank(@NotNull final SyntaxToken token) {
        Objects.requireNonNull(token, "token");
        final XiniKind kind = XiniKind.of(token.kind());
        if (kind == null) {
            return 7;
        }
        return switch (kind) {
            case DEPRECATED -> 0;
            case REQUIRED -> 1;
            case LOCAL -> 2;
            case OVERRIDE -> 3;
            case OPEN, FINAL -> 4;
            case SECRET -> 5;
            case READ_ONLY, VOLATILE -> 6;
            default -> 7;
        };
    }
}
