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
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Identifies one position in the text of a file, as an editor asks for it.
 *
 * <p>Values are immutable and thread-safe. A position behind the end of the text is a valid key without an answer.
 *
 * @param file file that the caret is in
 * @param offset number of UTF-16 units before the caret, in the text that {@link XiniScriptQueries#SCRIPT_SYNTAX} holds
 * @author Erik Pförtner
 * @since 0.2.0
 * @see XiniScriptQueries#CARET_TYPES
 */
@ApiStatus.Experimental
public record CaretKey(@NotNull FileKey file, int offset) {

    /**
     * Rejects a missing file and a negative offset.
     *
     * @throws NullPointerException if {@code file} is {@code null}
     * @throws IllegalArgumentException if {@code offset} is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CaretKey {
        Objects.requireNonNull(file, "file");
        if (offset < 0) {
            throw new IllegalArgumentException("offset must not be negative: " + offset);
        }
    }
}
