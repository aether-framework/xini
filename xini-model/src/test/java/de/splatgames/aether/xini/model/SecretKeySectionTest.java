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

package de.splatgames.aether.xini.model;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests the warning for a secret key whose path is also a section with keys that are not secret.
 *
 * <p>Each expected finding is written as {@code file:line -> file:line}, the primary site before the secret key.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class SecretKeySectionTest {

    @ParameterizedTest
    @DisplayName("one file warns at the section line, or at the key line when there is no section line")
    @CsvSource(delimiter = '|', value = {
            "secret db = {z = 1};[db];k = 1                         | 3 -> 2",
            "secret db = 1;[db];k = 1                               | 3 -> 2",
            "secret db = 1;[db];k = 1;j = 2                         | 3 -> 2",
            "secret a.b = 1;[a.b];k = 1                             | 3 -> 2",
            "secret a.b = 1;[a.b.c];k = 1                           | 3 -> 2",
            "secret a.b = 1;[a.b];k = 1;[a.b.c];k = 1               | 3 -> 2",
            "secret a.b = 1;a.b.k = 1                               | 3 -> 2",
            "a.b.k = 1;secret a.b = 1                               | 2 -> 3",
            "[a.b];k = 1;[a];secret b = 1                           | 2 -> 5",
            "[a];secret b = 1;b.k = 1                               | 4 -> 3",
            "secret a.b = 1;a.b.k = 1;[a.b.c];k = 1                 | 4 -> 2",
            "secret db = 1;[db];secret j = 1;k = 1                  | 3 -> 2",
            "secret db = 1;[db.x];[db];k = 1                        | 4 -> 2",
            "local secret db = 1;[db];k = 1                         | 3 -> 2",
            "secret db = 1;[db];local k = 1                         | 3 -> 2"
    })
    void oneFile(@NotNull final String lines, @NotNull final String expected) {
        assertThat(findings(single("#xini 1\n", lines))).containsExactly(expected);
    }

    @ParameterizedTest
    @DisplayName("nothing is reported when no key below the secret key is open")
    @ValueSource(strings = {
            "secret [db];k = 1",
            "secret db = 1;secret [db];k = 1",
            "secret db = 1;[db];secret k = 1",
            "secret db = 1;[db]",
            "secret a.b = 1;secret [a];x = 1;[a.b];k = 1",
            "secret db = 1;[dbx];k = 1",
            "secret a.b = 1;[a];k = 1",
            "db = 1;[db];k = 1",
            "read-only db = 1;[db];k = 1",
            "secret db = 1;#if false;[db];k = 1;#endif"
    })
    void nothingOpen(@NotNull final String lines) {
        assertThat(findings(single("#xini 1\n", lines))).isEmpty();
    }

    @Test
    @DisplayName("two secret keys above each other give one warning each only for keys of their own")
    void nearestSecretKeyIsNamed() {
        assertAll(
                () -> assertThat(findings(single("#xini 1\n", "secret a = 1;secret a.b = 1;[a.b];k = 1")))
                        .containsExactly("4 -> 3"),
                () -> assertThat(findings(single("#xini 1\n", "secret a = 1;secret b = 1;[a];k = 1;[b];k = 1")))
                        .containsExactly("4 -> 2", "6 -> 3"));
    }

    @Test
    @DisplayName("the warning applies to every version of the language")
    void everyVersion() {
        assertAll(
                () -> assertThat(findings(single("#xini 1.0\n", "secret db = 1;[db];k = 1")))
                        .containsExactly("3 -> 2"),
                () -> assertThat(findings(single("#xini 1.1\n", "secret db = 1;[db];k = 1")))
                        .containsExactly("3 -> 2"));
    }

    @Test
    @DisplayName("a list of units counts as a key, as the secret key and as the open key")
    void unitLists() {
        final String unit = "#xini 1\nunit Ticks: long { t = 1 }\n";
        assertAll(
                () -> assertThat(findings(single(unit, "secret db = 1;db.k : List<Ticks> = [7t]")))
                        .containsExactly("4 -> 3"),
                () -> assertThat(findings(single(unit, "secret db : List<Ticks> = [7t, 2t];db.k = 8")))
                        .containsExactly("4 -> 3"),
                () -> assertThat(findings(single(unit, "secret db = 1;db.k : List<Ticks> = [7t];db.a = 1")))
                        .containsExactly("4 -> 3"));
    }

    @Test
    @DisplayName("key and section in different files are compared in either order")
    void acrossFiles() {
        final String key = "secret db = {z = 1}\n";
        final String section = "[db]\nk = 1\n";
        assertAll(
                () -> assertThat(findings(files("#xini 1\n#include 'base.xini'\n" + section, "base.xini",
                        "#xini 1\n" + key))).containsExactly("input.xini:3 -> base.xini:2"),
                () -> assertThat(findings(files("#xini 1\n#include 'base.xini'\n" + key, "base.xini",
                        "#xini 1\n" + section))).containsExactly("base.xini:2 -> input.xini:3"));
    }

    @Test
    @DisplayName("protection that another file gives to the section or its keys counts")
    void protectionOfAnotherFile() {
        assertAll(
                () -> assertThat(findings(files("#xini 1\n#include 'base.xini'\nsecret db = 1\n[db]\nk = 1\n",
                        "base.xini", "#xini 1\nsecret [db]\nj = 1\n"))).isEmpty(),
                () -> assertThat(findings(files("#xini 1\n#include 'base.xini'\nsecret db = 1\n[db]\nk = 1\n",
                        "base.xini", "#xini 1\n[db]\nsecret k = 1\n"))).isEmpty());
    }

    @Test
    @DisplayName("a local key is compared inside its own file only")
    void localKeysStayInTheirFile() {
        assertAll(
                () -> assertThat(findings(files("#xini 1\n#include 'base.xini'\n[db]\nk = 1\n", "base.xini",
                        "#xini 1\nlocal secret db = 1\n"))).isEmpty(),
                () -> assertThat(findings(files("#xini 1\n#include 'base.xini'\n[db]\nlocal k = 1\n", "base.xini",
                        "#xini 1\nsecret db = 1\n"))).isEmpty());
    }

    @Test
    @DisplayName("an INI section below a secret key is reported at the key, never in the INI file")
    void iniSectionIsReportedAtTheKey() {
        final ModelLoads.Load load = files("#xini 1\n#include 'plain.ini'\nsecret db = 1\n", "plain.ini",
                "[db]\nk = MARKERq7\n");
        assertThat(findings(load)).containsExactly("input.xini:3 -> plain.ini:1");
    }

    @Test
    @DisplayName("a plain INI file reports nothing")
    void plainIni() {
        final ModelLoads.Load load = ModelLoads.files(Map.of("input.ini", "secret db = 1\n[db]\nk = 1\n"),
                "input.ini", options -> options);
        assertThat(findings(load)).isEmpty();
    }

    @Test
    @DisplayName("the texts name paths and the fix but no value")
    void textsHoldNoValue() {
        final Diagnostic diagnostic = reports(single("#xini 1\n",
                "secret a.\"b c\" = {z = \"MARKERq6\"};[a.\"b c\"];k = \"MARKERq7\"")).getFirst();
        assertAll(
                () -> assertThat(diagnostic.message().toPlainString())
                        .isEqualTo("the key `a.\"b c\"` is secret, but not every key below it"),
                () -> assertThat(diagnostic.labels()).extracting(label -> label.message() == null ? null
                        : label.message().toPlainString()).containsExactly(null, "only this key is secret"),
                () -> assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("write `secret [a.\"b c\"]` to make every key below it secret"),
                () -> assertThat(diagnostic.suggestions()).isEmpty());
    }

    /**
     * Loads one document whose lines are separated by semicolons.
     *
     * @param header first line with its line feed
     * @param lines body lines
     * @return the load fixture
     */
    @NotNull
    private static ModelLoads.Load single(@NotNull final String header, @NotNull final String lines) {
        return ModelLoads.files(Map.of("input.xini", header + lines.replace(';', '\n') + '\n'), "input.xini",
                options -> options);
    }

    /**
     * Loads a root file beside one included file.
     *
     * @param root text of the root file
     * @param name name of the included file
     * @param text text of the included file
     * @return the load fixture
     */
    @NotNull
    private static ModelLoads.Load files(@NotNull final String root, @NotNull final String name,
                                         @NotNull final String text) {
        return ModelLoads.files(Map.of("input.xini", root, name, text), "input.xini", options -> options);
    }

    /**
     * Collects the warnings of one load.
     *
     * @param load load fixture
     * @return warnings in report order
     */
    @NotNull
    private static List<Diagnostic> reports(@NotNull final ModelLoads.Load load) {
        return load.evaluator().accumulated(XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS)
                .stream().filter(diagnostic -> diagnostic.code().id().equals("XINI1306")).toList();
    }

    /**
     * Describes the sites of every warning of one load.
     *
     * @param load load fixture
     * @return one description per warning, without file names when the load has one file
     */
    @NotNull
    private static List<String> findings(@NotNull final ModelLoads.Load load) {
        final XiniSourceGraph graph = load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key());
        final List<String> result = new ArrayList<>();
        for (final Diagnostic diagnostic : reports(load)) {
            assertThat(diagnostic.labels()).hasSize(2);
            result.add(site(graph, diagnostic.labels().get(0)) + " -> " + site(graph, diagnostic.labels().get(1)));
        }
        return result;
    }

    /**
     * Describes the line of one label.
     *
     * @param graph source graph of the load
     * @param label label with a span
     * @return the line, after the file name when the load has several files
     */
    @NotNull
    private static String site(@NotNull final XiniSourceGraph graph, @NotNull final Label label) {
        for (final XiniDocument document : graph.documents()) {
            if (document.unit().id().equals(label.span().unit())) {
                final long line = 1 + document.text().substring(0, label.span().start()).chars()
                        .filter(character -> character == '\n').count();
                return graph.documents().size() == 1 ? Long.toString(line)
                        : document.unit().name().replace("mem:/", "") + ':' + line;
            }
        }
        throw new AssertionError("label outside the load");
    }
}
