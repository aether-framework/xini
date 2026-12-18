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

import de.splatgames.aether.nodes.pipeline.query.Accumulator;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.nodes.syntax.SyntaxDump;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.header.XiniHeader;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.XiniLanguage;
import de.splatgames.aether.xini.syntax.XiniParse;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies agreement between syntax-only header-controlled structure and model header interpretation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WhenHeaderAllowsAgreementTest {

    /**
     * Compares every decisive direct-header shape and pins the unsupported-version exception.
     */
    @Test
    @DisplayName("header-controlled syntax mirrors the model request except for unsupported versions")
    void parserAndModelAgree() {
        final String body = "x = ${ 1 + 2 }\n";
        final List<Case> cases = List.of(
                new Case("valid allow", "#xini 1\n#scripts allow\n" + body, true, true),
                new Case("definition before allow", "#xini 1\n#define A\n#scripts allow\n" + body, true, true),
                new Case("reserved directive before allow", "#xini 1\n#pragma once\n#scripts allow\n" + body,
                        true, true),
                new Case("malformed definition before allow", "#xini 1\n#define\n#scripts allow\n" + body,
                        true, true),
                new Case("text request", "#xini 1\n#scripts text\n" + body, false, false),
                new Case("first request wins", "#xini 1\n#scripts deny\n#scripts allow\n" + body,
                        false, false),
                new Case("malformed request", "#xini 1\n#scripts maybe\n#scripts allow\n" + body,
                        false, false),
                new Case("extra request argument", "#xini 1\n#scripts allow extra\n" + body,
                        false, false),
                new Case("quoted request argument", "#xini 1\n#scripts \"allow\"\n" + body,
                        false, false),
                new Case("conditional request", "#xini 1\n#if A\n#scripts allow\n#endif\n" + body,
                        false, false),
                new Case("conditional obstacle", "#xini 1\n#if A\n#endif\n#scripts allow\n" + body,
                        false, false),
                new Case("body request", "#xini 1\nx = 1\n#scripts allow\n" + body, false, false),
                new Case("malformed marker", "#xini 01\n#scripts allow\n" + body, true, true),
                new Case("unsupported marker", "#xini 2\n#scripts allow\n" + body, true, false),
                new Case("missing marker", "#scripts allow\n" + body, true, true));

        for (final Case testCase : cases) {
            final boolean structured = structured(testCase.source());
            final ModelLoads.Load load = ModelLoads.load("app.xini", testCase.source());
            final boolean requested = header(load).scriptRequest() == ScriptMode.ALLOW;
            assertThat(structured).as(testCase.name() + " parser").isEqualTo(testCase.structured());
            assertThat(requested).as(testCase.name() + " model").isEqualTo(testCase.modelAllows());
        }
    }

    /**
     * Pins the marker-less extension diagnostic at the first source position.
     */
    @Test
    @DisplayName("every marker-less xini extension load reports XINI0005 at 1:1")
    void markerlessExtensionReportsAtStart() {
        final ModelLoads.Load load = ModelLoads.load("app.xini", "script { fn f() = 1; }\n");
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.HEADER, file(load), Accumulator.DIAGNOSTICS);

        assertThat(diagnostics).singleElement().satisfies(diagnostic -> {
            assertThat(diagnostic.code().id()).isEqualTo("XINI0005");
            assertThat(diagnostic.anchorSpan().range().start()).isZero();
            assertThat(diagnostic.anchorSpan().range().end()).isZero();
        });
    }

    /**
     * Reports whether the syntax parser structured the computed body.
     *
     * @param source complete XINI source
     * @return whether the computed body was structured
     */
    private static boolean structured(@NotNull final String source) {
        final XiniParseOptions options = XiniParseOptions.defaults()
                .withScriptStructure(ScriptStructure.WHEN_HEADER_ALLOWS);
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("app.xini", source));
        final XiniParse parse = XiniLanguage.xini(options).parse(unit);
        return SyntaxDump.indented(parse.tree().root()).contains("BINARY_EXPR@");
    }

    /**
     * Returns the root file key of one model load.
     *
     * @param load model load fixture
     * @return root file key
     */
    @NotNull
    private static FileKey file(@NotNull final ModelLoads.Load load) {
        return new FileKey(load.key(), load.key().root());
    }

    /**
     * Returns interpreted header facts for one model load.
     *
     * @param load model load fixture
     * @return interpreted header
     */
    @NotNull
    private static XiniHeader header(@NotNull final ModelLoads.Load load) {
        return load.evaluator().get(XiniModelQueries.HEADER, file(load));
    }

    /**
     * Carries one agreement fixture.
     *
     * @param name assertion description
     * @param source complete source
     * @param structured expected syntax structure
     * @param modelAllows expected model request
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Case(@NotNull String name, @NotNull String source, boolean structured, boolean modelAllows) {
    }
}
