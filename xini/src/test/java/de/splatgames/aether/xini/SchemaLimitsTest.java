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

import de.splatgames.aether.xini.bind.XiniCodec;
import de.splatgames.aether.xini.bind.XiniNode;
import de.splatgames.aether.xini.bind.XiniNodeWriter;
import de.splatgames.aether.xini.exception.XiniBindException;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.read.XiniResult;
import de.splatgames.aether.xini.schema.UnknownKeys;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.schema.XiniSchema;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

/**
 * Verifies dynamic codec depth and unknown-key work bounds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SchemaLimitsTest {

    @Test
    @DisplayName("Recursive facade re-entry shares one codec depth tracker and stops before stack overflow.")
    void recursiveCodecReentryStopsAtSharedDepth() throws InterruptedException {
        final XiniConfig config = Xini.parse("#xini 1\n[node]\nvalue = 1\n");
        final XiniKey<Object> key = XiniKey.of("node", new RecursiveCodec());
        final AtomicReference<Throwable> thrown = new AtomicReference<>();
        final Thread worker = new Thread(null, () -> {
            try {
                config.get(key);
            } catch (final Throwable failure) {
                thrown.set(failure);
            }
        }, "schema-recursive-codec", 512L * 1_024L);
        worker.setDaemon(true);

        worker.start();
        final boolean joined = worker.join(Duration.ofSeconds(60));
        assertThat(joined).isTrue();
        assertThat(worker.isAlive()).isFalse();
        assertThat(thrown.get()).isInstanceOf(XiniBindException.class)
                .satisfies(failure -> assertThat(((XiniBindException) failure).code()).isEqualTo("XINI5057"));
        final XiniLoadResult loaded = Xini.loader().schema(XiniSchema.of(key))
                .tryLoad(XiniSource.text("recursive.xini", "#xini 1\n[node]\nvalue = 1\n"));
        assertThat(loaded.codes()).containsExactly("XINI5057");
    }

    @Test
    @DisplayName("Missing-key placement indexes section declarations once per validation.")
    void missingKeysDoNotRescanSectionDeclarations() {
        assertTimeoutPreemptively(Duration.ofSeconds(60), () -> {
            final XiniKey<?>[] keys = new XiniKey<?>[32_000];
            final StringBuilder text = new StringBuilder("#xini 1\n");
            for (int index = 0; index < keys.length; index++) {
                keys[index] = XiniKey.ofInt("missing" + index);
                text.append("[section").append(index).append("]\n");
            }

            final XiniResult<XiniSection> result = XiniSchema.of(keys).validate(Xini.parse(text.toString()));
            assertThat(result.codes()).hasSize(101);
            assertThat(result.codes().subList(0, 100)).allMatch("XINI5060"::equals);
            assertThat(result.codes().getLast()).isEqualTo("XINI5010");
        });
    }

    @Test
    @DisplayName("Unknown-key validation remains bounded for many entries and maximum suggestion candidates.")
    void unknownDetectionIsOnePassWithBoundedSuggestions() {
        assertTimeoutPreemptively(Duration.ofSeconds(60), () -> {
            final XiniKey<?>[] keys = new XiniKey<?>[4_096];
            for (int index = 0; index < keys.length; index++) {
                keys[index] = XiniKey.ofInt("known" + index).optional();
            }
            final StringBuilder text = new StringBuilder("#xini 1\n");
            for (int index = 0; index < 20_000; index++) {
                text.append('u').append(index).append(" = ").append(index).append('\n');
            }
            final XiniLoadResult result = Xini.loader().schema(XiniSchema.of(keys))
                    .unknownKeys(UnknownKeys.ERROR)
                    .tryLoad(XiniSource.text("large.xini", text.toString()));
            assertThat(result.hasErrors()).isTrue();
            assertThat(result.codes()).contains("XINI5063");
        });
    }

    /**
     * Codec that recursively reads its own section through the facade.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RecursiveCodec implements XiniCodec<Object> {

        /**
         * Re-enters the same codec at the same section.
         *
         * @param node section node
         * @return never returns successfully
         */
        @NotNull
        @Override
        public Object decode(@NotNull final XiniNode node) {
            return node.section().get("", this);
        }

        /**
         * Refuses the unused write direction.
         *
         * @param value application value
         * @param out destination writer
         * @throws UnsupportedOperationException always
         */
        @Override
        public void encode(@NotNull final Object value, @NotNull final XiniNodeWriter out) {
            throw new UnsupportedOperationException();
        }
    }
}
