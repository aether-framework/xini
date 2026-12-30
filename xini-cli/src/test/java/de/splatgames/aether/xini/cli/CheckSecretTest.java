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


package de.splatgames.aether.xini.cli;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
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
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Verifies that no output format of {@code xini check} shows a secret value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CheckSecretTest {

    /**
     * Secret value; its letters appear nowhere else in the fixtures or in a report.
     */
    private static final String MARKER = "QZJWVKQZJW";

    /**
     * Matches terminal colour sequences.
     */
    private static final Pattern SGR = Pattern.compile("\u001B\\[[0-9;]*m");

    /**
     * Output forms checked for every fixture; {@code FILE} is replaced by the report file's name.
     */
    private static final List<List<String>> FORMS = List.of(
            List.of(),
            List.of("--color", "always"),
            List.of("--diagnostic-format", "short"),
            List.of("--diagnostic-format", "raw"),
            List.of("--diagnostic-format", "json"),
            List.of("--diagnostic-format", "sarif"),
            List.of("--diagnostics-output", "FILE"),
            List.of("--diagnostic-format", "sarif", "--diagnostics-output", "FILE"),
            List.of("--print-plan"),
            List.of("--timings"));

    @Test
    @DisplayName("no output format shows a secret value")
    void noFormatShowsASecret(@TempDir @NotNull final Path directory) throws IOException {
        final Map<String, String> fixtures = new LinkedHashMap<>();
        fixtures.put("key.xini", "#xini 1\nsecret s: int = " + MARKER + "\n");
        fixtures.put("section.xini", "#xini 1\nsecret [db]\npassword: int = " + MARKER + "\n");
        fixtures.put("base.xini", "#xini 1\n[db]\nsecret password: int = 1\n");
        fixtures.put("include.xini", "#xini 1\n#include 'base.xini'\n[db]\npassword: int = " + MARKER + "\n");
        fixtures.put("failed.xini", "#xini 1\nsecret s = \"" + MARKER + "\"\n[broken\n");
        fixtures.put("escape.xini", "#xini 1\nsecret k = \"" + MARKER + "\\q\"\n");
        fixtures.put("astral.xini", "#xini 1\nsecret s: int = \uD83D\uDE00" + MARKER + "\uD83D\uDE00\n");
        fixtures.put("script.xini", "#xini 1\n#scripts allow\nsecret k = ${ \"" + MARKER + "\" + 1 }\n");
        fixtures.put("typed.xini", "#xini 1\n#scripts allow\nsecret k: int = ${ \"" + MARKER + "\" }\n");
        fixtures.put("doc.xini", "#xini 1.1\n/// pw " + MARKER + "\n\nsecret token = " + MARKER + "\n");
        fixtures.put("repeated.xini",
                "#xini 1.1\n#scripts allow\n/// pw " + MARKER + "\nsecret token = \"" + MARKER + "\"\na = ${ 1 }\n");
        for (final Map.Entry<String, String> fixture : fixtures.entrySet()) {
            Files.writeString(directory.resolve(fixture.getKey()), fixture.getValue());
        }
        final List<String> checked = new ArrayList<>();
        for (final String name : fixtures.keySet()) {
            if (name.equals("base.xini")) {
                continue;
            }
            assertThat(Xini.loader().root(directory).scripts(ScriptMode.DENY).tryLoad(directory.resolve(name))
                    .diagnostics()).as(name).isNotEmpty();
            for (final List<String> form : FORMS) {
                final Path report = directory.resolve("report.txt");
                Files.deleteIfExists(report);
                final List<String> args = new ArrayList<>();
                args.add("check");
                form.forEach(option -> args.add(option.equals("FILE") ? report.toString() : option));
                args.add(name);
                final CliRun run = CliRun.run(directory, args.toArray(String[]::new));
                final String written = Files.exists(report) ? Files.readString(report) : "";
                assertSecretAbsent(name + " " + form, run.out() + "\n" + run.err() + "\n" + written);
                if (name.equals("repeated.xini") && (form.contains("json") || form.contains("sarif"))) {
                    assertThat(run.out() + run.err() + written).as(name + " " + form).contains("XINI0127");
                }
                checked.add(name + " " + form + " " + run.status());
            }
        }
        // The script fixtures only warn that their scripts will not run; the warning's line holds the secret.
        assertThat(checked).hasSize(10 * FORMS.size()).allMatch(entry -> !entry.endsWith(" 0")
                || entry.contains("--print-plan") || entry.startsWith("script.xini ")
                || entry.startsWith("typed.xini "));
    }

    @Test
    @DisplayName("positive control: the facade's own rendering of the same fixture without secret shows the marker")
    void oracleSeesAnUnmaskedValue(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("plain.xini"), "#xini 1\ns: int = " + MARKER + "\n");
        final List<XiniDiagnostic> diagnostics = Xini.loader().root(directory).scripts(ScriptMode.DENY)
                .tryLoad(directory.resolve("plain.xini")).diagnostics();
        final String rendered = String.join("\n", diagnostics.stream().map(XiniDiagnostic::render).toList());
        assertAll(
                () -> assertThat(rendered).contains(MARKER),
                () -> assertThat(leaks(rendered)).isTrue(),
                () -> assertThat(leaks("x" + MARKER.substring(3, 7) + "y")).isTrue(),
                () -> assertThat(leaks("\u001B[1m" + MARKER.substring(0, 2) + "\u001B[0m" + MARKER.substring(2, 4)))
                        .isTrue());
    }

    @Test
    @DisplayName("positive control: the same fixtures without secret show the marker in the human formats")
    void unmaskedFixturesShowTheMarker(@TempDir @NotNull final Path directory) throws IOException {
        final Map<String, String> fixtures = new LinkedHashMap<>();
        fixtures.put("key.xini", "#xini 1\ns: int = " + MARKER + "\n");
        fixtures.put("section.xini", "#xini 1\n[db]\npassword: int = " + MARKER + "\n");
        fixtures.put("base.xini", "#xini 1\n[db]\npassword: int = 1\n");
        fixtures.put("include.xini", "#xini 1\n#include 'base.xini'\n[db]\npassword: int = " + MARKER + "\n");
        fixtures.put("escape.xini", "#xini 1\nk = \"" + MARKER + "\\q\"\n");
        fixtures.put("astral.xini", "#xini 1\ns: int = \uD83D\uDE00" + MARKER + "\uD83D\uDE00\n");
        fixtures.put("script.xini", "#xini 1\n#scripts allow\nk = ${ \"" + MARKER + "\" + 1 }\n");
        fixtures.put("typed.xini", "#xini 1\n#scripts allow\nk: int = ${ \"" + MARKER + "\" }\n");
        for (final Map.Entry<String, String> fixture : fixtures.entrySet()) {
            Files.writeString(directory.resolve(fixture.getKey()), fixture.getValue());
        }
        final List<String> human = List.of("[]", "[--color, always]", "[--diagnostics-output, FILE]");
        for (final String name : fixtures.keySet()) {
            if (name.equals("base.xini")) {
                continue;
            }
            final List<String> showing = new ArrayList<>();
            for (final List<String> form : FORMS) {
                final Path report = directory.resolve("report.txt");
                Files.deleteIfExists(report);
                final List<String> args = new ArrayList<>();
                args.add("check");
                form.forEach(option -> args.add(option.equals("FILE") ? report.toString() : option));
                args.add(name);
                final CliRun run = CliRun.run(directory, args.toArray(String[]::new));
                final String written = Files.exists(report) ? Files.readString(report) : "";
                if (leaks(run.out() + "\n" + run.err() + "\n" + written)) {
                    showing.add(form.toString());
                }
            }
            assertThat(showing).as(name).containsAll(human);
        }
    }

    @Test
    @DisplayName("a successful secret load prints its masked source line in the human format")
    void maskedLineIsPrinted(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("masked.xini"), "secret password = \"" + MARKER + "\"\n");
        Files.writeString(directory.resolve("control.xini"), "password = \"" + MARKER + "\"\n");
        final CliRun masked = CliRun.run(directory, "check", "masked.xini");
        final CliRun control = CliRun.run(directory, "check", "control.xini");
        assertAll(
                () -> assertThat(masked.status()).isZero(),
                () -> assertThat(masked.err()).contains("XINI0005").contains("secret password = ***")
                        .doesNotContain("= ****"),
                () -> assertThat(leaks(masked.err())).isFalse(),
                () -> assertThat(control.err()).contains("XINI0005").contains("password = \"" + MARKER + "\""),
                () -> assertThat(leaks(control.err())).isTrue());
    }

    /**
     * Fails when the text contains any four-character window of the marker after colour sequences are removed.
     *
     * @param what description of the run
     * @param text everything the run wrote
     */
    private static void assertSecretAbsent(@NotNull final String what, @NotNull final String text) {
        if (leaks(text)) {
            fail(what + " shows the secret value:\n" + text);
        }
    }

    /**
     * Tells whether the text contains any four-character window of the marker after colour sequences are removed.
     *
     * @param text text to search
     * @return {@code true} when a window occurs
     */
    private static boolean leaks(@NotNull final String text) {
        final String plain = SGR.matcher(text).replaceAll("");
        for (int start = 0; start + 4 <= MARKER.length(); start++) {
            if (plain.contains(MARKER.substring(start, start + 4))) {
                return true;
            }
        }
        return false;
    }
}
