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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.ide.diagnostics.FileDiagnostic;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspDiagnostic;
import de.splatgames.aether.nodes.lsp.protocol.diagnostic.LspPublishDiagnosticsParams;
import de.splatgames.aether.nodes.lsp.testing.ClientCapabilityPresets;
import de.splatgames.aether.nodes.lsp.testing.LspTestClient;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.lsp.XiniAnalysis;
import de.splatgames.aether.xini.lsp.XiniServer;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.condition.ConditionResult;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.syntax.view.condition.ConditionalBranchView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the editor's own semantics on top of the model: greyed inactive branches, editor symbols and the per-check
 * bound.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(value = 120, unit = TimeUnit.SECONDS)
final class EditorSemanticsTest {

    /**
     * Open document of the fixtures.
     */
    private static final String ROOT = "file:///w/a.xini";

    /**
     * A conditional group on {@code DEBUG}; the {@code #if} body is {@code [18,23)}, the {@code #else} body
     * {@code [30,35)}; a body ends before the line terminator of its last line.
     */
    private static final String DEBUG_GROUP = "#xini 1\n#if DEBUG\na = 1\n#else\nb = 2\n#endif\n";

    @Test
    @DisplayName("a branch not taken under a settings symbol is one unnecessary hint without its directive lines")
    void branchNotTakenIsOneHint() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, DEBUG_GROUP)) {
            fixture.settings(Map.of("xini.symbols.DEBUG", "true"));

            final FileDiagnostic hint = only(diagnostics(fixture));
            assertThat(code(hint)).isEqualTo("XINI7200");
            assertThat(hint.diagnostic().severity()).isEqualTo(Severity.HINT);
            assertThat(hint.diagnostic().tags()).containsExactly(DiagnosticTag.UNNECESSARY);
            assertThat(hint.diagnostic().message().toPlainString())
                    .isEqualTo("this branch is inactive under the current symbols");
            assertThat(hint.file()).isEqualTo(fixture.file());
            assertThat(hint.range()).isEqualTo(TextRange.of(30, 35));
        }
    }

    @Test
    @DisplayName("without the setting the group is an error group: nothing is greyed and no undefined symbol is shown")
    void undefinedSymbolGreysNothing() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, DEBUG_GROUP)) {
            assertThat(diagnostics(fixture)).isEmpty();
        }
    }

    @Test
    @DisplayName("changing the setting runs the check again")
    void changingTheSettingRunsTheCheckAgain() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, DEBUG_GROUP)) {
            assertThat(diagnostics(fixture)).isEmpty();

            fixture.settings(Map.of("xini.symbols.DEBUG", "true"));
            assertThat(only(diagnostics(fixture)).range()).isEqualTo(TextRange.of(30, 35));

            fixture.settings(Map.of("xini.symbols.DEBUG", "false"));
            assertThat(only(diagnostics(fixture)).range()).isEqualTo(TextRange.of(18, 23));

            fixture.settings(Map.of());
            assertThat(diagnostics(fixture)).isEmpty();
        }
    }

    @Test
    @DisplayName("a group nested in a branch not taken is greyed as one merged range")
    void nestedGroupIsOneRange() {
        final String text = "#xini 1\n#if false\n#if true\na = 1\n#endif\nb = 2\n#endif\nc = 3\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            final FileDiagnostic hint = only(diagnostics(fixture));
            assertThat(code(hint)).isEqualTo("XINI7200");
            assertThat(hint.range()).isEqualTo(TextRange.of(18, 45));
        }
    }

    @Test
    @DisplayName("a file may redefine a settings symbol")
    void fileMayRedefineASettingsSymbol() {
        final String text = "#xini 1\n#define DEBUG false\n#if DEBUG\na = 1\n#endif\n";
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, text)) {
            fixture.settings(Map.of("xini.symbols.DEBUG", "true"));

            final FileDiagnostic hint = only(diagnostics(fixture));
            assertThat(code(hint)).isEqualTo("XINI7200");
            assertThat(hint.range()).isEqualTo(TextRange.of(38, 43));
        }
    }

    @Test
    @DisplayName("bodies of error and unevaluated branches are never greyed, and an unevaluated file has no ranges")
    void onlyBranchesNotTakenAreGreyed() {
        final ActiveItems items = ActiveItems.of(XiniSymbols.platform(), List.of(
                branch(8, 18, 30, ConditionalBranchView.Kind.IF, ConditionResult.Outcome.NOT_TAKEN, 0, -1),
                branch(18, 27, 29, ConditionalBranchView.Kind.IF, ConditionResult.Outcome.NOT_EVALUATED, 1, 0),
                branch(30, 36, 40, ConditionalBranchView.Kind.ELSE, ConditionResult.Outcome.TAKEN, 0, -1),
                branch(47, 55, 60, ConditionalBranchView.Kind.IF, ConditionResult.Outcome.ERROR, 2, -1),
                branch(60, 66, 66, ConditionalBranchView.Kind.ELSE, ConditionResult.Outcome.NOT_TAKEN, 2, -1),
                branch(72, 80, 90, ConditionalBranchView.Kind.IF, ConditionResult.Outcome.NOT_TAKEN, 3, -1)),
                true);

        assertThat(InactiveRegions.of(items, Cancellation.NONE))
                .containsExactly(TextRange.of(18, 30), TextRange.of(80, 90));
        assertThat(InactiveRegions.of(ActiveItems.unconditional(XiniSymbols.platform()), Cancellation.NONE))
                .isEmpty();
    }

    @Test
    @DisplayName("above the bound the errors are kept first and one info counts the dropped rest")
    void boundKeepsErrorsFirstAndCountsTheRest() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, bounded(1_497))) {
            final List<FileDiagnostic> diagnostics = diagnostics(fixture);

            assertThat(diagnostics).hasSize(1_001);
            assertThat(diagnostics).filteredOn(item -> code(item).equals("XINI1201")).hasSize(2);
            assertThat(diagnostics).filteredOn(item -> code(item).equals("XINI1716")).hasSize(998);
            assertThat(diagnostics).filteredOn(item -> code(item).equals("XINI7200")).isEmpty();
            final FileDiagnostic omitted = diagnostics.stream()
                    .filter(item -> code(item).equals("XINI7201"))
                    .findFirst()
                    .orElseThrow();
            assertThat(omitted.diagnostic().severity()).isEqualTo(Severity.INFO);
            assertThat(omitted.diagnostic().message().toPlainString())
                    .isEqualTo("diagnostics of this check not shown: 500");
            assertThat(omitted.diagnostic().labels()).isEmpty();
            assertThat(omitted.range()).isEqualTo(TextRange.of(0, 0));
        }
    }

    @Test
    @DisplayName("up to the bound nothing is dropped and nothing is counted")
    void belowTheBoundNothingIsDropped() {
        try (XiniAnalysis fixture = XiniAnalysis.open(ROOT, bounded(996))) {
            final List<FileDiagnostic> diagnostics = diagnostics(fixture);

            assertThat(diagnostics).hasSize(999);
            assertThat(diagnostics).extracting(EditorSemanticsTest::code).doesNotContain("XINI7201");
            assertThat(diagnostics).filteredOn(item -> code(item).equals("XINI7200")).hasSize(1);
        }
    }

    @Test
    @DisplayName("the client receives the inactive hint with severity hint and the unnecessary tag")
    void clientReceivesTheUnnecessaryTag() {
        final String uri = "file:///workspace/inactive.xini";
        try (LspTestClient client = LspTestClient.start(XiniServer.builder(), Duration.ofSeconds(30))) {
            client.initialize(ClientCapabilityPresets.vscodeLike());
            client.open(uri, "xini", "#xini 1\n#if false\na = 1\n#endif\nb = 2\n");

            final LspPublishDiagnosticsParams published = client.awaitDiagnostics(uri);
            assertThat(published.diagnostics()).hasSize(1);
            final LspDiagnostic hint = published.diagnostics().getFirst();
            assertThat(hint.code()).isEqualTo("XINI7200");
            assertThat(hint.severity()).isEqualTo(4);
            assertThat(hint.tags()).containsExactly(1);
            assertThat(hint.range().start().line()).isEqualTo(2);
            assertThat(hint.range().start().character()).isZero();
            assertThat(hint.range().end().line()).isEqualTo(2);
            assertThat(hint.range().end().character()).isEqualTo(5);
            assertThat(client.shutdownAndExit()).isZero();
        }
    }

    /**
     * Returns a file with the given number of inactive syntax errors, each demoted to one warning, one inactive body
     * and two duplicate-key errors behind it.
     *
     * @param inactive number of inactive broken lines
     * @return the file text
     */
    @NotNull
    private static String bounded(final int inactive) {
        final StringBuilder text = new StringBuilder("#xini 1\n#if false\n");
        for (int index = 0; index < inactive; index++) {
            text.append('k').append(index).append(" = [1,, 2]\n");
        }
        return text.append("#endif\nd = 1\nd = 2\nd = 3\n").toString();
    }

    /**
     * Creates one evaluated branch result.
     *
     * @param directive start of the opening directive
     * @param body start of the body, which is also the end of the directive
     * @param end end of the body
     * @param kind branch position
     * @param outcome evaluation outcome
     * @param group group number
     * @param parent enclosing branch index, or {@code -1}
     * @return the branch result
     */
    @NotNull
    private static ConditionResult branch(final int directive,
                                          final int body,
                                          final int end,
                                          @NotNull final ConditionalBranchView.Kind kind,
                                          @NotNull final ConditionResult.Outcome outcome,
                                          final int group,
                                          final int parent) {
        return ConditionResult.of(TextRange.of(directive, body), TextRange.of(body, end), kind, outcome, group, parent);
    }

    /**
     * Returns the current diagnostics of the fixture's open document.
     *
     * @param fixture open analysis fixture
     * @return the host's mapped diagnostics
     */
    @NotNull
    private static List<FileDiagnostic> diagnostics(@NotNull final XiniAnalysis fixture) {
        return fixture.analysis().diagnostics(fixture.file(), Cancellation.NONE);
    }

    /**
     * Returns the only diagnostic of a list.
     *
     * @param diagnostics mapped diagnostics
     * @return the single element
     */
    @NotNull
    private static FileDiagnostic only(@NotNull final List<FileDiagnostic> diagnostics) {
        assertThat(diagnostics).hasSize(1);
        return diagnostics.getFirst();
    }

    /**
     * Returns the code identifier of a mapped diagnostic.
     *
     * @param item mapped diagnostic
     * @return code identifier, or an empty string for an uncoded diagnostic
     */
    @NotNull
    private static String code(@NotNull final FileDiagnostic item) {
        return item.diagnostic().code() == null ? "" : Objects.requireNonNull(item.diagnostic().code()).id();
    }
}
