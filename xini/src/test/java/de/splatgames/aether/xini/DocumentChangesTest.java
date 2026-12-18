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
package de.splatgames.aether.xini;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.xini.exception.XiniSaveConflictException;
import de.splatgames.aether.xini.exception.XiniSaveException;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.load.XiniDocument;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies what a saved document does to the unsaved changes it contains, and to those it does not know.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class DocumentChangesTest {

    @Test
    @DisplayName("a removal stays unsaved for the files the document does not write")
    void keepsTheOtherFileOfARemoval() {
        final XiniMemoryFiles files = XiniMemoryFiles.create()
                .put("app.xini", "#xini 1\n#include 'one.xini'\nk = 1\nz = 1\n")
                .put("one.xini", "#xini 1\nk = 9\n");
        final XiniConfig config = load(files);
        config.remove("k");

        config.saveDocument(edit(config.document(), "z = 1", "z = 2"));

        assertAll(
                () -> assertThat(files.text("app.xini")).isEqualTo("#xini 1\n#include 'one.xini'\nz = 2\n"),
                () -> assertThat(files.text("one.xini")).isEqualTo("#xini 1\nk = 9\n"),
                () -> assertThat(config.has("k")).isFalse(),
                () -> assertThat(unsaved(config)).containsExactly("k"));
        config.save();
        assertAll(
                () -> assertThat(files.text("one.xini")).isEqualTo("#xini 1\n"),
                () -> assertThat(config.has("k")).isFalse(),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }

    @Test
    @DisplayName("a removal in two files is kept when the document of the included file is saved")
    void keepsARemovalInTheRoot() {
        final XiniMemoryFiles files = XiniMemoryFiles.create()
                .put("app.xini", "#xini 1\n#include 'one.xini'\nk = 1\n")
                .put("one.xini", "#xini 1\nk = 9\ny = 1\n");
        final XiniConfig config = load(files);
        config.remove("k");

        config.saveDocument(edit(config.document(config.snapshot().files().get(1)), "y = 1", "y = 2"));

        assertAll(
                () -> assertThat(files.text("one.xini")).isEqualTo("#xini 1\ny = 2\n"),
                () -> assertThat(config.has("k")).isFalse(),
                () -> assertThat(unsaved(config)).containsExactly("k"));
        config.save();
        assertThat(files.text("app.xini")).isEqualTo("#xini 1\n#include 'one.xini'\n");
    }

    @ParameterizedTest
    @ValueSource(strings = {"k = 1", "k = 3", ""})
    @DisplayName("the document decides about a change it contains")
    void decidesAboutAContainedChange(@NotNull final String line) {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", "#xini 1\nk = 1\nz = 1\n");
        final XiniConfig config = load(files);
        config.set("k", 2);

        config.saveDocument(edit(config.document(), "k = 2", line));

        assertAll(
                () -> assertThat(files.text("app.xini")).isEqualTo("#xini 1\n" + line + "\nz = 1\n"),
                () -> assertThat(config.has("k")).isEqualTo(!line.isEmpty()),
                () -> assertThat(config.getInt("k", 0)).isEqualTo(line.isEmpty() ? 0 : line.charAt(4) - '0'),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
        final XiniConfig fresh = load(files);
        assertThat(fresh.getInt("k", 0)).isEqualTo(config.getInt("k", 0));
    }

    @Test
    @DisplayName("the document takes back an inserted key and a removal")
    void takesBackInsertionAndRemoval() {
        final String text = "#xini 1\nk = 1\nz = 1\n";
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", text);
        final XiniConfig config = load(files);
        config.set("n", 5);
        config.remove("k");
        final XiniDocument document = config.document();
        assertThat(document.text()).contains("n = 5").doesNotContain("k = 1");

        config.saveDocument(document.withText(text, Cancellation.NONE));

        assertAll(
                () -> assertThat(files.text("app.xini")).isEqualTo(text),
                () -> assertThat(config.has("n")).isFalse(),
                () -> assertThat(config.getInt("k")).isEqualTo(1),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }

    @Test
    @DisplayName("a document that only takes back is reported once, and once more it changes nothing")
    void reportsWhatItTakesBack() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", "#xini 1\nk = 1\n");
        final XiniConfig config = load(files);
        config.set("k", 2);
        final XiniDocument document = edit(config.document(), "k = 2", "k = 1");
        final List<List<String>> events = new ArrayList<>();
        config.onChange(change -> events.add(change.changedPaths().stream().map(Object::toString).toList()));

        config.saveDocument(document);
        final long revision = config.snapshot().revision();
        config.saveDocument(document);

        assertAll(
                () -> assertThat(events).containsExactly(List.of("k")),
                () -> assertThat(config.snapshot().revision()).isEqualTo(revision));
    }

    @Test
    @DisplayName("a change withdrawn after the document was taken is still part of the document")
    void isACopy() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", "#xini 1\nk = 1\nz = 1\n");
        final XiniConfig config = load(files);
        config.set("k", 2);
        final XiniDocument document = config.document();
        config.reset("k");

        config.saveDocument(edit(document, "z = 1", "z = 2"));

        assertAll(
                () -> assertThat(files.text("app.xini")).isEqualTo("#xini 1\nk = 2\nz = 2\n"),
                () -> assertThat(config.getInt("k")).isEqualTo(2),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }

    @Test
    @DisplayName("a newer change of a contained key stays unsaved if the document left the key alone")
    void keepsANewerChange() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", "#xini 1\nk = 1\nz = 1\n");
        final XiniConfig config = load(files);
        config.set("k", 2);
        final XiniDocument document = config.document();
        config.set("k", 3);

        config.saveDocument(edit(document, "z = 1", "z = 2"));

        assertAll(
                () -> assertThat(files.text("app.xini")).isEqualTo("#xini 1\nk = 2\nz = 2\n"),
                () -> assertThat(config.getInt("k")).isEqualTo(3),
                () -> assertThat(unsaved(config)).containsExactly("k"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"set", "remove", "insert"})
    @DisplayName("a key changed in the document and by a later call is a conflict, and nothing is written")
    void refusesAChangeOnBothSides(@NotNull final String kind) {
        final String text = "#xini 1\nk = 1\nz = 1\n";
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", text);
        final XiniConfig config = load(files);
        final XiniDocument document = edit(config.document(), "k = 1", "k = 5\nn = 5");
        switch (kind) {
            case "set" -> config.set("k", 3);
            case "remove" -> config.remove("k");
            default -> config.set("n", 3);
        }
        final String path = kind.equals("insert") ? "n" : "k";

        final XiniSaveException refused = catchThrowableOfType(XiniSaveException.class,
                () -> config.saveDocument(document));

        assertAll(
                () -> assertThat(refused.code()).isEqualTo("XINI4062"),
                () -> assertThat(refused.render()).contains("the change to " + path + " no longer applies")
                        .contains("the document has another value for this key"),
                () -> assertThat(files.text("app.xini")).isEqualTo(text),
                () -> assertThat(unsaved(config)).containsExactly(path));
        config.reset(path);
        config.saveDocument(document);
        assertThat(config.getInt("k")).isEqualTo(5);
    }

    @Test
    @DisplayName("the same change on both sides is no conflict")
    void acceptsTheSameChange() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", "#xini 1\nk = 1\nz = 1\n");
        final XiniConfig config = load(files);
        final XiniDocument document = config.document();
        config.set("k", 5);
        config.remove("z");

        config.saveDocument(document.withText("#xini 1\nk = 5\n", Cancellation.NONE));

        assertAll(
                () -> assertThat(files.text("app.xini")).isEqualTo("#xini 1\nk = 5\n"),
                () -> assertThat(config.getInt("k")).isEqualTo(5),
                () -> assertThat(config.hasUnsavedChanges()).isFalse());
    }

    @Test
    @DisplayName("a key of another file that the document defines too is a conflict with its unsaved change")
    void refusesAChangeOfAnotherFile() {
        final XiniMemoryFiles files = XiniMemoryFiles.create()
                .put("app.xini", "#xini 1\n#include 'one.xini'\nz = 1\n").put("one.xini", "#xini 1\nk = 9\n");
        final XiniConfig config = load(files);
        config.set("k", 5);
        final XiniDocument document = edit(config.document(), "z = 1", "z = 1\nk = 7");

        final XiniSaveException refused = catchThrowableOfType(XiniSaveException.class,
                () -> config.saveDocument(document));

        assertAll(
                () -> assertThat(refused.code()).isEqualTo("XINI4062"),
                () -> assertThat(config.getInt("k")).isEqualTo(5),
                () -> assertThat(unsaved(config)).containsExactly("k"));
        config.save();
        assertThat(files.text("one.xini")).isEqualTo("#xini 1\nk = 5\n");
    }

    @Test
    @DisplayName("an outdated document whose text equals its old file is a conflict and not a success")
    void refusesAnOutdatedDocument() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", "#xini 1\nk = 1\n");
        final XiniConfig config = load(files);
        config.set("k", 2);
        final XiniDocument document = edit(config.document(), "k = 2", "k = 1");
        config.save();

        final XiniSaveException refused = catchThrowableOfType(XiniSaveException.class,
                () -> config.saveDocument(document));

        assertAll(
                () -> assertThat(refused).isInstanceOf(XiniSaveConflictException.class),
                () -> assertThat(files.text("app.xini")).isEqualTo("#xini 1\nk = 2\n"),
                () -> assertThat(config.getInt("k")).isEqualTo(2));
    }

    @Test
    @DisplayName("a secret changed on both sides is reported without its value")
    void hidesSecrets() {
        final XiniMemoryFiles files = XiniMemoryFiles.create().put("app.xini", "#xini 1\nsecret k = \"x\"\n");
        final XiniConfig config = load(files);
        final XiniDocument document = edit(config.document(), "\"x\"", "\"W3nB8sT6yH1z\"");
        config.set("k", "Q7vK9mR2pL4x");

        final XiniSaveException refused = catchThrowableOfType(XiniSaveException.class,
                () -> config.saveDocument(document));

        assertThat(refused.render() + refused + refused.result()).contains("XINI4062")
                .doesNotContain("W3nB8sT6yH1z").doesNotContain("Q7vK9mR2pL4x");
    }

    /**
     * Loads the root file.
     *
     * @param files stored files
     * @return new configuration
     */
    @NotNull
    private static XiniConfig load(@NotNull final XiniMemoryFiles files) {
        return Xini.load(XiniSource.memory(files, "app.xini"));
    }

    /**
     * Returns the paths with unsaved changes.
     *
     * @param config configuration
     * @return paths as text
     */
    @NotNull
    private static List<String> unsaved(@NotNull final XiniConfig config) {
        return config.unsavedChanges().stream().map(Object::toString).toList();
    }

    /**
     * Replaces one part of a document.
     *
     * @param document original document
     * @param old text that occurs in it
     * @param text replacement
     * @return changed document
     */
    @NotNull
    private static XiniDocument edit(@NotNull final XiniDocument document, @NotNull final String old,
                                     @NotNull final String text) {
        assertThat(document.text()).contains(old);
        return document.withText(document.text().replace(old, text), Cancellation.NONE);
    }
}
