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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.DiagnosticTag;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies when the diagnostics of a load are shown as summaries and what a summary keeps.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SecretSummariesTest {

    @Test
    @DisplayName("a load that writes a secret and has an error is summarised")
    void secretWithErrorIsSummarised() {
        final Checked checked = check("#xini 1\nsecret pw = \"x\"\nk = \"open\n");
        assertThat(SecretSummaries.writtenSecret(checked.graph(), checked.diagnostics(), Cancellation.NONE)).isTrue();
        assertThat(SecretSummaries.summarise(checked.graph(), checked.diagnostics(), Cancellation.NONE)).isTrue();
    }

    @Test
    @DisplayName("a load that writes a secret without an error, or has an error without a secret, is not summarised")
    void secretOrErrorAloneIsNotSummarised() {
        final Checked valid = check("#xini 1\nsecret pw = \"x\"\n");
        assertThat(SecretSummaries.writtenSecret(valid.graph(), valid.diagnostics(), Cancellation.NONE)).isTrue();
        assertThat(SecretSummaries.summarise(valid.graph(), valid.diagnostics(), Cancellation.NONE)).isFalse();

        final Checked open = check("#xini 1\npw = \"x\"\nk = \"open\n");
        assertThat(SecretSummaries.writtenSecret(open.graph(), open.diagnostics(), Cancellation.NONE)).isFalse();
        assertThat(SecretSummaries.summarise(open.graph(), open.diagnostics(), Cancellation.NONE)).isFalse();
    }

    @Test
    @DisplayName("the warning copy of a problem in an inactive branch fails a load that writes a secret")
    void inactiveCopyFailsASecretLoad() {
        final Checked checked = check("#xini 1\nsecret pw = \"x\"\n#if false\ny = [1,, 2]\n#endif\n");
        assertThat(checked.diagnostics().hasErrors()).isFalse();
        assertThat(SecretSummaries.fails(checked.diagnostics())).isTrue();
        assertThat(SecretSummaries.summarise(checked.graph(), checked.diagnostics(), Cancellation.NONE)).isTrue();
    }

    @Test
    @DisplayName("a summary keeps code, severity, spans and tags and drops every other text")
    void summaryKeepsOnlyTheCodeSummary() {
        final Span anchor = Span.of(SourceId.of(0), 4, 9);
        final Diagnostic source = Diagnostic.builder(XiniSyntaxCodes.MISSING_DELIMITER,
                        XiniSyntaxCodes.MISSING_DELIMITER.message(Arg.code("key", "hidden")))
                .primary(anchor, "hidden here")
                .note("hidden note")
                .tag(DiagnosticTag.DEPRECATED)
                .build()
                .withSeverity(Severity.WARNING);

        final Diagnostic summary = SecretSummaries.summary(source, XiniSyntaxCodes.MISSING_DELIMITER);

        assertThat(summary.message().toPlainString()).isEqualTo("entry without `=` or `:`");
        assertThat(summary.code()).isEqualTo(XiniSyntaxCodes.MISSING_DELIMITER);
        assertThat(summary.severity()).isEqualTo(Severity.WARNING);
        assertThat(summary.labels()).extracting(Label::span).containsExactly(anchor);
        assertThat(summary.labels()).extracting(Label::message).containsOnlyNulls();
        assertThat(summary.notes()).isEmpty();
        assertThat(summary.tags()).containsExactly(DiagnosticTag.DEPRECATED);

        final Diagnostic unanchored = Diagnostic.builder(XiniSyntaxCodes.MISSING_DELIMITER, Message.text("whole load"))
                .build();
        assertThat(SecretSummaries.summary(unanchored, XiniSyntaxCodes.MISSING_DELIMITER).message().toPlainString())
                .isEqualTo("whole load");
    }

    /**
     * Loads one file and collects its model diagnostics.
     *
     * @param text source text
     * @return the graph and diagnostics of the load
     */
    @NotNull
    private static Checked check(@NotNull final String text) {
        final ModelLoads.Load load = ModelLoads.load("a.xini", text);
        final List<Diagnostic> diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
        return new Checked(load.evaluator().get(XiniModelQueries.SOURCE_GRAPH, load.key()),
                DiagnosticList.of(diagnostics));
    }

    /**
     * Graph and diagnostics of one load.
     *
     * @param graph source graph
     * @param diagnostics model diagnostics
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Checked(@NotNull XiniSourceGraph graph, @NotNull DiagnosticList diagnostics) {
    }
}
