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

import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.xini.cli.XiniMain;
import org.jetbrains.annotations.NotNull;

import java.nio.file.Path;
import java.util.List;

/**
 * What the command line and the editor show of one file.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ToolViews {

    /**
     * Prevents construction of the utility class.
     */
    private ToolViews() {
        throw new AssertionError("no instances");
    }

    /**
     * Checks one file with the command line.
     *
     * @param directory working directory, which holds the file
     * @param root name of the file
     * @param form diagnostic format, {@code human} or {@code json}
     * @return everything it prints
     */
    @NotNull
    static String commandLine(@NotNull final Path directory, @NotNull final String root, @NotNull final String form) {
        final StringBuilder out = new StringBuilder();
        final StringBuilder err = new StringBuilder();
        XiniMain.run(List.of("check", "--diagnostic-format", form, root), out, err, directory);
        return out + "\n" + err;
    }

    /**
     * Opens one file in an editor.
     *
     * @param root name of the file
     * @param text its text
     * @return the texts of every diagnostic, one after the other
     */
    @NotNull
    static String editor(@NotNull final String root, @NotNull final String text) {
        final StringBuilder shown = new StringBuilder();
        try (EditorHost host = EditorHost.open("file:///" + root, text)) {
            for (final FileDiagnostic diagnostic : host.diagnostics()) {
                shown.append(texts(diagnostic)).append('\n');
            }
        }
        return shown.toString();
    }

    /**
     * Joins every text of one editor diagnostic.
     *
     * @param item editor diagnostic
     * @return message, label messages, notes and suggestions
     */
    @NotNull
    static String texts(@NotNull final FileDiagnostic item) {
        final StringBuilder text = new StringBuilder(item.diagnostic().message().toPlainString());
        for (final Label label : item.diagnostic().labels()) {
            text.append('\n').append(label.message() == null ? "" : label.message().toPlainString());
        }
        for (final Note note : item.diagnostic().notes()) {
            text.append('\n').append(note.message().toPlainString());
        }
        return text.append('\n').append(item.diagnostic().suggestions()).toString();
    }
}
