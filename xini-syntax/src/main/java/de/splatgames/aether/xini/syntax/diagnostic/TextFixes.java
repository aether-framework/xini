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

package de.splatgames.aether.xini.syntax.diagnostic;

import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.SuggestionStyle;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Builds the changes that diagnostics carry for tools, with a title that says in the imperative what is changed.
 *
 * <p>Rendered diagnostics never show them, because the help of the diagnostic says the same in words. A title holds
 * names, never the text of a value.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Internal
public final class TextFixes {

    /**
     * Longest title, in UTF-16 units.
     */
    public static final int MAX_TITLE = 120;

    /**
     * Prevents construction of the static helper.
     */
    private TextFixes() {
        throw new AssertionError("no instances");
    }

    /**
     * Builds a change that is always what the author meant, so that a tool may apply it without a question.
     *
     * @param title what is changed, for example {@code Change to `None`}
     * @param edits the edits, in the units of the source files
     * @return the change
     * @throws NullPointerException if an argument or an edit is {@code null}
     * @throws IllegalArgumentException if there is no edit, one changes nothing or two overlap
     */
    @NotNull
    public static Suggestion certain(@NotNull final String title, @NotNull final TextEdit... edits) {
        return fix(title, Applicability.MACHINE_APPLICABLE, edits);
    }

    /**
     * Builds a change that is likely right, so that a person has to choose it.
     *
     * @param title what is changed, for example {@code Change to `count`}
     * @param edits the edits, in the units of the source files
     * @return the change
     * @throws NullPointerException if an argument or an edit is {@code null}
     * @throws IllegalArgumentException if there is no edit, one changes nothing or two overlap
     */
    @NotNull
    public static Suggestion likely(@NotNull final String title, @NotNull final TextEdit... edits) {
        return fix(title, Applicability.MAYBE_INCORRECT, edits);
    }

    /**
     * Builds a change that no renderer prints.
     *
     * @param title what is changed
     * @param applicability how sure the change is
     * @param edits the edits
     * @return the change
     */
    @NotNull
    private static Suggestion fix(@NotNull final String title, @NotNull final Applicability applicability,
                                  @NotNull final TextEdit... edits) {
        return Suggestion.of(Message.text(bounded(title)), applicability, List.of(edits))
                .withStyle(SuggestionStyle.TOOL_ONLY);
    }

    /**
     * Shortens a title without splitting a character.
     *
     * @param title the title
     * @return the title, or its start and an ellipsis
     */
    @NotNull
    private static String bounded(@NotNull final String title) {
        if (Objects.requireNonNull(title, "title").length() <= MAX_TITLE) {
            return title;
        }
        final int cut = MAX_TITLE - "...".length();
        return title.substring(0, Character.isHighSurrogate(title.charAt(cut - 1)) ? cut - 1 : cut) + "...";
    }
}
