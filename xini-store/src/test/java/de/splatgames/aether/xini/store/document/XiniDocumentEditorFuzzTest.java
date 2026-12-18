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

package de.splatgames.aether.xini.store.document;

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.store.internal.ReparseCheck;
import de.splatgames.aether.xini.store.internal.TextChange;
import de.splatgames.aether.xini.store.internal.TextChanges;
import de.splatgames.aether.xini.store.plan.CommentPolicy;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes the public document editor over arbitrary bounded source and operation bytes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniDocumentEditorFuzzTest {

    /**
     * Maximum document payload retained from one fuzz input.
     */
    private static final int MAX_SOURCE_BYTES = 4_096;

    /**
     * Number of leading operation descriptor bytes.
     */
    private static final int DESCRIPTOR_BYTES = 3;

    @FuzzTest(maxDuration = "30s")
    @DisplayName("arbitrary bounded edits remain lossless or are refused safely")
    void editsStayLossless(@NotNull final FuzzedDataProvider data) {
        run(data.consumeBytes(MAX_SOURCE_BYTES + DESCRIPTOR_BYTES));
    }

    @Test
    @DisplayName("committed fuzz seeds cover named syntax shapes")
    void committedSeedsExerciseNamedShapes() throws IOException {
        assertSeed("crlf-add", "\r\n");
        assertSeed("conditional-at-line", "#if");
        assertSeed("bom-comment", "﻿");
        assertSeed("modifiers", "secret");
        assertSeed("ini-duplicates", "k=2");
    }

    /**
     * Decodes and executes one bounded byte array.
     *
     * @param input descriptor and UTF-8 source bytes
     * @return whether the generated operation completed instead of being safely refused
     */
    private static boolean run(@NotNull final byte[] input) {
        final int operation = unsigned(input, 0) % 6;
        final int selector = unsigned(input, 1);
        final int payload = unsigned(input, 2);
        final int sourceOffset = Math.min(DESCRIPTOR_BYTES, input.length);
        final String source = new String(input, sourceOffset, input.length - sourceOffset, StandardCharsets.UTF_8);
        final boolean xini = source.contains("#xini");
        final XiniDocument document = XiniDocument.parse(xini ? "fuzz.xini" : "fuzz.ini", source);
        final String path = (selector & 1) == 0 ? "k" : "s.k";
        try {
            final XiniDocument result = XiniDocumentEditor.edit(document, editor -> apply(editor, operation, path,
                    payload));
            final TextChange difference = difference(source, result.text());
            assertThat(result.syntax().text()).isEqualTo(result.text());
            assertThat(result.level()).isEqualTo(document.level());
            assertThat(TextChanges.apply(source, List.of(difference))).isEqualTo(result.text());
            assertThat(result.text().substring(0, difference.offset()))
                    .isEqualTo(source.substring(0, difference.offset()));
            assertThat(result.text().substring(difference.offset() + difference.replacement().length()))
                    .isEqualTo(source.substring(difference.end()));
            assertThat(ReparseCheck.firstMismatch(document.syntax(), result.syntax(), List.of(difference),
                    de.splatgames.aether.nodes.control.Cancellation.NONE)).isNegative();
            return true;
        } catch (final IllegalArgumentException | IllegalStateException expectedRefusal) {
            assertThat(expectedRefusal.getMessage()).isNotNull();
            return false;
        }
    }

    /**
     * Finds one minimal source-coordinate envelope of all bytes that differ.
     *
     * <p>The envelope is derived without inspecting editor internals. Bytes before it and after its replacement must
     * remain identical, while {@link ReparseCheck} checks that no surrounding syntax ownership changed.
     *
     * @param oldText source before editing
     * @param newText source after editing
     * @return one source-coordinate replacement covering every difference
     */
    @NotNull
    private static TextChange difference(@NotNull final String oldText, @NotNull final String newText) {
        int start = 0;
        final int common = Math.min(oldText.length(), newText.length());
        while (start < common && oldText.charAt(start) == newText.charAt(start)) {
            start++;
        }
        int oldEnd = oldText.length();
        int newEnd = newText.length();
        while (start < oldEnd && start < newEnd && oldText.charAt(oldEnd - 1) == newText.charAt(newEnd - 1)) {
            oldEnd--;
            newEnd--;
        }
        return TextChange.of(start, oldEnd - start, newText.substring(start, newEnd));
    }

    /**
     * Applies one operation descriptor through only public editor methods.
     *
     * @param editor active editor
     * @param operation operation selector
     * @param path generated path
     * @param payload generated value and line selector
     */
    private static void apply(@NotNull final XiniDocumentEditor editor, final int operation,
                              @NotNull final String path, final int payload) {
        switch (operation) {
            case 0 -> editor.setLiteral(path, Integer.toString(payload));
            case 1 -> editor.add((payload & 1) == 0 ? "q" : "s.q", payload);
            case 2 -> editor.remove(path, commentPolicy(payload));
            case 3 -> editor.setComment(path, List.of("fuzz " + payload));
            case 4 -> editor.addModifier(path, modifier(payload));
            case 5 -> editor.atLine(payload % 32 + 1).setLiteral(path, Integer.toString(payload));
            default -> throw new AssertionError(operation);
        }
    }

    /**
     * Selects one comment policy without coupling the fuzzer to enum ordinals.
     *
     * @param payload unsigned descriptor payload
     * @return selected policy
     */
    @NotNull
    private static CommentPolicy commentPolicy(final int payload) {
        return switch (payload % 3) {
            case 0 -> CommentPolicy.ATTACHED;
            case 1 -> CommentPolicy.SAME_LINE;
            case 2 -> CommentPolicy.NONE;
            default -> throw new AssertionError(payload);
        };
    }

    /**
     * Selects one modifier without coupling the fuzzer to enum ordinals.
     *
     * @param payload unsigned descriptor payload
     * @return selected modifier
     */
    @NotNull
    private static XiniModifier modifier(final int payload) {
        return switch (payload % 9) {
            case 0 -> XiniModifier.DEPRECATED;
            case 1 -> XiniModifier.REQUIRED;
            case 2 -> XiniModifier.LOCAL;
            case 3 -> XiniModifier.OVERRIDE;
            case 4 -> XiniModifier.OPEN;
            case 5 -> XiniModifier.FINAL;
            case 6 -> XiniModifier.SECRET;
            case 7 -> XiniModifier.READ_ONLY;
            case 8 -> XiniModifier.VOLATILE;
            default -> throw new AssertionError(payload);
        };
    }

    /**
     * Reads one descriptor byte or returns zero for a short input.
     *
     * @param input fuzz bytes
     * @param index descriptor index
     * @return unsigned byte or zero
     */
    private static int unsigned(@NotNull final byte[] input, final int index) {
        return index < input.length ? Byte.toUnsignedInt(input[index]) : 0;
    }

    /**
     * Loads, checks and executes one committed seed.
     *
     * @param name resource file name
     * @param expectedSourcePart distinguishing source fragment
     * @throws IOException if the resource is missing or unreadable
     */
    private static void assertSeed(@NotNull final String name, @NotNull final String expectedSourcePart)
            throws IOException {
        final byte[] input = seed(name);
        final int offset = Math.min(DESCRIPTOR_BYTES, input.length);
        assertThat(new String(input, offset, input.length - offset, StandardCharsets.UTF_8))
                .contains(expectedSourcePart);
        assertThat(run(input)).as("seed %s completes its named operation", name).isTrue();
    }

    /**
     * Reads exact committed seed bytes.
     *
     * @param name resource file name
     * @return seed bytes
     * @throws IOException if the resource is missing or unreadable
     */
    @NotNull
    private static byte[] seed(@NotNull final String name) throws IOException {
        final String resource = "XiniDocumentEditorFuzzTestInputs/editsStayLossless/" + name;
        try (java.io.InputStream input = XiniDocumentEditorFuzzTest.class.getResourceAsStream(resource)) {
            if (input == null) {
                throw new IOException("missing fuzz seed: " + name);
            }
            return input.readAllBytes();
        }
    }
}
