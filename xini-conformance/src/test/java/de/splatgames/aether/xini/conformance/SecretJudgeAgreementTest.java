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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.cli.XiniMain;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that the library and the editor show the same of a file that may contain a secret.
 *
 * <p>The editor hides some problems and adds hints of its own, so what is compared is every diagnostic with a code and
 * a line that both of them show. The reason why scripts do not run is not compared: an editor grants none by itself.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class SecretJudgeAgreementTest {

    /**
     * Start of the note about shortened messages.
     */
    private static final String NOTE = "some messages are shortened, because th";

    /**
     * Unknown type in a short report of the command line, with its position and its message.
     */
    @NotNull
    private static final Pattern UNKNOWN_TYPE = Pattern.compile("input\\.xini:(\\d+:\\d+): error\\[XINI1100]: (.*)");

    @Test
    @DisplayName("library and editor agree on message, column, help and note in every secret case of one file")
    void libraryAndEditorAgree() throws IOException {
        final List<String> differences = new ArrayList<>();
        int compared = 0;
        int shortened = 0;
        for (final Path directory : directories()) {
            if (fileCount(directory) > 1) {
                continue;
            }
            final String text = new String(Files.readAllBytes(directory.resolve("input.xini")),
                    StandardCharsets.UTF_8);
            final Map<String, String> library = library(text);
            try (EditorHost host = EditorHost.open("file:///input.xini", text)) {
                for (final FileDiagnostic item : host.diagnostics()) {
                    final Diagnostic diagnostic = item.diagnostic();
                    if (diagnostic.code() == null || diagnostic.anchorSpan() == null) {
                        continue;
                    }
                    final String position = host.position(diagnostic.anchorSpan().start());
                    final String expected = library.get(diagnostic.code().id() + " " + position);
                    if (expected == null) {
                        final String line = diagnostic.code().id() + " "
                                + position.substring(0, position.indexOf(':') + 1);
                        if (library.keySet().stream().anyMatch(key -> key.startsWith(line))) {
                            differences.add(directory.getFileName() + ": column of " + diagnostic.code().id());
                        }
                        continue;
                    }
                    final String found = editor(diagnostic).replace("file:///", "mem:/");
                    if (diagnostic.code().id().equals("XINI2015") && !(found + expected).contains("+note")) {
                        continue;
                    }
                    compared++;
                    shortened += found.endsWith("+note") ? 1 : 0;
                    if (!found.equals(expected)) {
                        differences.add(directory.getFileName() + ": " + expected + " <> " + found);
                    }
                }
            }
        }
        assertThat(differences).isEmpty();
        assertThat(compared).as("diagnostics that both show").isGreaterThan(30);
        assertThat(shortened).as("shortened ones among them").isGreaterThan(20);
    }

    @Test
    @DisplayName("library, command line and editor keep the message of the same unknown types")
    void everyOutputKeepsTheSameMessages(@TempDir @NotNull final Path directory) throws IOException {
        final List<String> differences = new ArrayList<>();
        int kept = 0;
        for (final Path source : directories()) {
            if (fileCount(source) > 1) {
                continue;
            }
            final byte[] bytes = Files.readAllBytes(source.resolve("input.xini"));
            final String text = new String(bytes, StandardCharsets.UTF_8);
            final List<String> library = Xini.tryLoad(XiniSource.text("input.xini", text)).diagnostics().stream()
                    .filter(diagnostic -> diagnostic.code().equals("XINI1100"))
                    .map(diagnostic -> diagnostic.line() + ":" + diagnostic.column() + " " + diagnostic.message())
                    .sorted().toList();
            Files.write(directory.resolve("input.xini"), bytes);
            final StringBuilder report = new StringBuilder();
            XiniMain.run(List.of("check", "--diagnostic-format", "short", "input.xini"), report, report, directory);
            final List<String> command = report.toString().lines().map(UNKNOWN_TYPE::matcher).filter(Matcher::matches)
                    .map(match -> match.group(1) + " " + match.group(2)).sorted().toList();
            final List<String> editor = new ArrayList<>();
            try (EditorHost host = EditorHost.open("file:///input.xini", text)) {
                for (final FileDiagnostic item : host.diagnostics()) {
                    final Diagnostic diagnostic = item.diagnostic();
                    if (diagnostic.code() != null && diagnostic.code().id().equals("XINI1100")
                            && diagnostic.anchorSpan() != null) {
                        editor.add(host.position(diagnostic.anchorSpan().start()) + " "
                                + diagnostic.message().toPlainString());
                    }
                }
            }
            Collections.sort(editor);
            kept += (int) library.stream().filter(line -> line.contains("`")).count();
            if (!command.equals(library) || !editor.equals(library)) {
                differences.add(source.getFileName() + ": " + library + " <> " + command + " <> " + editor);
            }
        }
        assertThat(differences).isEmpty();
        assertThat(kept).as("messages that are kept").isGreaterThan(8);
    }

    /**
     * Shows one file with the library.
     *
     * @param text text of the file
     * @return message, help and note by code and position
     */
    @NotNull
    private static Map<String, String> library(@NotNull final String text) {
        final XiniLoadResult result = Xini.tryLoad(XiniSource.text("input.xini", text));
        final boolean note = result.render().contains("note: " + NOTE);
        final Map<String, String> shown = new HashMap<>();
        for (final XiniDiagnostic diagnostic : result.diagnostics()) {
            final boolean kept = diagnostic.sourceLine() != null;
            shown.put(diagnostic.code() + " " + diagnostic.line() + ":" + diagnostic.column(),
                    diagnostic.message() + "|" + (diagnostic.help() == null ? "" : diagnostic.help())
                            + (note && !kept ? "+note" : ""));
        }
        return shown;
    }

    /**
     * Joins what the editor shows of one diagnostic the same way.
     *
     * @param diagnostic diagnostic of the editor
     * @return its message, help and note
     */
    @NotNull
    private static String editor(@NotNull final Diagnostic diagnostic) {
        final List<String> help = new ArrayList<>();
        boolean note = false;
        for (final Note child : diagnostic.notes()) {
            final String text = child.message().toPlainString();
            if (text.startsWith(NOTE)) {
                note = true;
            } else {
                help.add(text);
            }
        }
        return diagnostic.message().toPlainString() + "|" + String.join("\n", help) + (note ? "+note" : "");
    }

    /**
     * Lists the secret cases.
     *
     * @return directories in name order
     * @throws IOException if the corpus cannot be read
     */
    @NotNull
    private static List<Path> directories() throws IOException {
        try (Stream<Path> found = Files.list(ConformanceLayout.resolved().resolve("security").resolve("secrets"))) {
            return found.filter(Files::isDirectory).sorted(Comparator.comparing(Path::toString)).toList();
        }
    }

    /**
     * Counts the files a case loads.
     *
     * @param directory directory of the case
     * @return number of its configuration files
     * @throws IOException if the directory cannot be read
     */
    private static long fileCount(@NotNull final Path directory) throws IOException {
        try (Stream<Path> found = Files.list(directory)) {
            return found.map(path -> path.getFileName().toString())
                    .filter(name -> name.endsWith(".xini") || name.endsWith(".ini")).count();
        }
    }
}
