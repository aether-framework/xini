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
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies structural reparse comparisons outside edited source ranges.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ReparseCheckTest {

    /**
     * Accepts a value-form change that leaves every later token in place after mapping.
     */
    @Test
    void cleanEditHasNoMismatch() {
        final SyntaxTree oldTree = EditSupport.parse("app.xini", "#xini 1\nk = 1\nj = 2\n");
        final TreeEdits edits = TreeEdits.on(oldTree);
        assertThat(edits.replaceValue(EditSupport.entry(oldTree, 0), "\"longer\"")).isTrue();
        final EditedText edited = edits.finish();
        final SyntaxTree newTree = EditSupport.parse("app.xini", edited.text());
        assertThat(ReparseCheck.firstMismatch(oldTree, newTree, edited.changes(), Cancellation.NONE)).isEqualTo(-1);
    }

    /**
     * Finds a later token swallowed by an unclosed list.
     */
    @Test
    void unbalancedBracketIsFound() {
        final String old = "#xini 1\nk = 1\n  j = 2\n";
        final TextChange change = TextChange.of(12, 1, "[1");
        final String changed = TextChanges.apply(old, List.of(change));
        final int mismatch = ReparseCheck.firstMismatch(
                EditSupport.parse("old.xini", old), EditSupport.parse("new.xini", changed),
                List.of(change), Cancellation.NONE);
        assertThat(mismatch).isEqualTo(17);
    }

    /**
     * Finds a bare literal line break that creates another entry.
     */
    @Test
    void lineBreakInALiteralIsFound() {
        final String old = "#xini 1\nk = abc\nj = 2\n";
        final TextChange change = TextChange.of(12, 3, "a\nb");
        final String changed = TextChanges.apply(old, List.of(change));
        final int mismatch = ReparseCheck.firstMismatch(
                EditSupport.parse("old.xini", old), EditSupport.parse("new.xini", changed),
                List.of(change), Cancellation.NONE);
        assertThat(mismatch).isEqualTo(14);
    }

    /**
     * Finds a section ownership change when a later header is removed.
     */
    @Test
    void removingHeaderCannotHandEntryToEarlierSection() {
        final String old = "[a]\nx=1\n[b]\ny=2\n";
        final TextChange change = TextChange.of(8, 4, "");
        final String changed = TextChanges.apply(old, List.of(change));
        assertThat(ReparseCheck.firstMismatch(
                EditSupport.parse("old.ini", old), EditSupport.parse("new.ini", changed),
                List.of(change), Cancellation.NONE)).isGreaterThanOrEqualTo(0);
    }

    /**
     * Finds value ownership changes caused by inserting structure inside a multi-line literal.
     */
    @Test
    void insertionInsideValueCannotHandElementsToAnotherEntry() {
        final String old = "#xini 1\nl = [\n  1,\n]\nk = 2\n";
        final TextChange change = TextChange.of(14, 0, "]\nx = 1\ny = [\n");
        final String changed = TextChanges.apply(old, List.of(change));
        assertThat(ReparseCheck.firstMismatch(
                EditSupport.parse("old.xini", old), EditSupport.parse("new.xini", changed),
                List.of(change), Cancellation.NONE)).isGreaterThanOrEqualTo(0);
    }

    /**
     * Finds the created entry after the inserted value image.
     */
    @Test
    void lineBreakInAnInsertedValueIsFound() {
        final String old = "#xini 1\nk =\n[t]\nj = 3\n";
        final SyntaxTree oldTree = EditSupport.parse("old.xini", old);
        final TreeEdits edits = TreeEdits.on(oldTree);
        assertThat(edits.replaceValue(EditSupport.entry(oldTree, 0), "1\nx = 2")).isTrue();
        final EditedText edited = edits.finish();
        final SyntaxTree newTree = EditSupport.parse("new.xini", edited.text());
        assertThat(ReparseCheck.firstMismatch(oldTree, newTree, edited.changes(), Cancellation.NONE))
                .isEqualTo(14);
    }

    /**
     * Finds an inserted key that terminates a leading directive header.
     */
    @Test
    void headerEndingInsertionIsFound() {
        final String old = "#xini 1\n#include \"a\"\n#include \"b\"\nk = 1\n";
        final int offset = old.indexOf("#include \"b\"");
        final TextChange change = TextChange.of(offset, 0, "x = 1\n");
        final String changed = TextChanges.apply(old, List.of(change));
        assertThat(ReparseCheck.firstMismatch(
                EditSupport.parse("old.xini", old), EditSupport.parse("new.xini", changed),
                List.of(change), Cancellation.NONE)).isEqualTo(27);
    }

    @Test
    @DisplayName("modifier changes at entry and section starts retain their owners")
    void acceptsModifierChangesAtItemStarts() {
        assertClean("#xini 1\nk = 1\n", TextChange.of(8, 0, "secret "));
        assertClean("#xini 1\nsecret k = 1\n", TextChange.of(8, 7, ""));
        assertClean("#xini 1\n[s]\nk = 1\n", TextChange.of(8, 0, "secret "));
        assertClean("#xini 1\nsecret [s]\nk = 1\n", TextChange.of(8, 7, ""));
    }

    @Test
    @DisplayName("whole-line insertion at an item start moves the unchanged owner")
    void movesOwnerForWholeLineInsertionAtItemStart() {
        final String old = "#xini 1\nk = 1\n";
        final TextChange change = TextChange.of(8, 0, "n = 2\n");

        assertClean(old, change);
    }

    @Test
    @DisplayName("a whole-line insertion before an EOF character retains the source structure")
    void acceptsWholeLineInsertionBeforeEofCharacter() {
        final String old = "#xini 1\n[s]\nk = 1\n\u001a";
        final TextChange change = TextChange.of(old.length() - 1, 0, "[t]\nx = 2\n");

        assertClean(old, change);
    }

    @Test
    @DisplayName("a structure-changing insertion at an item start remains visible")
    void findsStructureChangeAtItemStart() {
        final String old = "#xini 1\nk = 1\n";
        final TextChange change = TextChange.of(8, 0, "#if X\n");
        final String changed = TextChanges.apply(old, List.of(change));

        assertThat(ReparseCheck.firstMismatch(
                EditSupport.parse("old.xini", old), EditSupport.parse("new.xini", changed),
                List.of(change), Cancellation.NONE)).isGreaterThanOrEqualTo(0);
    }

    /**
     * Parses and compares one independently derived source change expected to preserve structure.
     *
     * @param old unchanged source text
     * @param change one source-coordinate change
     */
    private static void assertClean(@NotNull final String old, @NotNull final TextChange change) {
        final String changed = TextChanges.apply(old, List.of(change));
        assertThat(ReparseCheck.firstMismatch(
                EditSupport.parse("old.xini", old), EditSupport.parse("new.xini", changed),
                List.of(change), Cancellation.NONE)).isEqualTo(-1);
    }

    /**
     * Rejects a new tree whose text length is not the computed result length.
     */
    @Test
    void lengthMismatchIsRejected() {
        final SyntaxTree oldTree = EditSupport.parse("a.ini", "a=1\n");
        final SyntaxTree newTree = EditSupport.parse("b.ini", "a=22\n");
        assertThatIllegalArgumentException().isThrownBy(
                () -> ReparseCheck.firstMismatch(oldTree, newTree, List.of(), Cancellation.NONE));
    }

    /**
     * Polls cancellation during iterative token traversal.
     */
    @Test
    void cancellation() {
        final StringBuilder source = new StringBuilder();
        for (int index = 0; index < 2_000; index++) {
            source.append('k').append(index).append("=1\n");
        }
        final SyntaxTree tree = EditSupport.parse("many.ini", source.toString());
        assertThatThrownBy(() -> ReparseCheck.firstMismatch(tree, tree, List.of(), () -> true))
                .isInstanceOf(CancelledException.class);
    }
}
