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

package de.splatgames.aether.xini.lsp.internal;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.library.LibraryDoc;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Renders the documentation of library declarations as Markdown for an editor.
 *
 * <p>The description of a declaration is Markdown already. Two things are adapted: a name in square brackets, such as
 * {@code [List::push]}, becomes a code span, because an editor cannot follow it, and a fenced block without a language
 * is marked as XINI, so that an editor can colour it. Code keeps its text.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see LibraryDoc
 */
@ApiStatus.Internal
public final class LibraryMarkdown {

    /**
     * Language of the declaration and of examples that name none.
     */
    @NotNull
    private static final String LANGUAGE = "xini";

    /**
     * Name of a library declaration, with the type or module that holds it.
     */
    @NotNull
    private static final String NAME = "[A-Za-z_][A-Za-z0-9_]*+(?:::[A-Za-z_][A-Za-z0-9_]*+)*+"
            + "(?:<[A-Za-z0-9_:,<>? ]*>)?(?:\\(\\))?";

    /**
     * A backslash escape, a code span of any number of backticks (it may span lines), or a name in square brackets
     * that is no part of an ordinary Markdown link.
     */
    @NotNull
    private static final Pattern CODE_OR_NAME = Pattern.compile(
            "\\\\.|(`++)(?s:.+?)(?<!`)\\1(?!`)|\\[(" + NAME + ")](?![\\[(:])");

    /**
     * A line that an indented code block may start with or continue with.
     */
    @NotNull
    private static final Pattern INDENTED = Pattern.compile("(?: {4}|\t).*+");

    /**
     * The marks that open or close a fenced block, and the text after them.
     */
    @NotNull
    private static final Pattern FENCE = Pattern.compile(" {0,3}(`{3,}+|~{3,}+)(.*+)");

    /**
     * Prevents construction of the namespace.
     *
     * @throws AssertionError always
     */
    private LibraryMarkdown() {
        throw new AssertionError("no instances");
    }

    /**
     * Renders the hover of one library declaration.
     *
     * <p>The declaration comes first, then its description with cost and examples, its parameters, its result, its
     * traps and its references, and last the language version that introduced it and the text that declares it. What
     * the documentation does not state is left out.
     *
     * @param head the declaration without its body
     * @param doc documentation of the declaration
     * @param minor minor number of the XINI 1 version that introduced the declaration
     * @param source address of the text that declares it
     * @return Markdown without a line end at its end
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String hover(@NotNull final String head,
                               @NotNull final LibraryDoc doc,
                               final int minor,
                               @NotNull final ResourceId source) {
        Objects.requireNonNull(head, "head");
        Objects.requireNonNull(doc, "doc");
        Objects.requireNonNull(source, "source");
        final List<String> blocks = new ArrayList<>();
        blocks.add("```" + LANGUAGE + "\n" + head + "\n```");
        if (!doc.markdown().isEmpty()) {
            blocks.add(description(doc.markdown()));
        }
        if (!doc.parameters().isEmpty()) {
            blocks.add("**Parameters**");
            blocks.add(entries(doc.parameters(), ": "));
        }
        final String returns = doc.returns();
        if (returns != null) {
            blocks.add("**Returns** " + names(returns));
        }
        if (!doc.traps().isEmpty()) {
            blocks.add("**Traps**");
            blocks.add(entries(doc.traps(), " "));
        }
        if (!doc.see().isEmpty()) {
            final List<String> references = new ArrayList<>(doc.see().size());
            for (final String reference : doc.see()) {
                references.add(span(reference));
            }
            blocks.add("**See also** " + String.join(", ", references));
        }
        blocks.add("Since XINI 1." + minor + ", declared in `" + source.canonical() + "`");
        return String.join("\n\n", blocks);
    }

    /**
     * Renders a text as one code span, whatever it contains.
     *
     * @param text the text
     * @return a code span with a mark longer than any run of backticks in the text
     */
    @NotNull
    private static String span(@NotNull final String text) {
        int longest = 0;
        int run = 0;
        for (int i = 0; i < text.length(); i++) {
            run = text.charAt(i) == '`' ? run + 1 : 0;
            longest = Math.max(longest, run);
        }
        final String mark = "`".repeat(longest + 1);
        final String pad = text.startsWith("`") || text.endsWith("`") ? " " : "";
        return mark + pad + text + pad + mark;
    }

    /**
     * Renders the first paragraph of the description of a library declaration.
     *
     * @param doc documentation of the declaration
     * @return one line of Markdown, empty when the documentation has no summary
     * @throws NullPointerException if {@code doc} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String summary(@NotNull final LibraryDoc doc) {
        return names(Objects.requireNonNull(doc, "doc").summary());
    }

    /**
     * Adapts a description paragraph by paragraph and keeps the text of its fenced and indented code blocks.
     *
     * <p>A paragraph is adapted as a whole, so that a code span over two lines stays one. A line indented by four
     * blanks after a blank line or another such line is code, as in Markdown outside a list.
     *
     * @param markdown description of the documentation
     * @return adapted Markdown
     */
    @NotNull
    private static String description(@NotNull final String markdown) {
        final List<String> lines = new ArrayList<>();
        final List<String> paragraph = new ArrayList<>();
        String open = "";
        boolean codeAllowed = true;
        for (final String line : markdown.split("\n", -1)) {
            final Matcher fence = FENCE.matcher(line);
            if (!open.isEmpty() || fence.matches()) {
                flush(paragraph, lines);
                codeAllowed = false;
                if (!fence.matches()) {
                    lines.add(line);
                    continue;
                }
                final String marks = fence.group(1);
                final boolean bare = fence.group(2).isBlank();
                if (open.isEmpty()) {
                    open = marks;
                    lines.add(bare ? line.stripTrailing() + LANGUAGE : line);
                } else {
                    if (bare && marks.startsWith(open)) {
                        open = "";
                    }
                    lines.add(line);
                }
                continue;
            }
            if (line.isBlank()) {
                flush(paragraph, lines);
                lines.add(line);
                codeAllowed = true;
            } else if (codeAllowed && paragraph.isEmpty() && INDENTED.matcher(line).matches()) {
                lines.add(line);
            } else {
                paragraph.add(line);
                codeAllowed = false;
            }
        }
        flush(paragraph, lines);
        return String.join("\n", lines);
    }

    /**
     * Adapts the lines of one paragraph and moves them to the result.
     *
     * @param paragraph lines of the paragraph, emptied by the call
     * @param lines the result
     */
    private static void flush(@NotNull final List<String> paragraph, @NotNull final List<String> lines) {
        if (!paragraph.isEmpty()) {
            lines.addAll(List.of(names(String.join("\n", paragraph)).split("\n", -1)));
            paragraph.clear();
        }
    }

    /**
     * Renders tags that have a name as a list.
     *
     * @param tags text of each tag by its name
     * @param separator text between the name and the text
     * @return one list item for each tag
     */
    @NotNull
    private static String entries(@NotNull final Map<String, String> tags, @NotNull final String separator) {
        final List<String> items = new ArrayList<>(tags.size());
        for (final Map.Entry<String, String> tag : tags.entrySet()) {
            items.add(("- `" + tag.getKey() + "`" + separator + names(tag.getValue())).stripTrailing());
        }
        return String.join("\n", items);
    }

    /**
     * Turns the names in square brackets of one line into code spans.
     *
     * @param line Markdown outside a code block
     * @return the line with its code spans and links unchanged
     */
    @NotNull
    private static String names(@NotNull final String line) {
        return CODE_OR_NAME.matcher(line).replaceAll((@NotNull final MatchResult match) -> {
            final String name = match.group(2);
            return Matcher.quoteReplacement(name == null ? match.group() : "`" + name + "`");
        });
    }
}
