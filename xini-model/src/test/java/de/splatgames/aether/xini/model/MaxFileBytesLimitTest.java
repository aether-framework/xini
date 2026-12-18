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
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies exact root byte-limit behavior.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MaxFileBytesLimitTest {
    @Test
    @DisplayName("an oversized root fails without parsing a partial file")
    void oversizedRootFails() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "a=12345\n",
                options -> options.withLimits(options.limits().withMaxFileBytes(4)));
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);
        assertAll(
                () -> assertThat(snapshot.isLoaded()).isFalse(),
                () -> assertThat(snapshot.isTruncated()).isFalse(),
                () -> assertThat(snapshot.entries()).isEmpty(),
                () -> assertThat(diagnostics).extracting(diagnostic -> diagnostic.code().id())
                        .containsExactly("XINI1409"),
                () -> assertThat(diagnostics.getFirst().message().toPlainString())
                        .isEqualTo("file mem:/app.ini is larger than 4 bytes"));
    }

    @Test
    @DisplayName("a root exactly at the model byte limit loads")
    void exactModelLimitLoads() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "a=123456\n", 9,
                options -> options.withLimits(options.limits().withMaxFileBytes(9)));

        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());

        assertThat(snapshot.find(de.splatgames.aether.xini.model.path.XiniPath.of("a")).value().text())
                .isEqualTo("123456");
    }

    @Test
    @DisplayName("a decoder that accepts the root cannot bypass the model byte limit")
    void modelLimitRejectsAnAcceptedDecoderRoot() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "a=123456\n", 9,
                options -> options.withLimits(options.limits().withMaxFileBytes(8)));
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertThat(diagnostics.getFirst().message().toPlainString())
                .isEqualTo("file mem:/app.ini is larger than 8 bytes");
    }

    @Test
    @DisplayName("the decoder byte limit reports the decoder-origin size failure")
    void decoderLimitReportsTooLarge() {
        final ModelLoads.Load load = ModelLoads.load("app.ini", "a=123456\n", 8,
                options -> options.withLimits(options.limits().withMaxFileBytes(9)));
        final XiniResolvedSnapshot snapshot = load.evaluator().get(XiniModelQueries.SNAPSHOT, load.key());
        final var diagnostics = load.evaluator().accumulated(
                XiniModelQueries.MODEL_CHECK, load.key(), Accumulator.DIAGNOSTICS);

        assertAll(
                () -> assertThat(snapshot.isLoaded()).isFalse(),
                () -> assertThat(diagnostics.getFirst().message().toPlainString())
                        .isEqualTo("file mem:/app.ini is larger than 8 bytes"));
    }
}
