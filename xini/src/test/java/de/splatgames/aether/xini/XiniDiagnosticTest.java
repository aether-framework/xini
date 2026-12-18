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

package de.splatgames.aether.xini;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.diagnostic.XiniAccessCodes;
import de.splatgames.aether.xini.exception.XiniLoadException;
import de.splatgames.aether.xini.internal.access.Exceptions;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.render.RenderPlan;
import de.splatgames.aether.xini.internal.render.ShownDiagnostic;
import de.splatgames.aether.xini.internal.view.DiagnosticView;
import de.splatgames.aether.xini.load.XiniSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests the closed diagnostic projection, positions and structural value behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniDiagnosticTest {

    @Test
    @DisplayName("every framework severity maps to the closed facade severity")
    void mapsEveryFrameworkSeverity() {
        assertAll(
                () -> assertThat(view(Severity.ERROR, true).severity()).isEqualTo(XiniDiagnostic.Severity.ERROR),
                () -> assertThat(view(Severity.WARNING, true).severity()).isEqualTo(XiniDiagnostic.Severity.WARNING),
                () -> assertThat(view(Severity.INFO, true).severity()).isEqualTo(XiniDiagnostic.Severity.NOTE),
                () -> assertThat(view(Severity.HINT, true).severity()).isEqualTo(XiniDiagnostic.Severity.NOTE),
                () -> assertThat(view(Severity.BUG, true).severity()).isEqualTo(XiniDiagnostic.Severity.BUG));
    }

    @Test
    @DisplayName("a diagnostic reports the exclusive end of its span and its help")
    void reportsEndAndHelp() {
        final XiniDiagnostic reserved = Xini.tryLoad(XiniSource.text("a.xini", "#xini 1\n#strict\n")).diagnostics()
                .getFirst();
        final XiniDiagnostic plain = view(Severity.ERROR, true);
        final XiniDiagnostic locationless = view(Severity.ERROR, false);
        assertAll(
                () -> assertThat(reserved.code()).isEqualTo("XINI0221"),
                () -> assertThat(reserved.endLine()).isEqualTo(2),
                () -> assertThat(reserved.endColumn()).isEqualTo(8),
                () -> assertThat(reserved.help()).isEqualTo("reserved for a later language version"),
                () -> assertThat(plain.endLine()).isEqualTo(1),
                () -> assertThat(plain.endColumn()).isEqualTo(2),
                () -> assertThat(plain.help()).isNull(),
                () -> assertThat(locationless.endLine()).isZero(),
                () -> assertThat(locationless.endColumn()).isZero());
    }

    @Test
    @DisplayName("positioned diagnostics use one-based code-point coordinates and plain arguments")
    void positionedViewUsesOneBasedCodePointCoordinatesAndPlainArguments() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("astral.xini", "😀key\n"));
        final Diagnostic source = Diagnostic.builder(XiniAccessCodes.KEY_MISSING,
                        XiniAccessCodes.KEY_MISSING.message(Arg.code("key", "server.port")))
                .primary(unit.span(2, 5), "missing").build();
        final ShownDiagnostic shown = RenderPlan.shortPlan(sources)
                .show(DiagnosticList.of(List.of(source))).getFirst();
        final XiniDiagnostic diagnostic = new DiagnosticView(shown);
        assertAll(
                () -> assertThat(diagnostic.code()).isEqualTo("XINI5000"),
                () -> assertThat(diagnostic.message()).isEqualTo("key `server.port` does not exist"),
                () -> assertThat(diagnostic.file()).isEqualTo("astral.xini"),
                () -> assertThat(diagnostic.line()).isOne(),
                () -> assertThat(diagnostic.column()).isEqualTo(2),
                () -> assertThat(diagnostic.render()).doesNotEndWith("\n"),
                () -> assertThat(diagnostic.toString()).isEqualTo(
                        "error[XINI5000]: key `server.port` does not exist (astral.xini:1:2)"));
    }

    @Test
    @DisplayName("locationless diagnostics use zero coordinates")
    void locationlessViewUsesZeroCoordinates() {
        final XiniDiagnostic diagnostic = view(Severity.INFO, false);
        assertAll(
                () -> assertThat(diagnostic.file()).isNull(),
                () -> assertThat(diagnostic.line()).isZero(),
                () -> assertThat(diagnostic.column()).isZero(),
                () -> assertThat(diagnostic.toString()).isEqualTo("note[XINI5010]: diagnostic"));
    }

    @Test
    @DisplayName("unnumbered internal errors receive a stable XINI code and summary")
    void unnumberedInternalErrorsReceiveStableCodeAndSummary() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("bug.xini", "broken\n"));
        final Diagnostic source = Diagnostic.builder(Severity.BUG, Message.text("internal invariant failed"))
                .primary(unit.span(0, 6), "broken").build();
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(source));
        final RenderPlan plan = RenderPlan.shortPlan(sources);
        final XiniDiagnostic diagnostic = new DiagnosticView(plan.show(diagnostics).getFirst());
        final XiniLoadException exception = Exceptions.load(Failure.of(diagnostics, plan));

        assertAll(
                () -> assertThat(diagnostic.code()).isEqualTo("XINI5011"),
                () -> assertThat(diagnostic.toString()).isEqualTo(
                        "internal error[XINI5011]: internal invariant failed (bug.xini:1:1)"),
                () -> assertThat(diagnostic.toString()).isEqualTo(exception.summary()));
    }

    @Test
    @DisplayName("diagnostic equality and hash use all nine serialized values")
    void equalityAndHashUseAllNineSerializableValues() {
        final XiniDiagnostic first = view(Severity.WARNING, true);
        final XiniDiagnostic equal = view(Severity.WARNING, true);
        final XiniDiagnostic different = view(Severity.ERROR, true);
        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(different),
                () -> assertThat(first).isNotEqualTo(null),
                () -> assertThat(first).isNotEqualTo("diagnostic"));
    }

    /**
     * Creates one diagnostic facade view with or without a source anchor.
     *
     * @param severity framework severity
     * @param positioned whether to add a source anchor
     * @return immutable facade view
     */
    @NotNull
    private static XiniDiagnostic view(@NotNull final Severity severity, final boolean positioned) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("view.xini", "x\n"));
        final Diagnostic.Builder builder = Diagnostic.builder(
                XiniAccessCodes.REPORT_LIMIT_REACHED, Message.text("diagnostic"));
        final Diagnostic source = (positioned ? builder.primary(unit.span(0, 1), null) : builder)
                .build().withSeverity(severity);
        final ShownDiagnostic shown = RenderPlan.shortPlan(sources)
                .show(DiagnosticList.of(List.of(source))).getFirst();
        return new DiagnosticView(shown);
    }
}
