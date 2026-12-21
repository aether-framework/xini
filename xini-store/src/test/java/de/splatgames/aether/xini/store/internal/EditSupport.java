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

package de.splatgames.aether.xini.store.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.nodes.syntax.SyntaxTrivia;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import de.splatgames.aether.xini.syntax.kind.XiniKindSets;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Supplies independent parse and losslessness oracles for tree-edit tests.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EditSupport {

    /**
     * Prevents construction of the test namespace.
     */
    private EditSupport() {
        throw new AssertionError("no instances");
    }

    /**
     * Parses a fixture according to its file-name suffix.
     *
     * @param name source name ending in {@code .ini} or {@code .xini}
     * @param text exact source text
     * @return lossless parsed tree
     */
    @NotNull
    static SyntaxTree parse(@NotNull final String name, @NotNull final String text) {
        final XiniLanguage language = name.endsWith(".xini") ? XiniLanguage.xini() : XiniLanguage.ini();
        return language.parse(SourceUnit.standalone(SourceText.of(name, text))).tree();
    }

    /**
     * Parses a fixture at XINI level with documentation comments.
     *
     * @param text exact source text
     * @return lossless parsed tree
     */
    @NotNull
    static SyntaxTree parseDocs(@NotNull final String text) {
        return XiniLanguage.xini(XiniParseOptions.defaults().withDocComments(true))
                .parse(SourceUnit.standalone(SourceText.of("app.xini", text))).tree();
    }

    /**
     * Finds an entry by document-order index without store production code.
     *
     * @param tree parsed tree
     * @param index zero-based entry index
     * @return selected entry node
     */
    @NotNull
    static SyntaxNode entry(@NotNull final SyntaxTree tree, final int index) {
        return nodes(tree, XiniKind.ENTRY).get(index);
    }

    /**
     * Finds a section header by document-order index without store production code.
     *
     * @param tree parsed tree
     * @param index zero-based header index
     * @return selected section-header node
     */
    @NotNull
    static SyntaxNode header(@NotNull final SyntaxTree tree, final int index) {
        return nodes(tree, XiniKind.SECTION_HEADER).get(index);
    }

    /**
     * Finds nodes of one kind with an explicit document-order walk.
     *
     * @param tree parsed tree
     * @param kind selected kind
     * @return matching nodes
     */
    @NotNull
    static List<SyntaxNode> nodes(@NotNull final SyntaxTree tree, @NotNull final XiniKind kind) {
        final List<SyntaxNode> result = new ArrayList<>();
        final Deque<SyntaxNode> pending = new ArrayDeque<>();
        pending.push(tree.root());
        while (!pending.isEmpty()) {
            final SyntaxNode node = pending.pop();
            if (node.kind().equals(kind.kind())) {
                result.add(node);
            }
            final List<SyntaxNode> children = new ArrayList<>();
            for (final SyntaxNode child : node.children()) {
                children.add(child);
            }
            for (int child = children.size() - 1; child >= 0; child--) {
                pending.push(children.get(child));
            }
        }
        return List.copyOf(result);
    }

    /**
     * Cuts unchanged-coordinate source ranges from text.
     *
     * @param text exact source text
     * @param changes ordered source changes
     * @return concatenation outside change ranges
     */
    @NotNull
    static String remainder(@NotNull final String text, @NotNull final List<TextChange> changes) {
        final StringBuilder result = new StringBuilder(text.length());
        int copied = 0;
        for (final TextChange change : changes) {
            result.append(text, copied, change.offset());
            copied = change.end();
        }
        result.append(text, copied, text.length());
        return result.toString();
    }

    /**
     * Cuts the edited-coordinate images of replacements from edited text.
     *
     * @param text exact edited text
     * @param changes ordered source changes
     * @return concatenation outside replacement images
     */
    @NotNull
    static String editedRemainder(@NotNull final String text, @NotNull final List<TextChange> changes) {
        final StringBuilder result = new StringBuilder(text.length());
        int copied = 0;
        int delta = 0;
        for (final TextChange change : changes) {
            final int imageStart = change.offset() + delta;
            result.append(text, copied, imageStart);
            copied = imageStart + change.replacement().length();
            delta += change.delta();
        }
        result.append(text, copied, text.length());
        return result.toString();
    }

    /**
     * Inventories every comment trivia piece and every whitespace-only line.
     *
     * @param tree parsed tree
     * @return inventory ordered by offset then kind
     */
    @NotNull
    static List<TriviaAt> triviaInventory(@NotNull final SyntaxTree tree) {
        final List<TriviaAt> result = new ArrayList<>();
        for (final SyntaxToken token : tree.root().descendantTokens()) {
            addComments(result, token.leadingTrivia());
            addComments(result, token.trailingTrivia());
        }
        final String text = tree.text();
        int lineStart = 0;
        for (int offset = 0; offset <= text.length(); offset++) {
            if (offset == text.length() || text.charAt(offset) == '\n' || text.charAt(offset) == '\r') {
                int lineEnd = offset;
                boolean blank = lineStart < lineEnd;
                for (int index = lineStart; blank && index < lineEnd; index++) {
                    final char character = text.charAt(index);
                    blank = character == ' ' || character == '\t';
                }
                if (blank || lineStart == lineEnd) {
                    result.add(new TriviaAt(lineStart, text.substring(lineStart, lineEnd), false));
                }
                if (offset < text.length() && text.charAt(offset) == '\r'
                        && offset + 1 < text.length() && text.charAt(offset + 1) == '\n') {
                    offset++;
                }
                lineStart = offset + 1;
            }
        }
        result.sort(Comparator.comparingInt(TriviaAt::offset).thenComparing(TriviaAt::comment));
        return List.copyOf(result);
    }

    /**
     * Applies every shared losslessness oracle to a completed edit.
     *
     * @param oldTree unchanged tree
     * @param edited completed edit
     * @param expected literal expected text
     */
    static void assertEdit(@NotNull final SyntaxTree oldTree, @NotNull final EditedText edited,
                           @NotNull final String expected) {
        assertThat(edited.text()).isEqualTo(expected);
        assertThat(editedRemainder(edited.text(), edited.changes()))
                .isEqualTo(remainder(oldTree.text(), edited.changes()));
        final String oldText = oldTree.text();
        final boolean xini = oldText.startsWith("#xini") || oldText.startsWith("﻿#xini");
        final SyntaxTree newTree = parse(xini ? "edited.xini" : "edited.ini", edited.text());
        assertThat(ReparseCheck.firstMismatch(oldTree, newTree, edited.changes(), Cancellation.NONE)).isEqualTo(-1);
        final List<TriviaAt> fresh = triviaInventory(newTree);
        for (final TriviaAt old : triviaInventory(oldTree)) {
            if (insideRange(old.offset(), edited.changes())) {
                continue;
            }
            final int mapped = TextChanges.mapOffset(edited.changes(), old.offset());
            final TriviaAt expectedTrivia = new TriviaAt(mapped, old.text(), old.comment());
            if (fresh.contains(expectedTrivia) || splitBlankLineAtSeam(old, mapped, edited.text(), fresh)) {
                continue;
            }
            assertThat(fresh).as("mapped trivia at %s", old.offset()).contains(expectedTrivia);
        }
    }

    /**
     * Recognizes a blank line whose source LF joins a replacement-owned CR at a protected seam.
     *
     * @param old old-tree trivia entry
     * @param mapped mapped start of the unchanged LF
     * @param text edited text
     * @param fresh edited-tree trivia inventory
     * @return whether the same blank line begins one replacement character before its mapped LF
     */
    private static boolean splitBlankLineAtSeam(@NotNull final TriviaAt old, final int mapped,
                                                @NotNull final String text, @NotNull final List<TriviaAt> fresh) {
        return !old.comment() && old.text().isEmpty() && mapped > 0 && mapped < text.length()
                && text.charAt(mapped - 1) == '\r' && text.charAt(mapped) == '\n'
                && fresh.contains(new TriviaAt(mapped - 1, "", false));
    }

    /**
     * Adds comment trivia from one immutable list.
     *
     * @param result inventory destination
     * @param trivia trivia list
     */
    private static void addComments(@NotNull final List<TriviaAt> result,
                                    @NotNull final List<SyntaxTrivia> trivia) {
        for (final SyntaxTrivia piece : trivia) {
            if (XiniKindSets.COMMENTS.contains(piece.kind())) {
                result.add(new TriviaAt(piece.range().start(), piece.text(), true));
            }
        }
    }

    /**
     * Tests whether an offset lies in a replaced source range.
     *
     * @param offset old source offset
     * @param changes ordered source changes
     * @return whether a non-empty range contains the offset
     */
    private static boolean insideRange(final int offset, @NotNull final List<TextChange> changes) {
        for (final TextChange change : changes) {
            if (change.offset() <= offset && offset < change.end()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Describes one comment or blank line without source-tree identity.
     *
     * @param offset source offset
     * @param text exact comment or blank-line text
     * @param comment whether this is comment trivia
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record TriviaAt(int offset, @NotNull String text, boolean comment) {
    }
}
