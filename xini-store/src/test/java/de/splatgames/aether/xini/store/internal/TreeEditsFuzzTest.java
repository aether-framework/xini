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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxTree;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes textual tree surgery against independent source-range invariants.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TreeEditsFuzzTest {

    /**
     * Maximum fuzz input retained by the target.
     */
    private static final int MAX_INPUT_BYTES = 4_096;

    /**
     * Number of bytes that describe one operation.
     */
    private static final int OPERATION_BYTES = 4;

    /**
     * Maximum number of generated operations.
     */
    private static final int MAX_OPERATIONS = 16;

    /**
     * Applies generated operations without corrupting unchanged source text.
     *
     * @param data fuzzed level, operation descriptors and source text
     */
    @FuzzTest(maxDuration = "30s")
    void editsNeverCorrupt(@NotNull final FuzzedDataProvider data) {
        run(data.consumeBytes(MAX_INPUT_BYTES));
    }

    @Test
    void committedSeedsReachTheirFixtures() throws IOException {
        assertSeed("crlf-comments", "k = 1\r\n; c\r\nj = 2\r\n[s]\r\n");
        assertSeed("unterminated", "a=1\n\n; c\nb=2");
        assertSeed("byte-order-mark", "﻿; c\nk=1\nj=2\n");
        assertSeed("conditional", "#xini 1\n[a]\n#if X\n  # c\n  q = 1 ; x\n#else\nq = 2\n#endif\n");
        assertSeed("blank-separator", "#xini 1\nk=1\n  \t\n# c\n  j = 2\n");
        assertSeed("license", "; license\nk=1\n");
        assertSeed("append-unterminated", "a=1");
    }

    /**
     * Runs one encoded fuzz input.
     *
     * <p>The first byte selects the level, the second the operation count, each operation uses four bytes, and the
     * remaining bytes are decoded as the source. This leaves the source structurally mutable instead of selecting it
     * from a fixed fixture menu.
     *
     * @param input bounded encoded input
     */
    private static void run(@NotNull final byte[] input) {
        final int operationCount = operationCount(input);
        final int sourceOffset = sourceOffset(input, operationCount);
        final String source = new String(input, sourceOffset, input.length - sourceOffset, StandardCharsets.UTF_8);
        final XiniLanguage language = input.length > 0 && (input[0] & 1) != 0
                ? XiniLanguage.xini() : XiniLanguage.ini();
        final SyntaxTree tree = language.parse(de.splatgames.aether.nodes.source.SourceUnit.standalone(
                de.splatgames.aether.nodes.source.text.SourceText.of("fuzz.ini", source))).tree();
        final List<SyntaxNode> entries = EditSupport.nodes(tree, XiniKind.ENTRY);
        final List<SyntaxNode> items = new ArrayList<>(entries);
        items.addAll(EditSupport.nodes(tree, XiniKind.SECTION_HEADER));
        final TreeEdits edits = TreeEdits.on(tree);
        for (int index = 0; index < operationCount; index++) {
            final int descriptor = 2 + index * OPERATION_BYTES;
            final int operation = unsigned(input, descriptor) % 4;
            final int target = unsigned(input, descriptor + 1);
            final int value = unsigned(input, descriptor + 2);
            final int option = unsigned(input, descriptor + 3);
            try {
                applyOperation(edits, entries, items, operation, target, value, option);
            } catch (final IllegalStateException expectedConflict) {
                assertThat(expectedConflict.getMessage()).isNotNull();
            }
        }
        final boolean empty = edits.isEmpty();
        final EditedText edited;
        try {
            edited = edits.finish();
        } catch (final IllegalStateException expectedHeaderRule) {
            assertThat(expectedHeaderRule.getMessage()).isNotNull();
            return;
        }
        assertThat(TextChanges.apply(source, edited.changes())).isEqualTo(edited.text());
        assertThat(EditSupport.editedRemainder(edited.text(), edited.changes()))
                .isEqualTo(EditSupport.remainder(source, edited.changes()));
        final SyntaxTree reparsed = language.parse(de.splatgames.aether.nodes.source.SourceUnit.standalone(
                de.splatgames.aether.nodes.source.text.SourceText.of("edited.ini", edited.text()))).tree();
        assertThat(ReparseCheck.firstMismatch(tree, reparsed, edited.changes(), Cancellation.NONE)).isEqualTo(-1);
        assertRetainedTrivia(tree, reparsed, edited.changes());
        if (empty) {
            assertThat(edited.text()).isEqualTo(source);
        }
    }

    /**
     * Checks that every comment or blank line outside replacement ranges survives at its mapped coordinate.
     *
     * @param oldTree unchanged parsed source
     * @param newTree freshly parsed result
     * @param changes completed source changes
     */
    private static void assertRetainedTrivia(@NotNull final SyntaxTree oldTree, @NotNull final SyntaxTree newTree,
                                             @NotNull final List<TextChange> changes) {
        final List<EditSupport.TriviaAt> fresh = EditSupport.triviaInventory(newTree);
        for (final EditSupport.TriviaAt old : EditSupport.triviaInventory(oldTree)) {
            if (!insideChange(old.offset(), changes)) {
                assertThat(fresh).contains(new EditSupport.TriviaAt(
                        TextChanges.mapOffset(changes, old.offset()), old.text(), old.comment()));
            }
        }
    }

    /**
     * Reports whether an old trivia coordinate lies in a non-empty replacement range.
     *
     * @param offset old source coordinate
     * @param changes completed source changes
     * @return whether a range replaces the coordinate
     */
    private static boolean insideChange(final int offset, @NotNull final List<TextChange> changes) {
        for (final TextChange change : changes) {
            if (change.offset() <= offset && offset < change.end()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Applies one descriptor using only valid operation arguments.
     *
     * @param edits receiving edit batch
     * @param entries parsed entries
     * @param items parsed entries followed by headers
     * @param operation operation selector
     * @param target target selector
     * @param value replacement or insertion selector
     * @param option removal mode or line-ending selector
     */
    private static void applyOperation(@NotNull final TreeEdits edits, @NotNull final List<SyntaxNode> entries,
                                       @NotNull final List<SyntaxNode> items, final int operation, final int target,
                                       final int value, final int option) {
        final String[] literals = {"0", "\"x y\"", "[1, 2]", ""};
        final String[] endings = {"\n", "\r\n", "\r"};
        if (operation == 0 && !entries.isEmpty()) {
            edits.replaceValue(entries.get(target % entries.size()), literals[value % literals.length]);
        } else if (operation == 1 && !items.isEmpty()) {
            final CommentRemoval[] modes = CommentRemoval.values();
            edits.remove(items.get(target % items.size()), modes[option % modes.length]);
        } else if (operation == 2 && !items.isEmpty()) {
            final String line = value % 3 == 0 ? "" : "added" + value;
            edits.insertAfter(items.get(target % items.size()), List.of(line), endings[option % endings.length]);
        } else if (operation == 3) {
            final String line = value % 3 == 0 ? "" : "tail" + value;
            edits.append(List.of(line), endings[option % endings.length]);
        }
    }

    /**
     * Derives the bounded operation count that fits completely in the input.
     *
     * @param input encoded input
     * @return complete descriptor count
     */
    private static int operationCount(@NotNull final byte[] input) {
        if (input.length < 2) {
            return 0;
        }
        final int requested = unsigned(input, 1) % (MAX_OPERATIONS + 1);
        return Math.min(requested, (input.length - 2) / OPERATION_BYTES);
    }

    /**
     * Returns the start of source bytes after complete operation descriptors.
     *
     * @param input encoded input
     * @param operationCount decoded operation count
     * @return source-byte offset
     */
    private static int sourceOffset(@NotNull final byte[] input, final int operationCount) {
        return Math.min(input.length, 2 + operationCount * OPERATION_BYTES);
    }

    /**
     * Reads one descriptor byte as an unsigned value.
     *
     * @param input encoded input
     * @param index valid byte index
     * @return value from zero through 255
     */
    private static int unsigned(@NotNull final byte[] input, final int index) {
        return Byte.toUnsignedInt(input[index]);
    }

    /**
     * Verifies and executes one committed structured seed.
     *
     * @param name resource name
     * @param expectedSource exact decoded source
     * @throws IOException if the resource cannot be read
     */
    private static void assertSeed(@NotNull final String name, @NotNull final String expectedSource)
            throws IOException {
        final byte[] input = seed(name);
        assertThat(operationCount(input)).isEqualTo(1);
        final int offset = sourceOffset(input, 1);
        assertThat(new String(input, offset, input.length - offset, StandardCharsets.UTF_8))
                .isEqualTo(expectedSource);
        run(input);
    }

    /**
     * Loads one committed fuzz input.
     *
     * @param name seed file name
     * @return exact seed bytes
     * @throws IOException if the resource cannot be read
     */
    @NotNull
    private static byte[] seed(@NotNull final String name) throws IOException {
        final String resource = "TreeEditsFuzzTestInputs/editsNeverCorrupt/" + name;
        try (java.io.InputStream input = TreeEditsFuzzTest.class.getResourceAsStream(resource)) {
            if (input == null) {
                throw new IOException("missing fuzz seed: " + name);
            }
            return input.readAllBytes();
        }
    }
}
