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

import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.model.library.LibraryDoc;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.UnaryOperator;
import java.util.regex.MatchResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Renders the documentation of library declarations as Markdown for an editor.
 *
 * <p>The description of a declaration is Markdown already. Two things are adapted: a name in square brackets, such as
 * {@code [List::push]}, becomes a link to its declaration, or a code span when it has none, and a fenced block without
 * a language is marked as XINI, so that an editor can colour it. Code keeps its text.
 *
 * <p>The text of an ordinary file comes from a stranger. {@link #documentation} gives it the same form, and lets
 * nothing of it act on its own, see {@link StrangerMarkdown}.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 * @see LibraryDoc
 * @see StrangerMarkdown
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
    static final Pattern FENCE = Pattern.compile(" {0,3}(`{3,}+|~{3,}+)(.*+)");

    /**
     * A line that refers to one declaration by its tag.
     */
    @NotNull
    private static final Pattern SEE = Pattern.compile("(?m)^@see[ \\t]++(" + NAME + ")[ \\t]*+$");

    /**
     * The start of a web address in a name, which a viewer could turn into a link of its own: the colon behind a
     * scheme and the dot behind {@code www}.
     */
    @NotNull
    private static final Pattern LINKED = Pattern.compile("(?i)\\b(https?|ftp|www)([:.])");

    /**
     * Characters of a name that Markdown could read as marks.
     */
    @NotNull
    private static final Pattern MARKS = Pattern.compile("[\\\\`*_\\[\\]<>#~|!&]");

    /**
     * Largest number of characters of the summary of a documentation.
     */
    private static final int MAX_SUMMARY = 900;

    /**
     * Prevents construction of the namespace.
     *
     * @throws AssertionError always
     */
    private LibraryMarkdown() {
        throw new AssertionError("no instances");
    }

    /**
     * Describes one library declaration.
     *
     * <p>The description with cost and examples is the text of the page; the parameters, the result, the traps, the
     * references and the authors are its rows. What the documentation does not state is left out. A library module is
     * described the same way, with its header line as the declaration.
     *
     * @param kind what is declared
     * @param head the declaration without its body
     * @param doc documentation of the declaration
     * @param minor rank of the XINI version that introduced the declaration, see {@link LibraryVersion}
     * @param source address of the text that declares it
     * @param target the place of the declaration, or {@code null} when an editor cannot open it
     * @param places finds the declaration of a type by its name
     * @param links finds what the text refers to
     * @return the page
     * @throws NullPointerException if a required argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static DocPage page(@NotNull final DocPage.Kind kind,
                               @NotNull final String head,
                               @NotNull final LibraryDoc doc,
                               final int minor,
                               @NotNull final ResourceId source,
                               @Nullable final FileRange target,
                               @NotNull final Function<String, FileRange> places,
                               @NotNull final DocLinks links) {
        Objects.requireNonNull(head, "head");
        Objects.requireNonNull(doc, "doc");
        Objects.requireNonNull(links, "links");
        final String address = Objects.requireNonNull(source, "source").canonical();
        return new DocPage(kind, new DocPage.Place(address.replace("/", " › "), target),
                DocSignature.of(head, places), null, doc.markdown().isEmpty() ? "" : description(doc.markdown(), links),
                summary(doc, links), rows(doc, text -> names(text, links), links), null, LibraryVersion.text(minor));
    }

    /**
     * Adds the documentation that a user wrote to a page.
     *
     * <p>The text is one of a stranger: HTML and images do nothing, and only {@code http}, {@code https} and
     * {@code mailto} addresses and the addresses that {@code links} gives are links.
     *
     * @param page the page of the declaration
     * @param doc documentation of the declaration
     * @param links finds what the text refers to
     * @return the page with the text and the rows of the documentation
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static DocPage documented(@NotNull final DocPage page, @NotNull final LibraryDoc doc,
                                     @NotNull final DocLinks links) {
        final List<DocPage.Row> rows = new ArrayList<>(rows(doc, text -> StrangerMarkdown.line(text, links), links));
        if (doc.since() != null) {
            rows.add(DocPage.Row.of("Since", DocPage.Entry.text(StrangerMarkdown.line(doc.since(), links))));
        }
        return page.withText(StrangerMarkdown.description(doc.markdown(), links),
                StrangerMarkdown.line(DocPage.cut(doc.summary(), MAX_SUMMARY), links)).withRows(rows);
    }

    /**
     * Collects what the tags of a documentation state.
     *
     * @param doc the documentation
     * @param text renders the text of a tag
     * @param links finds what the {@code @see} tags name
     * @return one row for each kind of tag that is used
     */
    @NotNull
    private static List<DocPage.Row> rows(@NotNull final LibraryDoc doc, @NotNull final UnaryOperator<String> text,
                                          @NotNull final DocLinks links) {
        final List<DocPage.Row> rows = new ArrayList<>();
        if (!doc.parameters().isEmpty()) {
            rows.add(new DocPage.Row("Params", doc.parameters().entrySet().stream().map(parameter ->
                    new DocPage.Entry(parameter.getKey(), text.apply(parameter.getValue()).strip(), null, false))
                    .toList()));
        }
        if (doc.returns() != null) {
            rows.add(DocPage.Row.of("Returns", DocPage.Entry.text(text.apply(doc.returns()))));
        }
        if (!doc.traps().isEmpty()) {
            rows.add(new DocPage.Row("Traps", doc.traps().entrySet().stream()
                    .map(trap -> DocPage.Entry.text((code(trap.getKey()) + ' ' + text.apply(trap.getValue())).strip()))
                    .toList()));
        }
        if (!doc.see().isEmpty()) {
            rows.add(DocPage.Row.of("See also", DocPage.Entry.text(
                    doc.see().stream().map(links::markdown).collect(Collectors.joining(", ")))));
        }
        if (!doc.authors().isEmpty()) {
            rows.add(DocPage.Row.of(doc.authors().size() == 1 ? "Author" : "Authors", DocPage.Entry.text(
                    doc.authors().stream().map(LibraryMarkdown::person).collect(Collectors.joining(", ")))));
        }
        return rows;
    }

    /**
     * Renders the documentation of a declaration of an ordinary file, or of the file itself.
     *
     * <p>The order is the one of {@link #page}, followed by the version of the {@code @since} tag. The text is one of
     * a stranger: HTML and images do nothing, and only {@code http}, {@code https} and {@code mailto} addresses and
     * the addresses that {@code links} gives are links.
     *
     * @param doc documentation of the declaration
     * @param links finds what the text refers to
     * @return Markdown without a line end at its end, empty when the documentation states nothing
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String documentation(@NotNull final LibraryDoc doc, @NotNull final DocLinks links) {
        Objects.requireNonNull(doc, "doc");
        Objects.requireNonNull(links, "links");
        final List<String> blocks = new ArrayList<>(blocks(doc, StrangerMarkdown.description(doc.markdown(), links),
                text -> StrangerMarkdown.line(text, links), links));
        if (doc.since() != null) {
            blocks.add("**Since** " + StrangerMarkdown.line(doc.since(), links));
        }
        return String.join("\n\n", blocks);
    }

    /**
     * Renders a name as a code span.
     *
     * @param name the name
     * @return a code span on one line that the name cannot end, empty for an empty name
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String code(@NotNull final String name) {
        return span(Objects.requireNonNull(name, "name").replaceAll("[\r\n]++", " "));
    }

    /**
     * Renders what a doc comment states, without the declaration and its place.
     *
     * @param doc the documentation
     * @param description the rendered description, may be empty
     * @param text renders the text of a tag
     * @param links finds what the {@code @see} tags name
     * @return the blocks in order
     */
    @NotNull
    private static List<String> blocks(@NotNull final LibraryDoc doc, @NotNull final String description,
                                       @NotNull final UnaryOperator<String> text,
                                       @NotNull final DocLinks links) {
        final List<String> blocks = new ArrayList<>();
        if (!description.isEmpty()) {
            blocks.add(description);
        }
        if (!doc.parameters().isEmpty()) {
            blocks.add("**Parameters**");
            blocks.add(entries(doc.parameters(), ": ", text));
        }
        final String returns = doc.returns();
        if (returns != null) {
            blocks.add("**Returns** " + text.apply(returns));
        }
        if (!doc.traps().isEmpty()) {
            blocks.add("**Traps**");
            blocks.add(entries(doc.traps(), " ", text));
        }
        if (!doc.see().isEmpty()) {
            final List<String> references = new ArrayList<>(doc.see().size());
            for (final String reference : doc.see()) {
                references.add(links.markdown(reference));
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
        return blocks;
    }

    /**
     * Renders the name of an author as plain text, linked to the address when there is one.
     *
     * @param author the author
     * @return Markdown without a line end
     */
    @NotNull
    private static String person(@NotNull final LibraryDoc.Author author) {
        final String name = plain(author.name());
        return author.url() == null ? name : "[" + name + "](<" + author.url().replace("\\", "%5C") + ">)";
    }

    /**
     * Renders a text so that an editor shows it as it is: no mark, no link.
     *
     * @param text the text, without a line end
     * @return Markdown without a line end
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String plain(@NotNull final String text) {
        return LINKED.matcher(MARKS.matcher(Objects.requireNonNull(text, "text")).replaceAll("\\\\$0"))
                .replaceAll("$1\\\\$2");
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
        for (final LibraryDoc.Tag tag : LibraryDoc.tags(comment)) {
            if (!tag.miss()) {
                result.add(new Tag(tag.name(), tag.text().strip(), tag.range()));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Renders a text as one code span, whatever it contains.
     *
     * @param text the text
     * @return a code span with a mark longer than any run of backticks in the text, or an empty text for an empty one
     */
    @NotNull
    static String span(@NotNull final String text) {
        if (text.isEmpty()) {
            return "";
        }
        final String mark = "`".repeat(longestRun(text) + 1);
        final String pad = text.startsWith("`") || text.endsWith("`") ? " " : "";
        return mark + pad + text + pad + mark;
    }

    /**
     * Measures the longest run of backticks in a text.
     *
     * @param text the text
     * @return the length of the run, zero without a backtick
     */
    static int longestRun(@NotNull final String text) {
        int longest = 0;
        int run = 0;
        for (int i = 0; i < text.length(); i++) {
            run = text.charAt(i) == '`' ? run + 1 : 0;
            longest = Math.max(longest, run);
        }
        return longest;
    }

    /**
     * Renders the first paragraph of the description of a library declaration.
     *
     * @param doc documentation of the declaration
     * @param links finds what the text refers to
     * @return one line of Markdown, empty when the documentation has no summary
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String summary(@NotNull final LibraryDoc doc, @NotNull final DocLinks links) {
        return names(Objects.requireNonNull(doc, "doc").summary(), Objects.requireNonNull(links, "links"));
    }

    /**
     * Finds the names of declarations that a documentation comment refers to.
     *
     * <p>These are the names in square brackets that {@link #page} writes as links, and the names of the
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
     * @param links finds what the text refers to
     * @return adapted Markdown
     */
    @NotNull
    private static String description(@NotNull final String markdown, @NotNull final DocLinks links) {
        final List<String> result = new ArrayList<>();
        for (final Block block : blocks(markdown)) {
            final String text = markdown.substring(block.start(), block.end());
            result.add(switch (block.form()) {
                case PARAGRAPH -> names(text, links);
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
    static List<Block> blocks(@NotNull final String markdown) {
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
     * @param text renders the text of a tag
     * @return one list item for each tag
     */
    @NotNull
    private static String entries(@NotNull final Map<String, String> tags, @NotNull final String separator,
                                  @NotNull final UnaryOperator<String> text) {
        final List<String> items = new ArrayList<>(tags.size());
        for (final Map.Entry<String, String> tag : tags.entrySet()) {
            items.add(("- " + span(tag.getKey()) + separator + text.apply(tag.getValue())).stripTrailing());
        }
        return String.join("\n", items);
    }

    /**
     * Turns the names in square brackets of one line into links or code spans.
     *
     * @param line Markdown outside a code block
     * @param links finds what the text refers to
     * @return the line with its code spans and other links unchanged
     */
    @NotNull
    private static String names(@NotNull final String line, @NotNull final DocLinks links) {
        return CODE_OR_NAME.matcher(line).replaceAll((@NotNull final MatchResult match) -> {
            final String name = match.group(2);
            return Matcher.quoteReplacement(name == null ? match.group() : links.markdown(name));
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
    enum Form {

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
    record Block(int start, int end, @NotNull Form form) {
    }
}
