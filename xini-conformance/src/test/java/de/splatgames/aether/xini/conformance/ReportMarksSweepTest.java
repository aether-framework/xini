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
     * Fewest inputs that have to be broken over lines, so that a moved corpus cannot pass.
     */
    private static final int MINIMUM_BROKEN = 500;

    /**
     * Fewest reports that the broken inputs have to give.
     */
    private static final int MINIMUM_REPORTS = 500;

    /**
     * Measures the reports of every broken input.
     */
    @Test
    @Timeout(value = 240, unit = TimeUnit.SECONDS)
    @DisplayName("no report marks more than one line of a script that is broken over lines")
    void noMarkOverLines() {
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
                final String lines = text.startsWith("#xini") ? overLines(text) : text;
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
                if (report.endLine() > report.line() && !EXCEPTIONS.containsKey(report.code())) {
                    over.add(report.code() + " " + report.line() + ":" + report.column() + "-" + report.endLine()
                            + ":" + report.endColumn() + " " + input.label());
                }
            }
        }
        assertThat(over.stream().limit(40)).as("%s marks over several lines", over.size()).isEmpty();
        assertThat(broken).isGreaterThanOrEqualTo(MINIMUM_BROKEN);
        assertThat(reports).isGreaterThanOrEqualTo(MINIMUM_REPORTS);
    }

    /**
     * Turns the blanks between the tokens of every script body into line breaks.
     *
     * @param text a file
     * @return the file with its scripts over several lines
     */
    @NotNull
    private static String overLines(@NotNull final String text) {
        final NavigableMap<Integer, Integer> gaps = new TreeMap<>();
        for (final SyntaxNode node : XiniSyntax.parse(XiniParseOptions.defaults(), text).tree().root().descendants()) {
            if (XiniKind.of(node.kind()) != XiniKind.SCRIPT_BODY) {
                continue;
            }
            final SyntaxToken last = node.lastToken();
            SyntaxToken token = node.firstToken();
            while (token != null && last != null && !token.equals(last)) {
                final SyntaxToken next = token.nextToken();
                if (next != null) {
                    final int from = token.span().end();
                    final int to = next.span().start();
                    if (from < to && BLANKS.matcher(text.substring(from, to)).matches()) {
                        gaps.put(from, to);
                    }
                }
                token = next;
            }
        }
        final StringBuilder result = new StringBuilder(text);
        for (final Map.Entry<Integer, Integer> gap : gaps.descendingMap().entrySet()) {
            result.replace(gap.getKey(), gap.getValue(), "\n");
        }
        return result.toString();
    }
}
