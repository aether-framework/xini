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
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.model.library.LibraryDoc;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Comparator;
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
     * A backslash escape, a code span of any number of backticks (it may span lines), the box of a task list item, or
     * a name in square brackets that is no part of an ordinary Markdown link: not the text of an inline or reference
     * link or a definition, and not the label of a reference link.
     */
    @NotNull
    private static final Pattern CODE_OR_NAME = Pattern.compile(
            "\\\\.|(`++)(?s:.+?)(?<!`)\\1(?!`)|(?m:^[ \\t]{0,3}[-*+][ \\t]++)\\[[ xX]](?=[ \\t])"
                    + "|(?<!])\\[(" + NAME + ")](?![\\[(:])");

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
     * A line that refers to one declaration by its tag.
     */
    @NotNull
    private static final Pattern SEE = Pattern.compile("(?m)^@see[ \\t]++(" + NAME + ")[ \\t]*+$");

    /**
     * A line that starts a tag.
     */
    @NotNull
    private static final Pattern TAG = Pattern.compile("[ \\t]*+@([a-z]++)((?:[ \\t].*+)?)");

    /**
     * Characters of a name that Markdown could read as marks.
     */
    @NotNull
    private static final Pattern MARKS = Pattern.compile("[\\\\`*_\\[\\]<>#~|!&]");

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
     * traps, its references and its authors, and last the language version that introduced it and the text that
     * declares it. What the documentation does not state is left out. A library module is rendered the same way, with
     * its header line as the declaration.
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
        if (!doc.authors().isEmpty()) {
            final List<String> people = new ArrayList<>(doc.authors().size());
            for (final LibraryDoc.Author author : doc.authors()) {
                people.add(person(author));
            }
            blocks.add((people.size() == 1 ? "**Author** " : "**Authors** ") + String.join(", ", people));
        }
        blocks.add("Since XINI 1." + minor + ", declared in `" + source.canonical() + "`");
        return String.join("\n\n", blocks);
    }

    /**
     * Renders the name of an author as plain text, linked to the address when there is one.
     *
     * @param author the author
     * @return Markdown without a line end
     */
    @NotNull
    private static String person(@NotNull final LibraryDoc.Author author) {
        final String name = MARKS.matcher(author.name()).replaceAll("\\\\$0");
        return author.url() == null ? name : "[" + name + "](<" + author.url().replace("\\", "%5C") + ">)";
    }

    /**
     * Finds the tag lines of a documentation comment outside its code.
     *
     * @param comment text of the comment without its marks, with the line end {@code \n}
     * @return the tags in the order written
     * @throws NullPointerException if {@code comment} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    static @Unmodifiable List<Tag> tags(@NotNull final String comment) {
        Objects.requireNonNull(comment, "comment");
        final List<Tag> result = new ArrayList<>();
        // the text of the tag above, so that a long tag is joined once and not again for every line
        final StringBuilder text = new StringBuilder();
        String name = null;
        TextRange range = TextRange.empty(0);
        for (final Block block : blocks(comment)) {
            if (block.form() != Form.PARAGRAPH) {
                continue;
            }
            int start = block.start();
            for (final String line : comment.substring(block.start(), block.end()).split("\n", -1)) {
                final Matcher tag = TAG.matcher(line);
                if (tag.matches()) {
                    if (name != null) {
                        result.add(new Tag(name, text.toString().strip(), range));
                    }
                    name = tag.group(1);
                    range = TextRange.of(start + tag.start(1) - 1, start + line.stripTrailing().length());
                    text.setLength(0);
                    text.append(tag.group(2).strip());
                } else if (name != null) {
                    text.append(' ').append(line.strip());
                }
                start += line.length() + 1;
            }
        }
        if (name != null) {
            result.add(new Tag(name, text.toString().strip(), range));
        }
        return List.copyOf(result);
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
     * Finds the names of declarations that a documentation comment refers to.
     *
     * <p>These are the names in square brackets that {@link #hover} writes as code spans, and the names of the
     * {@code @see} tags. Code is left out.
     *
     * @param comment text of the comment without its marks, with the line end {@code \n}
     * @return the ranges of the names without their brackets, ascending and disjoint
     * @throws NullPointerException if {@code comment} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static @Unmodifiable List<TextRange> references(@NotNull final String comment) {
        Objects.requireNonNull(comment, "comment");
        final List<TextRange> result = new ArrayList<>();
        for (final Block block : blocks(comment)) {
            if (block.form() != Form.PARAGRAPH) {
                continue;
            }
            final String paragraph = comment.substring(block.start(), block.end());
            for (final Pattern pattern : List.of(CODE_OR_NAME, SEE)) {
                final int group = pattern.matcher("").groupCount();
                final Matcher matcher = pattern.matcher(paragraph);
                while (matcher.find()) {
                    if (matcher.group(group) != null) {
                        result.add(TextRange.of(block.start() + matcher.start(group),
                                block.start() + matcher.end(group)));
                    }
                }
            }
        }
        result.sort(Comparator.comparingInt(TextRange::start));
        return List.copyOf(result);
    }

    /**
     * Adapts a description paragraph by paragraph and keeps the text of its fenced and indented code blocks.
     *
     * @param markdown description of the documentation
     * @return adapted Markdown
     */
    @NotNull
    private static String description(@NotNull final String markdown) {
        final List<String> result = new ArrayList<>();
        for (final Block block : blocks(markdown)) {
            final String text = markdown.substring(block.start(), block.end());
            result.add(switch (block.form()) {
                case PARAGRAPH -> names(text);
                case BARE_FENCE -> text.stripTrailing() + LANGUAGE;
                case OTHER -> text;
            });
        }
        return String.join("\n", result);
    }

    /**
     * Divides Markdown into paragraphs and other lines.
     *
     * <p>A paragraph is one block, so that a code span over two lines stays one. A line indented by four blanks after
     * a blank line or another such line is code, as in Markdown outside a list.
     *
     * @param markdown the text
     * @return the blocks in order; one line end stands between two of them
     */
    @NotNull
    private static List<Block> blocks(@NotNull final String markdown) {
        final List<Block> blocks = new ArrayList<>();
        String open = "";
        boolean codeAllowed = true;
        int paragraph = -1;
        int start = 0;
        while (start <= markdown.length()) {
            final int newline = markdown.indexOf('\n', start);
            final int end = newline < 0 ? markdown.length() : newline;
            final String line = markdown.substring(start, end);
            final Matcher fence = FENCE.matcher(line);
            final boolean marks = fence.matches();
            final boolean code = marks || !open.isEmpty() || line.isBlank()
                    || codeAllowed && paragraph < 0 && INDENTED.matcher(line).matches();
            if (code) {
                if (paragraph >= 0) {
                    blocks.add(new Block(paragraph, start - 1, Form.PARAGRAPH));
                    paragraph = -1;
                }
                Form form = Form.OTHER;
                if (marks) {
                    final boolean bare = fence.group(2).isBlank();
                    if (open.isEmpty()) {
                        open = fence.group(1);
                        form = bare ? Form.BARE_FENCE : Form.OTHER;
                    } else if (bare && fence.group(1).startsWith(open)) {
                        open = "";
                    }
                    codeAllowed = false;
                } else if (open.isEmpty() && line.isBlank()) {
                    codeAllowed = true;
                }
                blocks.add(new Block(start, end, form));
            } else {
                paragraph = paragraph < 0 ? start : paragraph;
                codeAllowed = false;
            }
            start = end + 1;
        }
        if (paragraph >= 0) {
            blocks.add(new Block(paragraph, markdown.length(), Form.PARAGRAPH));
        }
        return blocks;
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

    /**
     * One tag of a documentation comment.
     *
     * @param name name of the tag without {@code @}
     * @param text text behind the name, the lines below it included
     * @param range the line of the tag, from its {@code @}
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Tag(@NotNull String name, @NotNull String text, @NotNull TextRange range) {
    }

    /**
     * The kind of a block of Markdown.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private enum Form {

        /**
         * Adjacent lines of text.
         */
        PARAGRAPH,

        /**
         * The line that opens a fenced block without a language.
         */
        BARE_FENCE,

        /**
         * A blank line, a line of code, or another fence.
         */
        OTHER
    }

    /**
     * One block of Markdown.
     *
     * @param start offset of its first character
     * @param end offset behind its last character, without the line end
     * @param form what the block is
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Block(int start, int end, @NotNull Form form) {
    }
}
