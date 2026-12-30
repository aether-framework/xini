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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The text of a long file without the keys that no other place names.
 *
 * <p>Most lines of a long configuration are keys with a plain value. A change elsewhere means the same to a load that
 * lacks them, and such a load takes a small part of the time. A line is left out when it holds nothing but one key, at
 * most a built-in type and a number, a truth value or a simple text, and when no file of the load has the name of the
 * key at another place.
 *
 * <p>A file can also use a whole section, whose type depends on every key in it. So {@link ChangeProof} compares the
 * messages and types of the shorter text with those of the whole one before it relies on it.
 *
 * <p>A name written with an escaped character would not be found, so a file whose load has one stays whole.
 *
 * <h2>Thread safety</h2>
 * Immutable and thread-safe.
 *
 * @param text the shorter text
 * @param cuts the lines that are left out, in their order, each with the documentation above it and its line end
 * @param names the names of the keys on these lines
 * @author Erik Pförtner
 * @since 0.2.0
 */
record Excerpt(@NotNull String text, @NotNull List<Cut> cuts, @NotNull Set<String> names) {

    /**
     * Smallest number of lines that are worth a load of their own.
     */
    static final int MIN_LINES = 200;

    /**
     * A line with one key that is certain to have no effect on anything else.
     */
    @NotNull
    private static final Pattern LINE = Pattern.compile("[ \\t]*([\\p{L}_][\\p{L}\\p{N}_]*)[ \\t]*"
            + "(?::[ \\t]*(?:int|long|double|boolean|string)\\??[ \\t]*)?=[ \\t]*"
            + "(?:[-+]?\\d+(?:\\.\\d+)?|true|false|\"[^\"\\\\$]*\")[ \\t]*\\r?");

    /**
     * A word.
     */
    @NotNull
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}_]+");

    /**
     * The start of a line that is more than a declaration.
     */
    @NotNull
    private static final Pattern STRUCTURE = Pattern.compile("(?m)^[ \\t]*[\\[#]");

    /**
     * Creates an excerpt.
     *
     * @throws NullPointerException if an argument is {@code null}
     */
    Excerpt {
        Objects.requireNonNull(text, "text");
        cuts = List.copyOf(cuts);
        names = Set.copyOf(names);
    }

    /**
     * Shortens a file.
     *
     * @param root the root of its tree
     * @param others the texts of the other files of the load
     * @param places the offsets of its messages, whose lines stay
     * @return the shorter text, or {@code null} when too few lines can go
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    static Excerpt of(@NotNull final SyntaxNode root, @NotNull final List<String> others,
                      @NotNull final Set<Integer> places) {
        final String whole = Objects.requireNonNull(root, "root").fullText();
        Objects.requireNonNull(places, "places");
        if (whole.lines().limit(MIN_LINES + 1L).count() <= MIN_LINES) {
            return null;
        }
        final Set<String> once = new HashSet<>();
        final Set<String> often = new HashSet<>();
        final List<String> texts = new ArrayList<>(Objects.requireNonNull(others, "others"));
        texts.add(whole);
        for (final String text : texts) {
            if (text.contains("\\u")) {
                return null;
            }
            final Matcher word = WORD.matcher(text);
            while (word.find()) {
                if (!once.add(word.group())) {
                    final boolean _ = often.add(word.group());
                }
            }
        }
        final List<Cut> cuts = new ArrayList<>();
        final Set<String> names = new HashSet<>();
        final StringBuilder left = new StringBuilder();
        int end = 0;
        for (final SyntaxNode node : outside(root)) {
            if (!node.kind().equals(XiniKind.ENTRY.kind())) {
                continue;
            }
            final int start = whole.lastIndexOf('\n', node.range().start() - 1) + 1;
            final int next = whole.indexOf('\n', node.range().start()) + 1;
            if (next == 0 || start < end || node.range().end() > next) {
                continue;
            }
            final Matcher line = LINE.matcher(whole).region(start, next - 1);
            if (!line.matches() || often.contains(line.group(1))) {
                continue;
            }
            final int from = documented(whole, end, start);
            final SyntaxToken previous = Objects.requireNonNull(node.firstToken()).previousToken();
            // documentation further up would belong to the next item then
            if (!whole.substring(Math.min(from, Math.max(end, previous == null ? 0 : previous.range().end())), from)
                    .contains("///") && places.stream().noneMatch(place -> place >= from && place < next)) {
                left.append(whole, end, from);
                cuts.add(new Cut(from, next, from - left.length()));
                names.add(line.group(1));
                end = next;
            }
        }
        return cuts.size() < MIN_LINES ? null
                : new Excerpt(left.append(whole, end, whole.length()).toString(), cuts, names);
    }

    /**
     * Finds the documentation directly above a key, which goes with it.
     *
     * @param text the text of the file
     * @param from the start of the first line that is not left out yet
     * @param line the start of the line of the key
     * @return the start of the first line of the documentation, or of the key without one
     */
    private static int documented(@NotNull final String text, final int from, final int line) {
        int start = line;
        while (start > from) {
            final int above = text.lastIndexOf('\n', start - 2) + 1;
            if (above < from || !text.substring(above, start).stripLeading().startsWith("///")) {
                break;
            }
            start = above;
        }
        return start;
    }

    /**
     * Finds the nodes of a file without what is in its entries, which are most of a long one.
     *
     * @param root the root of its tree
     * @return the nodes in their order, the entries among them
     * @throws NullPointerException if {@code root} is {@code null}
     */
    @NotNull
    static List<SyntaxNode> outside(@NotNull final SyntaxNode root) {
        final List<SyntaxNode> nodes = new ArrayList<>();
        final Deque<SyntaxNode> open = new ArrayDeque<>();
        open.push(Objects.requireNonNull(root, "root"));
        while (!open.isEmpty()) {
            final SyntaxNode node = open.pop();
            nodes.add(node);
            if (!node.kind().equals(XiniKind.ENTRY.kind())) {
                node.children().reversed().forEach(open::push);
            }
        }
        return nodes;
    }

    /**
     * Moves edits of the whole text to the shorter one.
     *
     * @param edits the edits
     * @return the same edits there, or {@code null} for a change that a missing line may have to do with
     * @throws NullPointerException if {@code edits} is {@code null}
     */
    @Nullable
    List<TextEdit> edits(@NotNull final List<TextEdit> edits) {
        final List<TextEdit> moved = new ArrayList<>(Objects.requireNonNull(edits, "edits").size());
        for (final TextEdit edit : edits) {
            final int start = edit.span().start();
            final int end = edit.span().end();
            if (STRUCTURE.matcher(edit.replacement()).find() || WORD.matcher(edit.replacement()).results()
                    .anyMatch(word -> this.names.contains(word.group()))
                    || this.cuts.stream().anyMatch(cut -> start == end ? cut.start() < start && start < cut.end()
                    : cut.start() < end && start < cut.end())) {
                return null;
            }
            moved.add(TextEdit.replace(Span.of(edit.span().unit(), this.place(start), this.place(end)),
                    edit.replacement()));
        }
        return moved;
    }

    /**
     * Finds where a place of the whole text is in the shorter one.
     *
     * @param offset the offset in the whole text
     * @return the offset in the shorter text; that of the next line for one that is left out
     */
    int place(final int offset) {
        final Cut cut = this.last(one -> one.start() < offset);
        return cut == null ? offset : offset - cut.before() - Math.min(cut.end(), offset) + cut.start();
    }

    /**
     * Finds where a place of the shorter text is in the whole one.
     *
     * @param offset the offset in the shorter text
     * @return the offset in the whole text; behind the missing lines when some stood there
     */
    int original(final int offset) {
        final Cut cut = this.last(one -> one.start() - one.before() <= offset);
        return cut == null ? offset : offset + cut.before() + cut.end() - cut.start();
    }

    /**
     * Finds the last line of those that are before a place.
     *
     * @param isBefore tells whether a line is before the place, which no line is that follows one that is not
     * @return the line, or {@code null} when none is before the place
     */
    @Nullable
    private Cut last(@NotNull final Predicate<Cut> isBefore) {
        int low = 0;
        int high = this.cuts.size();
        while (low < high) {
            final int middle = (low + high) >>> 1;
            if (isBefore.test(this.cuts.get(middle))) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        return low == 0 ? null : this.cuts.get(low - 1);
    }

    /**
     * A line that is left out, with the documentation above it.
     *
     * @param start where it starts in the whole text
     * @param end where the next line starts
     * @param before how many characters are left out before it
     * @author Erik Pförtner
     * @since 0.2.0
     */
    record Cut(int start, int end, int before) {
    }
}
