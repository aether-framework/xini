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

package de.splatgames.aether.xini.model;

import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceSnapshot;
import de.splatgames.aether.xini.model.entry.FileEntries;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * Verifies that model providers remain below the framework diagnostic accumulator bound.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticCapTest {

    /**
     * Count that crosses the framework's fixed accumulator bound before the model cap.
     */
    private static final int EXCESSIVE_ENTRIES = 1_050_000;

    @Test
    @DisplayName("duplicate chains cap diagnostics before the query accumulator fails")
    void duplicateChainCapsDiagnostics() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", repeated("a=\n"),
                options -> options.withLimits(options.limits().withMaxFileBytes(4_000_000))
                        .withSyntaxLimits(options.syntaxLimits().withMaxTokens(3_200_000)
                                .withMaxParserFuel(3_200_000)));

        assertThatCode(() -> load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key()))
                .doesNotThrowAnyException();
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
        assertThat(diagnostics).hasSize(1_000_001);
        assertThat(diagnostics.getLast().code().id()).isEqualTo("XINI0040");
    }

    @Test
    @DisplayName("entry walks cap repeated syntax-limit diagnostics before the query accumulator fails")
    void entryWalkCapsDiagnostics() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "[s]\n" + repeated("a=\n"),
                options -> options.withLimits(options.limits().withMaxFileBytes(4_000_000))
                        .withSyntaxLimits(options.syntaxLimits().withMaxPathDepth(1).withMaxTokens(3_200_000)
                                .withMaxParserFuel(3_200_000)));

        assertThatCode(() -> load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key()))
                .doesNotThrowAnyException();
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
        assertThat(diagnostics).hasSize(1_000_001);
        assertThat(diagnostics.getLast().code().id()).isEqualTo("XINI0040");
    }

    @Test
    @DisplayName("reopened section lints share the per-walk diagnostic cap")
    void reopenedSectionsCapDiagnostics() {
        final ModelLoads.Load load = loadWithPolicy(repeated("[a]\n"), DiagnosticPolicy.DEFAULT);

        final FileEntries entries = load.evaluator().get(
                XiniModelQueries.FILE_ENTRIES, new FileKey(load.key(), load.key().root()));
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
        assertThat(entries.isTruncated()).isTrue();
        assertThat(diagnostics).hasSize(1_000_002);
        assertThat(diagnostics.getLast().code().id()).isEqualTo("XINI0040");
    }

    @Test
    @DisplayName("a diagnostic cap reached by post-walk value-and-section lints truncates the file result")
    void postWalkLintCapTruncatesTheFileResult() {
        final DiagnosticPolicy policy = DiagnosticPolicy.builder()
                .level("value-and-section", LintLevel.WARN).build();
        final ModelLoads.Load load = loadWithPolicy("[s]\n".repeat(1_000_000)
                + "x = 1\n[s.x]\n[s]\ny = 1\n[s.y]\n", policy);

        final FileEntries entries = load.evaluator().get(
                XiniModelQueries.FILE_ENTRIES, new FileKey(load.key(), load.key().root()));
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertThat(diagnostics).hasSize(1_000_002);
        assertThat(entries.isTruncated()).isTrue();
        assertThat(diagnostics.getLast().code().id()).isEqualTo("XINI0040");
        assertThat(diagnostics.getLast().message().toPlainString())
                .isEqualTo("`mem:/app.xini` exceeds the limit of 1000000 diagnostics");
    }

    @Test
    @DisplayName("allowed reopened section lints do not consume the diagnostic cap")
    void allowedReopenedSectionsComplete() {
        final DiagnosticPolicy policy = DiagnosticPolicy.builder()
                .level("section-reopened", LintLevel.ALLOW).build();
        final ModelLoads.Load load = loadWithPolicy(repeated("[a]\n"), policy);

        final FileEntries entries = load.evaluator().get(
                XiniModelQueries.FILE_ENTRIES, new FileKey(load.key(), load.key().root()));
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
        assertThat(entries.isTruncated()).isFalse();
        assertThat(diagnostics).noneMatch(diagnostic -> diagnostic.code().id().equals("XINI0040"));
    }

    /**
     * Builds a large XINI load under one explicit diagnostic policy.
     *
     * @param text source text
     * @param policy diagnostic policy
     * @return load fixture
     */
    @NotNull
    private static ModelLoads.Load loadWithPolicy(@NotNull final String text,
                                                  @NotNull final DiagnosticPolicy policy) {
        final SourceLoader decoder = XiniResolvers.decoder(
                StandardCharsets.UTF_8, LoadLimits.MAX_FILE_BYTES_CEILING);
        final ResourceResolver resolver = XiniResolvers.memory(
                Map.of("app.xini", text.getBytes(StandardCharsets.UTF_8)), decoder);
        final ResourceSnapshot resources = XiniResolvers.snapshot(resolver);
        final ResourceLookup.Found found = (ResourceLookup.Found) resources.resolve("app.xini", null);
        final LoadKey key = LoadKey.of(found.resource());
        final XiniLoadOptions options = XiniLoadOptions.of(resources)
                .withLimits(LoadLimits.defaults().withMaxFileBytes(5_000_000))
                .withSyntaxLimits(XiniLoadOptions.of(resources).syntaxLimits()
                        .withMaxTokens(5_000_000).withMaxParserFuel(5_000_000));
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .diagnosticPolicy(policy)
                .input(XiniModelQueries.LOAD_OPTIONS, key, options)
                .build();
        return new ModelLoads.Load(key, evaluator, options);
    }

    /**
     * Builds repeated entry text without retaining a collection of individual lines.
     *
     * @param line one complete entry line
     * @return text holding {@value #EXCESSIVE_ENTRIES} copies of {@code line}
     */
    @NotNull
    private static String repeated(@NotNull final String line) {
        return line.repeat(EXCESSIVE_ENTRIES);
    }
}
