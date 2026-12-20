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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.fail;

/**
 * Verifies that {@code xini export} never shows a secret value: not in a diagnostic of any format and not in an output
 * file, whatever the secret policy.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExportSecretTest {

    /**
     * A value that occurs nowhere else; any four consecutive characters of it count as a leak.
     */
    private static final String MARKER = "QZJWVKQZJW";

    /**
     * Select Graphic Rendition sequences, removed before the search so that colour cannot split the marker.
     */
    private static final Pattern SGR = Pattern.compile("\u001B\\[[0-9;]*m");

    /**
     * Diagnostic forms of a run; {@code FILE} stands for a report file in the test directory.
     */
    private static final List<List<String>> FORMS = List.of(
            List.of(),
            List.of("--color", "always"),
            List.of("--diagnostic-format", "short"),
            List.of("--diagnostic-format", "raw"),
            List.of("--diagnostic-format", "json"),
            List.of("--diagnostic-format", "sarif"),
            List.of("--diagnostics-output", "FILE"),
            List.of("--print-plan"),
            List.of("--timings"));

    /**
     * Export policies of a run.
     */
    private static final List<List<String>> POLICIES = List.of(
            List.of("--format", "json"),
            List.of("--format", "xini"),
            List.of("--format", "json", "--secrets", "omit"),
            List.of("--format", "xini", "--secrets", "redact"),
            List.of("--format", "json", "--omit-computed"));

    @Test
    @DisplayName("no diagnostic form and no secret policy shows a secret value, in reports or output files")
    void noFormShowsASecret(@TempDir @NotNull final Path directory) throws IOException {
        final Map<String, String> fixtures = new LinkedHashMap<>();
        fixtures.put("key.xini", "#xini 1\nsecret s = \"" + MARKER + "\"\nk = 1\n");
        fixtures.put("typed.xini", "#xini 1\nsecret s: int = " + MARKER + "\n");
        fixtures.put("section.xini", "#xini 1\nsecret [db]\npassword = \"" + MARKER + "\"\n");
        fixtures.put("failed.xini", "#xini 1\nsecret s = \"" + MARKER + "\"\n[broken\n");
        fixtures.put("script.xini", "#xini 1\n#scripts allow\nsecret k = ${ \"" + MARKER + "\" + 1 }\n");
        fixtures.put("doc.xini", "#xini 1.1\n//! file " + MARKER + "\n/// pw " + MARKER
                + "\nsecret s = \"" + MARKER + "\"\nk = 1\n");
        fixtures.put("plain.ini", "[s]\nk = v\n");
        for (final Map.Entry<String, String> fixture : fixtures.entrySet()) {
            Files.writeString(directory.resolve(fixture.getKey()), fixture.getValue());
        }
        int runs = 0;
        for (final String name : fixtures.keySet()) {
            for (final List<String> policy : POLICIES) {
                for (final List<String> form : FORMS) {
                    final Path report = directory.resolve("report.txt");
                    Files.deleteIfExists(report);
                    final Path out = directory.resolve("out");
                    final List<String> args = new ArrayList<>(List.of("export"));
                    args.addAll(policy);
                    form.forEach(option -> args.add(option.equals("FILE") ? report.toString() : option));
                    args.addAll(List.of("-o", out.toString(), name));
                    final CliRun run = CliRun.run(directory, args.toArray(String[]::new));
                    final String written = Files.exists(report) ? Files.readString(report) : "";
                    assertSecretAbsent(name + " " + policy + " " + form,
                            run.out() + "\n" + run.err() + "\n" + written + "\n" + outputs(out));
                    runs++;
                }
            }
        }
        assertThat(runs).isEqualTo(fixtures.size() * POLICIES.size() * FORMS.size());
    }

    @Test
    @DisplayName("redact writes the mask, omit drops the key, and the plain key beside it keeps its value")
    void redactAndOmit(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), "#xini 1\nsecret s = \"" + MARKER + "\"\nk = \"plain\"\n");
        final CliRun redacted = CliRun.run(directory, "export", "--format", "json", "-o", "r", "a.xini");
        final CliRun omitted = CliRun.run(directory, "export", "--format", "json", "--secrets", "omit", "-o", "o",
                "a.xini");
        assertAll(
                () -> assertThat(redacted.status()).isZero(),
                () -> assertThat(Files.readString(directory.resolve("r/a.json")))
                        .isEqualTo("{\n  \"s\": \"***\",\n  \"k\": \"plain\"\n}\n"),
                () -> assertThat(omitted.status()).isZero(),
                () -> assertThat(Files.readString(directory.resolve("o/a.json")))
                        .isEqualTo("{\n  \"k\": \"plain\"\n}\n"));
    }

    @Test
    @DisplayName("--secrets reveal is not a policy of the command line: usage error, nothing written")
    void revealIsRefused(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), "#xini 1\nsecret s = \"" + MARKER + "\"\n");
        final CliRun run = CliRun.run(directory, "export", "--format", "json", "--secrets", "reveal", "-o", "out",
                "a.xini");
        assertAll(
                () -> assertThat(run.status()).isEqualTo(2),
                () -> assertThat(leaks(run.out() + run.err())).isFalse(),
                () -> assertThat(directory.resolve("out")).doesNotExist());
    }

    @Test
    @DisplayName("positive control: the same value without secret reaches the output file")
    void plainValueIsExported(@TempDir @NotNull final Path directory) throws IOException {
        Files.writeString(directory.resolve("a.xini"), "#xini 1\ns = \"" + MARKER + "\"\n");
        final CliRun run = CliRun.run(directory, "export", "--format", "xini", "-o", "out", "a.xini");
        assertAll(
                () -> assertThat(run.status()).isZero(),
                () -> assertThat(leaks(outputs(directory.resolve("out")))).isTrue());
    }

    /**
     * Reads every file below an output directory.
     *
     * @param out the output directory, which need not exist
     * @return the concatenated contents
     * @throws IOException if a file cannot be read
     */
    @NotNull
    private static String outputs(@NotNull final Path out) throws IOException {
        if (!Files.exists(out)) {
            return "";
        }
        final StringBuilder text = new StringBuilder();
        final List<Path> paths;
        try (Stream<Path> walk = Files.walk(out)) {
            paths = walk.toList();
        }
        for (final Path path : paths) {
            if (Files.isRegularFile(path)) {
                text.append(new String(Files.readAllBytes(path), StandardCharsets.UTF_8)).append('\n');
            }
        }
        return text.toString();
    }

    /**
     * Fails when a text shows part of the marker.
     *
     * @param what the run, named in the failure
     * @param text everything the run showed
     */
    private static void assertSecretAbsent(@NotNull final String what, @NotNull final String text) {
        if (leaks(text)) {
            fail(what + " shows part of the secret value");
        }
    }

    /**
     * Tells whether a text holds four consecutive characters of the marker once colour is removed.
     *
     * @param text the text to search
     * @return {@code true} when part of the marker occurs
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
