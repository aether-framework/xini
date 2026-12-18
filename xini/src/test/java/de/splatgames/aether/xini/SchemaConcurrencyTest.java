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

import de.splatgames.aether.xini.schema.UnknownKeys;
import de.splatgames.aether.xini.schema.XiniKey;
import de.splatgames.aether.xini.schema.XiniSchema;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeoutException;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that immutable schemas can validate one immutable configuration concurrently.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SchemaConcurrencyTest {

    @Test
    @DisplayName("Eight workers repeatedly produce the same ordered diagnostic identifiers.")
    void sharedSchemaValidationIsDeterministicAcrossThreads()
            throws InterruptedException, ExecutionException, TimeoutException {
        final XiniConfig config = Xini.parse("#xini 1\nport = 8080\nextra = 1\n");
        final XiniSchema schema = XiniSchema.of(XiniKey.ofInt("port")
                .check(value -> value > 0, "be positive"));
        final ExecutorService executor = Executors.newFixedThreadPool(8,
                Thread.ofPlatform().daemon().name("schema-validation-", 0).factory());
        final List<Future<List<String>>> futures = new ArrayList<>();
        try {
            for (int worker = 0; worker < 8; worker++) {
                futures.add(executor.submit(() -> {
                    for (int round = 0; round < 200; round++) {
                        final List<String> result = schema.validate(config, UnknownKeys.WARN).codes();
                        assertThat(result).containsExactly("XINI5063");
                    }
                    return List.of("XINI5063");
                }));
            }
            for (final Future<List<String>> future : futures) {
                assertThat(future.get(30, java.util.concurrent.TimeUnit.SECONDS))
                        .containsExactly("XINI5063");
            }
        } finally {
            executor.shutdown();
            final boolean terminated = executor.awaitTermination(
                    30, java.util.concurrent.TimeUnit.SECONDS);
            final boolean stopped;
            if (terminated) {
                stopped = true;
            } else {
                final List<Runnable> cancelled = executor.shutdownNow();
                assertThat(cancelled).isNotNull();
                stopped = executor.awaitTermination(30, java.util.concurrent.TimeUnit.SECONDS);
            }
            assertThat(stopped).isTrue();
        }
    }
}
