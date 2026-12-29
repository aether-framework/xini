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

package de.splatgames.aether.xini.internal.failure;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.diagnostic.XiniAccessCodes;
import de.splatgames.aether.xini.internal.render.RenderPlan;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests finite exception rendering and error preconditions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FailureTest {

    @Test
    @DisplayName("exception rendering shows five errors and counts the rest")
    void renderingShowsFiveErrorsAndCountsTheRest() {
        final List<Diagnostic> diagnostics = new ArrayList<>();
        for (int index = 0; index < 7; index++) {
            diagnostics.add(Diagnostic.builder(XiniAccessCodes.KEY_MISSING,
                    XiniAccessCodes.KEY_MISSING.message(Arg.code("key", "key" + index))).build());
        }
        final Failure failure = Failure.of(DiagnosticList.of(diagnostics),
                RenderPlan.shortPlan(SourceMap.create()));
        assertThat(failure.message()).contains("key `key0`").contains("key `key4`")
                .doesNotContain("key `key5`").endsWith("... and 2 more errors");
    }

    @Test
    @DisplayName("exception rendering uses a singular tail for one remaining error")
    void renderingUsesTheSingularTailForOneRemainingError() {
        final List<Diagnostic> diagnostics = new ArrayList<>();
        for (int index = 0; index < 6; index++) {
            diagnostics.add(Diagnostic.builder(XiniAccessCodes.KEY_MISSING,
                    XiniAccessCodes.KEY_MISSING.message(Arg.code("key", "key" + index))).build());
        }
        assertThat(Failure.of(DiagnosticList.of(diagnostics),
                RenderPlan.shortPlan(SourceMap.create())).message())
                .endsWith("... and 1 more error");
    }

    @Test
    @DisplayName("rendering at the message cap keeps surrogate pairs and the truncation tail")
    void renderingAtTheMessageCapKeepsSurrogatePairsAndTheTruncationTail() {
        final List<Diagnostic> diagnostics = new ArrayList<>();
        for (int index = 0; index < Failure.MAX_RENDERED; index++) {
            diagnostics.add(Diagnostic.builder(XiniAccessCodes.KEY_MISSING,
                    XiniAccessCodes.KEY_MISSING.message(Arg.code("key", "key" + index)))
                    .note("n".repeat(index) + "😀".repeat(1_500)).build());
        }
        final String message = Failure.of(DiagnosticList.of(diagnostics),
                RenderPlan.shortPlan(SourceMap.create())).message();
        assertThat(message).hasSizeLessThanOrEqualTo(Failure.MAX_MESSAGE_LENGTH).endsWith("\n...");
        for (int index = 0; index < message.length(); index++) {
            final char unit = message.charAt(index);
            if (Character.isHighSurrogate(unit)) {
                assertThat(index + 1).isLessThan(message.length());
                assertThat(Character.isLowSurrogate(message.charAt(index + 1))).isTrue();
            }
            if (Character.isLowSurrogate(unit)) {
                assertThat(index).isPositive();
                assertThat(Character.isHighSurrogate(message.charAt(index - 1))).isTrue();
            }
        }
    }

    @Test
    @DisplayName("a short failure omits source lines that the human renderer shows")
    void shortFailureOmitsSourceLinesThatTheHumanRendererShows() {
        final String marker = "zQ7vK9mR2pL4";
        final SourceMap sources = SourceMap.create();
        final SourceUnit source = sources.addRoot(SourceText.of("bad.xini", "key = " + marker + "\n"));
        final Diagnostic diagnostic = Diagnostic.builder(XiniAccessCodes.KEY_MISSING,
                XiniAccessCodes.KEY_MISSING.message(Arg.code("key", "missing")))
                .primary(source.span(0, 3), "key is missing").build();
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(diagnostic));
        assertThat(HumanRenderer.forTesting().renderToString(diagnostics, sources)).contains(marker);
        assertThat(Failure.of(diagnostics, RenderPlan.shortPlan(sources)).message())
                .doesNotContain(marker.substring(4, 8));
    }

    @Test
    @DisplayName("rendering keeps positioned internal errors on their own lines")
    void renderingKeepsPositionedInternalErrorsOnTheirOwnLines() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit source = sources.addRoot(SourceText.of("bad.xini", "one\ntwo\nthree\n"));
        final Diagnostic first = Diagnostic.builder(XiniAccessCodes.KEY_MISSING,
                        XiniAccessCodes.KEY_MISSING.message(Arg.code("key", "one")))
                .primary(source.span(0, 3), "missing").build();
        final Diagnostic bug = Diagnostic.builder(Severity.BUG, Message.text("key `one` does not exist"))
                .primary(source.span(4, 7), "broken").build();
        final Diagnostic second = Diagnostic.builder(XiniAccessCodes.KEY_MISSING,
                        XiniAccessCodes.KEY_MISSING.message(Arg.code("key", "two")))
                .primary(source.span(8, 13), "missing").build();
        assertThat(Failure.of(DiagnosticList.of(List.of(first, bug, second)),
                RenderPlan.shortPlan(sources)).message()).isEqualTo("""
                error[XINI5000]: key `one` does not exist (bad.xini:1:1)
                bad.xini:1:1: error[XINI5000]: key `one` does not exist
                bad.xini:2:1: internal error[XINI5011]: key `one` does not exist
                bad.xini:3:1: error[XINI5000]: key `two` does not exist""");
    }

    @Test
    @DisplayName("a failure without a position states its line once in a human rendering")
    void positionlessFailureStatesItsLineOnceInAHumanRendering() {
        final Diagnostic cancelled = Diagnostic.builder(XiniAccessCodes.CANCELLED, XiniAccessCodes.CANCELLED.message())
                .build();
        assertThat(Failure.of(DiagnosticList.of(List.of(cancelled)), RenderPlan.human(SourceMap.create())).message())
                .isEqualTo("error[XINI5014]: the operation was cancelled");
    }

    @Test
    @DisplayName("a failure without a position states its line once in a short rendering")
    void positionlessFailureStatesItsLineOnceInAShortRendering() {
        final Diagnostic missing = Diagnostic.builder(XiniAccessCodes.KEY_MISSING,
                XiniAccessCodes.KEY_MISSING.message(Arg.code("key", "port"))).build();
        assertThat(Failure.of(DiagnosticList.of(List.of(missing)), RenderPlan.shortPlan(SourceMap.create())).message())
                .isEqualTo("error[XINI5000]: key `port` does not exist");
    }

    @Test
    @DisplayName("two failures without a position keep the summary and both lines")
    void twoPositionlessFailuresKeepTheSummaryAndBothLines() {
        final Diagnostic first = Diagnostic.builder(XiniAccessCodes.KEY_MISSING,
                XiniAccessCodes.KEY_MISSING.message(Arg.code("key", "port"))).build();
        final Diagnostic second = Diagnostic.builder(XiniAccessCodes.KEY_MISSING,
                XiniAccessCodes.KEY_MISSING.message(Arg.code("key", "host"))).build();
        assertThat(Failure.of(DiagnosticList.of(List.of(first, second)), RenderPlan.shortPlan(SourceMap.create()))
                .message()).isEqualTo("""
                error[XINI5000]: key `port` does not exist
                error[XINI5000]: key `port` does not exist
                error[XINI5000]: key `host` does not exist""");
    }

    @Test
    @DisplayName("a failure requires at least one error")
    void needsAnError() {
        assertThatThrownBy(() -> Failure.of(DiagnosticList.empty(), RenderPlan.shortPlan(SourceMap.create())))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("a failure needs an error");
    }
}
