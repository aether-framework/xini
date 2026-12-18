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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.nodes.testkit.junit.AetherDynamicTests;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.DynamicNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that one edit of an {@code INI-1} file changes only the bytes of the edited value.
 *
 * <p>Every case below {@code ini-1/edit} loads its input through the facade, sets one key, saves, and compares the
 * written bytes with {@code expected.saved}. The check then requires every differing character to lie inside the old
 * value's text on the line that defines the key.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Ini1EditTest {

    /**
     * Committed lower bound of edit cases, so an empty or misplaced directory cannot pass.
     */
    private static final int MINIMUM_CASES = 14;

    @TestFactory
    @DisplayName("every INI-1 edit case saves its expected bytes and changes only the edited value")
    @NotNull
    Stream<DynamicNode> editCases() {
        return AetherDynamicTests.toDynamicNodes(CaseDirectories.of(editRoot(), EditSubject.INSTANCE));
    }

    @Test
    @DisplayName("the INI-1 edit group keeps its committed number of cases")
    void caseCount() throws IOException {
        try (Stream<Path> children = Files.list(editRoot())) {
            assertThat(children.filter(child -> Files.isRegularFile(child.resolve(ConformanceLayout.MANIFEST)))
                    .count()).isGreaterThanOrEqualTo(MINIMUM_CASES);
        }
    }

    @Test
    @DisplayName("a change outside the value text is found, and an insertion into an empty value is not")
    void changedRangeIsCheckedAgainstTheValueText() {
        final String input = "[s]\nk = old\nz = 1\n";
        assertThat(EditSubject.outsideValue(input, "[s]\nk = new\nz = 1\n", 2)).isNull();
        assertThat(EditSubject.outsideValue(input, "[s]\nk: new\nz = 1\n", 2)).isNotNull();
        assertThat(EditSubject.outsideValue(input, "[s]\nk = new\nz = 2\n", 2)).isNotNull();
        assertThat(EditSubject.outsideValue("k =\n", "k = v\n", 1)).isNull();
        assertThat(EditSubject.outsideValue("k = a\n", "k = a\nz = 1\n", 1)).isNotNull();
    }

    /**
     * Resolves the edit group of the reference profile.
     *
     * @return edit group directory
     */
    @NotNull
    private static Path editRoot() {
        return ConformanceLayout.resolved().resolve("ini-1").resolve("edit");
    }

    /**
     * Loads, edits and saves one edit case through the facade.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class EditSubject implements CaseSubject {

        /**
         * Shared stateless subject.
         */
        @NotNull
        static final EditSubject INSTANCE = new EditSubject();

        /**
         * Prevents subjects other than the shared instance.
         */
        private EditSubject() {
        }

        /**
         * Rejects every text kind; an edit case has byte kinds only.
         *
         * @param subject case and parsed manifest
         * @param kind requested kind
         * @return never
         * @throws AssertionError always
         */
        @NotNull
        @Override
        public String snapshot(@NotNull final ConformanceCase subject, @NotNull final String kind) {
            throw new AssertionError(subject.name() + ": snapshot kind '" + kind + "' is not produced by edit cases");
        }

        /**
         * Returns the bytes the root holds after the edit and one save.
         *
         * @param subject case and parsed manifest
         * @param kind requested kind
         * @return the saved root bytes, or {@code null} for any kind other than {@code saved}
         */
        @Override
        public byte @Nullable [] bytes(@NotNull final ConformanceCase subject, @NotNull final String kind) {
            if (!kind.equals("saved")) {
                return null;
            }
            final XiniMemoryFiles files = files(subject);
            final XiniConfig config = load(subject, files).configOrThrow();
            final CaseManifest.Edit edit = edit(subject);
            final XiniPath path = edit.path() != null ? XiniPath.parse(edit.path())
                    : XiniPath.of(edit.segments().toArray(String[]::new));
            config.set(path, Objects.requireNonNull(edit.value(), "value"));
            config.save();
            return files.bytes(subject.manifest().root());
        }

        /**
         * Reports whether the unedited input loads with an error.
         *
         * @param subject case and parsed manifest
         * @return error presence
         */
        @Override
        public boolean hasErrors(@NotNull final ConformanceCase subject) {
            return load(subject, files(subject)).hasErrors();
        }

        /**
         * Requires the edit shape and that the save changed only the edited value's text.
         *
         * @param subject case and parsed manifest
         * @throws AssertionError if the case is not an INI-level single set, or a change lies outside the value
         */
        @Override
        public void check(@NotNull final ConformanceCase subject) {
            if (subject.manifest().level() != XiniLevel.INI) {
                throw new AssertionError(subject.name() + ": an INI-1 edit case is read at INI level");
            }
            final CaseManifest.Edit edit = edit(subject);
            if (edit.path() == null) {
                throw new AssertionError(subject.name() + ": an INI-1 edit case names its key by a dotted path");
            }
            final byte[] input = subject.bytes(subject.manifest().root());
            final byte[] saved = Objects.requireNonNull(this.bytes(subject, "saved"), "saved");
            final int line = load(subject, files(subject)).configOrThrow().entry(edit.path()).origin().line();
            final Charset charset = charsetOf(input);
            final String failure = outsideValue(new String(input, charset), new String(saved, charset), line);
            if (failure != null) {
                throw new AssertionError(subject.name() + ": " + failure);
            }
        }

        /**
         * Names the first change that lies outside the value text of one line, comparing two decoded texts.
         *
         * <p>The changed range is what remains after the longest common prefix and the longest common suffix that
         * do not overlap. The value text runs from the first non-blank character after the line's first {@code =} to
         * its last non-blank character; an empty value is the empty range where its text would begin. Line breaks are
         * CRLF, CR and LF.
         *
         * @param before text before the edit
         * @param after text after the edit
         * @param line one-based line of the edited key in {@code before}
         * @return a description of the violation, or {@code null} when the texts are equal or differ inside the value
         */
        @Nullable
        static String outsideValue(@NotNull final String before, @NotNull final String after, final int line) {
            if (before.equals(after)) {
                return null;
            }
            final int limit = Math.min(before.length(), after.length());
            int prefix = 0;
            while (prefix < limit && before.charAt(prefix) == after.charAt(prefix)) {
                prefix++;
            }
            int suffix = 0;
            while (suffix < limit - prefix
                    && before.charAt(before.length() - 1 - suffix) == after.charAt(after.length() - 1 - suffix)) {
                suffix++;
            }
            final int changedEnd = before.length() - suffix;
            final int[] value = valueRange(before, line);
            if (value == null) {
                return "line " + line + " holds no '=' but the text changed at offset " + prefix;
            }
            if (prefix < value[0] || changedEnd > value[1]) {
                return "the change [" + prefix + ", " + changedEnd + ") lies outside the value text ["
                        + value[0] + ", " + value[1] + ") of line " + line;
            }
            return null;
        }

        /**
         * Finds the value text of one line.
         *
         * @param text decoded file text
         * @param line one-based line number
         * @return start and end offsets of the value text, or {@code null} when the line has no {@code =}
         */
        private static int @Nullable [] valueRange(@NotNull final String text, final int line) {
            int start = 0;
            for (int current = 1; current < line && start < text.length(); current++) {
                final int lineBreak = nextBreak(text, start);
                start = lineBreak < text.length() && text.charAt(lineBreak) == '\r'
                        && lineBreak + 1 < text.length() && text.charAt(lineBreak + 1) == '\n'
                        ? lineBreak + 2 : lineBreak + 1;
            }
            final int end = nextBreak(text, start);
            final int delimiter = text.indexOf('=', start);
            if (delimiter < 0 || delimiter >= end) {
                return null;
            }
            int valueStart = delimiter + 1;
            while (valueStart < end && isBlank(text.charAt(valueStart))) {
                valueStart++;
            }
            int valueEnd = end;
            while (valueEnd > valueStart && isBlank(text.charAt(valueEnd - 1))) {
                valueEnd--;
            }
            return new int[] {valueStart, valueEnd};
        }

        /**
         * Finds the next line break at or after an offset.
         *
         * @param text decoded text
         * @param from first offset to inspect
         * @return offset of the next CR or LF, or the text length
         */
        private static int nextBreak(@NotNull final String text, final int from) {
            int index = from;
            while (index < text.length() && text.charAt(index) != '\n' && text.charAt(index) != '\r') {
                index++;
            }
            return index;
        }

        /**
         * Tells whether a character is a blank around an INI value.
         *
         * @param character character to test
         * @return whether it is a space or a tab
         */
        private static boolean isBlank(final char character) {
            return character == ' ' || character == '\t';
        }

        /**
         * Selects the charset of a file by its byte order mark, UTF-8 without one.
         *
         * @param bytes encoded file
         * @return charset that decodes {@code bytes}, consuming a UTF-16 mark
         */
        @NotNull
        private static Charset charsetOf(@NotNull final byte[] bytes) {
            if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xFE) {
                return StandardCharsets.UTF_16;
            }
            if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xFF) == 0xFF) {
                return StandardCharsets.UTF_16;
            }
            return StandardCharsets.UTF_8;
        }

        /**
         * Returns the single set of a case.
         *
         * @param subject case and parsed manifest
         * @return the set
         * @throws AssertionError if the case has no edit, more than one, or a remove
         */
        @NotNull
        private static CaseManifest.Edit edit(@NotNull final ConformanceCase subject) {
            if (subject.manifest().edits().size() != 1 || subject.manifest().edits().getFirst().remove()) {
                throw new AssertionError(subject.name() + ": an INI-1 edit case has exactly one set");
            }
            return subject.manifest().edits().getFirst();
        }

        /**
         * Copies every case file into fresh in-memory files.
         *
         * @param subject case and parsed manifest
         * @return memory files holding the case files under their relative names
         */
        @NotNull
        private static XiniMemoryFiles files(@NotNull final ConformanceCase subject) {
            final XiniMemoryFiles files = XiniMemoryFiles.create();
            files.putBytes(subject.manifest().root(), subject.bytes(subject.manifest().root()));
            return files;
        }

        /**
         * Loads the root of a case through the facade under its profile.
         *
         * @param subject case and parsed manifest
         * @param files memory files holding the root
         * @return load result
         */
        @NotNull
        private static XiniLoadResult load(@NotNull final ConformanceCase subject,
                                           @NotNull final XiniMemoryFiles files) {
            return Xini.loader().profile(subject.manifest().profile()).build()
                    .tryLoad(XiniSource.memory(files, subject.manifest().root()));
        }
    }
}
