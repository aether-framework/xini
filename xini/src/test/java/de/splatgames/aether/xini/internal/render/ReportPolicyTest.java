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

package de.splatgames.aether.xini.internal.render;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.diagnostic.XiniAccessCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniPathCodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests exact deduplication, source ordering and each finite reporting class.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ReportPolicyTest {

    @Test
    @DisplayName("the report policy caps errors and reports the omitted count")
    void capsErrorsAndReportsTheOmittedCount() {
        final SourceUnit unit = unit(200);
        final List<Diagnostic> accumulated = diagnostics(unit, Severity.ERROR, 150);
        final DiagnosticList result = ReportPolicy.apply(accumulated);
        assertAll(
                () -> assertThat(result.size()).isEqualTo(101),
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.count(Severity.ERROR)).isEqualTo(100),
                () -> assertThat(result.get(100).code().id()).isEqualTo("XINI5010"),
                () -> assertThat(result.get(100).message().toPlainString())
                        .isEqualTo("50 further errors not reported; a load reports at most 100"));
    }

    @Test
    @DisplayName("a configured error cap keeps the first source error and names that cap")
    void configuredErrorCapIsAppliedAfterSourceOrdering() {
        final SourceUnit unit = unit(20);
        final Diagnostic later = diagnostic(unit, 8, Severity.ERROR, "later");
        final Diagnostic earlier = diagnostic(unit, 2, Severity.ERROR, "earlier");
        final DiagnosticList result = ReportPolicy.apply(List.of(later, earlier), 1,
                de.splatgames.aether.nodes.control.Cancellation.NONE);
        assertAll(
                () -> assertThat(result.count(Severity.ERROR)).isOne(),
                () -> assertThat(result.get(0)).isEqualTo(earlier),
                () -> assertThat(result.get(1).code().id()).isEqualTo("XINI5010"),
                () -> assertThat(result.get(1).message().toPlainString())
                        .isEqualTo("1 further error not reported; a load reports at most 1"),
                () -> assertThat(ReportPolicy.omittedErrors(result)).isOne());
    }

    @Test
    @DisplayName("the report policy caps warnings and notes separately in stable class order")
    void capsWarningsAndNotesSeparatelyInStableClassOrder() {
        final SourceUnit unit = unit(250);
        final List<Diagnostic> accumulated = new ArrayList<>();
        accumulated.addAll(diagnostics(unit, Severity.WARNING, 102));
        accumulated.addAll(diagnostics(unit, Severity.INFO, 103));
        final DiagnosticList result = ReportPolicy.apply(accumulated);
        assertAll(
                () -> assertThat(result.count(Severity.WARNING)).isEqualTo(100),
                () -> assertThat(result.count(Severity.INFO)).isEqualTo(102),
                () -> assertThat(result.all()).extracting(diagnostic -> diagnostic.code().id())
                        .endsWith("XINI5010", "XINI5010"),
                () -> assertThat(result.get(result.size() - 2).message().toPlainString())
                        .startsWith("2 further warnings"),
                () -> assertThat(result.get(result.size() - 1).message().toPlainString())
                        .startsWith("3 further notes"));
    }

    @Test
    @DisplayName("exact duplicates collapse before stable source ordering")
    void exactDuplicatesCollapseBeforeStableSourceOrdering() {
        final SourceUnit unit = unit(20);
        final Diagnostic later = diagnostic(unit, 8, Severity.ERROR, "later");
        final Diagnostic earlier = diagnostic(unit, 2, Severity.ERROR, "earlier");
        final DiagnosticList result = ReportPolicy.apply(List.of(later, earlier, later));
        assertThat(result.all()).containsExactly(earlier, later);
    }

    @Test
    @DisplayName("a bug is never hidden when the error class is already full")
    void bugIsNeverHiddenWhenTheErrorClassIsAlreadyFull() {
        final SourceUnit unit = unit(150);
        final List<Diagnostic> accumulated = diagnostics(unit, Severity.ERROR, 101);
        final Diagnostic bug = diagnostic(unit, 120, Severity.BUG, "bug");
        accumulated.add(bug);
        final DiagnosticList result = ReportPolicy.apply(accumulated);
        assertAll(
                () -> assertThat(result.all()).contains(bug),
                () -> assertThat(result.count(Severity.BUG)).isOne(),
                () -> assertThat(result.size()).isEqualTo(102),
                () -> assertThat(result.get(result.size() - 1).message().toPlainString())
                        .startsWith("1 further error"));
    }

    @Test
    @DisplayName("locationless diagnostics follow positioned diagnostics before limit notes")
    void locationlessDiagnosticsFollowPositionedDiagnosticsBeforeLimitNotes() {
        final SourceUnit unit = unit(5);
        final Diagnostic locationless = Diagnostic.builder(
                XiniAccessCodes.KEY_MISSING, Message.text("locationless")).build();
        final Diagnostic positioned = diagnostic(unit, 1, Severity.ERROR, "positioned");
        final DiagnosticList result = ReportPolicy.apply(List.of(locationless, positioned));
        assertThat(result.all()).containsExactly(positioned, locationless);
    }

    /**
     * Creates distinct positioned diagnostics of one severity.
     *
     * @param unit source unit
     * @param severity effective severity
     * @param count number of diagnostics
     * @return mutable list of distinct diagnostics
     */
    @NotNull
    private static List<Diagnostic> diagnostics(@NotNull final SourceUnit unit,
                                                @NotNull final Severity severity,
                                                final int count) {
        final List<Diagnostic> result = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            result.add(diagnostic(unit, index, severity, "diagnostic " + index));
        }
        return result;
    }

    /**
     * Creates one coded positioned diagnostic.
     *
     * @param unit source unit
     * @param offset anchor offset
     * @param severity effective severity
     * @param message distinct message
     * @return immutable diagnostic
     */
    @NotNull
    private static Diagnostic diagnostic(@NotNull final SourceUnit unit, final int offset,
                                         @NotNull final Severity severity, @NotNull final String message) {
        final de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode code = severity == Severity.WARNING
                ? XiniPathCodes.KEY_DEFINED_AGAIN : XiniAccessCodes.KEY_MISSING;
        return Diagnostic.builder(code, Message.text(message))
                .primary(unit.span(offset, offset + 1), null).build().withSeverity(severity);
    }

    /**
     * Creates one source unit of repeated ASCII text.
     *
     * @param length source length
     * @return standalone source unit
     */
    @NotNull
    private static SourceUnit unit(final int length) {
        return SourceMap.create().addRoot(SourceText.of("policy.xini", "x".repeat(length)));
    }
}
