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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.pipeline.query.IncrementalQueryEngine;
import de.splatgames.aether.nodes.pipeline.query.QueryDef;
import de.splatgames.aether.nodes.pipeline.query.Snapshot;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests what a failing fix leaves behind.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@Timeout(value = 60, unit = TimeUnit.SECONDS)
final class FixGuardTest {

    @Test
    @DisplayName("the log names a failed query and the place where it failed, without a message")
    void cause() {
        final QueryDef<String, String> query = QueryDef.<String, String>builder("test.failing", (_, key) -> {
            throw new IllegalStateException("the text " + key);
        }).build();
        final IncrementalQueryEngine engine = IncrementalQueryEngine.builder().build();
        final List<String> lines = new ArrayList<>();
        try (Snapshot snapshot = engine.snapshot(Cancellation.none())) {
            assertThat(new FixGuard(lines::add).one(() -> snapshot.get(query, "hunter2"))).isNull();
        }

        assertThat(lines).singleElement().asString().matches("a quick fix failed and is left out: "
                + "de\\.splatgames\\.aether\\.nodes\\.pipeline\\.query\\.QueryFailedException "
                + "at FixGuardTest\\.java:\\d+, "
                + "caused by java\\.lang\\.IllegalStateException at FixGuardTest\\.java:\\d+");
    }

    @Test
    @DisplayName("a fix that needs too much stack is left out like any other that fails")
    void stack() {
        final List<String> lines = new ArrayList<>();

        assertThat(new FixGuard(lines::add).holds(() -> {
            throw new StackOverflowError();
        })).isFalse();
        assertThat(lines).singleElement().asString()
                .startsWith("a quick fix failed and is left out: java.lang.StackOverflowError at FixGuardTest.java:");
    }

    @Test
    @DisplayName("a cancelled request and another error end the request")
    void passed() {
        final List<String> lines = new ArrayList<>();
        final FixGuard guard = new FixGuard(lines::add);

        assertThatThrownBy(() -> guard.one(() -> {
            throw CancelledException.shared();
        })).isInstanceOf(CancelledException.class);
        assertThatThrownBy(() -> guard.one(() -> {
            throw new AssertionError("wrong");
        })).isInstanceOf(AssertionError.class);
        assertThat(lines).isEmpty();
    }
}
