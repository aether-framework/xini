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

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies one-shot tree-derived text edit batches.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TreeEditsTest {

    /**
     * Verifies comment-aware line removals.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class Removal {

        /**
         * Keeps the mark while removing an attached first comment block.
         */
        @Test
        void preservesByteOrderMark() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "﻿; c\nk=1\nj=2\n");
            final TreeEdits edits = TreeEdits.on(tree);
            assertThat(edits.remove(EditSupport.entry(tree, 0), CommentRemoval.ATTACHED)).isTrue();
            EditSupport.assertEdit(tree, edits.finish(), "﻿j=2\n");
        }

        /**
         * Removes a CRLF-terminated attached block without leaving a lone CR.
         */
        @Test
        void removesCrLfLines() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "k=1\r\n; c\r\nj=2\r\n[s]\r\n");
            final TreeEdits edits = TreeEdits.on(tree);
            assertThat(edits.remove(EditSupport.entry(tree, 1), CommentRemoval.ATTACHED)).isTrue();
            EditSupport.assertEdit(tree, edits.finish(), "k=1\r\n[s]\r\n");
        }

        /**
         * Removes an unterminated final item and leaves the previous terminator.
         */
        @Test
        void removesUnterminatedLastLine() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "a=1\n\n; c\nb=2");
            final TreeEdits edits = TreeEdits.on(tree);
            assertThat(edits.remove(EditSupport.entry(tree, 1), CommentRemoval.ATTACHED)).isTrue();
            EditSupport.assertEdit(tree, edits.finish(), "a=1\n\n");
        }

        /**
         * Keeps independently terminated blank lines when a mixed-ending removal joins their seams.
         */
        @Test
        void preservesBlankLineAtMixedEndingRemovalSeam() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "a=1\rb=2\n\nc=3\n");
            final TreeEdits edits = TreeEdits.on(tree);
            assertThat(edits.remove(EditSupport.entry(tree, 1), CommentRemoval.SAME_LINE)).isTrue();
            EditSupport.assertEdit(tree, edits.finish(), "a=1\r\r\nc=3\n");
        }

        /**
         * Removes only the directly attached of two comment blocks.
         */
        @Test
        void keepsSeparatedCommentBlock() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "# far\n\n# near\nk=1\n");
            final TreeEdits edits = TreeEdits.on(tree);
            assertThat(edits.remove(EditSupport.entry(tree, 0), CommentRemoval.ATTACHED)).isTrue();
            EditSupport.assertEdit(tree, edits.finish(), "# far\n\n");
        }

        /**
         * Keeps a same-line XINI comment as a comment-only line under NONE.
         */
        @Test
        void keepsSameLineComment() {
            final SyntaxTree tree = EditSupport.parse("app.xini", "#xini 1\n  k = 1 ; x\nj = 2\n");
            final TreeEdits edits = TreeEdits.on(tree);
            assertThat(edits.remove(EditSupport.entry(tree, 0), CommentRemoval.NONE)).isTrue();
            EditSupport.assertEdit(tree, edits.finish(), "#xini 1\n  ; x\nj = 2\n");
        }

        /**
         * Treats an INI semicolon as value text and removes its whole line.
         */
        @Test
        void iniHasNoSameLineComment() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "k = 1 ; x\nj=2\n");
            final TreeEdits edits = TreeEdits.on(tree);
            assertThat(edits.remove(EditSupport.entry(tree, 0), CommentRemoval.NONE)).isTrue();
            EditSupport.assertEdit(tree, edits.finish(), "j=2\n");
        }

        /**
         * Allows two touching entry ranges in one batch.
         */
        @Test
        void removesNeighbouringEntries() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "a=1\nb=2\nc=3\n");
            final TreeEdits edits = TreeEdits.on(tree);
            assertAll(
                    () -> assertThat(edits.remove(EditSupport.entry(tree, 0), CommentRemoval.SAME_LINE)).isTrue(),
                    () -> assertThat(edits.remove(EditSupport.entry(tree, 1), CommentRemoval.SAME_LINE)).isTrue());
            EditSupport.assertEdit(tree, edits.finish(), "c=3\n");
        }

        /**
         * Leaves branch directives after removing the branch's only entry.
         */
        @Test
        void keepsConditionalDirectives() {
            final String text = "#xini 1\n#if X\n  # c\n  k = 1\n#else\nj = 2\n#endif\n";
            final SyntaxTree tree = EditSupport.parse("app.xini", text);
            final TreeEdits edits = TreeEdits.on(tree);
            assertThat(edits.remove(EditSupport.entry(tree, 0), CommentRemoval.ATTACHED)).isTrue();
            EditSupport.assertEdit(tree, edits.finish(), "#xini 1\n#if X\n#else\nj = 2\n#endif\n");
        }

        /**
         * Refuses to remove a header while any body item remains.
         */
        @Test
        void headerNeedsItsWholeBodyRemoved() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "[a]\nk=1\n");
            final TreeEdits edits = TreeEdits.on(tree);
            assertThat(edits.remove(EditSupport.header(tree, 0), CommentRemoval.SAME_LINE)).isTrue();
            assertThatIllegalStateException().isThrownBy(edits::finish);
        }

        /**
         * Removes a section header once all direct entries are removed too.
         */
        @Test
        void removesCompleteSection() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "root=0\n[a]\nk=1\nj=2\n");
            final TreeEdits edits = TreeEdits.on(tree);
            assertAll(
                    () -> assertThat(edits.remove(EditSupport.header(tree, 0), CommentRemoval.SAME_LINE)).isTrue(),
                    () -> assertThat(edits.remove(EditSupport.entry(tree, 1), CommentRemoval.SAME_LINE)).isTrue(),
                    () -> assertThat(edits.remove(EditSupport.entry(tree, 2), CommentRemoval.SAME_LINE)).isTrue());
            EditSupport.assertEdit(tree, edits.finish(), "root=0\n");
        }
    }

    /**
     * Verifies exact value-only replacements.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class Replacement {

        /**
         * Replaces a bare value by quoted text without touching its comment.
         */
        @Test
        void replacesOnlyTheValueRange() {
            final SyntaxTree tree = EditSupport.parse("app.xini", "#xini 1\nk = abc ; same\nj = 2\n");
            final TreeEdits edits = TreeEdits.on(tree);
            assertThat(edits.replaceValue(EditSupport.entry(tree, 0), "\" x \"")).isTrue();
            EditSupport.assertEdit(tree, edits.finish(), "#xini 1\nk = \" x \" ; same\nj = 2\n");
        }

        /**
         * Records nothing when literal text is already exact.
         */
        @Test
        void equalLiteralIsANoOp() {
            final SyntaxTree tree = EditSupport.parse("app.xini", "#xini 1\nk = 0x10\n");
            final TreeEdits edits = TreeEdits.on(tree);
            assertAll(
                    () -> assertThat(edits.replaceValue(EditSupport.entry(tree, 0), "0x10")).isTrue(),
                    () -> assertThat(edits.isEmpty()).isTrue());
            EditSupport.assertEdit(tree, edits.finish(), tree.text());
        }

        /**
         * Handles all delimiter-only spacing forms.
         */
        @Test
        void insertsBehindDelimiterSpacing() {
            final String[] old = {"k=\n", "k =\n", "k = \n"};
            final String[] expected = {"k=9\n", "k = 9\n", "k = 9\n"};
            for (int index = 0; index < old.length; index++) {
                final SyntaxTree tree = EditSupport.parse("app.ini", old[index]);
                final TreeEdits edits = TreeEdits.on(tree);
                assertThat(edits.replaceValue(EditSupport.entry(tree, 0), "9")).isTrue();
                EditSupport.assertEdit(tree, edits.finish(), expected[index]);
            }
        }

        /**
         * Deletes spacing behind a delimiter together with an old value.
         */
        @Test
        void replacesWithEmptyLiteral() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "k = 9\n");
            final TreeEdits edits = TreeEdits.on(tree);
            assertThat(edits.replaceValue(EditSupport.entry(tree, 0), "")).isTrue();
            EditSupport.assertEdit(tree, edits.finish(), "k =\n");
        }

        /**
         * Deletes the value gap without turning an XINI same-line comment into a bare value.
         */
        @Test
        void emptyLiteralKeepsSameLineComment() {
            final SyntaxTree semicolonTree = EditSupport.parse("app.xini", "#xini 1\nk = 1 ; c\n");
            final TreeEdits semicolonEdits = TreeEdits.on(semicolonTree);
            assertThat(semicolonEdits.replaceValue(EditSupport.entry(semicolonTree, 0), "")).isTrue();
            EditSupport.assertEdit(semicolonTree, semicolonEdits.finish(), "#xini 1\nk =\n; c\n");

            final SyntaxTree hashTree = EditSupport.parse("app.xini", "#xini 1\nk = 1 # c\n");
            final TreeEdits hashEdits = TreeEdits.on(hashTree);
            assertThat(hashEdits.replaceValue(EditSupport.entry(hashTree, 0), "")).isTrue();
            EditSupport.assertEdit(hashTree, hashEdits.finish(), "#xini 1\nk =\n# c\n");
        }

        /**
         * Inserts a multi-line literal into a delimiter-only XINI entry without causing a reparse mismatch.
         */
        @Test
        void insertsMultiLineValueIntoEmptyEntry() {
            final SyntaxTree textBlockTree = EditSupport.parse("app.xini", "#xini 1\nk =\nj = 1\n");
            final TreeEdits textBlockEdits = TreeEdits.on(textBlockTree);
            assertThat(textBlockEdits.replaceValue(EditSupport.entry(textBlockTree, 0), "\"\"\"\n  a\n  \"\"\""))
                    .isTrue();
            final String textBlockExpected = "#xini 1\nk = \"\"\"\n  a\n  \"\"\"\nj = 1\n";
            EditSupport.assertEdit(textBlockTree, textBlockEdits.finish(), textBlockExpected);

            final SyntaxTree listTree = EditSupport.parse("app.xini", "#xini 1\nk =\nj = 1\n");
            final TreeEdits listEdits = TreeEdits.on(listTree);
            assertThat(listEdits.replaceValue(EditSupport.entry(listTree, 0), "[\n  1,\n]"))
                    .isTrue();
            EditSupport.assertEdit(listTree, listEdits.finish(), "#xini 1\nk = [\n  1,\n]\nj = 1\n");
        }

        /**
         * Adds a delimiter to an INI-level key without one when style is supplied.
         */
        @Test
        void addsMissingDelimiter() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "k\n");
            final TreeEdits edits = TreeEdits.on(tree);
            assertThat(edits.replaceValue(EditSupport.entry(tree, 0), "9", LineStyle.standard("\n"))).isTrue();
            EditSupport.assertEdit(tree, edits.finish(), "k = 9\n");
        }

        /**
         * Adds a delimiter behind the type of an XINI-level declaration without one.
         */
        @Test
        void addsMissingDelimiterBehindType() {
            final String[] old = {"k: int? ; c\n", "k: int?", "k:int?\n", "a.k: string? \n"};
            final String[] expected = {"k: int? = 9 ; c\n", "k: int? = 9", "k:int? = 9\n", "a.k: string? = 9 \n"};
            for (int index = 0; index < old.length; index++) {
                final SyntaxTree tree = EditSupport.parse("app.xini", "#xini 1\n" + old[index]);
                final TreeEdits edits = TreeEdits.on(tree);
                assertThat(edits.replaceValue(EditSupport.entry(tree, 0), "9", LineStyle.standard("\n"))).isTrue();
                EditSupport.assertEdit(tree, edits.finish(), "#xini 1\n" + expected[index]);
            }
        }

        /**
         * Refuses an XINI-level entry without delimiter when neither type nor style says how to write it.
         */
        @Test
        void refusesMissingDelimiterWithoutTypeOrStyle() {
            final SyntaxTree untyped = EditSupport.parse("app.xini", "#xini 1\nk\n");
            final SyntaxTree typed = EditSupport.parse("app.xini", "#xini 1\nk: int?\n");
            assertAll(
                    () -> assertThat(TreeEdits.on(untyped).replaceValue(
                            EditSupport.entry(untyped, 0), "9", LineStyle.standard("\n"))).isFalse(),
                    () -> assertThat(TreeEdits.on(typed).replaceValue(EditSupport.entry(typed, 0), "9")).isFalse());
        }

        /**
         * Refuses an unclosed composite whose range may own later lines.
         */
        @Test
        void refusesUnclosedList() {
            final SyntaxTree tree = EditSupport.parse("app.xini", "#xini 1\nl = [1\nj = 2\n");
            final TreeEdits edits = TreeEdits.on(tree);
            assertAll(
                    () -> assertThat(edits.replaceValue(EditSupport.entry(tree, 0), "[2]")).isFalse(),
                    () -> assertThat(edits.isEmpty()).isTrue());
        }

        /**
         * Includes all INI semicolon text in the replaced value range.
         */
        @Test
        void replacesWholeIniValue() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "k = 1 ; same\n");
            final TreeEdits edits = TreeEdits.on(tree);
            assertThat(edits.replaceValue(EditSupport.entry(tree, 0), "2")).isTrue();
            EditSupport.assertEdit(tree, edits.finish(), "k = 2\n");
        }
    }

    /**
     * Verifies deferred whole-line insertion rules.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class Insertion {

        /**
         * Terminates lines inserted into an empty file.
         */
        @Test
        void emptyFileGetsTerminatedLines() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "");
            final TreeEdits edits = TreeEdits.on(tree);
            assertThat(edits.append(List.of("a=1", "b=2"), "\n")).isTrue();
            EditSupport.assertEdit(tree, edits.finish(), "a=1\nb=2\n");
        }

        /**
         * Inserts after a leading byte-order mark.
         */
        @Test
        void insertsBehindMark() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "﻿");
            final TreeEdits edits = TreeEdits.on(tree);
            assertThat(edits.insertAt(TreeEdits.startOfBody(tree), List.of("k=1"), "\r")).isTrue();
            EditSupport.assertEdit(tree, edits.finish(), "﻿k=1\r");
        }

        /**
         * Joins appends to an unterminated last line and leaves the inserted last line unterminated.
         */
        @Test
        void preservesUnterminatedEnd() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "a=1");
            final TreeEdits edits = TreeEdits.on(tree);
            assertThat(edits.append(List.of("b=2", "c=3"), "\n")).isTrue();
            EditSupport.assertEdit(tree, edits.finish(), "a=1\nb=2\nc=3");
        }

        /**
         * Inserts a blank line with a different terminator without merging it into the preceding CR.
         */
        @Test
        void preservesMixedEndingInsertionSeams() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "a=1\rb=2\r");
            final TreeEdits edits = TreeEdits.on(tree);
            assertThat(edits.insertAfter(EditSupport.entry(tree, 0), List.of("", "x=1"), "\n")).isTrue();
            EditSupport.assertEdit(tree, edits.finish(), "a=1\r\r\nx=1\nb=2\r");
        }

        /**
         * Preserves a blank line when an insertion and an adjacent removal meet at mixed terminators.
         */
        @Test
        void preservesBlankLineWhenInsertionAndRemovalMeet() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "a=1\nb=2\n\nc=3\n");
            final TreeEdits edits = TreeEdits.on(tree);
            assertAll(
                    () -> assertThat(edits.insertAfter(EditSupport.entry(tree, 0), List.of("x=9"), "\r")).isTrue(),
                    () -> assertThat(edits.remove(EditSupport.entry(tree, 1), CommentRemoval.SAME_LINE)).isTrue());
            EditSupport.assertEdit(tree, edits.finish(), "a=1\nx=9\r\r\nc=3\n");
        }

        /**
         * Rejects insertion at the line start inside a multi-line value.
         */
        @Test
        void rejectsLineStartInsideMultiLineValue() {
            final SyntaxTree tree = EditSupport.parse("app.xini", "#xini 1\nl = [\n  1,\n]\nk = 2\n");
            assertThat(TreeEdits.on(tree).insertAt(14, List.of("x = 1"), "\n")).isFalse();
        }

        /**
         * Appends complete lines behind an existing terminator.
         */
        @Test
        void preservesTerminatedEnd() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "a=1\r\n");
            final TreeEdits edits = TreeEdits.on(tree);
            assertThat(edits.append(List.of("b=2"), "\r\n")).isTrue();
            EditSupport.assertEdit(tree, edits.finish(), "a=1\r\nb=2\r\n");
        }

        /**
         * Avoids a leading separator when the unterminated final line is removed in the batch.
         */
        @Test
        void replacesRemovedUnterminatedLine() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "a=1\nb=2");
            final TreeEdits edits = TreeEdits.on(tree);
            assertAll(
                    () -> assertThat(edits.remove(EditSupport.entry(tree, 1), CommentRemoval.SAME_LINE)).isTrue(),
                    () -> assertThat(edits.append(List.of("c=3"), "\n")).isTrue(),
                    () -> assertThat(edits.append(List.of("d=4"), "\r\n")).isTrue());
            EditSupport.assertEdit(tree, edits.finish(), "a=1\nc=3\r\nd=4");
        }

        /**
         * Preserves recording order for several insertions at one offset.
         */
        @Test
        void sameOffsetUsesRecordingOrder() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "a=1\n");
            final TreeEdits edits = TreeEdits.on(tree);
            assertAll(
                    () -> assertThat(edits.append(List.of("b=2"), "\n")).isTrue(),
                    () -> assertThat(edits.append(List.of("c=3"), "\n")).isTrue());
            EditSupport.assertEdit(tree, edits.finish(), "a=1\nb=2\nc=3\n");
        }

        /**
         * Places a missing value before an append recorded at the same text-end offset.
         */
        @Test
        void valueInsertionPrecedesSameOffsetAppend() {
            final SyntaxTree tree = EditSupport.parse("app.xini", "#xini 1\nj = 1\nk =");
            final TreeEdits edits = TreeEdits.on(tree);
            assertAll(
                    () -> assertThat(edits.append(List.of("x = 2"), "\n")).isTrue(),
                    () -> assertThat(edits.replaceValue(EditSupport.entry(tree, 1), "5")).isTrue());
            EditSupport.assertEdit(tree, edits.finish(), "#xini 1\nj = 1\nk = 5\nx = 2");
        }

        /**
         * Keeps a trailing end-of-file character after newly appended configuration lines.
         */
        @Test
        void appendsBeforeTrailingEndOfFileCharacter() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "k=1\n\u001a");
            final TreeEdits append = TreeEdits.on(tree);
            assertThat(append.append(List.of("z=9"), "\n")).isTrue();
            EditSupport.assertEdit(tree, append.finish(), "k=1\nz=9\n\u001a");

            final TreeEdits atEnd = TreeEdits.on(tree);
            assertThat(atEnd.insertAt(tree.textLength(), List.of("z=9"), "\n")).isTrue();
            EditSupport.assertEdit(tree, atEnd.finish(), "k=1\nz=9\n\u001a");

            final TreeEdits afterEntry = TreeEdits.on(tree);
            assertThat(afterEntry.insertAfter(EditSupport.entry(tree, 0), List.of("z=9"), "\n")).isTrue();
            EditSupport.assertEdit(tree, afterEntry.finish(), "k=1\nz=9\n\u001a");
        }

        /**
         * Refuses an insertion in front of a leading byte-order mark.
         */
        @Test
        void refusesInsertionBeforeByteOrderMark() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "﻿k=1\n");
            assertThat(TreeEdits.on(tree).insertAt(0, List.of("a=0"), "\n")).isFalse();
        }

        /**
         * Rejects positions inside a line and between CR and LF as non-line starts.
         */
        @Test
        void rejectsNonLineStarts() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "a=1\r\nb=2\n");
            final TreeEdits edits = TreeEdits.on(tree);
            assertAll(
                    () -> assertThat(edits.insertAt(1, List.of("x=0"), "\n")).isFalse(),
                    () -> assertThat(edits.insertAt(4, List.of("x=0"), "\n")).isFalse(),
                    () -> assertThat(edits.insertAt(5, List.of("x=0"), "\n")).isTrue());
        }

        /**
         * Starts the body behind the XINI header.
         */
        @Test
        void startOfBodyFollowsHeader() {
            final SyntaxTree tree = EditSupport.parse("app.xini", "#xini 1\n#include \"a\"\nk = 1\n");
            assertThat(TreeEdits.startOfBody(tree)).isEqualTo(21);
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', commentCharacter = '%', textBlock = """
            //! f~k = 1~                                | 6
            #xini 1.1~//! f~//! g~k = 1~                | 22
            #xini 1.1~//! f~#module m~//! g~; c~k = 1~  | 32
            #xini 1.1~//! f~#module m~; c~k = 1~        | 26
            #xini 1.1~//! f~[s]~                        | 16
            #xini 1.1~//! f                             | 15
            #xini 1.1~k = 1~//! f~                      | 10
            """)
    @DisplayName("the body starts behind the last line that documents the file")
    void startOfBodyFollowsFileDocumentation(@NotNull final String text, final int expected) {
        assertThat(TreeEdits.startOfBody(EditSupport.parseDocs(text.replace('~', '\n')))).isEqualTo(expected);
    }

    @Test
    @DisplayName("a new comment block keeps the documentation lines unchanged below it")
    void replacesCommentsAroundDocumentation() {
        final SyntaxTree tree = EditSupport.parseDocs("# old\n/// d\n; old\n  /// e\nk = 1\nj = 2\n");
        final TreeEdits replace = TreeEdits.on(tree);
        assertThat(replace.replaceComments(EditSupport.entry(tree, 0), List.of("# new"), "\n")).isTrue();
        assertThat(replace.finish().text()).isEqualTo("# new\n/// d\n  /// e\nk = 1\nj = 2\n");

        final TreeEdits clear = TreeEdits.on(tree);
        assertThat(clear.replaceComments(EditSupport.entry(tree, 0), List.of(), "\n")).isTrue();
        assertThat(clear.finish().text()).isEqualTo("/// d\n  /// e\nk = 1\nj = 2\n");
    }

    /**
     * Verifies conflicts, lifecycle and bounded batches.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class Batch {

        /**
         * Rejects source ranges sharing a character.
         */
        @Test
        void conflictingRangesThrow() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "a=1\n");
            final TreeEdits edits = TreeEdits.on(tree);
            assertThat(edits.remove(EditSupport.entry(tree, 0), CommentRemoval.SAME_LINE)).isTrue();
            assertThatIllegalStateException().isThrownBy(
                    () -> edits.remove(EditSupport.entry(tree, 0), CommentRemoval.SAME_LINE));
        }

        /**
         * Rejects an insertion strictly inside a recorded range.
         */
        @Test
        void insertionInsideARangeThrows() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "# c\na=1\n");
            final TreeEdits edits = TreeEdits.on(tree);
            assertThat(edits.remove(EditSupport.entry(tree, 0), CommentRemoval.ATTACHED)).isTrue();
            assertThatIllegalStateException().isThrownBy(() -> edits.insertAt(4, List.of("x=0"), "\n"));
        }

        /**
         * Rejects a value replacement and a removal of the same entry in either order.
         */
        @Test
        void removalAndValueReplacementOfOneEntryConflict() {
            final SyntaxTree xini = EditSupport.parse("app.xini", "#xini 1\nj = 1\nk =");
            final TreeEdits removedFirst = TreeEdits.on(xini);
            assertThat(removedFirst.remove(EditSupport.entry(xini, 1), CommentRemoval.SAME_LINE)).isTrue();
            assertThatIllegalStateException().isThrownBy(
                    () -> removedFirst.replaceValue(EditSupport.entry(xini, 1), "5"));

            final SyntaxTree ini = EditSupport.parse("app.ini", "j=1\nk");
            final TreeEdits replacedFirst = TreeEdits.on(ini);
            assertThat(replacedFirst.replaceValue(EditSupport.entry(ini, 1), "5", LineStyle.standard("\n"))).isTrue();
            assertThatIllegalStateException().isThrownBy(
                    () -> replacedFirst.remove(EditSupport.entry(ini, 1), CommentRemoval.SAME_LINE));
        }

        /**
         * Rejects a second replacement even when its range would be disjoint.
         */
        @Test
        void secondReplacementOfAnEntryThrows() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "a=1\n");
            final TreeEdits edits = TreeEdits.on(tree);
            final SyntaxNode entry = EditSupport.entry(tree, 0);
            assertThat(edits.replaceValue(entry, "2")).isTrue();
            assertAll(
                    () -> assertThatIllegalStateException().isThrownBy(() -> edits.replaceValue(entry, "3")),
                    () -> assertThatIllegalStateException().isThrownBy(() -> edits.replaceValue(entry, "1")));
        }

        /**
         * Rejects recording and repeated finishing after successful finish.
         */
        @Test
        void finishedBatchThrows() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "a=1\n");
            final TreeEdits edits = TreeEdits.on(tree);
            assertThat(edits.finish()).isNotNull();
            assertAll(
                    () -> assertThatIllegalStateException().isThrownBy(edits::finish),
                    () -> assertThatIllegalStateException().isThrownBy(
                            () -> edits.append(List.of("b=2"), "\n")));
        }

        /**
         * Leaves a batch recordable after a header-validation failure.
         */
        @Test
        void failedFinishKeepsRecording() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "[a]\nk=1\n");
            final TreeEdits edits = TreeEdits.on(tree);
            assertThat(edits.remove(EditSupport.header(tree, 0), CommentRemoval.SAME_LINE)).isTrue();
            assertThatIllegalStateException().isThrownBy(edits::finish);
            assertThat(edits.remove(EditSupport.entry(tree, 0), CommentRemoval.SAME_LINE)).isTrue();
            EditSupport.assertEdit(tree, edits.finish(), "");
        }

        /**
         * Returns exact old text for an empty batch.
         */
        @Test
        void emptyBatchReturnsTheOldText() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "a=1\n");
            final EditedText edited = TreeEdits.on(tree).finish();
            assertAll(
                    () -> assertThat(edited.text()).isEqualTo(tree.text()),
                    () -> assertThat(edited.isUnchanged()).isTrue());
        }

        /**
         * Rejects nodes from another syntax tree.
         */
        @Test
        void foreignTreeIsRejected() {
            final SyntaxTree first = EditSupport.parse("a.ini", "a=1\n");
            final SyntaxTree second = EditSupport.parse("b.ini", "b=2\n");
            final TreeEdits edits = TreeEdits.on(first);
            assertThatIllegalArgumentException().isThrownBy(
                    () -> edits.remove(EditSupport.entry(second, 0), CommentRemoval.NONE));
        }

        /**
         * Rejects directives as line-item targets.
         */
        @Test
        void directiveNodeIsRejected() {
            final SyntaxTree tree = EditSupport.parse("app.xini", "#xini 1\n#include \"a\"\nk=1\n");
            final SyntaxNode directive = EditSupport.nodes(tree, XiniKind.INCLUDE_DIRECTIVE).getFirst();
            final TreeEdits edits = TreeEdits.on(tree);
            assertThatIllegalArgumentException().isThrownBy(
                    () -> edits.remove(directive, CommentRemoval.NONE));
        }

        /**
         * Propagates cancellation and keeps the batch unfinished.
         */
        @Test
        void cancelledFinishThrowsAndKeepsRecording() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "");
            final TreeEdits edits = TreeEdits.on(tree);
            for (int index = 0; index < 1_024; index++) {
                edits.append(List.of("k" + index + "=1"), "\n");
            }
            assertThatThrownBy(() -> edits.finish(() -> true)).isInstanceOf(CancelledException.class);
            assertThat(edits.append(List.of("after=1"), "\n")).isTrue();
        }

        /**
         * Rejects a confidential second replacement without exposing its text.
         */
        @Test
        void conflictMessageOmitsReplacementText() {
            final String marker = "confidential-6842";
            final SyntaxTree tree = EditSupport.parse("app.ini", "a=1\n");
            final TreeEdits edits = TreeEdits.on(tree);
            assertThat(edits.replaceValue(EditSupport.entry(tree, 0), marker)).isTrue();
            assertThatIllegalStateException().isThrownBy(
                    () -> edits.replaceValue(EditSupport.entry(tree, 0), marker + "x"))
                    .withMessageNotContaining(marker);
        }

        /**
         * Accepts exactly the maximum number of same-offset insertions and throws for one more.
         */
        @Test
        void refusesMoreThanMaxChanges() {
            final TreeEdits edits = TreeEdits.on(EditSupport.parse("empty.ini", ""));
            for (int index = 0; index < TreeEdits.MAX_CHANGES; index++) {
                assertThat(edits.insertAt(0, List.of(""), "\n")).as("insertion %s", index).isTrue();
            }
            assertThatIllegalStateException().isThrownBy(() -> edits.insertAt(0, List.of(""), "\n"));
        }
    }

    /**
     * Verifies in-line and attached-comment replacement primitives.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Nested
    class ItemReplacement {

        @Test
        @DisplayName("same-offset changes order whole lines before leading insertions and ranges")
        void ordersWholeLineLeadingAndRangeAtSameOffset() {
            final SyntaxTree tree = EditSupport.parse("app.xini",
                    "#xini 1\n[a]\nx=1\nsecret [b]\ny=2\n");
            final SyntaxNode x = EditSupport.entry(tree, 0);
            final SyntaxNode header = EditSupport.header(tree, 1);
            final int offset = ItemExtent.of(header).lineStart();
            final TreeEdits edits = TreeEdits.on(tree);

            assertAll(
                    () -> assertThat(edits.insertAfter(x, List.of("n=1"), "\n")).isTrue(),
                    () -> assertThat(edits.replaceComments(header, List.of("; c"), "\n")).isTrue(),
                    () -> assertThat(edits.replaceInLine(header, offset, "secret ".length(), "")).isTrue());
            final EditedText edited = edits.finish();
            EditSupport.assertEdit(tree, edited, "#xini 1\n[a]\nx=1\nn=1\n; c\n[b]\ny=2\n");
            assertThat(edited.changes()).extracting(TextChange::replacement)
                    .containsExactly("n=1\n", "; c\n", "");
        }

        @Test
        @DisplayName("in-line replacements cannot cross or create line terminators")
        void confinesInlineReplacementToOneLine() {
            final SyntaxTree tree = EditSupport.parse("app.ini", "k=1\nj=2\n");
            final SyntaxNode entry = EditSupport.entry(tree, 0);
            final ItemExtent extent = ItemExtent.of(entry);
            final TreeEdits edits = TreeEdits.on(tree);

            assertAll(
                    () -> assertThatIllegalArgumentException().isThrownBy(() -> edits.replaceInLine(entry,
                            extent.terminatorStart(), 1, "")),
                    () -> assertThatIllegalArgumentException().isThrownBy(() -> edits.replaceInLine(entry,
                            extent.lineStart(), 0, "x\n")));
        }

        @Test
        @DisplayName("comment replacement and removal stay outside a byte-order mark")
        void replacesCommentsOutsideByteOrderMark() {
            final SyntaxTree replaceTree = EditSupport.parse("app.ini", "# old\nk=1\n");
            final TreeEdits replace = TreeEdits.on(replaceTree);
            assertThat(replace.replaceComments(EditSupport.entry(replaceTree, 0), List.of("# first", "# second"),
                    "\n")).isTrue();
            EditSupport.assertEdit(replaceTree, replace.finish(), "# first\n# second\nk=1\n");

            final SyntaxTree removeTree = EditSupport.parse("app.ini", "﻿; old\nk=1\n");
            final TreeEdits remove = TreeEdits.on(removeTree);
            assertThat(remove.replaceComments(EditSupport.entry(removeTree, 0), List.of(), "\n")).isTrue();
            EditSupport.assertEdit(removeTree, remove.finish(), "﻿k=1\n");
        }
    }

    /**
     * Edits one branch without touching directive or sibling-branch ranges.
     */
    @Test
    void conditionalGroups() {
        final String text = "#xini 1\n#if X\nk = 1\n#elif Y\nk = 2\n#else\n[s]\nk = 3\n#endif\n";
        final SyntaxTree tree = EditSupport.parse("app.xini", text);
        final TreeEdits edits = TreeEdits.on(tree);
        assertThat(edits.replaceValue(EditSupport.entry(tree, 1), "20")).isTrue();
        final EditedText edited = edits.finish();
        EditSupport.assertEdit(tree, edited,
                "#xini 1\n#if X\nk = 1\n#elif Y\nk = 20\n#else\n[s]\nk = 3\n#endif\n");
        assertThat(edited.changes()).allSatisfy(change -> {
            assertThat(change.offset()).isGreaterThan(31);
            assertThat(change.end()).isLessThan(38);
        });
    }
}
