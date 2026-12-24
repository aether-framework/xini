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

package de.splatgames.aether.xini.lsp.navigation;

import de.splatgames.aether.nodes.source.ResourceId;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collection;
import java.util.Objects;

/**
 * A text of a script that spells a renamed key and may mean it, which only the script knows.
 *
 * @param file the file
 * @param start the offset of the text
 * @param text the text as it is written
 * @param line the line of the text, counted from one
 * @author Erik Pförtner
 * @since 0.2.0
 */
record NameText(@NotNull ResourceId file, int start, @NotNull String text, int line) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a reference argument is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    NameText {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(text, "text");
    }

    /**
     * Tells the user about texts that a rename leaves as they are.
     *
     * @param texts the texts in the order in which they were found
     * @return a sentence that names the first one and their number, or {@code null} when there is none
     */
    @Nullable
    static String notice(@NotNull @Unmodifiable final Collection<NameText> texts) {
        if (texts.isEmpty()) {
            return null;
        }
        final NameText first = texts.iterator().next();
        final String place = "The text " + first.text() + " in line " + first.line() + " of `"
                + HoverText.shown(first.file()) + '`';
        return texts.size() == 1 ? place + " stays as it is; check whether it means this name."
                : place + " and " + (texts.size() - 1)
                + " more like it stay as they are; check whether they mean this name.";
    }
}
