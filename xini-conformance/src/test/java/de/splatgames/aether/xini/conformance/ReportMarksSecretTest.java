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

import de.splatgames.aether.nodes.syntax.SyntaxNode;
import de.splatgames.aether.nodes.syntax.SyntaxToken;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.load.XiniLoader;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.kind.XiniKind;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Loads each script with a short and with a long secret literal and compares where the reports are.
 *
 * <p>A mark inside an expression lies behind the literals that stand before it, so where it starts would depend on how
 * long they are. A file that writes {@code secret} therefore has every report start where the whole expression does.
 * A line break follows each literal, so that nothing that a report is about by itself stands behind it on its line.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ReportMarksSecretTest {

    /**
     * Loads one script twice and compares the reports.
     *
     * @param script a script in which {@code @} stands for the content of a secret literal
     */
    @ParameterizedTest
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("the reports of a file with a secret do not depend on the length of a literal")
    @ValueSource(strings = {
            "[a]\nsecret p: int = ${ \"@\" +\n   \"x\" }\n",
            "[a]\nsecret p: int = ${ \"@\".trim(\n) }\n",
            "[a]\nsecret p: int = ${ \"@\"\n.nothing }\n",
            "[a]\nsecret p: int = ${ \"@\"\n.nothing(1) }\n",
            "[a]\nsecret p: int = ${ nothing(\"@\",\n1) }\n",
            "[a]\nsecret p: int = ${ if \"@\"\n.is_empty() { \"x\" }\n else { \"y\" } }\n",
            "[a]\nsecret p: int = ${ let a = \"@\";\n let b = 1; a == b\n }\n",
            "[a]\nsecret fn f() -> int { \"@\" ==\n   \"x\" }\n",
            "[a]\nsecret fn f() -> int { let a = \"@\"; }\n",
            "[a]\ncheck c { \"@\" +\n   1 }\nsecret p: string = \"q\"\n",
            "script {\n    fn f() -> int { \"@\" ==\n \"x\" }\n}\n[a]\nsecret p: int = ${ f() }\n",
            "script {\n    fn f() -> int { let a = \"@\"; }\n}\n[a]\nsecret p: int = ${ f() }\n",
            "script {\n    const C: int = \"@\" +\n 1;\n}\n[a]\nsecret p: int = ${ C }\n",
            "script {\n    const C: int = \"@\"\n.count() /\n 0;\n}\n[a]\nsecret p: int = ${ C }\n",
            "script {\n    fn f(s: string) -> int { match s { \"@\"\n | \"b\" =>\n 1, \"@\"\n | 2 => 2, _ => 3 } }\n}\n"
                    + "[a]\nsecret p: int = ${ f(\"q\") }\n",
            "[a]\nsecrte p: int = ${ \"@\" +\n   \"x\" }\n",
    })
    void sameReports(@NotNull final String script) {
        final String shortOne = script.replace("@", "hunter2");
        final String longOne = script.replace("@", "hunter2hunter2hunter2");
        final List<String> expected = reports(shortOne);
        assertThat(expected).isNotEmpty();
        assertThat(reports(longOne)).isEqualTo(expected);
    }

    /**
     * Breaks every script of the corpus over lines, marks its file as one with a secret and compares where the reports
     * start for short and for long string literals. The ends are not compared: a report about a literal itself ends
     * where that literal does.
     */
    @Test
    @Timeout(value = 240, unit = TimeUnit.SECONDS)
    @DisplayName("no start of a report in a file with a secret depends on the length of a string literal")
    void samePlacesOverTheCorpus() {
        final Set<String> differing = new TreeSet<>();
        int padded = 0;
        for (final CorpusInputs.Input input : CorpusInputs.every(ConformanceLayout.resolved())) {
            if (!input.text() || input.files().values().stream()
                    .noneMatch(bytes -> new String(bytes, StandardCharsets.UTF_8).startsWith("#xini"))) {
                continue;
            }
            final List<String> shortOnes = places(input, "");
            final List<String> longOnes = places(input, "zzzzzzzzzzzz");
            padded++;
            // a longer literal is another value, so a report may come or go; one that stays must not move
            if (codes(shortOnes).equals(codes(longOnes)) && !shortOnes.equals(longOnes)) {
                differing.add(input.label() + " " + shortOnes + " / " + longOnes);
            }
        }
        assertThat(differing.stream().limit(20)).as("%s inputs differ", differing.size()).isEmpty();
        assertThat(padded).isGreaterThanOrEqualTo(500);
    }

    /**
     * Returns the codes of reports.
     *
     * @param places reports as their code and place
     * @return the codes in their order
     */
    @NotNull
    private static List<String> codes(@NotNull final List<String> places) {
        return places.stream().map(place -> place.substring(0, place.indexOf(' '))).toList();
    }

    /**
     * Loads one input of the corpus with its scripts over several lines and a secret key at the end of its root.
     *
     * @param input the input
     * @param padding what every string literal of a script is made longer by
     * @return the codes and starts of the reports
     */
    @NotNull
    private static List<String> places(@NotNull final CorpusInputs.Input input, @NotNull final String padding) {
        final XiniMemoryFiles files = XiniMemoryFiles.create();
        for (final Map.Entry<String, byte[]> file : input.files().entrySet()) {
            final String text = new String(file.getValue(), StandardCharsets.UTF_8);
            if (!text.startsWith("#xini")) {
                files.putBytes(file.getKey(), file.getValue());
                continue;
            }
            final String lines = padded(ReportMarksSweepTest.overLines(text), padding);
            files.put(file.getKey(), file.getKey().equals(input.rootName())
                    ? lines + "\n[zz_secret]\nsecret zz_key: string = \"q\"\n" : lines);
        }
        XiniLoader.Builder loader = Xini.loader().profile(input.profile()).scripts(ScriptMode.ALLOW);
        if (input.level() != null) {
            loader = loader.level(input.level());
        }
        return loader.build().tryLoad(XiniSource.memory(files, input.rootName())).diagnostics().stream()
                .map(report -> report.code() + " " + report.line() + ":" + report.column())
                .toList();
    }

    /**
     * Makes every string literal of the scripts longer and breaks the line after it.
     *
     * @param text a file
     * @param padding the characters to add to each literal
     * @return the changed file
     */
    @NotNull
    private static String padded(@NotNull final String text, @NotNull final String padding) {
        final NavigableMap<Integer, Integer> ends = new TreeMap<>();
        for (final SyntaxNode node : XiniSyntax.parse(XiniParseOptions.defaults(), text).tree().root().descendants()) {
            if (XiniKind.of(node.kind()) != XiniKind.SCRIPT_BODY) {
                continue;
            }
            for (final SyntaxToken token : node.descendantTokens()) {
                final String written = token.text();
                if (written.length() >= 2 && written.startsWith("\"") && written.endsWith("\"")
                        && !written.startsWith("\"\"\"") && written.indexOf('\n') < 0) {
                    ends.put(token.span().end(), token.span().end() - 1);
                }
            }
        }
        final StringBuilder result = new StringBuilder(text);
        for (final Map.Entry<Integer, Integer> end : ends.descendingMap().entrySet()) {
            result.insert((int) end.getKey(), '\n');
            result.insert((int) end.getValue(), padding);
        }
        return result.toString();
    }

    /**
     * Loads a script and shows its reports.
     *
     * @param script the file without its header
     * @return the reports with their places and their rendered text
     */
    @NotNull
    private static List<String> reports(@NotNull final String script) {
        final XiniMemoryFiles files = XiniMemoryFiles.create();
        files.put("case.xini", "#xini 1\n#scripts allow\n" + script);
        return Xini.loader().scripts(ScriptMode.ALLOW).build()
                .tryLoad(XiniSource.memory(files, "case.xini"))
                .diagnostics().stream()
                .map(ReportMarksSecretTest::shown)
                .toList();
    }

    /**
     * Shows one report.
     *
     * @param report the report
     * @return its place and its rendered text
     */
    @NotNull
    private static String shown(@NotNull final XiniDiagnostic report) {
        return report.line() + ":" + report.column() + "-" + report.endLine() + ":" + report.endColumn() + " "
                + report.render();
    }
}
