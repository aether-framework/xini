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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.ide.assist.CodeActionKind;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Tells an editor which part of the text of a quick fix to select, so that the author types over a value that was made
 * up.
 *
 * <p>The protocol has no caret for a code action, so the kind of the action carries the place:
 * {@code quickfix.xini.select.<start>.<length>}, both in UTF-16 units of the text of the only edit of the action. The
 * plugins select that part once they have applied the edit; any other client sees a quick fix like every other.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class ValueSelection {

    /**
     * The kind that every action with a selection lies under.
     */
    @NotNull
    public static final String PREFIX = "quickfix.xini.select";

    /**
     * Not instantiable.
     */
    private ValueSelection() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the kind of an action that selects a part of the text it writes.
     *
     * @param start offset of the part in the text of the edit
     * @param length length of the part
     * @return the kind
     * @throws IllegalArgumentException if {@code start} is negative or {@code length} is not positive
     */
    @NotNull
    public static CodeActionKind kind(final int start, final int length) {
        if (start < 0 || length <= 0) {
            throw new IllegalArgumentException("no part of a text: " + start + ", " + length);
        }
        return CodeActionKind.of(PREFIX + '.' + start + '.' + length);
    }
}
