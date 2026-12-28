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

package de.splatgames.aether.xini.internal.render;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.diagnostic.TraceFrame;
import de.splatgames.aether.nodes.diagnostic.suggest.Suggestion;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.IntStream;

/**
 * Moves the places of a masked load's diagnostics to where the length of a literal cannot reach them.
 *
 * <p>A place behind a literal has a column that grows with it. A successful load knows its masked literals, and only
 * a place behind one of them on the same line moves. What is written in a broken file cannot be told apart reliably,
 * so there every place counts as one behind a literal. A moved place keeps its column only up to the start of the value
 * of the declaration or directive that begins its line, or else up to the first character of the line that is not
 * blank. Only a line without indentation counts as a declaration, because an indented one can continue the value above
 * it. A line that begins inside a text block holds nothing but the literal, its indentation included, so its places go
 * back to the start of the line.
 *
 * <p>When the masked literals are known, a place inside one moves to where its value begins, so no report names a
 * line inside a secret, and a span that touches one keeps only its start, so no end column or end line tells how far
 * the secret reaches.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class HiddenPlaces {

    /**
     * The start of an unindented line in front of which no value fits: the word of a directive, or the names and the
     * type of a declaration and its {@code =}. Only the key of a declaration may be quoted.
     */
    private static final Pattern DECLARATION = Pattern.compile("#[a-z]+[ \\t]+"
            + "|(?:[\\p{L}_@][\\p{L}\\p{N}_.\\-]*[ \\t]+)*\"[^\"\\\\]*\"(?:[ \\t]*:[\\p{L}\\p{N}_.<>,?\\[\\] \\t]*)?"
            + "[ \\t]*=(?!=)[ \\t]*"
            + "|(?:[\\p{L}_@][\\p{L}\\p{N}_.\\-]*(?:[ \\t]*[:<>,?\\[\\]][ \\t]*|[ \\t]+|(?=[ \\t]*=)))+=[ \\t]*");

    /**
     * Sources the spans point into.
     */
    @NotNull
    private final SourceMap sources;

    /**
     * Masked literals of each unit, or {@code null} when they are not known.
     */
    @Nullable
    private final Map<SourceId, List<Span>> literals;

    /**
     * Offsets of the block quotes of each unit, read once.
     */
    @NotNull
    private final Map<SourceId, int[]> quotes = new ConcurrentHashMap<>();

    /**
     * Creates the places of one plan.
     *
     * @param sources sources the spans point into
     * @param literals masked literals of each unit, or {@code null} when they are not known
     * @throws NullPointerException if {@code sources} is {@code null}
     */
    HiddenPlaces(@NotNull final SourceMap sources, @Nullable final Map<SourceId, List<Span>> literals) {
        this.sources = Objects.requireNonNull(sources, "sources");
        this.literals = literals;
    }

    /**
     * Returns a diagnostic whose places say nothing about the length of a literal. A suggested edit that touches such a
     * place is left out.
     *
     * <p>{@link MaskShift#of} rebuilds a diagnostic with moved spans the same way; a change to the parts of a
     * diagnostic belongs in both.
     *
     * @param source diagnostic of a masked load
     * @return the diagnostic with every place moved
     * @throws NullPointerException if {@code source} is {@code null}
     */
    @NotNull
    @SuppressWarnings("CheckReturnValue")
    Diagnostic of(@NotNull final Diagnostic source) {
        final Diagnostic.Builder builder = Diagnostic.builder(source.code(), source.message());
        for (final Label label : source.labels()) {
            builder.label(moved(label));
        }
        for (final Note note : source.notes()) {
            final List<Label> labels = new ArrayList<>(note.labels().size());
            for (final Label label : note.labels()) {
                labels.add(moved(label));
            }
            builder.child(Note.of(note.kind(), note.message(), labels));
        }
        for (final Suggestion suggestion : source.suggestions()) {
            if (suggestion.edits().stream()
                    .allMatch(edit -> edit.span().equals(moved(edit.span())))) {
                builder.suggest(suggestion);
            }
        }
        for (final TraceFrame frame : source.trace()) {
            final Span span = frame.span();
            builder.trace(new TraceFrame(frame.description(), span == null ? null : moved(span)));
        }
        source.tags().forEach(builder::tag);
        builder.payload(source.payload());
        return builder.build().withSeverity(source.severity()).withCreationSite(source.creationSite());
    }

    /**
     * Moves one label.
     *
     * @param label label
     * @return the label at its hidden place
     */
    @NotNull
    private Label moved(@NotNull final Label label) {
        return new Label(moved(label.span()), label.message(), label.style());
    }

    /**
     * Moves one span. A span that starts on a literal keeps its start and can only lose its length, never turn round;
     * a span that touches a known masked literal loses its length.
     *
     * @param span span
     * @return the span at its hidden place
     */
    @NotNull
    private Span moved(@NotNull final Span span) {
        final int start = shown(span.unit(), span.start());
        final List<Span> known = this.literals == null ? List.of() : this.literals.getOrDefault(span.unit(), List.of());
        for (final Span literal : known) {
            if (span.start() < literal.end() && span.end() > literal.start()) {
                return Span.of(span.unit(), start, start);
            }
        }
        return Span.of(span.unit(), start, Math.max(start, shown(span.unit(), span.end())));
    }

    /**
     * Returns where an offset of a unit is shown.
     *
     * <p>An offset inside a known literal is shown where the value of that literal begins.
     *
     * @param unit unit
     * @param offset offset in it
     * @return the offset itself when no known literal stands in front of it on its line or around it
     */
    private int shown(@NotNull final SourceId unit, final int offset) {
        if (this.literals != null) {
            for (final Span literal : this.literals.getOrDefault(unit, List.of())) {
                if (literal.start() < offset && offset < literal.end()) {
                    final String text = this.sources.unit(unit).text().asString();
                    int value = literal.start();
                    while (value < literal.end() && (text.charAt(value) == ' ' || text.charAt(value) == '\t')) {
                        value++;
                    }
                    return value < offset ? this.behind(unit, value) : this.behind(unit, offset);
                }
            }
        }
        return this.behind(unit, offset);
    }

    /**
     * Returns where an offset of a unit is shown that lies inside no known literal.
     *
     * @param unit unit
     * @param offset offset in it
     * @return the offset itself when no known literal stands in front of it on its line
     */
    private int behind(@NotNull final SourceId unit, final int offset) {
        final SourceText text = this.sources.unit(unit).text();
        final int start = text.lines().lineStart(text.lines().lineOf(offset));
        if (this.literals != null && this.literals.getOrDefault(unit, List.of()).stream()
                .noneMatch(literal -> literal.start() < offset && literal.end() > start)) {
            return offset;
        }
        return hidden(text, offset, this.quotes.computeIfAbsent(unit, id -> blockQuotes(text.asString())));
    }

    /**
     * Returns where an offset is shown.
     *
     * @param text text of the unit
     * @param offset offset in it
     * @return the offset, or the last place of its line in front of anything that can be long
     */
    @Contract(pure = true)
    static int hidden(@NotNull final SourceText text, final int offset) {
        return hidden(text, offset, blockQuotes(text.asString()));
    }

    /**
     * Returns where an offset is shown.
     *
     * @param text text of the unit
     * @param offset offset in it
     * @param quotes offsets of the block quotes of the unit
     * @return the offset, or an earlier one on its line
     */
    private static int hidden(@NotNull final SourceText text, final int offset,
                              @NotNull final int @NotNull [] quotes) {
        final LineMap lines = text.lines();
        final int line = lines.lineOf(offset);
        final int start = lines.lineStart(line);
        final String content = text.slice(start, lines.lineContentEnd(line));
        final int found = Arrays.binarySearch(quotes, start);
        // an odd number of block quotes in front of the line: it begins inside a text block
        if (((found < 0 ? -found - 1 : found) & 1) == 1) {
            return start;
        }
        int limit = 0;
        while (limit < content.length() && (content.charAt(limit) == ' ' || content.charAt(limit) == '\t')) {
            limit++;
        }
        final Matcher declaration = DECLARATION.matcher(content);
        if (declaration.lookingAt()) {
            limit = declaration.end();
        }
        return Math.min(offset, start + limit);
    }

    /**
     * Returns where the block quotes of a text stand.
     *
     * @param text text of a unit
     * @return their offsets in ascending order
     */
    @Contract(pure = true)
    private static int @NotNull [] blockQuotes(@NotNull final String text) {
        final IntStream.Builder found = IntStream.builder();
        for (int at = text.indexOf("\"\"\""); at >= 0; at = text.indexOf("\"\"\"", at + 3)) {
            found.add(at);
        }
        return found.build().toArray();
    }
}
