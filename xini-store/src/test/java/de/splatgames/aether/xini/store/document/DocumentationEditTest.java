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

import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.store.plan.CommentPolicy;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that files with documentation comments that load without a diagnostic can be edited and still load, and
 * that every doc comment stays with the declaration it documents.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(120)
class DocumentationEditTest {

    @Test
    @DisplayName("a doc comment behind a file doc is refused, so no edit can strand it")
    void refusesFileDocBehindDocComment() {
        for (final String text : List.of(
                "#xini 1.1\n/// Doc of k\n//! f\nk = 1\n",
                "#xini 1.1\n/// Doc of s\n//! f\n[s]\nz = 1\n",
                "#xini 1.1\n#if true\n//! f\nk = 1\n#endif\n")) {
            final XiniDocument document = XiniDocument.parse("app.xini", text);
            assertThat(document.diagnostics()).as(text).extracting(diagnostic -> diagnostic.code().id())
                    .containsExactly("XINI0101");
        }
    }

    @Test
    @DisplayName("edits of files that still load keep each doc comment with its declaration")
    void editsKeepDocsWithTheirDeclarations() {
        assertThat(edited("#xini 1.1\n//! f\n/// Doc of k\nk = 1\nj = 1\n",
                editor -> editor.remove("k", CommentPolicy.ATTACHED)))
                .isEqualTo("#xini 1.1\n//! f\nj = 1\n");
        assertThat(edited("#xini 1.1\n/// Doc of s\n[s]\nz = 1\n", editor -> editor.add("n", 1)))
                .isEqualTo("#xini 1.1\nn = 1\n/// Doc of s\n[s]\nz = 1\n");
        assertThat(edited("#xini 1.1\n#if true\nk = 1\n#endif\n", editor -> editor.add("zz", 1)))
                .contains("zz = 1");
    }

    @Test
    @DisplayName("generated files with docs, notes, branches and sections survive every edit")
    void generatedFilesSurviveEdits() {
        final Random random = new Random(20261220L);
        int checked = 0;
        for (int round = 0; round < 1500; round++) {
            final Generated file = Generated.random(random);
            final XiniDocument document = XiniDocument.parse("app.xini", file.text());
            if (!document.diagnostics().isEmpty()) {
                continue;
            }
            checked++;
            for (final String path : file.paths()) {
                this.check(file, document, "remove " + path,
                        editor -> editor.remove(path, CommentPolicy.ATTACHED), path);
                this.check(file, document, "remove none " + path,
                        editor -> editor.remove(path, CommentPolicy.NONE), path);
                this.check(file, document, "remove same line " + path,
                        editor -> editor.remove(path, CommentPolicy.SAME_LINE), path);
                this.check(file, document, "set " + path, editor -> editor.setValue(path, 7), null);
                this.check(file, document, "comment " + path, editor -> editor.setComment(path, List.of("c")), null);
            }
            this.check(file, document, "add root", editor -> editor.add("zz", 1), null);
            this.check(file, document, "add section", editor -> editor.add("s.zz", 1), null);
            this.check(file, document, "add new section", editor -> editor.add("fresh.zz", 1), null);
        }
        assertThat(checked).isGreaterThan(40);
    }

    /**
     * Applies one edit and verifies that the result loads and keeps every doc comment with its declaration.
     *
     * @param file generated file
     * @param document its loaded document
     * @param what name of the edit for messages
     * @param edit edit to apply
     * @param removed path of the key the edit removes, or {@code null}
     */
    private void check(@NotNull final Generated file, @NotNull final XiniDocument document,
                       @NotNull final String what, @NotNull final Consumer<XiniDocumentEditor> edit,
                       @Nullable final String removed) {
        final XiniDocument result;
        try {
            result = XiniDocumentEditor.edit(document, edit);
        } catch (final IllegalArgumentException refused) {
            return;
        } catch (final RuntimeException failure) {
            throw new AssertionError(what + " on\n" + file.text(), failure);
        }
        assertThat(result.diagnostics()).as(what + " on\n" + file.text() + "\nresult\n" + result.text())
                .isEmpty();
        final List<String> lines = List.of(result.text().split("\n", -1));
        for (final var entry : file.documented().entrySet()) {
            final String doc = "/// " + entry.getKey();
            final int at = lines.indexOf(doc);
            final boolean gone = removed != null && entry.getValue().equals(file.lineOf(removed));
            if (gone) {
                assertThat(at).as(what + ": doc must go with its item\n" + result.text()).isNegative();
                continue;
            }
            assertThat(at).as(what + ": doc " + doc + " lost\n" + result.text()).isNotNegative();
            int next = at + 1;
            while (lines.get(next).startsWith("/// ") || lines.get(next).startsWith("; ")
                    || lines.get(next).startsWith("//! ")) {
                next++;
            }
            assertThat(lines.get(next).split(" = ")[0]).as(what + ": doc " + doc + " moved\n" + result.text())
                    .isEqualTo(entry.getValue().split(" = ")[0]);
        }
    }

    /**
     * Edits one text and returns the result, which must load without a diagnostic.
     *
     * @param text file text
     * @param edit edit to apply
     * @return text of the edited document
     */
    @NotNull
    private static String edited(@NotNull final String text, @NotNull final Consumer<XiniDocumentEditor> edit) {
        final XiniDocument result = XiniDocumentEditor.edit(XiniDocument.parse("app.xini", text), edit);
        assertThat(result.diagnostics()).isEmpty();
        return result.text();
    }

    /**
     * One generated file with the declaration line that each doc comment documents.
     *
     * @param text file text
     * @param paths paths of the keys
     * @param documented declaration line by doc text
     * @param lines declaration line by path
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Generated(@NotNull String text, @NotNull List<String> paths,
                             @NotNull java.util.Map<String, String> documented,
                             @NotNull java.util.Map<String, String> lines) {

        /**
         * Returns the declaration line of a key.
         *
         * @param path key path
         * @return declaration line, or {@code null}
         */
        @Nullable
        String lineOf(@NotNull final String path) {
            return this.lines.get(path);
        }

        /**
         * Generates one file.
         *
         * @param random source of choices
         * @return the file
         */
        @NotNull
        static Generated random(@NotNull final Random random) {
            final StringBuilder text = new StringBuilder("#xini 1.1\n");
            final List<String> paths = new ArrayList<>();
            final java.util.Map<String, String> documented = new java.util.LinkedHashMap<>();
            final java.util.Map<String, String> lines = new java.util.LinkedHashMap<>();
            if (random.nextBoolean()) {
                text.append("//! file\n");
            }
            String section = null;
            boolean branch = false;
            int sections = 0;
            final int count = 2 + random.nextInt(6);
            for (int index = 0; index < count; index++) {
                if (random.nextInt(8) == 0) {
                    text.append(branch ? "#endif\n" : "#if true\n");
                    branch = !branch;
                }
                if (random.nextInt(4) == 0) {
                    text.append("; note").append(index).append('\n');
                }
                if (random.nextInt(6) == 0) {
                    text.append("//! inner").append(index).append('\n');
                }
                final boolean doc = random.nextBoolean();
                final String label = "d" + index;
                if (doc) {
                    text.append("/// ").append(label).append('\n');
                    if (random.nextInt(6) == 0) {
                        text.append("; between").append(index).append('\n');
                    }
                }
                if (random.nextInt(5) == 0 && !branch && sections == 0 && section == null) {
                    section = "s";
                    sections++;
                    text.append("[s]\n");
                    if (doc) {
                        documented.put(label, "[s]");
                    }
                    continue;
                }
                final String key = "k" + index;
                final String line = key + " = " + index;
                text.append(line).append('\n');
                final String path = section == null ? key : section + "." + key;
                paths.add(path);
                lines.put(path, line);
                if (doc) {
                    documented.put(label, line);
                }
            }
            if (branch) {
                text.append("#endif\n");
            }
            return new Generated(text.toString(), paths, documented, lines);
        }
    }
}
