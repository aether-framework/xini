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

package de.splatgames.aether.xini.intellij.overrides;

import com.intellij.codeInspection.ProblemHighlightType;
import com.intellij.openapi.editor.Document;
import com.intellij.openapi.fileEditor.FileDocumentManager;
import com.intellij.openapi.util.text.StringUtil;
import com.intellij.openapi.vfs.VirtualFile;
import com.intellij.openapi.vfs.VirtualFileManager;
import com.intellij.util.io.URLUtil;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.net.URI;
import java.nio.file.FileSystemNotFoundException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.StringJoiner;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Decides how the editor marks a problem that the language server found, and how it shows the text of it.
 *
 * <p>It follows Java: a name that leads nowhere gets the look of an unknown symbol, which is another one than that of a
 * mistake in the code. The colours of both are the user's and come from the colour scheme. A name that nothing uses is
 * grey and a deprecated one is struck through; the server marks these itself.
 *
 * <p>The server sends a text of lines: the sentence about the marked place, then notes and helps, then further places
 * with their addresses. The tooltip shows names as code, two types that do not fit as a table and the places as links.
 *
 * <p>The methods keep no state, so any thread may call them.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class XiniProblems {

    /**
     * Code of the errors about the fields of a struct. Only some of them are about a name that leads nowhere.
     */
    @NotNull
    private static final String FIELDS = "XINI2310";

    /**
     * Codes of the errors about a name that leads nowhere, may not be seen from there or leads to several places.
     *
     * <p>A private item or quantity type of another module is not among them. As a private method of another class in
     * Java it still leads to its declaration, keeps its colour and gets the usual mark of an error.
     */
    @NotNull
    private static final Set<String> UNKNOWN_NAMES = Set.of(
            // words of the language: a script mode, a modifier, an attribute
            "XINI0240", "XINI1300", "XINI2116",
            // types, units and variants in the data
            "XINI1100", "XINI1112", "XINI1129", "XINI1133",
            // included files and symbols of the preprocessor
            "XINI1403", "XINI1721",
            // names in scripts: anything, types, members, variants, units, units of several types
            "XINI2201", "XINI2202", "XINI2209", "XINI2210", "XINI2211", "XINI2212",
            // keys and modules that scripts read
            "XINI2501", "XINI2513",
            // host functions, environment variables and capabilities
            "XINI2611", "XINI2614", "XINI2616", "XINI2619");

    /**
     * Codes of the errors about a value of the wrong type.
     */
    @NotNull
    private static final Set<String> MISMATCHES = Set.of("XINI1102", "XINI2301", "XINI2313");

    /**
     * Sentence about an expression of the wrong type, with the expected and the actual type.
     */
    @NotNull
    private static final Pattern EXPRESSION = Pattern.compile("expected (.+), but this (?:is|has) (.+)");

    /**
     * Sentence about the value of a key with the wrong type, with the actual and the expected type.
     */
    @NotNull
    private static final Pattern VALUE =
            Pattern.compile("`.*` is (?:an? |of type )?([^`]+|`[^`]+`), but `.*` needs (`[^`]+`)");

    /**
     * A backquote that is part of a name: the server sets a word joiner behind it, which has no width.
     */
    @NotNull
    private static final String INNER = "`\u2060";

    /**
     * What stands between the quotes of a name. The quantifiers never give back what they took, so that a long name
     * needs no deep stack.
     */
    @NotNull
    private static final String QUOTED = "[^`]*+(?:" + INNER + "[^`]*+)*+";

    /**
     * A name in a text.
     */
    @NotNull
    private static final Pattern NAME = Pattern.compile("`(" + QUOTED + ")`");

    /**
     * The blanks of a name that a page would leave out: a row of them, or one at an end of the name.
     */
    @NotNull
    private static final Pattern BLANK = Pattern.compile(" {2,}+|^ | $");

    /**
     * The invisible mark that has the direction of the sentence, for the ends of a name with another direction.
     */
    @NotNull
    private static final String LEFT_TO_RIGHT = "\u200E";

    /**
     * Line about a further place: the address of the file, the line and the column, counted from 1, and the text.
     */
    @NotNull
    private static final Pattern PLACE = Pattern.compile("([a-zA-Z][a-zA-Z0-9+.-]*:\\S*):(\\d{1,9}):(\\d{1,9}): (.*)");

    /**
     * Start of a line with a suggestion.
     */
    @NotNull
    private static final String SUGGESTION = "help: did you mean ";

    /**
     * Codes of the errors that have a quick fix for every suggestion, which stands right below the tooltip and says the
     * same.
     */
    @NotNull
    private static final Set<String> OFFERED =
            Set.of("XINI2201", "XINI2202", "XINI2209", "XINI2310", "XINI2501", "XINI2513");

    /**
     * Prevents instances of a class with static members only.
     */
    private XiniProblems() {
    }

    /**
     * Returns the look of a problem that differs from the usual one of its severity.
     *
     * @param code code of the problem, or {@code null} when it has none
     * @param message message of the problem
     * @return the look of an unknown symbol, or {@code null} for the usual one
     * @throws NullPointerException if {@code message} is {@code null}
     */
    @Nullable
    static ProblemHighlightType look(@Nullable final String code, @NotNull final String message) {
        Objects.requireNonNull(message, "message");
        final boolean unknown = code != null
                && (UNKNOWN_NAMES.contains(code) || FIELDS.equals(code) && message.contains(" has no field "));
        return unknown ? ProblemHighlightType.LIKE_UNKNOWN_SYMBOL : null;
    }

    /**
     * Returns the text of a problem for a place that shows no formatting, such as the status bar.
     *
     * @param code code of the problem, or {@code null} when it has none
     * @param text text of the server
     * @return the sentences below each other, each with a capital and with its names in single quotes
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    static String message(@Nullable final String code, @NotNull final String text) {
        final StringJoiner lines = new StringJoiner("\n");
        for (final String line : lines(code, text)) {
            final Matcher place = PLACE.matcher(line);
            lines.add(NAME.matcher(place.matches() ? sentence(place.group(4)) + ": " + placeName(place)
                    : sentence(line)).replaceAll("'$1'").replace(INNER, "`"));
        }
        return lines.toString();
    }

    /**
     * Returns the text of a problem for its tooltip.
     *
     * @param code code of the problem, or {@code null} when it has none
     * @param text text of the server
     * @param grey the colour of what matters less, as {@code #rrggbb}
     * @param places finds the places that can be opened
     * @return the tooltip as HTML, in which every line begins at the same left edge
     * @throws NullPointerException if an argument other than {@code code} is {@code null}
     */
    @NotNull
    static String tooltip(@Nullable final String code, @NotNull final String text, @NotNull final String grey,
                          @NotNull final Places places) {
        Objects.requireNonNull(grey, "grey");
        Objects.requireNonNull(places, "places");
        final List<String> lines = lines(code, text);
        final String types = code != null && MISMATCHES.contains(code) ? types(lines.getFirst(), grey) : null;
        final StringBuilder html = new StringBuilder("<html>").append(types == null ? html(lines.getFirst()) : types);
        for (final String line : lines.subList(1, lines.size())) {
            final Matcher place = PLACE.matcher(line);
            html.append(below("", grey, place.matches() ? link(place, places) : html(line)));
        }
        if (code != null) {
            html.append(below("font-size: small; ", grey, StringUtil.escapeXmlEntities(code)));
        }
        return html.append("</html>").toString();
    }

    /**
     * Returns a line below another one. It is quieter than the sentence about the marked place, and the space above it
     * is the same for every line.
     *
     * @param style further styles of the line, each with its semicolon and a blank
     * @param grey the colour of the line
     * @param content the line as HTML
     * @return the line as HTML
     */
    @NotNull
    private static String below(@NotNull final String style, @NotNull final String grey,
                                @NotNull final String content) {
        return "<div style=\"margin-top: 6px; " + style + "color: " + grey + "\">" + content + "</div>";
    }

    /**
     * Finds a place for the links of a tooltip.
     *
     * @param address address of the file
     * @param line line of the place, counted from 1
     * @param character character of the place in its line, counted from 1
     * @return the path of the file, a colon and the offset in it, or {@code null} when it cannot be opened
     */
    @Nullable
    static String find(@NotNull final String address, final int line, final int character) {
        if (!address.startsWith("file:")) {
            return null;
        }
        final VirtualFile file;
        try {
            file = VirtualFileManager.getInstance().findFileByNioPath(Path.of(URI.create(address)));
        } catch (final IllegalArgumentException | FileSystemNotFoundException invalid) {
            return null;
        }
        final Document document = file == null ? null : FileDocumentManager.getInstance().getDocument(file);
        if (document == null || line < 1 || line > document.getLineCount()) {
            return null;
        }
        final int offset = document.getLineStartOffset(line - 1) + Math.max(character - 1, 0);
        return file.getPath() + ":" + Math.min(offset, document.getLineEndOffset(line - 1));
    }

    /**
     * Splits the text of the server into what the editor shows.
     *
     * @param code code of the problem, or {@code null} when it has none
     * @param text text of the server
     * @return the sentence about the marked place and the further lines, without a suggestion that a quick fix offers
     */
    @NotNull
    private static List<String> lines(@Nullable final String code, @NotNull final String text) {
        final List<String> all = Objects.requireNonNull(text, "text").lines().toList();
        final List<String> lines = new ArrayList<>();
        lines.add(all.isEmpty() ? "" : all.getFirst());
        final boolean offered = code != null && OFFERED.contains(code);
        all.stream().skip(1).filter(line -> !offered || !line.startsWith(SUGGESTION)).forEach(lines::add);
        return lines;
    }

    /**
     * Returns a line as a sentence.
     *
     * @param line the line, with or without the word for its kind
     * @return the line without that word and with a capital
     */
    @NotNull
    private static String sentence(@NotNull final String line) {
        return StringUtil.capitalize(StringUtil.trimStart(StringUtil.trimStart(line, "help: "), "note: "));
    }

    /**
     * Returns a line as a sentence for the tooltip.
     *
     * @param line the line, with or without the word for its kind
     * @return the sentence as HTML
     */
    @NotNull
    private static String html(@NotNull final String line) {
        return names(sentence(line));
    }

    /**
     * Sets the names of a text in the font of the editor. The platform puts that font in for the tag {@code tt}, also
     * where Swing does not know it by the name in the settings and would take the font of the system. The names keep
     * the colour of the text: the tag {@code code} takes the colours of the editor, which cannot be read on the dark
     * tooltips of a light theme.
     *
     * @param text the text
     * @return the text as HTML
     */
    @NotNull
    private static String names(@NotNull final String text) {
        return NAME.matcher(StringUtil.escapeXmlEntities(text)).replaceAll(name -> Matcher.quoteReplacement(
                "<tt>" + apart(blanks(name.group(1))) + "</tt>")).replace(INNER, "`");
    }

    /**
     * Keeps every blank of a name. A row of blanks alternates fixed and ordinary ones, so that the page shows each of
     * them and can still break the line inside the row; a blank at an end of the name is a fixed one.
     *
     * @param name the name, with its marks already escaped
     * @return the name with fixed blanks where a page would leave blanks out
     */
    @NotNull
    private static String blanks(@NotNull final String name) {
        return BLANK.matcher(name).replaceAll(row -> {
            final StringBuilder blanks = new StringBuilder();
            final int length = row.end() - row.start();
            for (int index = 0; index < length; index++) {
                final boolean isFixed = index % 2 == 0 || index == length - 1 && row.end() == name.length();
                blanks.append(isFixed ? "&nbsp;" : " ");
            }
            return blanks.toString();
        });
    }

    /**
     * Keeps a name that is written from right to left away from the sentence around it. Without the marks at both ends,
     * the signs and numbers beside the name move to its other side.
     *
     * @param name the name
     * @return the name, between two marks when it has a letter of such a script
     */
    @NotNull
    private static String apart(@NotNull final String name) {
        final boolean isRightToLeft = name.codePoints().map(Character::getDirectionality).anyMatch(direction ->
                direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT
                        || direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC);
        return isRightToLeft ? LEFT_TO_RIGHT + name + LEFT_TO_RIGHT : name;
    }

    /**
     * Returns the two types of a mismatch as a table, as Java does. The table has no space around its cells, so its
     * words begin where the other lines do.
     *
     * @param line the sentence about the marked place
     * @param grey the colour of the words in front of the types
     * @return the table as HTML, or {@code null} when the sentence names no two types
     */
    @Nullable
    private static String types(@NotNull final String line, @NotNull final String grey) {
        final Matcher expression = EXPRESSION.matcher(line);
        final Matcher value = VALUE.matcher(line);
        final String required;
        final String provided;
        if (expression.matches()) {
            required = expression.group(1);
            provided = expression.group(2);
        } else if (value.matches()) {
            required = value.group(2);
            // The kind of a value, as in "a string", stands without quotes and looks like the type beside it.
            provided = value.group(1).startsWith("`") ? value.group(1) : "`" + value.group(1) + "`";
        } else {
            return null;
        }
        return "<table cellspacing=\"0\" cellpadding=\"0\">" + row("Required type:", names(required), grey, 8)
                + row("Provided:", names(provided), grey, 0) + "</table>";
    }

    /**
     * Returns a row of the table of a mismatch.
     *
     * @param word what the type is
     * @param type the type as HTML
     * @param grey the colour of the word
     * @param below the space below the row in pixels
     * @return the row as HTML
     */
    @NotNull
    private static String row(@NotNull final String word, @NotNull final String type, @NotNull final String grey,
                              final int below) {
        return "<tr><td style=\"padding: 0px 16px " + below + "px 0px; color: " + grey + "\">" + word + "</td>"
                + "<td style=\"padding: 0px 0px " + below + "px 0px\">" + type + "</td></tr>";
    }

    /**
     * Returns a line about a further place with a link to it.
     *
     * @param place the line
     * @param places finds the places that can be opened
     * @return the sentence as HTML, without a link when the place cannot be opened
     */
    @NotNull
    private static String link(@NotNull final Matcher place, @NotNull final Places places) {
        final String target = places.find(place.group(1), Integer.parseInt(place.group(2)),
                Integer.parseInt(place.group(3)));
        final String name = StringUtil.escapeXmlEntities(placeName(place));
        return html(place.group(4)) + ": " + (target == null ? name
                : "<a href=\"#navigation/" + StringUtil.escapeXmlEntities(target) + "\">" + name + "</a>");
    }

    /**
     * Returns the name of a further place.
     *
     * @param place the line about it
     * @return the name of the file and the line
     */
    @NotNull
    private static String placeName(@NotNull final Matcher place) {
        final String address = place.group(1);
        return URLUtil.unescapePercentSequences(address.substring(address.lastIndexOf('/') + 1)) + ":" + place.group(2);
    }

    /**
     * Finds the places that a tooltip links to.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    @FunctionalInterface
    interface Places {

        /**
         * Finds a place.
         *
         * @param address address of the file
         * @param line line of the place, counted from 1
         * @param character character of the place in its line, counted from 1
         * @return the path of the file, a colon and the offset in it, or {@code null} when it cannot be opened
         */
        @Nullable
        String find(@NotNull String address, int line, int character);
    }
}
