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

package de.splatgames.aether.xini.lsp.rename;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.ide.Analysis;
import de.splatgames.aether.nodes.ide.FileId;
import de.splatgames.aether.nodes.ide.FilePosition;
import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.TextReplacement;
import de.splatgames.aether.nodes.ide.WorkspaceEdit;
import de.splatgames.aether.nodes.ide.rename.RenamePreparation;
import de.splatgames.aether.nodes.ide.rename.RenameRefusal;
import de.splatgames.aether.nodes.ide.rename.RenameResult;
import de.splatgames.aether.xini.lsp.MapFileLoader;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniLanguageFeatures;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Renames a name in a few open files and writes the edit into their texts.
 *
 * <p>The first file is the one with the caret. A text marks the caret with {@code ^}, which is taken out.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class RenameFixture implements AutoCloseable {

    /**
     * The folder of the files.
     */
    static final String FOLDER = "file:///w/";

    /**
     * The analysis of the files.
     */
    @NotNull
    private final XiniAnalysis analysis;

    /**
     * The texts by file name.
     */
    @NotNull
    private final Map<String, String> texts = new LinkedHashMap<>();

    /**
     * The caret in the first file.
     */
    private final int caret;

    /**
     * The address of the folder that holds the files, ending in a slash.
     */
    @NotNull
    private final String folder;

    /**
     * Opens the files.
     *
     * @param files names and texts in turn
     */
    private RenameFixture(@NotNull final String folder, @NotNull final String... files) {
        this.folder = folder;
        this.caret = files[1].indexOf('^');
        this.texts.put(files[0], files[1].replace("^", ""));
        for (int i = 2; i < files.length; i += 2) {
            this.texts.put(files[i], files[i + 1]);
        }
        this.analysis = XiniAnalysis.open(folder + files[0], this.texts.get(files[0]), XiniLanguageFeatures.create(),
                new MapFileLoader());
        this.texts.forEach((name, text) -> {
            if (!name.equals(files[0])) {
                this.analysis.overlay(folder + name, text);
            }
        });
    }

    /**
     * Opens files that all are open in the editor.
     *
     * @param files names and texts in turn, the one with the caret first
     * @return the fixture
     */
    @NotNull
    static RenameFixture open(@NotNull final String... files) {
        return new RenameFixture(FOLDER, files);
    }

    /**
     * Opens files in another folder.
     *
     * @param folder the address of the folder, ending in a slash
     * @param files names and texts in turns
     * @return the fixture
     */
    @NotNull
    static RenameFixture openIn(@NotNull final String folder, @NotNull final String... files) {
        return new RenameFixture(folder, files);
    }

    /**
     * Opens one file with a script and the usual head.
     *
     * @param body the text behind the head, with the caret
     * @return the fixture
     */
    @NotNull
    static RenameFixture script(@NotNull final String body) {
        return new RenameFixture(FOLDER, "a.xini", "#xini 1\n#scripts allow\n" + body);
    }

    /**
     * Asks what can be renamed at the caret.
     *
     * @return the answer
     */
    @Nullable
    RenamePreparation prepare() {
        return this.analysis.analysis().prepareRename(this.position(this.caret), Cancellation.none());
    }

    /**
     * Renames the name at the caret.
     *
     * @param newName the new name
     * @return the answer of the host
     */
    @Nullable
    RenameResult rename(@NotNull final String newName) {
        return this.renameAt(this.caret, newName);
    }

    /**
     * Renames the name at an offset of the first file.
     *
     * @param offset the offset
     * @param newName the new name
     * @return the answer of the host
     */
    @Nullable
    RenameResult renameAt(final int offset, @NotNull final String newName) {
        return this.analysis.analysis().rename(this.position(offset), newName, Cancellation.none());
    }

    /**
     * Renames the name at the caret in a request that may be cancelled.
     *
     * @param newName the new name
     * @param cancellation tells whether the request is cancelled
     * @return the answer of the host
     */
    @Nullable
    RenameResult rename(@NotNull final String newName, @NotNull final Cancellation cancellation) {
        return this.analysis.analysis().rename(this.position(this.caret), newName, cancellation);
    }

    /**
     * Renames and returns the changed texts.
     *
     * @param newName the new name
     * @return the texts of all files after the rename
     */
    @NotNull
    Map<String, String> renamed(@NotNull final String newName) {
        final RenameResult result = this.rename(newName);
        if (!(result instanceof final RenameResult.Edits edits)) {
            throw new AssertionError("not renamed: " + describe(result));
        }
        return this.applied(edits.edit());
    }

    /**
     * Renames in the only file and returns its text without the usual head.
     *
     * @param newName the new name
     * @return the text behind the head
     */
    @NotNull
    String body(@NotNull final String newName) {
        return this.renamed(newName).get("a.xini").substring("#xini 1\n#scripts allow\n".length());
    }

    /**
     * Renames, expects a refusal and describes it.
     *
     * @param newName the new name
     * @return the reason, and behind it the file, the offset and the text of each place
     */
    @NotNull
    String refused(@NotNull final String newName) {
        final RenameResult result = this.rename(newName);
        if (!(result instanceof final RenameRefusal refusal)) {
            throw new AssertionError("renamed: " + this.applied(((RenameResult.Edits) Objects.requireNonNull(result))
                    .edit()));
        }
        final StringBuilder text = new StringBuilder(refusal.reason());
        for (final FileRange place : refusal.places()) {
            final String name = this.name(place.file());
            text.append(" @ ").append(name).append(':').append(place.range().start()).append(' ')
                    .append(this.texts.get(name), place.range().start(), place.range().end());
        }
        return text.toString();
    }

    /**
     * Returns the text of a file.
     *
     * @param name the name of the file
     * @return the text without the caret
     */
    @NotNull
    String text(@NotNull final String name) {
        return this.texts.get(name);
    }

    /**
     * Writes an edit into the texts.
     *
     * @param edit the edit
     * @return the texts of all files
     */
    @NotNull
    Map<String, String> applied(@NotNull final WorkspaceEdit edit) {
        final Map<String, String> result = new LinkedHashMap<>(this.texts);
        for (final FileId file : edit.files()) {
            final List<TextReplacement> changes = new ArrayList<>(edit.edits(file));
            changes.sort(Comparator.comparingInt((TextReplacement change) -> change.range().start()).reversed());
            final StringBuilder text = new StringBuilder(result.get(this.name(file)));
            for (final TextReplacement change : changes) {
                text.replace(change.range().start(), change.range().end(), change.newText());
            }
            result.put(this.name(file), text.toString());
        }
        return result;
    }

    /**
     * Returns the analysis of the files.
     *
     * @return the analysis
     */
    @NotNull
    Analysis analysis() {
        return this.analysis.analysis();
    }

    /**
     * Closes the analysis.
     */
    @Override
    public void close() {
        this.analysis.close();
    }

    /**
     * Describes an answer for a message.
     *
     * @param result the answer
     * @return its text
     */
    @NotNull
    private static String describe(@Nullable final RenameResult result) {
        return result instanceof final RenameRefusal refusal ? refusal.reason() + " " + refusal.places()
                : String.valueOf(result);
    }

    /**
     * Returns a position in the first file.
     *
     * @param offset the offset
     * @return the position
     */
    @NotNull
    private FilePosition position(final int offset) {
        return new FilePosition(this.analysis.file(), offset);
    }

    /**
     * Returns the name of a file.
     *
     * @param file the file
     * @return the name below the folder
     */
    @NotNull
    private String name(@NotNull final FileId file) {
        return this.analysis.analysis().path(file).value().substring(this.folder.length());
    }
}
