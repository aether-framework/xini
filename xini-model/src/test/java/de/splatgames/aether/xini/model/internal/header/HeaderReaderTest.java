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

package de.splatgames.aether.xini.model.internal.header;

import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.code.LintLevel;
import de.splatgames.aether.nodes.diagnostic.report.DiagnosticPolicy;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.LoadResult;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.model.ModelLoads;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.header.XiniHeader;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.source.OriginKind;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies header interpretation through the model query graph.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HeaderReaderTest {

    @Test
    @DisplayName("valid, missing, unsupported and malformed markers retain literal header facts")
    void markerStates() {
        final ModelLoads.Load validLoad = ModelLoads.load("app.xini", "#xini 1.0\nx = 1\n");
        final ModelLoads.Load missingLoad = ModelLoads.load("app.xini", "x = 1\n");
        final ModelLoads.Load unsupportedLoad = ModelLoads.load("app.xini", "#xini 2\nx = 1\n");
        final ModelLoads.Load malformedLoad = ModelLoads.load("app.xini", "#xini 01\nx = 1\n");
        final XiniHeader valid = header(validLoad);
        final XiniHeader missing = header(missingLoad);
        final XiniHeader unsupported = header(unsupportedLoad);
        final XiniHeader malformed = header(malformedLoad);

        assertAll(
                () -> assertThat(valid.versionMajor()).isEqualTo(1),
                () -> assertThat(valid.versionMinor()).isZero(),
                () -> assertThat(valid.hasMarker()).isTrue(),
                () -> assertThat(valid.isVersionSupported()).isTrue(),
                () -> assertThat(codes(validLoad)).isEmpty(),
                () -> assertThat(missing.versionMajor()).isEqualTo(1),
                () -> assertThat(missing.hasMarker()).isFalse(),
                () -> assertThat(codes(missingLoad)).containsExactly("XINI0005"),
                () -> assertThat(unsupported.versionMajor()).isEqualTo(2),
                () -> assertThat(unsupported.hasMarker()).isTrue(),
                () -> assertThat(unsupported.isVersionSupported()).isFalse(),
                () -> assertThat(codes(unsupportedLoad)).containsExactly("XINI0001"),
                () -> assertThat(malformed.versionMajor()).isEqualTo(1),
                () -> assertThat(malformed.hasMarker()).isFalse(),
                () -> assertThat(malformed.isVersionSupported()).isTrue(),
                () -> assertThat(codes(malformedLoad)).containsExactly("XINI0002"));
    }

    @Test
    @DisplayName("the first scripts directive decides only when it is well formed")
    void firstScriptsDirectiveDecides() {
        final ModelLoads.Load valid = ModelLoads.load("app.xini", "#xini 1\n#scripts text\n#scripts allow\n");
        final ModelLoads.Load malformed = ModelLoads.load(
                "app.xini", "#xini 1\n#scripts maybe\n#scripts allow\n");
        final ModelLoads.Load trailing = ModelLoads.load("app.xini", "#xini 1\n#scripts allow now\n");
        final ModelLoads.Load quoted = ModelLoads.load("app.xini", "#xini 1\n#scripts \"allow\"\n");
        final ModelLoads.Load upperCase = ModelLoads.load("app.xini", "#xini 1\n#scripts ALLOW\n");
        final ModelLoads.Load body = ModelLoads.load("app.xini", "#xini 1\nx = 1\n#scripts allow\n");

        assertAll(
                () -> assertThat(header(valid).scriptRequest()).isEqualTo(ScriptMode.TEXT),
                () -> assertThat(header(valid).hasScriptRequest()).isTrue(),
                () -> assertThat(header(malformed).scriptRequest()).isEqualTo(ScriptMode.DENY),
                () -> assertThat(header(malformed).hasScriptRequest()).isFalse(),
                () -> assertThat(header(trailing).scriptRequest()).isEqualTo(ScriptMode.DENY),
                () -> assertThat(header(quoted).scriptRequest()).isEqualTo(ScriptMode.DENY),
                () -> assertThat(header(upperCase).scriptRequest()).isEqualTo(ScriptMode.DENY),
                () -> assertThat(header(body).scriptRequest()).isEqualTo(ScriptMode.DENY));
    }

    @Test
    @DisplayName("a scripts directive nested in a conditional group has no effect")
    void conditionalScriptsDirectiveDoesNotRequestMode() {
        final ModelLoads.Load load = ModelLoads.load(
                "app.xini", "#xini 1\n#if DEBUG\n#scripts allow\n#endif\nx = ${ 1 }\n",
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW)));

        assertAll(
                () -> assertThat(header(load).scriptRequest()).isEqualTo(ScriptMode.DENY),
                () -> assertThat(header(load).hasScriptRequest()).isFalse(),
                () -> assertThat(load.evaluator().get(XiniModelQueries.SCRIPT_MODE, file(load)).effective())
                        .isEqualTo(ScriptMode.DENY));
    }

    @Test
    @DisplayName("an interim conditional parse error keeps a later scripts directive fail-safe")
    void scriptsDirectiveAfterConditionalGroupIsFailSafe() {
        final ModelLoads.Load load = ModelLoads.load("app.xini",
                "#xini 1\n#if A\n#endif\n#scripts allow\nx = ${ 1 }\n",
                options -> options.withScriptCeiling(ScriptCeiling.of(ScriptMode.ALLOW)));

        assertAll(
                () -> assertThat(header(load).scriptRequest()).isEqualTo(ScriptMode.DENY),
                () -> assertThat(header(load).hasScriptRequest()).isFalse(),
                () -> assertThat(load.evaluator().get(XiniModelQueries.SCRIPT_MODE, file(load)).effective())
                        .isEqualTo(ScriptMode.DENY));
    }

    @Test
    @DisplayName("a malformed marker stays at XINI level and permits the first valid scripts request")
    void malformedMarkerKeepsXiniHeaderFacts() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "#xini 01\n#scripts allow\nx = 1\n");
        final XiniHeader header = header(load);

        assertAll(
                () -> assertThat(header.hasMarker()).isFalse(),
                () -> assertThat(header.versionMajor()).isEqualTo(1),
                () -> assertThat(header.scriptRequest()).isEqualTo(ScriptMode.ALLOW),
                () -> assertThat(load.evaluator().get(XiniModelQueries.FILE_ENTRIES, file(load)).paths()).hasSize(1),
                () -> assertThat(codes(load)).containsExactly("XINI0002"));
    }

    @Test
    @DisplayName("unsupported versions define no request and contribute no entries")
    void unsupportedVersionContributesNothing() {
        final ModelLoads.Load load = ModelLoads.load(
                "app.xini", "#xini 2\n#scripts allow\nx = ${ 1 }\n");
        final FileKey file = file(load);

        assertAll(
                () -> assertThat(header(load).scriptRequest()).isEqualTo(ScriptMode.DENY),
                () -> assertThat(load.evaluator().get(XiniModelQueries.FILE_ENTRIES, file).paths()).isEmpty(),
                () -> assertThat(codes(load)).containsExactly("XINI0001"));
    }

    @Test
    @DisplayName("an unsupported version retains parse diagnostics while contributing no model entries")
    void unsupportedVersionRetainsParseDiagnostics() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "#xini 2\n#scripts allow\nx = [1,\n[[[\n= 3\n");

        assertAll(
                () -> assertThat(load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key()).entries()).isEmpty(),
                () -> assertThat(load.evaluator().accumulated(
                        XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS))
                        .extracting(diagnostic -> diagnostic.code().id()).containsExactly("XINI1010", "XINI0001"));
    }

    @Test
    @DisplayName("marker requirements apply only to extension-selected XINI level")
    void markerRequirementAndForcedLevels() {
        final ModelLoads.Load required = ModelLoads.load(
                "app.xini", "x = 1\n", options -> options.withMarkerRequired(true));
        final ModelLoads.Load forcedXini = ModelLoads.load("app.ini", "x = 1\n",
                options -> options.withForcedLevel(XiniLevel.XINI).withMarkerRequired(true));
        final ModelLoads.Load forcedIni = ModelLoads.load("app.xini", "#xini 1\nx = ${ 1 }\n",
                options -> options.withForcedLevel(XiniLevel.INI));

        assertAll(
                () -> assertThat(codes(required)).containsExactly("XINI0006"),
                () -> assertThat(codes(forcedXini)).isEmpty(),
                () -> assertThat(header(forcedXini).level()).isEqualTo(XiniLevel.XINI),
                () -> assertThat(header(forcedIni)).isEqualTo(XiniHeader.ini()),
                () -> assertThat(codes(forcedIni)).containsExactly("XINI0007"));
    }

    @Test
    @DisplayName("the missing-marker lint obeys the evaluator diagnostic policy")
    void missingMarkerLintCanBeAllowed() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "x = 1\n");
        final DiagnosticPolicy policy = DiagnosticPolicy.builder()
                .level("missing-marker", LintLevel.ALLOW)
                .build();
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .diagnosticPolicy(policy)
                .input(XiniModelQueries.LOAD_OPTIONS, load.key(), load.options())
                .build();
        final FileKey file = new FileKey(load.key(), load.key().root());

        assertThat(evaluator.get(XiniModelQueries.HEADER, file).hasMarker()).isFalse();
        assertThat(evaluator.accumulated(XiniModelQueries.HEADER, file, Accumulator.DIAGNOSTICS)).isEmpty();
    }

    @Test
    @DisplayName("a header reader polls cancellation while scanning direct directives")
    void cancellationIsObserved() {
        final String source = "#xini 1\n" + "#define A 1\n".repeat(1_024);
        final XiniDocument document = XiniDocument.parse("app.xini", source);
        final ModelLoads.Load load = ModelLoads.load("app.xini", source);
        final AtomicInteger polls = new AtomicInteger();

        assertThatThrownBy(() -> HeaderReader.read(document, load.options(), Diagnostics.create(),
                () -> polls.incrementAndGet() >= 2))
                .isInstanceOf(CancelledException.class);
        assertThat(polls.get()).isEqualTo(2);
    }

    @Test
    @DisplayName("a retained byte-order mark preserves marker facts and unknown files use the INI poison header")
    void byteOrderMarkAndUnknownFile() {
        final ModelLoads.Load load = seededLoad("﻿#xini 1\n");
        final ModelLoads.Load missing = seededLoad("﻿x = 1\n");
        final XiniDocument markedDocument = load.evaluator().get(XiniModelQueries.DOCUMENT, file(load));
        final FileKey unknown = new FileKey(load.key(), ResourceId.parse("mem:/unknown.xini"));
        final var missingDiagnostics = missing.evaluator().accumulated(
                XiniModelQueries.HEADER, file(missing), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(header(load).hasMarker()).isTrue(),
                () -> assertThat(header(load).versionMajor()).isEqualTo(1),
                () -> assertThat(markedDocument.detection().markerStart()).isEqualTo(1),
                () -> assertThat(markedDocument.detection().markerEnd()).isEqualTo(8),
                () -> assertThat(missingDiagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI0005"),
                () -> assertThat(missingDiagnostics.getFirst().anchorSpan().range().start()).isZero(),
                () -> assertThat(load.evaluator().get(XiniModelQueries.HEADER, unknown)).isEqualTo(XiniHeader.ini()),
                () -> assertThat(load.evaluator().accumulated(
                        XiniModelQueries.HEADER, unknown, Accumulator.DIAGNOSTICS)).isEmpty());
    }

    /**
     * Supplies text directly so a leading byte-order-mark character remains in the parsed source.
     *
     * @param text complete source text
     * @return load fixture with retained text
     */
    @NotNull
    private static ModelLoads.Load seededLoad(@NotNull final String text) {
        final ResourceId resource = ResourceId.parse("mem:/app.xini");
        final XiniFileImage image = XiniFileImage.ofText(resource, OriginKind.HOST,
                new LoadResult.Loaded(SourceText.of("mem:/app.xini", text), StandardCharsets.UTF_8, false));
        return ModelLoads.seeded("app.xini", image, options -> options);
    }

    /**
     * Returns the root file key of one load.
     *
     * @param load load fixture
     * @return root file key
     */
    @NotNull
    private static FileKey file(@NotNull final ModelLoads.Load load) {
        return new FileKey(load.key(), load.key().root());
    }

    /**
     * Demands and returns root header facts.
     *
     * @param load load fixture
     * @return interpreted root header
     */
    @NotNull
    private static XiniHeader header(@NotNull final ModelLoads.Load load) {
        return load.evaluator().get(XiniModelQueries.HEADER, file(load));
    }

    /**
     * Returns diagnostic ids accumulated by the header query.
     *
     * @param load load fixture
     * @return ids in emission order
     */
    @NotNull
    private static List<String> codes(@NotNull final ModelLoads.Load load) {
        return load.evaluator().accumulated(
                        XiniModelQueries.HEADER, file(load), Accumulator.DIAGNOSTICS).stream()
                .map(diagnostic -> diagnostic.code().id()).toList();
    }
}
