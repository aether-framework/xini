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

import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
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
import org.junit.jupiter.params.provider.FieldSource;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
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
     * The signs that end or separate something in a script.
     */
    @NotNull
    private static final List<String> SIGNS = List.of(";", ",", "{", "}", ")", "]", "=>");

    /**
     * A secret key to add to a file.
     */
    @NotNull
    private static final String SECRET_KEY = "\n[zz_secret]\nsecret zz_key: string = \"q\"\n";

    /**
     * Scripts in which {@code @} stands for the content of a secret literal.
     */
    @NotNull
    private static final List<String> FORMS = List.of(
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
            "[a]\nsecret p: string = ${ let a = \"@\"\n a }\n",
            "[a]\nsecret p: string = ${ let a = \"@\"; a.len()\n a }\n",
            "[a]\nsecret p: string = ${ if \"@\" == \"x\"\n else { \"y\" } }\n",
            "[a]\nsecret p: string = ${ if \"@\" == \"x\"\n \"z\" } }\n",
            "[a]\nsecret p: string = ${ match \"x\" { \"@\"\n \"z\" } }\n",
            "[a]\nsecret p: string = ${ match \"x\" { \"x\" => \"@\"\n _ => \"y\" } }\n",
            "[a]\nsecret p: string = ${ max(\"@\"\n \"b\") }\n",
            "[a]\nsecret p: string = ${ [\"@\"\n \"b\"].len() }\n",
            "[a]\nsecret p: string = ${ let b = \"@\" ==\n ; b }\n",
            "[a]\nsecret p: string = \"@${ 1 +\n 2 }\"\n",
            "script {\n    const C: string = \"@\"\n const D: int = 1;\n}\n[a]\nsecret p: string = ${ C }\n",
            "script {\n    const C: string = \"@\" +\n ;\n}\n[a]\nsecret p: string = ${ C }\n",
            "script {\n    fn f() -> string { \"@\"\n}\n[a]\nsecret p: string = ${ f() }\n");

    /**
     * Loads one script twice and compares the reports.
     *
     * @param script a script in which {@code @} stands for the content of a secret literal
     */
    @ParameterizedTest
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("the reports of a file with a secret do not depend on the length of a literal")
    @FieldSource("FORMS")
    void sameReports(@NotNull final String script) {
        final String shortOne = script.replace("@", "hunter2");
        final String longOne = script.replace("@", "hunter2hunter2hunter2");
        final List<String> expected = reports(shortOne);
        assertThat(expected).isNotEmpty();
        assertThat(reports(longOne)).isEqualTo(expected);
    }

    /**
     * Parses one script twice, as a caller of the parser and as a caller of the model, and compares the places.
     *
     * @param script a script in which {@code @} stands for the content of a secret literal
     */
    @ParameterizedTest
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("the parser and a model document of a file with a secret place no report behind a literal")
    @FieldSource("FORMS")
    void sameRawPlaces(@NotNull final String script) {
        final String shortOne = "#xini 1\n#scripts allow\n" + script.replace("@", "hunter2");
        final String longOne = "#xini 1\n#scripts allow\n" + script.replace("@", "hunter2hunter2hunter2");

        assertThat(parsed(longOne)).isEqualTo(parsed(shortOne));
        assertThat(modelled(longOne)).isEqualTo(modelled(shortOne));
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("a forgotten sign is reported at the end of its line, and in a file with a secret where it is noticed")
    void placeOfAForgottenSign() {
        final String open = "#xini 1\n#scripts allow\n[a]\np: string = ${ let a = \"x\"\n a }\n";

        assertThat(parsed(open)).contains("XINI2100 4:26");
        assertThat(parsed(open.replace("p:", "secret p:"))).contains("XINI2100 5:2");
        // A model document does not read the structure of a script, so it reports nothing about a sign missing there.
        assertThat(modelled(open.replace("p:", "secret p:"))).isEmpty();
    }

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("a file that another one makes secret is reported where the gap is noticed")
    void secretDeclaredElsewhere() {
        final List<String> shortOnes = included("hunter2");

        assertThat(shortOnes).anyMatch(report -> report.startsWith("XINI2100 "));
        assertThat(included("hunter2hunter2hunter2")).isEqualTo(shortOnes);
    }

    /**
     * Loads a file that declares a secret and includes one that sets it and never writes the word.
     *
     * @param literal content of the secret literal
     * @return the reports of the load with their places
     */
    @NotNull
    private static List<String> included(@NotNull final String literal) {
        final XiniMemoryFiles files = XiniMemoryFiles.create();
        files.put("case.xini", "#xini 1\n#scripts allow\n#include \"b.xini\"\n[a]\nsecret p: string = \"q\"\n");
        files.put("b.xini", "#xini 1\n#scripts allow\n[a]\noverride p = ${ let a = \"" + literal + "\"\n a }\n");
        return Xini.loader().scripts(ScriptMode.ALLOW).build()
                .tryLoad(XiniSource.memory(files, "case.xini"))
                .diagnostics().stream()
                .map(report -> report.code() + " " + report.line() + ":" + report.column())
                .toList();
    }

    /**
     * Shows where the parser reports.
     *
     * @param text a whole file
     * @return code, line and column of each report
     */
    @NotNull
    private static List<String> parsed(@NotNull final String text) {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("case.xini", text));
        final XiniParseOptions options = XiniParseOptions.defaults().withScriptStructure(ScriptStructure.STRUCTURED);
        return placed(XiniLanguage.xini(options).parse(unit).diagnostics(), unit.text());
    }

    /**
     * Shows where a model document reports.
     *
     * @param text a whole file
     * @return code, line and column of each report
     */
    @NotNull
    private static List<String> modelled(@NotNull final String text) {
        final XiniDocument document = XiniDocument.parse("case.xini", text);
        return placed(document.diagnostics(), document.unit().text());
    }

    /**
     * Shows the places of diagnostics.
     *
     * @param diagnostics diagnostics of one text
     * @param text the text
     * @return code, line and column of each
     */
    @NotNull
    private static List<String> placed(@NotNull final DiagnosticList diagnostics, @NotNull final SourceText text) {
        final List<String> places = new ArrayList<>();
        for (final Diagnostic diagnostic : diagnostics) {
            final Span span = diagnostic.anchorSpan();
            assertThat(span).isNotNull();
            final String before = text.asString().substring(0, span.start());
            places.add(diagnostic.code() + " " + (before.chars().filter(c -> c == '\n').count() + 1) + ":"
                    + (before.length() - before.lastIndexOf('\n')));
        }
        return places;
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
            final List<String> shortOnes = overLines(input, "");
            final List<String> longOnes = overLines(input, "zzzzzzzzzzzz");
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
     * Takes a closing sign or a separator behind a string literal out of the corpus, marks the file as one with a
     * secret and compares where the reports start for a short and for a long literal.
     */
    @Test
    @Timeout(value = 240, unit = TimeUnit.SECONDS)
    @DisplayName("no start of a report depends on a literal in front of a sign that was forgotten")
    void samePlacesWithoutASign() {
        final Set<String> differing = new TreeSet<>();
        int cases = 0;
        for (final CorpusInputs.Input input : CorpusInputs.every(ConformanceLayout.resolved())) {
            final byte[] root = input.files().get(input.rootName());
            if (!input.text() || root == null) {
                continue;
            }
            final String text = new String(root, StandardCharsets.UTF_8);
            if (!text.startsWith("#xini")) {
                continue;
            }
            for (final SyntaxToken literal : literalsBeforeASign(text)) {
                final List<String> shortOnes = places(input, without(text, literal, ""));
                final List<String> longOnes = places(input, without(text, literal, "zzzzzzzzzzzz"));
                cases++;
                if (codes(shortOnes).equals(codes(longOnes)) && !shortOnes.equals(longOnes)) {
                    differing.add(input.label() + "@" + literal.span().start() + " " + shortOnes + " / " + longOnes);
                }
            }
        }
        assertThat(differing.stream().limit(20)).as("%s cases differ", differing.size()).isEmpty();
        assertThat(cases).isGreaterThanOrEqualTo(100);
    }

    /**
     * Finds the string literals of the scripts that a closing sign or a separator follows.
     *
     * @param text a file
     * @return at most four of them
     */
    @NotNull
    private static List<SyntaxToken> literalsBeforeASign(@NotNull final String text) {
        final List<SyntaxToken> result = new ArrayList<>();
        for (final SyntaxNode node : XiniSyntax.parse(XiniParseOptions.defaults(), text).tree().root().descendants()) {
            if (XiniKind.of(node.kind()) != XiniKind.SCRIPT_BODY) {
                continue;
            }
            for (final SyntaxToken token : node.descendantTokens()) {
                if (result.size() < 4 && isLiteral(token.text()) && SIGNS.stream()
                        .anyMatch(sign -> text.startsWith(sign, signAt(text, token.span().end())))) {
                    result.add(token);
                }
            }
        }
        return result;
    }

    /**
     * Returns where the first character behind a place stands that is no blank.
     *
     * @param text the text
     * @param from the place
     * @return the offset
     */
    private static int signAt(@NotNull final String text, final int from) {
        int at = from;
        while (at < text.length() && Character.isWhitespace(text.charAt(at))) {
            at++;
        }
        return at;
    }

    /**
     * Breaks the line where the sign behind a literal stands, and makes the literal longer.
     *
     * @param text a file
     * @param literal a literal that a sign follows
     * @param padding the characters to add to the literal
     * @return the changed file
     */
    @NotNull
    private static String without(@NotNull final String text, @NotNull final SyntaxToken literal,
                                  @NotNull final String padding) {
        final int end = literal.span().end();
        final int at = signAt(text, end);
        final int length = SIGNS.stream().filter(sign -> text.startsWith(sign, at)).findFirst().orElseThrow()
                .length();
        return text.substring(0, end - 1) + padding + text.substring(end - 1, at) + "\n" + text.substring(at + length);
    }

    /**
     * Returns whether a token is a string literal on one line.
     *
     * @param written the token
     * @return whether it is
     */
    private static boolean isLiteral(@NotNull final String written) {
        return written.length() >= 2 && written.startsWith("\"") && written.endsWith("\"")
                && !written.startsWith("\"\"\"") && written.indexOf('\n') < 0;
    }

    /**
     * Loads one input of the corpus with another root file and a secret key at the end of it.
     *
     * @param input the input
     * @param root the text of the root file
     * @return the codes and starts of the reports
     */
    @NotNull
    private static List<String> places(@NotNull final CorpusInputs.Input input, @NotNull final String root) {
        final XiniMemoryFiles files = XiniMemoryFiles.create();
        for (final Map.Entry<String, byte[]> file : input.files().entrySet()) {
            if (file.getKey().equals(input.rootName())) {
                files.put(file.getKey(), root + SECRET_KEY);
            } else {
                files.putBytes(file.getKey(), file.getValue());
            }
        }
        return places(input, files);
    }

    /**
     * Loads one input of the corpus from its files.
     *
     * @param input the input
     * @param files the files
     * @return the codes and starts of the reports
     */
    @NotNull
    private static List<String> places(@NotNull final CorpusInputs.Input input,
                                       @NotNull final XiniMemoryFiles files) {
        XiniLoader.Builder loader = Xini.loader().profile(input.profile()).scripts(ScriptMode.ALLOW);
        if (input.level() != null) {
            loader = loader.level(input.level());
        }
        return loader.build().tryLoad(XiniSource.memory(files, input.rootName())).diagnostics().stream()
                .map(report -> report.code() + " " + report.line() + ":" + report.column())
                .toList();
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
    private static List<String> overLines(@NotNull final CorpusInputs.Input input, @NotNull final String padding) {
        final XiniMemoryFiles files = XiniMemoryFiles.create();
        for (final Map.Entry<String, byte[]> file : input.files().entrySet()) {
            final String text = new String(file.getValue(), StandardCharsets.UTF_8);
            if (!text.startsWith("#xini")) {
                files.putBytes(file.getKey(), file.getValue());
                continue;
            }
            final String lines = padded(ReportMarksSweepTest.overLines(text), padding);
            files.put(file.getKey(), file.getKey().equals(input.rootName()) ? lines + SECRET_KEY : lines);
        }
        return places(input, files);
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
