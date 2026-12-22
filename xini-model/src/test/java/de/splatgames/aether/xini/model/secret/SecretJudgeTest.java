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

package de.splatgames.aether.xini.model.secret;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.xini.syntax.diagnostic.XiniModifierSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies what a view may show of the diagnostics of a load that may contain a secret.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class SecretJudgeTest {

    @Test
    @DisplayName("a load without a diagnostic is not shortened")
    void noDiagnosticShortensNothing() {
        for (final String text : List.of("", "#xini 1\n# secret key = \"\"\"\na = 1\n")) {
            final CheckedLoad load = CheckedLoad.of(text);
            final SecretJudge judge = load.judge(DiagnosticList.empty(), () -> {
                throw new AssertionError("a load without a diagnostic is not searched");
            });
            assertThat(judge.shortens()).isFalse();
            assertThat(judge.note()).isNull();
        }
    }

    @Test
    @DisplayName("without a hit a diagnostic stays as it is")
    void noHitKeepsTheDiagnostic() {
        final CheckedLoad load = CheckedLoad.of("#xini 1\nk = \"open\n");
        final SecretJudge judge = load.judge();
        final Diagnostic diagnostic = load.diagnostics().all().getFirst();
        assertThat(judge.shortens()).isFalse();
        assertThat(judge.project(diagnostic, diagnostic.code()))
                .isEqualTo(new SecretJudge.Shown(diagnostic, true, null));
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @DisplayName("the column stays behind known text and moves to the start of the line behind a value")
    @CsvSource(delimiter = '|', value = {
            "secret raed-only x = \"Hunter2\"  | 7",
            "secret k = \"Hunter2\" junk        | 0",
            "secret Hunter2 raed-only x = 1    | 7",
            "secret k                          | 7"})
    void columnTellsNothing(@NotNull final String line, final int column) {
        final CheckedLoad load = CheckedLoad.of("#xini 1\n" + line + "\n");
        final SecretJudge judge = load.judge();
        assertThat(judge.shortens()).isTrue();
        final List<Integer> columns = new ArrayList<>();
        for (final Diagnostic diagnostic : load.diagnostics()) {
            final SecretJudge.Shown shown = judge.project(diagnostic, diagnostic.code());
            assertThat(shown.kept()).isFalse();
            for (final Label label : shown.diagnostic().labels()) {
                assertThat(label.span().isEmpty()).isTrue();
                columns.add(label.span().start() - "#xini 1\n".length());
            }
        }
        assertThat(columns).isNotEmpty().contains(column).allMatch(found -> found <= column);
    }

    @ParameterizedTest(name = "[{index}]")
    @DisplayName("an unfinished secret has summaries and no exception")
    @ValueSource(strings = {"secret k", "secret k\n", "secret k = \"\"\n= 1\n", "secret", "secret k = \"",
            "secret k = \"\"\"", "\t secret k"})
    void unfinishedSecretIsSummarised(@NotNull final String text) {
        final CheckedLoad load = CheckedLoad.of("#xini 1\n" + text);
        final SecretJudge judge = load.judge();
        assertThat(load.diagnostics().all()).isNotEmpty();
        for (final Diagnostic diagnostic : load.diagnostics()) {
            final SecretJudge.Shown shown = judge.project(diagnostic, diagnostic.code());
            assertThat(shown.kept()).isFalse();
            assertThat(shown).isEqualTo(judge.project(diagnostic, diagnostic.code()));
            assertThat(shown).isEqualTo(load.judge().project(diagnostic, diagnostic.code()));
        }
    }

    @Test
    @DisplayName("a summary keeps code, severity and line")
    void summaryKeepsCodeSeverityAndLine() {
        final CheckedLoad load = CheckedLoad.of("#xini 1\nsecret k = \"Hunter2\" junk\nport: Hunter2 = 5\n"
                + "secrt m = 1\n  = 2\nsecret t = \"\"\"\nHunter2 \\q\n\"\"\"\n[broken\n");
        final SecretJudge judge = load.judge();
        final LineMap lines = load.graph().sources().units().getFirst().text().lines();
        assertThat(load.diagnostics().all()).hasSizeGreaterThan(4);
        for (final Diagnostic diagnostic : load.diagnostics()) {
            final Diagnostic shown = judge.project(diagnostic, diagnostic.code()).diagnostic();
            assertThat(shown.code()).isEqualTo(diagnostic.code());
            assertThat(shown.severity()).isEqualTo(diagnostic.severity());
            assertThat(shown.anchorSpan()).isNotNull();
            assertThat(lines.lineOf(shown.anchorSpan().start()))
                    .isEqualTo(lines.lineOf(diagnostic.anchorSpan().start()));
        }
    }

    @Test
    @DisplayName("a position in no file or behind the end of one is shown as the start of the file")
    void unknownPositionIsTheStart() {
        final CheckedLoad load = CheckedLoad.of("#xini 1\nsecret k = \"open\n");
        final SourceId known = load.graph().sources().units().getFirst().id();
        final SourceId unknown = SourceId.of(999);
        final SecretJudge judge = load.judge();
        for (final Span span : List.of(Span.of(unknown, 4, 9), Span.of(known, 5_000, 5_001))) {
            final Diagnostic diagnostic = Diagnostic.builder(XiniSyntaxCodes.LIMIT_EXCEEDED, Message.text("Hunter2"))
                    .primary(span, null).build();
            final Diagnostic shown = judge.project(diagnostic, diagnostic.code()).diagnostic();
            assertThat(shown.anchorSpan()).isEqualTo(Span.empty(span.unit(), 0));
            assertThat(shown.message().toPlainString()).doesNotContain("Hunter2");
        }
    }

    @Test
    @DisplayName("a diagnostic without a code or a position has a fixed text")
    void missingCodeHasAFixedText() {
        final CheckedLoad load = CheckedLoad.of("#xini 1\nsecret k = \"open\n");
        final Diagnostic diagnostic = Diagnostic.builder(XiniSyntaxCodes.LIMIT_EXCEEDED, Message.text("Hunter2"))
                .build();
        assertThat(load.judge().project(diagnostic, null).diagnostic().message().toPlainString())
                .isEqualTo("internal error");
        assertThat(load.judge().project(diagnostic, diagnostic.code()).diagnostic().message().toPlainString())
                .doesNotContain("Hunter2");
    }

    @Test
    @DisplayName("a misspelled secret has its help and the edit that corrects it")
    void misspelledSecretIsCorrected() {
        final String text = "#xini 1\nsecrt k = \"Hunter2\"\n";
        final Diagnostic shown = onlyUnknownModifier(CheckedLoad.of(text));
        assertThat(shown.notes()).extracting(note -> note.message().toPlainString())
                .containsExactly("did you mean `secret`?");
        assertThat(shown.suggestions()).hasSize(1);
        final TextEdit edit = shown.suggestions().getFirst().edits().getFirst();
        final String corrected = text.substring(0, edit.span().start()) + edit.replacement()
                + text.substring(edit.span().end());
        assertThat(corrected).isEqualTo("#xini 1\nsecret k = \"Hunter2\"\n");
        assertThat(CheckedLoad.of(corrected).hits().allModifiers()).isTrue();
    }

    @ParameterizedTest(name = "[{index}]")
    @DisplayName("a misspelled secret has no edit when another text can hide a secret")
    @ValueSource(strings = {
            "secrt k = \"Hunter2\"\n# the secret\n",
            "secrt k = \"Hunter2\"\nx = \"open\n"})
    void misspelledSecretWithoutEdit(@NotNull final String text) {
        final Diagnostic shown = onlyUnknownModifier(CheckedLoad.of("#xini 1\n" + text));
        assertThat(shown.notes()).extracting(note -> note.message().toPlainString())
                .containsExactly("did you mean `secret`?");
        assertThat(shown.suggestions()).isEmpty();
    }

    @Test
    @DisplayName("an unknown modifier that is not close to secret has no help")
    void otherModifierHasNoHelp() {
        final Diagnostic shown = onlyUnknownModifier(CheckedLoad.of("#xini 1\nsecret raed-only k = 1\n"));
        assertThat(shown.notes()).isEmpty();
        assertThat(shown.suggestions()).isEmpty();
    }

    @Test
    @DisplayName("the note names one file or several")
    void noteNamesTheFiles() {
        assertThat(CheckedLoad.of("#xini 1\nsecret k = \"open\n").judge().note())
                .isEqualTo("some messages are shortened, because this file may contain a secret");
        assertThat(CheckedLoad.of(Map.of(CheckedLoad.ROOT, "#xini 1\n#include 'b.xini'\n",
                "b.xini", "#xini 1\nsecret k = \"open\n")).judge().note())
                .isEqualTo("some messages are shortened, because these files may contain a secret");
    }

    @Test
    @DisplayName("judging takes time in proportion to the length of the file")
    @Timeout(120)
    void judgingIsLinear() {
        final CheckedLoad small = large(5_000);
        final CheckedLoad big = large(50_000);
        assertThat(small.diagnostics().all()).hasSizeGreaterThanOrEqualTo(100);
        assertThat(big.diagnostics().all()).hasSizeGreaterThanOrEqualTo(100);
        fastest(small, 60);
        final long one = fastest(small, 60);
        final long ten = fastest(big, 20);
        assertThat(ten).as("ten times the lines, %d ns for one", one).isLessThan(one * 40);
    }

    @Test
    @DisplayName("judging unknown types that keep their text takes time in proportion to the length of the file")
    @Timeout(120)
    void judgingKeptTypesIsLinear() {
        final CheckedLoad small = types(5_000);
        final CheckedLoad big = types(50_000);
        assertThat(small.judge().kept()).hasSizeGreaterThanOrEqualTo(100);
        assertThat(big.judge().kept()).hasSameSizeAs(big.diagnostics().all());
        fastest(small, 60);
        final long one = fastest(small, 60);
        final long ten = fastest(big, 20);
        assertThat(ten).as("ten times the lines, %d ns for one", one).isLessThan(one * 40);
    }

    /**
     * Builds a load with a secret and an unknown type on every fiftieth line.
     *
     * @param lines number of lines
     * @return the checked load
     */
    @NotNull
    private static CheckedLoad types(final int lines) {
        final StringBuilder text = new StringBuilder("#xini 1\n[db]\nsecret k = \"Hunter2\"\n[a]\n");
        for (int line = 5; line <= lines; line++) {
            text.append("key").append(line).append(line % 50 == 0 ? ": Portt = 1\n" : " = \"value\"\n");
        }
        return CheckedLoad.of(text.toString());
    }

    /**
     * Builds a load with an error on every fiftieth line.
     *
     * @param lines number of lines
     * @return the checked load
     */
    @NotNull
    private static CheckedLoad large(final int lines) {
        final StringBuilder text = new StringBuilder("#xini 1\n");
        for (int line = 1; line <= lines; line++) {
            text.append(line % 50 == 0 ? "secret k" + line + " = \"Hunter2\" junk\n" : "key" + line + " = \"value\"\n");
        }
        return CheckedLoad.of(text.toString());
    }

    /**
     * Measures judging one load and projecting all of its diagnostics.
     *
     * @param load load to judge
     * @param rounds number of measurements
     * @return the shortest time in nanoseconds
     */
    private static long fastest(@NotNull final CheckedLoad load, final int rounds) {
        long fastest = Long.MAX_VALUE;
        for (int round = 0; round < rounds; round++) {
            final long start = System.nanoTime();
            final SecretJudge judge = load.judge();
            int summaries = 0;
            for (final Diagnostic diagnostic : load.diagnostics()) {
                summaries += judge.project(diagnostic, diagnostic.code()).kept() ? 0 : 1;
            }
            fastest = Math.min(fastest, System.nanoTime() - start);
            assertThat(summaries).isEqualTo(load.diagnostics().all().size() - judge.kept().size());
        }
        return fastest;
    }

    /**
     * Returns the safe form of the first unknown modifier of a load.
     *
     * @param load failed load
     * @return what a view shows of it
     */
    @NotNull
    private static Diagnostic onlyUnknownModifier(@NotNull final CheckedLoad load) {
        for (final Diagnostic diagnostic : load.diagnostics()) {
            if (XiniModifierSyntaxCodes.UNKNOWN_MODIFIER.equals(diagnostic.code())) {
                return load.judge().project(diagnostic, diagnostic.code()).diagnostic();
            }
        }
        throw new AssertionError("no unknown modifier: " + load.diagnostics());
    }
}
