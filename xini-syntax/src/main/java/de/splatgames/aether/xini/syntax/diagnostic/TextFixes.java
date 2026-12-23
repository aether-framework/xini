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

import de.splatgames.aether.nodes.diagnostic.EditDistance;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.Applicability;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.diagnostic.suggest.SuggestionStyle;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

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
     * Most changes that one report offers for a wrong name.
     */
    public static final int MAX_CHANGES = 2;
    /**
     * Largest limit that {@link EditDistance#distance} takes.
     */
    private static final int MAX_DISTANCE = 256;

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
     * Builds a change for each text that can stand in place of a wrong name. Each is a guess, so a person has to
     * choose.
     *
     * @param span the span of the wrong name
     * @param texts the texts, equally likely
     * @return the changes; none for more than {@value #MAX_CHANGES} texts, because each would most likely be wrong
     * @throws NullPointerException if an argument or a text is {@code null}
     */
    @NotNull
    public static List<Suggestion> changes(@NotNull final Span span, @NotNull final List<String> texts) {
        Objects.requireNonNull(span, "span");
        return texts.size() > MAX_CHANGES ? List.of() : texts.stream().map(text ->
                likely("Change to `" + text + "`", TextEdit.replace(span, text))).toList();
    }

    /**
     * Finds the candidates that are equally close to a wrong name, none of them closer than another.
     *
     * @param name the wrong name
     * @param candidates the names that are correct there, the most likely ones first
     * @return the closest candidates in their order, the one that {@link EditDistance#bestMatch} finds first; empty
     *         when none is close
     * @throws NullPointerException if an argument or a candidate is {@code null}
     */
    @NotNull
    public static List<String> nearest(@NotNull final String name, @NotNull final Collection<String> candidates) {
        final String best = EditDistance.bestMatch(name, candidates);
        if (best == null) {
            return List.of();
        }
        final int limit = Math.min(Math.max(name.length(), 3) / 3, MAX_DISTANCE);
        final int distance = distance(name, best, limit);
        final Set<String> nearest = new LinkedHashSet<>();
        nearest.add(best);
        for (final String candidate : candidates) {
            // beyond the limit only the same words in another order are close
            if (distance(name, candidate, limit) == distance
                    && (distance <= limit || EditDistance.bestMatch(name, List.of(candidate)) != null)) {
                nearest.add(candidate);
            }
        }
        return List.copyOf(nearest);
    }

    /**
     * Measures how far a candidate is from a name.
     *
     * @param name the wrong name
     * @param candidate the candidate
     * @param limit the largest distance of a typing mistake
     * @return zero for a name that differs in its case only, otherwise the distance, at most one more than the limit
     */
    private static int distance(@NotNull final String name, @NotNull final String candidate, final int limit) {
        return candidate.equalsIgnoreCase(name) ? 0 : EditDistance.distance(name, candidate, limit);
    }

    /**
     * Finds the characters that end a line, so that a new line ends like the lines around it.
     *
     * @param text the text of the file
     * @param offset a place in the text
     * @return the end of the line that holds the place, that of the line before if it is the last line without an end,
     *         and a line feed for a text of one line
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IndexOutOfBoundsException if {@code offset} is outside of the text
     */
    @NotNull
    public static String terminatorAt(@NotNull final String text, final int offset) {
        Objects.checkIndex(offset, Objects.requireNonNull(text, "text").length() + 1);
        int end = lineEnd(text, offset);
        if (end == text.length()) {
            end = Math.max(text.lastIndexOf('\n'), text.lastIndexOf('\r'));
            if (end < 0) {
                return "\n";
            }
            if (end > 0 && text.charAt(end) == '\n' && text.charAt(end - 1) == '\r') {
                end--;
            }
        }
        return text.startsWith("\r\n", end) ? "\r\n" : text.substring(end, end + 1);
    }

    /**
     * Finds the end of a line.
     *
     * @param text the text of the file
     * @param offset a place in the text
     * @return the offset of the line break behind the place, or the length of the text
     * @throws NullPointerException if {@code text} is {@code null}
     */
    public static int lineEnd(@NotNull final String text, final int offset) {
        int end = offset;
        while (end < text.length() && text.charAt(end) != '\n' && text.charAt(end) != '\r') {
            end++;
        }
        return end;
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
     * @throws NullPointerException if {@code title} is {@code null}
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
