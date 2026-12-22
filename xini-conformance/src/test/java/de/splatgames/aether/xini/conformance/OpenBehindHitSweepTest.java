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

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sweeps files without an error in which a quote or a bracket stays open behind the word {@code secret}.
 *
 * <p>Such a line can be the first line of a secret that is commented out or stands in another text. The lines below it
 * are then parts of the secret, and a warning about one of them would quote it. Each file is one combination of the
 * place of the word, of what is left open, of a line with the marker that only warns, and of a closing line.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class OpenBehindHitSweepTest {

    /**
     * Name of a root of the XINI level.
     */
    private static final String XINI = "input.xini";

    /**
     * Name of a root of the INI level.
     */
    private static final String INI = "input.ini";

    /**
     * What is left open, with the text that closes it.
     */
    private static final Map<String, String> OPENERS = openers();

    /**
     * Lines of a XINI file that hold the word in a comment, a text on one line, a bare value, a directive, a name or
     * a modifier; {@code %} stands for what is left open.
     */
    private static final List<String> PLACES = List.of(
            "# secret key = %",
            "; secret key = %",
            "x = 1 # secret key = %",
            "note = \"secret key = %\"",
            "note = 'secret key = %'",
            "note = [\"secret key = %\"]",
            "x = 1 secret key = %",
            "x = secret %",
            "#define A \"secret key = %\"",
            "#region secret key = %",
            "db.secret = %",
            "secret key = %");

    /**
     * Lines of an INI file that hold the word.
     */
    private static final List<String> INI_PLACES = List.of(
            "secret key = %",
            "db.secret = %",
            "# secret key = %",
            "; secret key = %",
            "x = 1 secret key = %",
            "[db] ; secret key = %");

    /**
     * Lines that load with a warning about the marker, which {@code @} stands for.
     */
    private static final List<String> WARNINGS = List.of(
            "user = ${@.@}\n",
            "@ = 1\n@ = 2\n",
            "#warning @\n");

    /**
     * Builds what is left open.
     *
     * @return closing texts by opening text
     */
    @NotNull
    @Unmodifiable
    private static Map<String, String> openers() {
        final Map<String, String> openers = new LinkedHashMap<>();
        openers.put("\"", "\"");
        openers.put("'", "'");
        openers.put("\"\"\"", "\"\"\"");
        openers.put("'''", "'''");
        openers.put("(", ")");
        openers.put("[", "]");
        openers.put("{", "}");
        openers.put("${", "}");
        openers.put("\"it's", "\"");
        openers.put("\"\"\"a \"b", "\"\"\"");
        openers.put("\"\"\" 'a' \"b\" \"", "\"\"\"");
        openers.put("[\"]\",", "]");
        openers.put("] [", "]");
        openers.put("a 'b' \"c\" (", ")");
        return openers;
    }

    @Test
    @DisplayName("a warning below something left open behind the word shows no part of the text")
    void warningBelowAnOpenTextShowsNothing() {
        final Map<String, String> leaks = new TreeMap<>();
        int warned = 0;
        for (final Case item : cases("secret")) {
            final XiniLoadResult result = item.load();
            if (result.hasErrors()) {
                continue;
            }
            warned += result.diagnostics().isEmpty() ? 0 : 1;
            final List<String> views = SecretViews.leaks(SecretViews.MARKER, result).stream()
                    .filter(view -> !view.contains("config")).toList();
            if (!views.isEmpty()) {
                leaks.putIfAbsent(item.name(), result.codes() + " " + views.getFirst());
            }
        }
        assertThat(warned).as("loads that only warn").isGreaterThan(300);
        assertThat(leaks).isEmpty();
    }

    @Test
    @DisplayName("the command line and the editor show no part of the text either")
    void toolsShowNothing(@TempDir @NotNull final Path directory) throws IOException {
        final List<String> leaks = new ArrayList<>();
        int shown = 0;
        for (final String word : List.of("secret", "region")) {
            for (final Case item : cases(word)) {
                if (!item.text().contains("= \"\"\"\n") || item.load().hasErrors()) {
                    continue;
                }
                Files.writeString(directory.resolve(item.root()), item.text());
                for (final String view : List.of(ToolViews.commandLine(directory, item.root(), "human"),
                        ToolViews.commandLine(directory, item.root(), "json"),
                        ToolViews.editor(item.root(), item.text()))) {
                    if (SecretViews.containsWindow(view, SecretViews.MARKER)) {
                        if (word.equals("secret")) {
                            leaks.add(item.name() + " " + view);
                        } else {
                            shown++;
                        }
                    }
                }
            }
        }
        assertThat(leaks).isEmpty();
        assertThat(shown).as("views of files with another word").isGreaterThan(20);
    }

    @Test
    @DisplayName("positive control: the same files with another word do show the marker")
    void otherWordShowsTheMarker() {
        int shown = 0;
        for (final Case item : cases("region")) {
            final XiniLoadResult result = item.load();
            shown += !result.hasErrors() && shows(result) ? 1 : 0;
        }
        assertThat(shown).isGreaterThan(300);
    }

    /**
     * Returns whether a message or a rendering of a result holds a part of the marker.
     *
     * @param result load result
     * @return whether a window of the marker appears
     */
    private static boolean shows(@NotNull final XiniLoadResult result) {
        final StringBuilder text = new StringBuilder(result.render());
        for (final XiniDiagnostic diagnostic : result.diagnostics()) {
            text.append('\n').append(diagnostic.message()).append('\n').append(diagnostic.render());
        }
        return SecretViews.containsWindow(text.toString(), SecretViews.MARKER);
    }

    /**
     * Builds every combination.
     *
     * @param word word that stands where {@code secret} does
     * @return files in a fixed order
     */
    @NotNull
    @Unmodifiable
    private static List<Case> cases(@NotNull final String word) {
        final List<Case> cases = new ArrayList<>();
        for (final Map.Entry<String, String> opener : OPENERS.entrySet()) {
            for (final String warning : WARNINGS) {
                for (final String closer : List.of("", "# " + opener.getValue() + "\n")) {
                    final String below = "\n" + warning.replace("@", SecretViews.MARKER) + closer;
                    for (final String place : PLACES) {
                        cases.add(new Case(XINI, "#xini 1\n" + line(place, word, opener.getKey()) + below));
                    }
                    for (final String place : INI_PLACES) {
                        cases.add(new Case(INI, line(place, word, opener.getKey()) + below));
                    }
                }
            }
        }
        return List.copyOf(cases);
    }

    /**
     * Fills the line that holds the word.
     *
     * @param place line with its placeholder
     * @param word word that stands where {@code secret} does
     * @param opener text left open
     * @return the line; quotes are escaped in a double-quoted text
     */
    @NotNull
    private static String line(@NotNull final String place, @NotNull final String word,
                               @NotNull final String opener) {
        final String open = place.contains("\"") ? opener.replace("\"", "\\\"").replace("$", "\\$") : opener;
        return place.replace("secret", word).replace("%", open);
    }

    /**
     * One generated file.
     *
     * @param root name of the file
     * @param text file text
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Case(@NotNull String root, @NotNull String text) {

        /**
         * Loads the file.
         *
         * @return result of the load
         */
        @NotNull
        private XiniLoadResult load() {
            return Xini.tryLoad(XiniSource.memory(XiniMemoryFiles.create().put(this.root, this.text), this.root));
        }

        /**
         * Returns the full name of the combination.
         *
         * @return name of the file and its text on one line
         */
        @NotNull
        private String name() {
            return this.root + " " + this.text.replace("\n", "\\n");
        }
    }
}
