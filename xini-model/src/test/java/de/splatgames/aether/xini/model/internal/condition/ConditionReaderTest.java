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

package de.splatgames.aether.xini.model.internal.condition;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.condition.ConditionResult;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies branch-aware parse reporting, message directives, poison results, and query memoization.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ConditionReaderTest {

    @Test
    @DisplayName("inactive syntax errors are demoted while active syntax errors remain errors")
    void syntaxErrorsFollowBranchActivity() {
        final ModelLoads.Load inactive = ModelLoads.load("app.xini", """
                #xini 1
                #if false
                y = [1,, 2]
                #endif
                x = 1
                """);
        final ModelLoads.Load active = ModelLoads.load("app.xini", """
                #xini 1
                #if true
                y = [1,, 2]
                #endif
                x = 1
                """);
        final Diagnostic demoted = diagnostics(inactive).stream()
                .filter(diagnostic -> diagnostic.code().id().equals("XINI1716")).findFirst().orElseThrow();
        final Diagnostic original = diagnostics(active).stream()
                .filter(diagnostic -> diagnostic.code().id().equals("XINI0031")).findFirst().orElseThrow();

        assertAll(
                () -> assertThat(demoted.severity()).isEqualTo(Severity.WARNING),
                () -> assertThat(demoted.anchorSpan()).isNotNull(),
                () -> assertThat(location(inactive, demoted)).isEqualTo("3:8"),
                () -> assertThat(location(active, original)).isEqualTo("3:8"),
                () -> assertThat(demoted.notes()).extracting(note -> note.message().toPlainString())
                        .contains("reported as XINI0031 in an active branch"),
                () -> assertThat(diagnostics(inactive)).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI1716").doesNotContain("XINI1712"),
                () -> assertThat(diagnostics(active)).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI0031").doesNotContain("XINI1716"));
    }

    @Test
    @DisplayName("reserved directives demote but authority directives remain structural errors")
    void inactiveDirectiveCodesUseTheDemotionAllowList() {
        final ModelLoads.Load reserved = ModelLoads.load("app.xini", """
                #xini 1
                #if false
                #pragma once
                #endif
                """);
        final ModelLoads.Load scripts = ModelLoads.load("app.xini", """
                #xini 1
                #if false
                #scripts allow
                #endif
                """);

        assertAll(
                () -> assertThat(diagnostics(reserved)).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI1716"),
                () -> assertThat(diagnostics(scripts)).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI0211"));
    }

    @Test
    @DisplayName("a unit declaration behind the first section stays an error in an inactive branch")
    void inactiveUnitDeclarationAfterASectionStaysAnError() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                [s]
                #if false
                unit T { t = 1 }
                #endif
                """);

        assertThat(diagnostics(load)).hasSize(1);
        final Diagnostic diagnostic = diagnostics(load).getFirst();
        assertAll(
                () -> assertThat(diagnostic.code().id()).isEqualTo("XINI1131"),
                () -> assertThat(diagnostic.severity()).isEqualTo(Severity.ERROR),
                () -> assertThat(location(load, diagnostic)).isEqualTo("4:1"));
    }

    @Test
    @DisplayName("ifdef and ifndef reject non-name argument tokens")
    void symbolConditionsRequireNameTokens() {
        final List<String> directives = List.of("#ifdef \"X\"", "#ifndef true");

        for (final String directive : directives) {
            final ModelLoads.Load load = ModelLoads.load("app.xini",
                    "#xini 1\n" + directive + "\nx = 1\n#endif\n");

            assertAll(
                    () -> assertThat(diagnostics(load)).extracting(diagnostic -> diagnostic.code().id())
                            .containsExactly("XINI1700"),
                    () -> assertThat(active(load).conditions()).extracting(ConditionResult::outcome)
                            .containsOnly(ConditionResult.Outcome.ERROR));
        }
    }

    @Test
    @DisplayName("a malformed group is inactive but retains its structural error")
    void malformedGroupsStayErrorsAndDemoteBodySyntax() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                #if true
                value = [1,
                """);
        final ActiveItems active = active(load);

        assertAll(
                () -> assertThat(active.conditions()).extracting(ConditionResult::outcome)
                        .containsOnly(ConditionResult.Outcome.ERROR),
                () -> assertThat(diagnostics(load)).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI1712", "XINI1716"),
                () -> assertThat(diagnostics(load).stream()
                        .filter(diagnostic -> diagnostic.code().id().equals("XINI1712")).findFirst().orElseThrow()
                        .severity()).isEqualTo(Severity.ERROR));
    }

    @Test
    @DisplayName("a malformed top-level condition remains an error at its line end")
    void malformedTopLevelConditionStaysAnError() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                #if A ==
                x = 1
                #endif
                """);
        final Diagnostic diagnostic = diagnostics(load).stream()
                .filter(candidate -> candidate.code().id().equals("XINI1720")).findFirst().orElseThrow();

        assertAll(
                () -> assertThat(diagnostic.severity()).isEqualTo(Severity.ERROR),
                () -> assertThat(location(load, diagnostic)).isEqualTo("2:9"),
                () -> assertThat(diagnostics(load)).extracting(candidate -> candidate.code().id())
                        .contains("XINI1720").doesNotContain("XINI1716"));
    }

    @Test
    @DisplayName("branch directive lines demote only when an enclosing branch body is inactive")
    void directiveLineBelongsOnlyToEnclosingBranchBody() {
        final ModelLoads.Load topLevel = ModelLoads.load("app.xini", """
                #xini 1
                #if false
                x = 1
                #elif
                y = 2
                #endif
                """);
        final ModelLoads.Load nested = ModelLoads.load("app.xini", """
                #xini 1
                #if false
                #if false
                x = 1
                #elif
                y = 2
                #endif
                #endif
                """);

        assertAll(
                () -> assertThat(diagnostics(topLevel)).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI1714").doesNotContain("XINI1716"),
                () -> assertThat(diagnostics(nested)).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI1716").doesNotContain("XINI1714"));
    }

    @Test
    @DisplayName("unsupported versions forward withheld diagnostics unchanged")
    void unsupportedVersionForwardsConditionalDiagnostics() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 2
                #if false
                y = [1,, 2]
                #endif
                """);
        final ActiveItems active = active(load);

        assertAll(
                () -> assertThat(active.isEvaluated()).isFalse(),
                () -> assertThat(diagnostics(load)).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI0031").doesNotContain("XINI1716"));
    }

    @Test
    @DisplayName("frontend token limits return an unevaluated result and never demote their reports")
    void frontendLimitReturnsPoisonResult() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                #if false
                y = [1,, 2]
                #endif
                z = 2
                """, options -> options.withSyntaxLimits(options.syntaxLimits().withMaxTokens(8)));
        final ActiveItems active = active(load);

        assertAll(
                () -> assertThat(active.isEvaluated()).isFalse(),
                () -> assertThat(active.conditions()).isEmpty(),
                () -> assertThat(diagnostics(load)).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI0040").doesNotContain("XINI1716"),
                () -> assertThat(diagnostics(load).getFirst().severity()).isEqualTo(Severity.ERROR),
                () -> assertThat(diagnostics(load).getFirst().notes())
                        .extracting(note -> note.message().toPlainString())
                        .contains("framework code: AN0106"));
    }

    @Test
    @DisplayName("message directives do not fire from structurally invalid groups")
    void messageDirectivesStaySilentInInvalidGroups() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                #if true
                #error "hidden"
                """);

        assertAll(
                () -> assertThat(active(load).conditions()).extracting(ConditionResult::outcome)
                        .containsOnly(ConditionResult.Outcome.ERROR),
                () -> assertThat(diagnostics(load)).extracting(diagnostic -> diagnostic.code().id())
                        .contains("XINI1712").doesNotContain("XINI1730"));
    }

    @Test
    @DisplayName("message directives fire only in active branches and invalid escapes do not fire")
    void messageDirectivesRespectActivityAndDecoding() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", """
                #xini 1
                #warning "visible"
                #if false
                #error "hidden"
                #warning "hidden"
                #endif
                #error "a\\qb"
                """);

        assertThat(diagnostics(load)).extracting(diagnostic -> diagnostic.code().id())
                .containsExactly("XINI1731", "XINI1001");
    }

    @Test
    @DisplayName("long directive messages are bounded without splitting a surrogate pair")
    void messageTextIsBoundedAtAWholeCodePoint() {
        final String marker = "a".repeat(1_023) + "😀tail";
        final ModelLoads.Load load = ModelLoads.load("app.xini", "#xini 1\n#error \"" + marker + "\"\n");
        final String message = diagnostics(load).stream()
                .filter(diagnostic -> diagnostic.code().id().equals("XINI1730"))
                .findFirst().orElseThrow().message().toPlainString();

        assertAll(
                () -> assertThat(message).hasSize(1_026),
                () -> assertThat(message).endsWith("..."),
                () -> assertThat(message).doesNotContain("😀", "tail"),
                () -> assertThat(Character.isSurrogate(message.charAt(1_022))).isFalse());
    }

    @Test
    @DisplayName("conditional region indexing polls cancellation through large branch lists")
    void conditionalRegionsPollLargeBranchLists() {
        final StringBuilder source = new StringBuilder("#xini 1\n#if false\nx = 0\n");
        for (int index = 0; index < 1_100; index++) {
            source.append("#elif false\nx = ").append(index).append('\n');
        }
        source.append("#endif\n");
        final XiniDocument document = XiniDocument.parse("app.xini", source.toString());
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 2;

        assertThatThrownBy(() -> ConditionalRegions.of(document, cancellation))
                .isInstanceOf(CancelledException.class);
        assertThat(polls.get()).isEqualTo(2);
    }

    @Test
    @DisplayName("equal active-item demands share one memoized structural value")
    void activeItemsQueryIsMemoized() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "#xini 1\n#if true\nx = 1\n#endif\n");
        final FileKey firstKey = new FileKey(load.key(), load.key().root());
        final FileKey equalKey = new FileKey(load.key(), load.key().root());
        final ActiveItems first = load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, firstKey);
        final long executions = load.evaluator().statistics().executions();
        final long memoHits = load.evaluator().statistics().memoHits();
        final ActiveItems second = load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, equalKey);

        assertAll(
                () -> assertThat(second).isSameAs(first),
                () -> assertThat(load.evaluator().statistics().executions()).isEqualTo(executions),
                () -> assertThat(load.evaluator().statistics().memoHits()).isEqualTo(memoHits + 1));
    }

    /**
     * Returns the active-item query result for a root file.
     *
     * @param load prepared load
     * @return active items
     */
    @NotNull
    private static ActiveItems active(@NotNull final ModelLoads.Load load) {
        return load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS,
                new FileKey(load.key(), load.key().root()));
    }

    /**
     * Accumulates complete model diagnostics after demanding the model check.
     *
     * @param load prepared load
     * @return diagnostics in accumulation order
     */
    @NotNull
    private static List<Diagnostic> diagnostics(@NotNull final ModelLoads.Load load) {
        load.evaluator().get(XiniModelQueries.MODEL_CHECK, load.key());
        return load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
    }

    /**
     * Formats one diagnostic anchor as a one-based line and code-point column.
     *
     * @param load owning load
     * @param diagnostic anchored diagnostic
     * @return one-based location
     */
    @NotNull
    private static String location(@NotNull final ModelLoads.Load load, @NotNull final Diagnostic diagnostic) {
        final FileKey file = new FileKey(load.key(), load.key().root());
        final var lines = load.evaluator().get(XiniModelQueries.DOCUMENT, file).unit().text().lines();
        final int start = diagnostic.anchorSpan().start();
        return (lines.lineOf(start) + 1) + ":" + (lines.column(start, ColumnUnit.CODE_POINT) + 1);
    }
}
