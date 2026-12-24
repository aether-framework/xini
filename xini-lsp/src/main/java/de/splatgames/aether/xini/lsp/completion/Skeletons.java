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

package de.splatgames.aether.xini.lsp.completion;

import de.splatgames.aether.nodes.ide.completion.CompletionItem;
import de.splatgames.aether.nodes.ide.completion.CompletionKind;
import de.splatgames.aether.xini.script.check.CaretTypes;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * The frames of constructs, offered beside the word that begins one.
 *
 * <p>A frame leaves its gaps empty and places the caret in the first. Its further lines carry the indentation of the
 * caret's line and use the line end and the indentation of the document. A frame is offered only where nothing but
 * closing braces follows on the line and the next line does not open a block, since it would otherwise stand twice
 * next to what is written there.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class Skeletons {

    /**
     * Where the caret stands in a frame.
     */
    private static final char GAP = '|';

    /**
     * One level of indentation as the frames below write it.
     */
    @NotNull
    private static final String LEVEL = "    ";

    /**
     * The frame that each word begins, by the word.
     */
    @NotNull
    private static final Map<String, Frame> FRAMES = Map.of(
            "for", new Frame("for … in … { }", "for | in  {\n    \n}"),
            "while", new Frame("while … { }", "while | {\n    \n}"),
            "if", new Frame("if … { }", "if | {\n    \n}"),
            "match", new Frame("match … { }", "match | {\n    \n}"),
            "fn", new Frame("fn name() -> type { }", "fn |() ->  {\n    \n}"),
            "struct", new Frame("struct name { }", "struct | {\n    \n}"),
            "enum", new Frame("enum name { }", "enum | {\n    \n}"),
            "impl", new Frame("impl type { }", "impl | {\n    \n}"));

    /**
     * The frame of a method, which takes the value it is called on.
     */
    @NotNull
    private static final Frame METHOD = new Frame("fn name(self) -> type { }", "fn |(self) ->  {\n    \n}");

    /**
     * Prevents construction of the source.
     */
    private Skeletons() {
        throw new AssertionError("no instances");
    }

    /**
     * Adds the frame that a word begins, if it begins one.
     *
     * @param at the caret
     * @param items receives the frame
     * @param word the word
     */
    static void add(@NotNull final LoadedCaret at, @NotNull final ItemList items, @NotNull final String word) {
        final Frame frame = FRAMES.get(word);
        if (frame != null && isFree(at)) {
            items.add(item(at, frame.label(), word, frame.text()), false);
        }
    }

    /**
     * Adds the frame of a method.
     *
     * @param at the caret
     * @param items receives the frame
     */
    static void method(@NotNull final LoadedCaret at, @NotNull final ItemList items) {
        if (isFree(at)) {
            items.add(item(at, METHOD.label(), "fn", METHOD.text()), false);
        }
    }

    /**
     * Adds a {@code match} with all its arms for each local whose type lists its cases.
     *
     * <p>The caret stands in the body of the first arm; the other arms stop the script until they are written.
     *
     * @param caret the caret
     * @param items receives the items
     */
    static void matches(@NotNull final ScriptCaret caret, @NotNull final ItemList items) {
        if (!isFree(caret.at())) {
            return;
        }
        for (final CaretTypes.Local local : caret.types().locals()) {
            final List<String> patterns = patterns(caret, local.type());
            if (!patterns.isEmpty()) {
                final StringBuilder frame = new StringBuilder("match ").append(local.name()).append(" {\n");
                for (int index = 0; index < patterns.size(); index++) {
                    frame.append("    ").append(patterns.get(index)).append(" => ")
                            .append(index == 0 ? String.valueOf(GAP) : "todo()").append(",\n");
                }
                items.add(item(caret.at(), "match " + local.name() + " { … }", "match", frame.append('}').toString()),
                        false);
            }
        }
    }

    /**
     * Writes a pattern for every case of a type.
     *
     * @param caret the caret
     * @param type the type
     * @return the patterns, empty when the type does not list its cases or the file cannot name it
     */
    @NotNull
    private static List<String> patterns(@NotNull final ScriptCaret caret, @NotNull final CheckType type) {
        if (type.form() == CheckType.Form.OPTIONAL) {
            return List.of("Some(value)", "None");
        }
        if (type.form() == CheckType.Form.RESULT) {
            return List.of("Ok(value)", "Err(error)");
        }
        final TypeTable.EnumType variants = type.declaration() == null ? null
                : caret.table().enumType(type.declaration());
        final String name = variants == null ? null : ScopeItems.visible(caret, variants.symbol());
        final List<String> patterns = new ArrayList<>();
        if (name != null) {
            for (final TypeTable.Variant variant : variants.variants()) {
                patterns.add(name + DeclaredItems.SEPARATOR + variant.name() + switch (variant.form()) {
                    case UNIT -> "";
                    case TUPLE -> "(" + String.join(", ", Collections.nCopies(variant.fields().size(), "_")) + ")";
                    case STRUCT -> " { .. }";
                });
            }
        }
        return patterns;
    }

    /**
     * Reports whether only blanks and closing braces follow the caret on its line and no block opens behind them.
     *
     * @param at the caret
     * @return whether a frame has room there
     */
    private static boolean isFree(@NotNull final LoadedCaret at) {
        final String text = at.document().text();
        int index = at.offset();
        while (index < text.length() && text.charAt(index) != '\n') {
            if (text.charAt(index) != '}' && !Character.isWhitespace(text.charAt(index))) {
                return false;
            }
            index++;
        }
        while (index < text.length() && Character.isWhitespace(text.charAt(index))) {
            index++;
        }
        return index == text.length() || text.charAt(index) != '{';
    }

    /**
     * Creates the item of a frame.
     *
     * @param at the caret
     * @param label how the list calls it
     * @param word the word that begins it, which is what is typed to find it
     * @param frame the text with the mark of the caret
     * @return the item
     */
    @NotNull
    private static CompletionItem item(@NotNull final LoadedCaret at, @NotNull final String label,
                                       @NotNull final String word, @NotNull final String frame) {
        final String written = laidOut(at.document().text(), at.offset(), frame);
        final int gap = written.indexOf(GAP);
        return CompletionItem.of(label, CompletionKind.SNIPPET).withFilterText(word)
                .withInsertText(written.substring(0, gap) + written.substring(gap + 1)).withCaret(gap);
    }

    /**
     * Writes a frame as it stands in a document at a place: its further lines behind the indentation of the place's
     * line, each level as the document indents, with the line ends of the document.
     *
     * @param text the text of the document
     * @param offset the place
     * @param frame the frame, whose lines are divided by line feeds and indented by {@link #LEVEL}
     * @return the text to insert
     */
    @NotNull
    private static String laidOut(@NotNull final String text, final int offset, @NotNull final String frame) {
        final String prefix = blanks(text.substring(text.lastIndexOf('\n', offset - 1) + 1, offset));
        final int feed = text.indexOf('\n');
        final String end = feed > 0 && text.charAt(feed - 1) == '\r' ? "\r\n" : "\n";
        final String unit = unit(text, prefix);
        final String[] lines = frame.split("\n", -1);
        final StringBuilder written = new StringBuilder(lines[0]);
        for (int index = 1; index < lines.length; index++) {
            int levels = 0;
            while (lines[index].startsWith(LEVEL, levels * LEVEL.length())) {
                levels++;
            }
            written.append(end).append(prefix).append(unit.repeat(levels))
                    .append(lines[index].substring(levels * LEVEL.length()));
        }
        return written.toString();
    }

    /**
     * Finds what a document writes for one level of indentation: what the first line behind an opening brace has more
     * than the line with the brace.
     *
     * @param text the text of the document
     * @param prefix the indentation of the line of the caret
     * @return that indentation; where no line shows it, a tab when the line of the caret holds one, otherwise four
     *         blanks
     */
    @NotNull
    private static String unit(@NotNull final String text, @NotNull final String prefix) {
        String outer = null;
        for (final String line : (Iterable<String>) text.lines()::iterator) {
            if (!line.isBlank()) {
                final String indent = blanks(line);
                if (outer != null && indent.length() > outer.length() && indent.startsWith(outer)) {
                    return indent.substring(outer.length());
                }
                outer = line.stripTrailing().endsWith("{") ? indent : null;
            }
        }
        return prefix.indexOf('\t') >= 0 ? "\t" : LEVEL;
    }

    /**
     * Returns the blanks and tabs that a line begins with.
     *
     * @param line the line or its beginning
     * @return the indentation
     */
    @NotNull
    private static String blanks(@NotNull final String line) {
        int length = 0;
        while (length < line.length() && (line.charAt(length) == ' ' || line.charAt(length) == '\t')) {
            length++;
        }
        return line.substring(0, length);
    }

    /**
     * A frame as the list calls it and as it is written.
     *
     * @param label how the list calls it
     * @param text the text with the mark of the caret
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Frame(@NotNull String label, @NotNull String text) {
    }
}
