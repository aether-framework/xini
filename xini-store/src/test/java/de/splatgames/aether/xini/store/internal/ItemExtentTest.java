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

import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies source extents and comment ownership for editable line items.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ItemExtentTest {

    /**
     * Splits CRLF trivia and the attached INI comment of a middle entry.
     */
    @Test
    void middleEntryWithCrLf() {
        final SyntaxTree tree = EditSupport.parse("app.ini", "k = 1\r\n; c\r\nj = 2\r\n[s]\r\n");
        final ItemExtent extent = ItemExtent.of(EditSupport.entry(tree, 1));
        assertAll(
                () -> assertThat(extent.isLineItem()).isTrue(),
                () -> assertThat(extent.carriedStart()).isEqualTo(7),
                () -> assertThat(extent.attachedStart()).isEqualTo(7),
                () -> assertThat(extent.lineStart()).isEqualTo(12),
                () -> assertThat(extent.start()).isEqualTo(12),
                () -> assertThat(extent.end()).isEqualTo(17),
                () -> assertThat(extent.commentStart()).isEqualTo(-1),
                () -> assertThat(extent.commentEnd()).isEqualTo(-1),
                () -> assertThat(extent.terminatorStart()).isEqualTo(17),
                () -> assertThat(extent.lineEnd()).isEqualTo(19),
                () -> assertThat(extent.blankLinesAbove()).isZero(),
                () -> assertThat(extent.indentation()).isEmpty(),
                () -> assertThat(extent.terminator()).isEqualTo("\r\n"));
    }

    /**
     * Treats an attached comment on an unterminated final line as removable with the item.
     */
    @Test
    void unterminatedLastLine() {
        final SyntaxTree tree = EditSupport.parse("app.ini", "a=1\n\n; c\nb=2");
        final ItemExtent extent = ItemExtent.of(EditSupport.entry(tree, 1));
        assertAll(
                () -> assertThat(extent.carriedStart()).isEqualTo(4),
                () -> assertThat(extent.attachedStart()).isEqualTo(5),
                () -> assertThat(extent.lineStart()).isEqualTo(9),
                () -> assertThat(extent.start()).isEqualTo(9),
                () -> assertThat(extent.end()).isEqualTo(12),
                () -> assertThat(extent.terminatorStart()).isEqualTo(12),
                () -> assertThat(extent.lineEnd()).isEqualTo(12),
                () -> assertThat(extent.blankLinesAbove()).isEqualTo(1),
                () -> assertThat(extent.hasTerminator()).isFalse(),
                () -> assertThat(extent.removal(CommentRemoval.ATTACHED))
                        .isEqualTo(TextChange.of(5, 7, "")));
    }

    /**
     * Leaves an initial byte-order mark outside the carried range.
     */
    @Test
    void byteOrderMarkStaysOutside() {
        final SyntaxTree tree = EditSupport.parse("app.ini", "﻿; c\nk=1\nj=2\n");
        final ItemExtent extent = ItemExtent.of(EditSupport.entry(tree, 0));
        assertAll(
                () -> assertThat(extent.carriedStart()).isEqualTo(1),
                () -> assertThat(extent.attachedStart()).isEqualTo(1),
                () -> assertThat(extent.lineStart()).isEqualTo(5),
                () -> assertThat(extent.start()).isEqualTo(5),
                () -> assertThat(extent.end()).isEqualTo(8),
                () -> assertThat(extent.lineEnd()).isEqualTo(9),
                () -> assertThat(extent.removal(CommentRemoval.ATTACHED))
                        .isEqualTo(TextChange.of(1, 8, "")));
    }

    /**
     * Keeps a blank line with blanks in front of the attached block.
     */
    @Test
    void blankLineWithBlanksSeparates() {
        final SyntaxTree tree = EditSupport.parse("app.xini", "#xini 1\nk=1\n  \t\n# c\n  j = 2\n");
        final ItemExtent extent = ItemExtent.of(EditSupport.entry(tree, 1));
        assertAll(
                () -> assertThat(extent.carriedStart()).isEqualTo(12),
                () -> assertThat(extent.attachedStart()).isEqualTo(16),
                () -> assertThat(extent.lineStart()).isEqualTo(20),
                () -> assertThat(extent.start()).isEqualTo(22),
                () -> assertThat(extent.end()).isEqualTo(27),
                () -> assertThat(extent.lineEnd()).isEqualTo(28),
                () -> assertThat(extent.blankLinesAbove()).isEqualTo(1),
                () -> assertThat(extent.indentation()).isEqualTo("  "));
    }

    /**
     * Selects only the nearest of two comment blocks.
     */
    @Test
    void splitsTwoBlocks() {
        final SyntaxTree tree = EditSupport.parse("app.ini", "# far\n\n# near\nk=1\n");
        final ItemExtent extent = ItemExtent.of(EditSupport.entry(tree, 0));
        assertAll(
                () -> assertThat(extent.carriedStart()).isZero(),
                () -> assertThat(extent.attachedStart()).isEqualTo(7),
                () -> assertThat(extent.lineStart()).isEqualTo(14),
                () -> assertThat(extent.blankLinesAbove()).isEqualTo(1));
    }

    /**
     * Reads leading trivia from a contextual modifier token.
     */
    @Test
    void modifierTokenCarriesTheTrivia() {
        final SyntaxTree tree = EditSupport.parse("app.xini", "#xini 1\n; c\n  secret k = 1\n");
        final ItemExtent extent = ItemExtent.of(EditSupport.entry(tree, 0));
        assertAll(
                () -> assertThat(extent.attachedStart()).isEqualTo(8),
                () -> assertThat(extent.lineStart()).isEqualTo(12),
                () -> assertThat(extent.start()).isEqualTo(14),
                () -> assertThat(extent.indentation()).isEqualTo("  "));
    }

    /**
     * Includes every physical line of a text-block value.
     */
    @Test
    void textBlockValueEndsAtItsLastLine() {
        final String text = "#xini 1\nk = \"\"\"\n  a\n  \"\"\"\nj = 2\n";
        final SyntaxTree tree = EditSupport.parse("app.xini", text);
        final ItemExtent extent = ItemExtent.of(EditSupport.entry(tree, 0));
        assertAll(
                () -> assertThat(extent.lineStart()).isEqualTo(8),
                () -> assertThat(extent.start()).isEqualTo(8),
                () -> assertThat(extent.terminatorStart()).isEqualTo(25),
                () -> assertThat(extent.lineEnd()).isEqualTo(26));
    }

    /**
     * Splits same-line XINI comment offsets from semantic entry text.
     */
    @Test
    void sameLineCommentOffsetsAtXiniLevel() {
        final SyntaxTree tree = EditSupport.parse("app.xini", "#xini 1\n  k = 1 ; x\r\n");
        final ItemExtent extent = ItemExtent.of(EditSupport.entry(tree, 0));
        assertAll(
                () -> assertThat(extent.lineStart()).isEqualTo(8),
                () -> assertThat(extent.start()).isEqualTo(10),
                () -> assertThat(extent.end()).isEqualTo(15),
                () -> assertThat(extent.commentStart()).isEqualTo(16),
                () -> assertThat(extent.commentEnd()).isEqualTo(19),
                () -> assertThat(extent.terminatorStart()).isEqualTo(19),
                () -> assertThat(extent.lineEnd()).isEqualTo(21),
                () -> assertThat(extent.hasSameLineComment()).isTrue());
    }

    /**
     * Treats semicolon text as part of an INI-level value.
     */
    @Test
    void iniLevelHasNoSameLineComment() {
        final SyntaxTree tree = EditSupport.parse("app.ini", "k = 1 ; x\n");
        final ItemExtent extent = ItemExtent.of(EditSupport.entry(tree, 0));
        assertAll(
                () -> assertThat(extent.commentStart()).isEqualTo(-1),
                () -> assertThat(extent.commentEnd()).isEqualTo(-1),
                () -> assertThat(extent.end()).isEqualTo(9),
                () -> assertThat(extent.lineEnd()).isEqualTo(10));
    }

    /**
     * Counts a directly preceding run of blank lines.
     */
    @Test
    void countsBlankLinesAbove() {
        final SyntaxTree tree = EditSupport.parse("app.ini", "a=1\n\n \t\n# c\nb=2\n");
        assertThat(ItemExtent.of(EditSupport.entry(tree, 1)).blankLinesAbove()).isEqualTo(2);
    }

    /**
     * Rejects syntax kinds outside entries and section headers.
     */
    @Test
    void rejectsOtherKinds() {
        final SyntaxTree tree = EditSupport.parse("app.ini", "k=1\n");
        assertThatIllegalArgumentException().isThrownBy(() -> ItemExtent.of(tree.root()));
    }

    /**
     * Computes all removal-mode ranges literally.
     */
    @Test
    void removalRangesPerMode() {
        final SyntaxTree xini = EditSupport.parse("app.xini", "#xini 1\n# c\n  k = 1 ; x\n");
        final ItemExtent withComment = ItemExtent.of(EditSupport.entry(xini, 0));
        final SyntaxTree ini = EditSupport.parse("app.ini", "# c\n  k=1\n");
        final ItemExtent withoutComment = ItemExtent.of(EditSupport.entry(ini, 0));
        assertAll(
                () -> assertThat(withComment.removal(CommentRemoval.ATTACHED))
                        .isEqualTo(TextChange.of(8, 16, "")),
                () -> assertThat(withComment.removal(CommentRemoval.SAME_LINE))
                        .isEqualTo(TextChange.of(12, 12, "")),
                () -> assertThat(withComment.removal(CommentRemoval.NONE))
                        .isEqualTo(TextChange.of(14, 6, "")),
                () -> assertThat(withoutComment.removal(CommentRemoval.NONE))
                        .isEqualTo(TextChange.of(4, 6, "")));
    }

    @Test
    @DisplayName("documentation leaves with its item in every mode and other comments stay")
    void documentationLeavesWithItsItem() {
        final String text = "a = 1\r\n; one\r\n/// d\r\n; two\r\n  /// e\r\n  k = 1 ; c\r\nj = 2\r\n";
        final ItemExtent extent = ItemExtent.of(EditSupport.entry(EditSupport.parseDocs(text), 1));
        assertAll(
                () -> assertThat(extent.attachedStart()).isEqualTo(7),
                () -> assertThat(extent.documentation()).isEqualTo("/// d\r\n  /// e\r\n"),
                () -> assertThat(removed(text, extent, CommentRemoval.ATTACHED)).isEqualTo("a = 1\r\nj = 2\r\n"),
                () -> assertThat(removed(text, extent, CommentRemoval.SAME_LINE))
                        .isEqualTo("a = 1\r\n; one\r\n; two\r\nj = 2\r\n"),
                () -> assertThat(removed(text, extent, CommentRemoval.NONE))
                        .isEqualTo("a = 1\r\n; one\r\n; two\r\n  ; c\r\nj = 2\r\n"));
    }

    @Test
    @DisplayName("a mode that keeps comments removes the documentation of an item without a comment of its own")
    void removesDocumentationWithoutOtherComments() {
        final String text = "/// d\nk = 1\nj = 2\n";
        final ItemExtent extent = ItemExtent.of(EditSupport.entry(EditSupport.parseDocs(text), 0));
        assertAll(
                () -> assertThat(removed(text, extent, CommentRemoval.SAME_LINE)).isEqualTo("j = 2\n"),
                () -> assertThat(removed(text, extent, CommentRemoval.NONE)).isEqualTo("j = 2\n"),
                () -> assertThat(extent.toString()).doesNotContain("///"));
    }

    @Test
    @DisplayName("documentation of the file belongs to no item")
    void fileDocumentationIsNoItemComment() {
        final String text = "\uFEFF//! file\r; c\r/// d\rk = 1\r";
        final ItemExtent extent = ItemExtent.of(EditSupport.entry(EditSupport.parseDocs(text), 0));
        assertAll(
                () -> assertThat(extent.attachedStart()).isEqualTo(10),
                () -> assertThat(removed(text, extent, CommentRemoval.ATTACHED)).isEqualTo("\uFEFF//! file\r"));
    }

    /**
     * Applies one removal to the text it belongs to.
     *
     * @param text complete source text
     * @param extent extent of the removed item
     * @param mode comment-retention mode
     * @return the text without the item
     */
    @NotNull
    private static String removed(@NotNull final String text, @NotNull final ItemExtent extent,
                                  @NotNull final CommentRemoval mode) {
        final TextChange change = extent.removal(mode);
        assertThat(change).isNotNull();
        return text.substring(0, change.offset()) + change.replacement() + text.substring(change.end());
    }
}
