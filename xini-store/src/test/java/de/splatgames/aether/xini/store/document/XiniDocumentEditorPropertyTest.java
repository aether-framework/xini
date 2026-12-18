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

import de.splatgames.aether.xini.model.document.DocumentPaths;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.store.internal.ReparseCheck;
import de.splatgames.aether.xini.store.internal.TextChange;
import de.splatgames.aether.xini.store.internal.TextChanges;
import de.splatgames.aether.xini.store.plan.CommentPolicy;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.value.PlainValueView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.RepetitionInfo;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Exercises lossless editor operations over deterministic random INI layouts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniDocumentEditorPropertyTest {

    /**
     * Stable base seed reported by assertion descriptions.
     */
    private static final long BASE_SEED = 0x5EED_5705_D0C0_0001L;

    @RepeatedTest(40)
    @DisplayName("random edits preserve every byte outside their chosen range")
    void preservesEveryByteOutsideTheChosenEdit(@org.jetbrains.annotations.NotNull final RepetitionInfo repetition) {
        final long seed = BASE_SEED + repetition.getCurrentRepetition();
        final Random random = new Random(seed);
        final String firstEnding = ending(random);
        final String commentEnding = ending(random);
        final String headerEnding = ending(random);
        final String keyEnding = ending(random);
        final String mark = random.nextBoolean() ? "﻿" : "";
        final int oldRoot = random.nextInt(100);
        final int oldSection = random.nextInt(100);
        final String rootLine = "root=" + oldRoot;
        final String keyLine = "k=" + oldSection;
        final String text = mark + rootLine + firstEnding + "; note" + commentEnding + commentEnding
                + "[s]" + headerEnding + keyLine + keyEnding;
        final XiniDocument document = XiniDocument.parse("random.ini", text);
        final int operation = random.nextInt(4);
        final int requested = 100 + random.nextInt(900);
        final XiniDocument result;
        final String expected;
        final TextChange expectedChange;
        switch (operation) {
            case 0 -> {
                result = XiniDocumentEditor.edit(document, editor -> editor.setLiteral("root",
                        Integer.toString(requested)));
                expected = mark + "root=" + requested + firstEnding + "; note" + commentEnding + commentEnding
                        + "[s]" + headerEnding + keyLine + keyEnding;
                expectedChange = TextChange.of(mark.length() + "root=".length(),
                        Integer.toString(oldRoot).length(), Integer.toString(requested));
                assertThat(rootValue(result)).as("seed %s", seed).isEqualTo(Integer.toString(requested));
            }
            case 1 -> {
                result = XiniDocumentEditor.edit(document, editor -> editor.add("s.n", requested));
                expected = text + "n=" + requested + keyEnding;
                expectedChange = TextChange.of(text.length(), 0, "n=" + requested + keyEnding);
                assertThat(sectionValue(result, "n")).as("seed %s", seed).isEqualTo(Integer.toString(requested));
            }
            case 2 -> {
                result = XiniDocumentEditor.edit(document,
                        editor -> editor.setComment("s.k", List.of("changed")));
                expected = mark + rootLine + firstEnding + "; note" + commentEnding + commentEnding
                        + "[s]" + headerEnding + "; changed" + keyEnding + keyLine + keyEnding;
                expectedChange = TextChange.of(text.length() - keyLine.length() - keyEnding.length(), 0,
                        "; changed" + keyEnding);
            }
            case 3 -> {
                result = XiniDocumentEditor.edit(document,
                        editor -> editor.remove("root", CommentPolicy.SAME_LINE));
                expected = mark + "; note" + commentEnding + commentEnding + "[s]" + headerEnding
                        + keyLine + keyEnding;
                expectedChange = TextChange.of(mark.length(), rootLine.length() + firstEnding.length(), "");
            }
            default -> throw new AssertionError(operation);
        }

        assertAll(
                () -> assertThat(result.text()).as("seed %s", seed).isEqualTo(expected),
                () -> assertThat(TextChanges.apply(text, List.of(expectedChange))).as("seed %s", seed)
                        .isEqualTo(expected),
                () -> assertOutsideChange(text, result.text(), expectedChange, seed),
                () -> assertThat(ReparseCheck.firstMismatch(document.syntax(), result.syntax(),
                        List.of(expectedChange), de.splatgames.aether.nodes.control.Cancellation.NONE))
                        .as("seed %s", seed).isNegative(),
                () -> assertThat(result.level()).as("seed %s", seed).isEqualTo(document.level()),
                () -> assertThat(result.syntax().text()).as("seed %s", seed).isEqualTo(expected));
    }

    @RepeatedTest(40)
    @DisplayName("random XINI and INI batches preserve unrelated bytes and ownership")
    void preservesRandomBatchStructure(@org.jetbrains.annotations.NotNull final RepetitionInfo repetition) {
        final long seed = BASE_SEED ^ (long) repetition.getCurrentRepetition() << 32;
        final Random random = new Random(seed);
        final boolean xini = random.nextBoolean();
        final int oldRoot = random.nextInt(100);
        final int oldKey = random.nextInt(100);
        final int newRoot = 100 + random.nextInt(900);
        final int newKey = 1_000 + random.nextInt(9_000);
        final String marker = xini ? "#xini 1\n" : "";
        final String rootLine = xini ? "root = " + oldRoot : "root=" + oldRoot;
        final String keyLine = xini ? "k = " + oldKey : "k=" + oldKey;
        final String conditional = xini ? "#if FLAG\n[conditional]\nbranch = 0\n#endif\n" : "";
        final String text = marker + rootLine + "\r\n[s]\r" + keyLine + "\n" + conditional;
        final XiniDocument document = XiniDocument.parse(xini ? "random.xini" : "random.ini", text);
        final String comment = "random " + repetition.getCurrentRepetition();
        final int rootValueOffset = marker.length() + (xini ? "root = ".length() : "root=".length());
        final int keyStart = text.indexOf(keyLine);
        final int additionOffset = keyStart + keyLine.length() + 1;
        final String addedLine = xini ? "n = " + newKey + "\n" : "n=" + newKey + "\n";
        final List<TextChange> changes = new ArrayList<>();
        changes.add(TextChange.of(rootValueOffset, Integer.toString(oldRoot).length(), Integer.toString(newRoot)));
        changes.add(TextChange.of(keyStart, 0, "; " + comment + "\n"));
        if (xini) {
            changes.add(TextChange.of(keyStart, 0, "read-only "));
        }
        changes.add(TextChange.of(additionOffset, 0, addedLine));
        final List<TextChange> expectedChanges = List.copyOf(changes);
        final String expected = TextChanges.apply(text, expectedChanges);

        final XiniDocument result = XiniDocumentEditor.edit(document, editor -> {
            editor.setLiteral("root", Integer.toString(newRoot));
            editor.setComment("s.k", List.of(comment));
            if (xini) {
                editor.addModifier("s.k", XiniModifier.READ_ONLY);
            }
            editor.add("s.n", newKey);
        });

        assertAll(
                () -> assertThat(result.text()).as("seed %s", seed).isEqualTo(expected),
                () -> assertOutsideChanges(text, result.text(), expectedChanges, seed),
                () -> assertThat(ReparseCheck.firstMismatch(document.syntax(), result.syntax(), expectedChanges,
                        de.splatgames.aether.nodes.control.Cancellation.NONE)).as("seed %s", seed).isNegative(),
                () -> assertThat(rootValue(result)).as("seed %s", seed).isEqualTo(Integer.toString(newRoot)),
                () -> assertThat(sectionValue(result, "k")).as("seed %s", seed).isEqualTo(Integer.toString(oldKey)));
    }

    @RepeatedTest(80)
    @DisplayName("generated XINI layouts accept generated independent editor operations")
    void editsGeneratedDocumentsWithGeneratedOperations(
            @org.jetbrains.annotations.NotNull final RepetitionInfo repetition) {
        final long seed = BASE_SEED + 0x1000_0000_0000_0000L + repetition.getCurrentRepetition();
        final Random random = new Random(seed);
        final XiniDocument document = XiniDocument.parse("random.xini", randomDocument(random));
        final List<Integer> operations = new ArrayList<>(List.of(0, 1, 2, 3, 4, 5));
        Collections.shuffle(operations, random);
        final List<Integer> selected = List.copyOf(operations.subList(0, 1 + random.nextInt(operations.size())));
        final int replacement = 10_000 + random.nextInt(90_000);
        final int addition = 100_000 + random.nextInt(900_000);
        final XiniDocument result = XiniDocumentEditor.edit(document, editor -> {
            for (final int operation : selected) {
                switch (operation) {
                    case 0 -> editor.setValue("s.k0", replacement);
                    case 1 -> editor.setComment("s.k1", List.of("changed " + replacement));
                    case 2 -> editor.addModifier("s.k2", XiniModifier.SECRET);
                    case 3 -> editor.remove("s.k3", CommentPolicy.ATTACHED);
                    case 4 -> editor.add("s.add", addition);
                    case 5 -> editor.add("newroot", addition);
                    default -> throw new AssertionError(operation);
                }
            }
        });

        assertThat(result.diagnostics()).as("seed %s", seed).isEmpty();
        if (selected.contains(0)) {
            assertThat(sectionValue(result, "k0")).as("seed %s", seed).isEqualTo(Integer.toString(replacement));
        }
        if (selected.contains(1)) {
            assertThat(result.text()).as("seed %s", seed).contains("; changed " + replacement);
        }
        if (selected.contains(2)) {
            assertThat(result.text()).as("seed %s", seed).contains("secret k2 = 2");
        }
        if (selected.contains(3)) {
            assertThat(result.text()).as("seed %s", seed).doesNotContain("k3 = 3");
        }
        if (selected.contains(4)) {
            assertThat(sectionValue(result, "add")).as("seed %s", seed).isEqualTo(Integer.toString(addition));
        }
        if (selected.contains(5)) {
            assertThat(result.text()).as("seed %s", seed).contains("newroot = " + addition);
        }
    }

    /**
     * Creates a random XINI document with ordinary and conditional sections.
     *
     * @param random seeded generator
     * @return valid XINI document text with independently chosen layout details
     */
    @org.jetbrains.annotations.NotNull
    private static String randomDocument(@org.jetbrains.annotations.NotNull final Random random) {
        final StringBuilder text = new StringBuilder();
        if (random.nextBoolean()) {
            text.append('﻿');
        }
        appendLine(text, "#xini 1", ending(random));
        if (random.nextBoolean()) {
            appendLine(text, "; root comment", ending(random));
            appendLine(text, "root = 0", ending(random));
        }
        if (random.nextBoolean()) {
            appendLine(text, "", ending(random));
        }
        appendLine(text, "[s]", ending(random));
        for (int index = 0; index < 4; index++) {
            if (random.nextBoolean()) {
                appendLine(text, "; k" + index, ending(random));
            }
            appendLine(text, "k" + index + " = " + index, ending(random));
        }
        final int additionalSections = random.nextInt(3);
        for (int index = 0; index < additionalSections; index++) {
            if (random.nextBoolean()) {
                appendLine(text, "", ending(random));
            }
            appendLine(text, "[s" + (index + 1) + ']', ending(random));
            final int entries = 1 + random.nextInt(3);
            for (int entry = 0; entry < entries; entry++) {
                appendLine(text, "k" + entry + " = " + random.nextInt(1_000), ending(random));
            }
        }
        if (random.nextBoolean()) {
            appendLine(text, "#if FLAG", ending(random));
            appendLine(text, "; conditional", ending(random));
            appendLine(text, "[conditional]", ending(random));
            appendLine(text, "branch = 0", ending(random));
            appendLine(text, "#endif", ending(random));
        }
        return text.toString();
    }

    /**
     * Appends one complete source line with its independently chosen terminator.
     *
     * @param text target source text
     * @param line line contents without a terminator
     * @param lineEnding exact line terminator
     */
    private static void appendLine(@org.jetbrains.annotations.NotNull final StringBuilder text,
                                   @org.jetbrains.annotations.NotNull final String line,
                                   @org.jetbrains.annotations.NotNull final String lineEnding) {
        text.append(line).append(lineEnding);
    }

    /**
     * Verifies every unchanged source region around independently derived changes.
     *
     * @param oldText source before editing
     * @param editedText source after editing
     * @param changes independent source-coordinate changes
     * @param seed property seed for assertion descriptions
     */
    private static void assertOutsideChanges(@org.jetbrains.annotations.NotNull final String oldText,
                                             @org.jetbrains.annotations.NotNull final String editedText,
                                             @org.jetbrains.annotations.NotNull final List<TextChange> changes,
                                             final long seed) {
        int oldOffset = 0;
        int editedOffset = 0;
        for (final TextChange change : changes) {
            final int unchanged = change.offset() - oldOffset;
            assertThat(editedText.substring(editedOffset, editedOffset + unchanged)).as("prefix, seed %s", seed)
                    .isEqualTo(oldText.substring(oldOffset, change.offset()));
            oldOffset = change.end();
            editedOffset += unchanged + change.replacement().length();
        }
        assertThat(editedText.substring(editedOffset)).as("suffix, seed %s", seed)
                .isEqualTo(oldText.substring(oldOffset));
    }

    /**
     * Verifies both unchanged source regions around one independently derived change.
     *
     * @param oldText source before editing
     * @param editedText source after editing
     * @param change independently expected change
     * @param seed property seed for assertion descriptions
     */
    private static void assertOutsideChange(@org.jetbrains.annotations.NotNull final String oldText,
                                            @org.jetbrains.annotations.NotNull final String editedText,
                                            @org.jetbrains.annotations.NotNull final TextChange change,
                                            final long seed) {
        assertAll(
                () -> assertThat(editedText.substring(0, change.offset())).as("prefix, seed %s", seed)
                        .isEqualTo(oldText.substring(0, change.offset())),
                () -> assertThat(editedText.substring(change.offset() + change.replacement().length()))
                        .as("suffix, seed %s", seed).isEqualTo(oldText.substring(change.end())));
    }

    /**
     * Reads the root value and verifies its normalized model path.
     *
     * @param document edited document
     * @return raw INI value text
     */
    @org.jetbrains.annotations.NotNull
    private static String rootValue(@org.jetbrains.annotations.NotNull final XiniDocument document) {
        final SectionView root = Objects.requireNonNull(document.view().rootSection(), "rootSection");
        final EntryView entry = root.entries().getFirst();
        assertThat(DocumentPaths.key(entry, document.level(), document.options().limits().maxPathDepth(),
                de.splatgames.aether.nodes.control.Cancellation.NONE)).isEqualTo(XiniPath.of("root"));
        return ((PlainValueView) Objects.requireNonNull(entry.value(), "value")).rawText();
    }

    /**
     * Reads one key in section {@code s} and verifies both normalized paths.
     *
     * @param document edited document
     * @param key requested key name
     * @return raw INI value text
     */
    @org.jetbrains.annotations.NotNull
    private static String sectionValue(@org.jetbrains.annotations.NotNull final XiniDocument document,
                                       @org.jetbrains.annotations.NotNull final String key) {
        final SectionView section = document.view().sections().getFirst();
        assertThat(DocumentPaths.section(section, document.level(), document.iniSectionSeparator(),
                document.options().limits().maxPathDepth(), de.splatgames.aether.nodes.control.Cancellation.NONE))
                .isEqualTo(XiniPath.of("s"));
        for (final EntryView entry : section.entries()) {
            final XiniPath entryPath = DocumentPaths.key(entry, document.level(),
                    document.options().limits().maxPathDepth(), de.splatgames.aether.nodes.control.Cancellation.NONE);
            if (XiniPath.of(key).equals(entryPath)) {
                return ((PlainValueView) Objects.requireNonNull(entry.value(), "value")).rawText();
            }
        }
        throw new AssertionError("missing key " + key);
    }

    /**
     * Chooses one of the three supported source terminators.
     *
     * @param random seeded generator
     * @return LF, CRLF or CR
     */
    @org.jetbrains.annotations.NotNull
    private static String ending(@org.jetbrains.annotations.NotNull final Random random) {
        return switch (random.nextInt(3)) {
            case 0 -> "\n";
            case 1 -> "\r\n";
            case 2 -> "\r";
            default -> throw new AssertionError();
        };
    }
}
