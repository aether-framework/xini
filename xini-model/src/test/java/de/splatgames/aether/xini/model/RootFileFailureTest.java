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
import de.splatgames.aether.nodes.pipeline.query.QueryEvaluator;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.nodes.source.resource.ResourceLookup;
import de.splatgames.aether.nodes.source.resource.ResourceResolver;
import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import de.splatgames.aether.xini.model.load.XiniResolvers;
import de.splatgames.aether.xini.model.query.LoadKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies non-throwing root load failures.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class RootFileFailureTest {
    @Test
    @DisplayName("a missing root returns a failed snapshot and one model diagnostic")
    void missingRoot() {
        final LoadKey key = LoadKey.of(ResourceId.parse("mem:/missing.ini"));
        final XiniLoadOptions options = XiniLoadOptions.of(
                XiniResolvers.snapshot(ResourceResolvers.denyAll()));
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, options).build();
        final XiniResolvedSnapshot snapshot = evaluator.get(XiniModelQueries.SNAPSHOT, key);
        final var diagnostics = evaluator.accumulated(
                XiniModelQueries.MODEL_CHECK, key, Accumulator.DIAGNOSTICS);
        assertAll(
                () -> assertThat(snapshot.isLoaded()).isFalse(),
                () -> assertThat(snapshot.entries()).isEmpty(),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI1405"),
                () -> assertThat(diagnostics.getFirst().labels()).isEmpty(),
                () -> assertThat(diagnostics.getFirst().message().toPlainString())
                        .isEqualTo("file mem:/missing.ini cannot be read: resource access is not permitted"));
    }

    @Test
    @DisplayName("malformed root bytes do not expose their contents in a diagnostic")
    void malformedRootDoesNotExposeBytes() {
        final SourceLoader decoder = XiniResolvers.decoder(StandardCharsets.UTF_8, 8);
        final ResourceResolver resolver = XiniResolvers.memory(
                Map.of("bad.ini", new byte[]{'a', '=', (byte) 0xC3, '('}), decoder);
        final var resources = XiniResolvers.snapshot(resolver);
        final ResourceId root = ((ResourceLookup.Found) resources.resolve("bad.ini", null)).resource();
        final LoadKey key = LoadKey.of(root);
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, XiniLoadOptions.of(resources))
                .build();

        final var diagnostics = evaluator.accumulated(XiniModelQueries.MODEL_CHECK, key, Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(diagnostics.getFirst().message().toPlainString())
                        .isEqualTo("malformed UTF-8 input at byte 2"),
                () -> assertThat(diagnostics.getFirst().labels()).isEmpty(),
                () -> assertThat(diagnostics.getFirst().toString()).doesNotContain("C3"));
    }

    @Test
    @DisplayName("an unreadable long file name retains the distinguishing suffix")
    void longMissingRootRetainsItsSuffix() {
        final LoadKey key = LoadKey.of(ResourceId.parse(
                "mem:/configuration/environments/production/europe-west/services/gateway/application-settings.ini"));
        final XiniLoadOptions options = XiniLoadOptions.of(
                XiniResolvers.snapshot(ResourceResolvers.denyAll()));
        final QueryEvaluator evaluator = QueryEvaluator.builder()
                .input(XiniModelQueries.LOAD_OPTIONS, key, options).build();

        evaluator.get(XiniModelQueries.SNAPSHOT, key);
        final var diagnostics = evaluator.accumulated(
                XiniModelQueries.MODEL_CHECK, key, Accumulator.DIAGNOSTICS);

        assertThat(diagnostics.getFirst().message().toPlainString())
                .startsWith("file ...")
                .endsWith("gateway/application-settings.ini cannot be read: resource access is not permitted");
    }
}
