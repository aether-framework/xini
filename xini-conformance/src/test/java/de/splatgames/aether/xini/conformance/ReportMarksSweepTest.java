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
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.load.XiniLoadResult;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.api.Timeout;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Loads every script of the corpus with its code broken over lines and measures what the reports mark.
 *
 * <p>Every blank between two tokens of a script becomes a line break, so that each expression with more than one token
 * goes over several lines. No report may mark more than one line then.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class ReportMarksSweepTest {

    /**
     * Codes whose mark may go over lines, with the reason.
     */
    private static final Map<String, String> EXCEPTIONS = Map.of(
            "XINI0040", "what is missing stands before the line break, which the mark covers");

    /**
     * Blanks without a line break.
     */
    private static final Pattern BLANKS = Pattern.compile("[ \t]+");

    /**
     * The codes of the parser for scripts. Where a text in triple quotes may not stand, it marks all of it.
     */
    private static final Pattern SYNTAX = Pattern.compile("XINI21\\d\\d");

    /**
     * What is broken over lines in a script.
     *
     * @author Erik Pförtner
     * @since 0.2.0
     */
    enum Breaks {
        /**
         * The blanks between two tokens.
         */
        BLANKS,
        /**
         * A block comment in each of those gaps, with the lines ending inside the comment.
         */
        COMMENTS,
        /**
         * Each quoted text, which is written as a text in triple quotes.
         */
        TEXTS
    }

    /**
     * Measures the reports of every broken input.
     *
     * @param breaks how the lines of the scripts are broken
     * @param minimum fewest inputs that have to be broken this way
     */
    @ParameterizedTest
    @Timeout(value = 240, unit = TimeUnit.SECONDS)
    @DisplayName("no report marks more than one line of a script that is broken over lines")
    @CsvSource({"BLANKS, 500", "COMMENTS, 500", "TEXTS, 100"})
    void noMarkOverLines(@NotNull final Breaks breaks, final int minimum) {
        final Set<String> over = new TreeSet<>();
        int broken = 0;
        int reports = 0;
        for (final CorpusInputs.Input input : CorpusInputs.every(ConformanceLayout.resolved())) {
            if (!input.text()) {
                continue;
            }
            final XiniMemoryFiles files = XiniMemoryFiles.create();
            boolean changed = false;
            for (final Map.Entry<String, byte[]> file : input.files().entrySet()) {
                final String text = new String(file.getValue(), StandardCharsets.UTF_8);
                final String lines = text.startsWith("#xini") ? broken(text, breaks) : text;
                if (lines.equals(text)) {
                    files.putBytes(file.getKey(), file.getValue());
                } else {
                    files.put(file.getKey(), lines);
                    changed = true;
                }
            }
            if (!changed) {
                continue;
            }
            broken++;
            XiniLoader.Builder loader = Xini.loader().profile(input.profile()).scripts(ScriptMode.ALLOW);
            if (input.level() != null) {
                loader = loader.level(input.level());
            }
            for (final XiniDiagnostic report : loader.build()
                    .tryLoad(XiniSource.memory(files, input.rootName())).diagnostics()) {
                reports++;
                if (report.endLine() > report.line() && !EXCEPTIONS.containsKey(report.code())
                        && !(breaks == Breaks.TEXTS && SYNTAX.matcher(report.code()).matches())) {
                    over.add(report.code() + " " + report.line() + ":" + report.column() + "-" + report.endLine()
                            + ":" + report.endColumn() + " " + input.label());
                }
            }
        }
        assertThat(over.stream().limit(40)).as("%s marks over several lines", over.size()).isEmpty();
        assertThat(broken).isGreaterThanOrEqualTo(minimum);
        assertThat(reports).isGreaterThanOrEqualTo(minimum);
    }

    /**
     * Reads where single errors of scripts over several lines point.
     *
     * @param text the lines of the file behind its header
     * @param marked the line and column where the mark of the error begins and ends
     */
    @ParameterizedTest(name = "{0}")
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("an error marks one line, and keeps its start where a secret is written")
    @CsvSource(delimiter = '@', value = {
            "n: int = 5\\ncheck small = self.n /* a\\n b */ < 3@ 5:7-5:8",
            "n: int = 0\\ncheck z = (1\\n / self.n) > 0@ 5:2-5:3",
            "n: int = 0\\na: int = ${ 1\\n / self.n }@ 5:2-5:3",
            "n: int = 0\\na: int = ${ let xs = [1];\\n xs\\n [self.n + 5] }@ 5:2-5:4",
            "secret s: string = \"x\"\\nn: int = 0\\ncheck z = (1\\n / self.n) > 0@ 5:11-5:11",
            "a: int = ${ \"\"\"\\n x\\n \"\"\" }@ 3:13-3:16",
            "a: int = ${ let y: int = \"\"\"\\n x\\n \"\"\";\\n y }@ 3:26-3:29",
            "a: int = ${ max(1, \"\"\"\\n x\\n \"\"\") }@ 3:20-3:23",
            "script { const C: int = (1\\r / 0); }@ 3:16-3:17",
            "n: int = 0\\ncheck z = /* a\\n */ self.n > 1@ 5:5-5:15",
            "n: int = 0\\ncheck z = /* a\\n */ (self.n\\n > 1)@ 5:5-5:6",
    })
    void marked(@NotNull final String text, @NotNull final String marked) {
        final XiniLoadResult result = Xini.loader().scripts(ScriptMode.ALLOW).build()
                .tryLoad(XiniSource.text("a.xini", "#xini 1\n#scripts allow\n" + text.translateEscapes() + "\n"));
        final List<XiniDiagnostic> reports = new ArrayList<>(result.diagnostics());
        if (!result.hasErrors()) {
            try {
                result.config().getInt("a");
            } catch (final XiniScriptFailedException failure) {
                reports.addAll(failure.diagnostics());
            }
        }
        assertThat(reports).extracting(report -> report.line() + ":" + report.column() + "-" + report.endLine()
                + ":" + report.endColumn()).containsExactly(marked);
    }

    /**
     * Turns the blanks between the tokens of every script body into line breaks.
     *
     * @param text a file
     * @return the file with its scripts over several lines
     */
    @NotNull
    static String overLines(@NotNull final String text) {
        return broken(text, Breaks.BLANKS);
    }

    /**
     * Breaks the scripts of a file over lines.
     *
     * @param text a file
     * @param breaks what gets the line breaks
     * @return the changed file
     */
    @NotNull
    private static String broken(@NotNull final String text, @NotNull final Breaks breaks) {
        final NavigableMap<Integer, Map.Entry<Integer, String>> edits = new TreeMap<>();
        for (final SyntaxNode node : XiniSyntax.parse(XiniParseOptions.defaults(), text).tree().root().descendants()) {
            if (XiniKind.of(node.kind()) != XiniKind.SCRIPT_BODY) {
                continue;
            }
            final SyntaxToken last = node.lastToken();
            SyntaxToken token = node.firstToken();
            while (token != null && last != null) {
                final int end = token.span().end();
                if (token.equals(last)) {
                    break;
                }
                final String written = text.substring(token.span().start(), end);
                if (breaks == Breaks.TEXTS && written.length() > 1 && written.startsWith("\"")
                        && written.endsWith("\"") && !written.startsWith("\"\"\"")) {
                    edits.put(token.span().start(), Map.entry(end,
                            "\"\"\"\n" + written.substring(1, written.length() - 1) + "\n\"\"\""));
                }
                final SyntaxToken next = token.nextToken();
                if (next != null && breaks != Breaks.TEXTS) {
                    final int to = next.span().start();
                    if (end < to && BLANKS.matcher(text.substring(end, to)).matches()) {
                        edits.put(end, Map.entry(to, breaks == Breaks.BLANKS ? "\n" : " /*\n*/ "));
                    }
                }
                token = next;
            }
        }
        final StringBuilder result = new StringBuilder(text);
        for (final Map.Entry<Integer, Map.Entry<Integer, String>> edit : edits.descendingMap().entrySet()) {
            result.replace(edit.getKey(), edit.getValue().getKey(), edit.getValue().getValue());
        }
        return result.toString();
    }
}
