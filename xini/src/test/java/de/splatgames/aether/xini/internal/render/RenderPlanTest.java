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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.diagnostic.XiniAccessCodes;
import de.splatgames.aether.xini.internal.failure.Failure;
import de.splatgames.aether.xini.internal.session.LoadOutcome;
import de.splatgames.aether.xini.internal.session.LoadRoot;
import de.splatgames.aether.xini.internal.session.LoadSession;
import de.splatgames.aether.xini.internal.session.LoadSettings;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.load.XiniSourceGraph;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests render-plan selection and registered secret-kind scanning through real model loads.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RenderPlanTest {

    @Test
    @DisplayName("loads without a written secret use human rendering for success and failure")
    void noWrittenSecretUsesHumanRenderingForSuccessAndFailure() {
        final LoadOutcome success = load("plain.xini", "#xini 1\nkey = value\n");
        final LoadOutcome failure = load("bad.xini", "#xini 1\n = invalid\n");
        assertAll(
                () -> assertThat(success.isLoaded()).isTrue(),
                () -> assertThat(success.state().plan().mode()).isEqualTo(RenderPlan.Mode.HUMAN),
                () -> assertThat(failure.isLoaded()).isFalse(),
                () -> assertThat(failure.failure().plan().mode()).isEqualTo(RenderPlan.Mode.HUMAN));
    }

    @Test
    @DisplayName("a failed load with a written secret uses summary rendering")
    void failedWrittenSecretUsesSummaryRendering() {
        final LoadOutcome outcome = load("secret.xini", "#xini 1\nsecret k \"hunter2\"\n");
        assertAll(
                () -> assertThat(outcome.isLoaded()).isFalse(),
                () -> assertThat(outcome.failure().plan().mode()).isEqualTo(RenderPlan.Mode.SUMMARY),
                () -> assertThat(outcome.failure().shown()).allSatisfy(diagnostic ->
                        assertThat(diagnostic.message()).isEqualTo(diagnostic.source().code().summary())));
    }

    @Test
    @DisplayName("a successful load with a written secret uses masked human rendering")
    void successfulWrittenSecretUsesMaskedHumanRendering() {
        final LoadOutcome outcome = load("secret.xini", "secret password = \"hunter2\"\n");
        assertAll(
                () -> assertThat(outcome.isLoaded()).isTrue(),
                () -> assertThat(outcome.state().plan().mode()).isEqualTo(RenderPlan.Mode.HUMAN),
                () -> assertThat(outcome.state().plan().render(outcome.state().warnings(), false, 10_000))
                        .contains("*").doesNotContain("hunter2"));
    }

    @Test
    @DisplayName("secrets of one and of thirty characters render the same placeholder")
    void secretsOfDifferentLengthRenderIdentically() {
        final LoadOutcome shortSecret = load("secret.xini", "secret password = \"a\"\n");
        final LoadOutcome longSecret = load("secret.xini",
                "secret password = \"abcdefghijklmnopqrstuvwxyz0123\"\n");
        final String shortRendering = shortSecret.state().plan().render(shortSecret.state().warnings(), false,
                10_000);
        final String longRendering = longSecret.state().plan().render(longSecret.state().warnings(), false,
                10_000);
        assertAll(
                () -> assertThat(shortRendering).contains("secret password = ***").doesNotContain("\"a\""),
                () -> assertThat(longRendering).doesNotContain("abcdefghijklmnopqrstuvwxyz0123"),
                () -> assertThat(longRendering).isEqualTo(shortRendering));
    }

    @Test
    @DisplayName("a secret over several lines becomes one placeholder, and later rows keep their real numbers")
    void multiLineSecretCollapsesToOnePlaceholder() {
        final LoadOutcome outcome = load("multi.xini",
                "#xini 1\nsecret db = {\n  z = 1,\n  y = 2\n}\n[db]\nk = \"x\"\n");
        final List<ShownDiagnostic> warnings = outcome.state().warnings();
        final String rendered = outcome.state().plan().render(warnings, false, 10_000);
        assertAll(
                () -> assertThat(outcome.isLoaded()).isTrue(),
                () -> assertThat(outcome.state().plan().mode()).isEqualTo(RenderPlan.Mode.HUMAN),
                () -> assertThat(rendered).contains("secret db = ***").contains("multi.xini:6:2")
                        .contains("6 | [db]").doesNotContain("3 | [db]")
                        .doesNotContain("z = 1").doesNotContain("y = 2"),
                () -> assertThat(warnings).anySatisfy(warning -> assertThat(warning.line()).isEqualTo(6)));
    }

    @Test
    @DisplayName("a successful secret load with an included document uses short rendering")
    void successfulSecretLoadWithIncludedDocumentUsesShortRendering() {
        final String rootText = "#xini 1\n#include 'child.xini'\nsecret password = \"hunter2\"\n";
        final LoadOutcome outcome = load("root.xini", Map.of(
                "root.xini", rootText,
                "child.xini", "#xini 1\nchild = value\n"));
        assertThat(outcome.isLoaded()).isTrue();
        final SourceUnit root = outcome.state().sources().units().getFirst();
        final int password = rootText.indexOf("password");
        final Diagnostic diagnostic = Diagnostic.builder(XiniAccessCodes.KEY_MISSING,
                        XiniAccessCodes.KEY_MISSING.message(Arg.code("key", "missing")))
                .primary(root.span(password, password + "password".length()), null).build();
        final RenderPlan plan = outcome.state().plan();
        final String rendered = plan.render(plan.show(DiagnosticList.of(List.of(diagnostic))), false, 10_000);

        assertAll(
                () -> assertThat(plan.mode()).isEqualTo(RenderPlan.Mode.SHORT),
                () -> assertThat(rendered).doesNotContain("hunter2", "|") );
    }

    @Test
    @DisplayName("the explicit short fallback never prints source lines")
    void explicitShortFallbackNeverPrintsSourceLines() {
        final LoadOutcome outcome = load("ordinary.xini", "#xini 1\n = invalid\n");
        final RenderPlan shortPlan = RenderPlan.shortPlan(
                sourceMap("ordinary.xini", "#xini 1\n = invalid\n"));
        assertAll(
                () -> assertThat(shortPlan.mode()).isEqualTo(RenderPlan.Mode.SHORT),
                () -> assertThat(shortPlan.render(shortPlan.show(outcome.failure().diagnostics()), false, 10_000))
                        .contains("error[XINI0024]").doesNotContain(" = invalid"));
    }

    @Test
    @DisplayName("a diagnostic in an included file retains its include context")
    void diagnosticInAnIncludedFileRetainsItsIncludeContext() {
        final LoadOutcome outcome = load("root.xini", Map.of(
                "root.xini", "#xini 1\n#include 'child.xini'\nroot = value\n",
                "child.xini", "#xini 1\n = invalid\n"));
        assertThat(outcome.isLoaded()).isFalse();
        final Failure failure = outcome.failure();

        assertThat(failure.plan().render(failure.shown(), false, 10_000))
                .contains("in file included from")
                .contains("mem:/child.xini:2:2");
    }

    @Test
    @DisplayName("a failed load that holds the word secret is a summary, one that holds client_secret is not")
    void wordSecretSelectsTheSummary() {
        final LoadOutcome modifier = load("modifier.xini", "#xini 1\nsecret k \"value\"\n");
        final LoadOutcome client = load("client.xini", "#xini 1\nclient_secret = value\n = invalid\n");
        final LoadOutcome key = load("key.xini", "#xini 1\nsecret = value\n = invalid\n");
        final LoadOutcome ini = load("legacy.ini", "secret k = value\n = invalid\n");
        assertAll(
                () -> assertThat(modifier.failure().plan().mode()).isEqualTo(RenderPlan.Mode.SUMMARY),
                () -> assertThat(client.failure().plan().mode()).isEqualTo(RenderPlan.Mode.HUMAN),
                () -> assertThat(key.failure().plan().mode()).isEqualTo(RenderPlan.Mode.SUMMARY),
                () -> assertThat(ini.failure().plan().mode()).isEqualTo(RenderPlan.Mode.SUMMARY));
    }

    @Test
    @DisplayName("a secret-bearing source unit without a document uses the short fallback")
    void secretBearingUnitWithoutDocumentUsesShortFallback() {
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8, LoadLimits.MAX_FILE_BYTES_CEILING);
        final ResourceSnapshot resources = XiniResolvers.snapshot(XiniResolvers.memory(
                Map.of("root.xini", "#xini 1\nkey = value\n".getBytes(StandardCharsets.UTF_8)), decoder));
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("root.xini", null);
        final LoadKey key = LoadKey.of(found.resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, XiniLoadOptions.of(resources))
                .build();
        final XiniSourceGraph graph = evaluator.get(XiniModelQueries.SOURCE_GRAPH, key);
        graph.sources().addRoot(SourceText.of("untracked.xini", "secret password = \"marker\"\n"));

        final RenderPlan plan = RenderPlan.of(graph, evaluator, key, DiagnosticList.empty(), Cancellation.NONE);
        assertThat(plan.mode()).isEqualTo(RenderPlan.Mode.SHORT);
    }

    @Test
    @DisplayName("incomplete secret ranges select short rendering before source excerpts")
    void incompleteSecretRangesSelectShortRenderingBeforeSourceExcerpts() {
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8, LoadLimits.MAX_FILE_BYTES_CEILING);
        final ResourceSnapshot resources = XiniResolvers.snapshot(XiniResolvers.memory(
                Map.of("unsupported.xini", "#xini 99\nsecret password = \"marker\"\n".getBytes(StandardCharsets.UTF_8)),
                decoder));
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("unsupported.xini", null);
        final LoadKey key = LoadKey.of(found.resource());
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, XiniLoadOptions.of(resources))
                .build();
        final XiniSourceGraph graph = evaluator.get(XiniModelQueries.SOURCE_GRAPH, key);
        final FileEntries entries = evaluator.get(XiniModelQueries.FILE_ENTRIES, new FileKey(key, found.resource()));

        assertAll(
                () -> assertThat(entries.maskedRangesComplete()).isFalse(),
                () -> assertThat(RenderPlan.of(graph, evaluator, key, DiagnosticList.empty(), Cancellation.NONE).mode())
                        .isEqualTo(RenderPlan.Mode.SHORT));
    }

    @Test
    @DisplayName("a refused masked replay selects short rendering")
    void refusedMaskedReplaySelectsShortRendering() {
        final SourceMap real = SourceMap.create();
        final SourceUnit secret = real.addRoot(SourceText.of("same.xini", "secret"));
        real.addRoot(SourceText.of("same.xini", "***"));

        final RenderPlan plan = RenderPlan.maskedSecretPlan(real, Map.of(secret.id(), List.of(secret.span())),
                Cancellation.NONE);
        assertThat(plan.mode()).isEqualTo(RenderPlan.Mode.SHORT);
    }

    @Test
    @DisplayName("an unknown modifier matched to secret uses summary rendering")
    void unknownModifierMatchedToSecretUsesSummaryRendering() {
        final String marker = "nearMissMarker";
        final LoadOutcome outcome = load("near-miss.xini", "#xini 1\nSECRET k \"" + marker + "\"\n");
        final Failure failure = outcome.failure();

        assertAll(
                () -> assertThat(outcome.isLoaded()).isFalse(),
                () -> assertThat(failure.plan().mode()).isEqualTo(RenderPlan.Mode.SUMMARY),
                () -> assertThat(failure.plan().render(failure.shown(), false, 10_000)).doesNotContain(marker));
    }

    @Test
    @DisplayName("a report with shortened messages ends with one note, after the count of those left out")
    void shortenedReportEndsWithOneNote() {
        final Failure failure = load("note.xini", "#xini 1\nsecret k \"value\"\nsecret l \"value\"\n").failure();
        final String note = "note: some messages are shortened, because this file may contain a secret; "
                + "the editor shows them in full";

        final String whole = failure.plan().render(failure.shown(), false, 10_000);
        final String cut = failure.plan().render(failure.shown(), false, 1);

        assertAll(
                () -> assertThat(failure.shown()).hasSizeGreaterThan(1),
                () -> assertThat(whole).endsWith("\n" + note).containsOnlyOnce("note: "),
                () -> assertThat(cut).contains("more diagnostic").endsWith("\n" + note),
                () -> assertThat(failure.message()).endsWith("\n" + note));
    }

    @Test
    @DisplayName("a report that shortens no message has no note")
    void reportWithFullMessagesHasNoNote() {
        final Failure failure = load("open.xini", "#xini 1\nk = \"open\n").failure();
        assertThat(failure.message()).doesNotContain("shortened");
    }

    /**
     * Runs one in-memory load with facade defaults.
     *
     * @param name level-detecting source name
     * @param text source text
     * @return loaded or failed outcome
     */
    @NotNull
    private static LoadOutcome load(@NotNull final String name, @NotNull final String text) {
        return load(name, Map.of(name, text));
    }

    /**
     * Runs one in-memory load whose resolver can serve included files.
     *
     * @param name root source name
     * @param files source text by normalized name
     * @return loaded or failed outcome
     */
    @NotNull
    private static LoadOutcome load(@NotNull final String name, @NotNull final Map<String, String> files) {
        return LoadSession.load(LoadSettings.defaults(), LoadRoot.memory(name, candidate -> {
            final String text = files.get(candidate);
            return text == null ? null : text.getBytes(StandardCharsets.UTF_8);
        }, null));
    }

    /**
     * Creates a standalone source map used only to exercise the explicit short fallback constructor.
     *
     * @param name source name
     * @param text source text
     * @return one-unit source map
     */
    @NotNull
    private static de.splatgames.aether.nodes.source.SourceMap sourceMap(
            @NotNull final String name, @NotNull final String text) {
        final de.splatgames.aether.nodes.source.SourceMap sources =
                de.splatgames.aether.nodes.source.SourceMap.create();
        final de.splatgames.aether.nodes.source.SourceUnit unit = sources.addRoot(
                de.splatgames.aether.nodes.source.text.SourceText.of(name, text));
        if (unit.map() != sources) {
            throw new AssertionError("root belongs to another source map");
        }
        return sources;
    }
}
