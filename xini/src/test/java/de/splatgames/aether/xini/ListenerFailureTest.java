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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests that a failing listener harms neither the write nor other listeners.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class ListenerFailureTest {

    @Test
    @DisplayName("exceptions and errors reach the handler of the delivering thread and nothing else")
    void failuresReachTheHandler() throws Exception {
        final XiniConfig config = Xini.parse("#xini 1\na = 1\n");
        final RuntimeException exception = new IllegalStateException("listener");
        final Error error = new AssertionError("listener");
        final List<String> calls = new CopyOnWriteArrayList<>();
        final List<Throwable> handled = new CopyOnWriteArrayList<>();
        config.onChange(change -> {
            throw exception;
        });
        config.onChange(change -> {
            throw error;
        });
        config.onChange(change -> calls.add(change.toString()));

        final boolean returned = write(config, (thread, failure) -> handled.add(failure));

        assertAll(
                () -> assertThat(returned).isTrue(),
                () -> assertThat(config.getInt("a")).isEqualTo(3),
                () -> assertThat(calls).containsExactly("XiniChange[SET, 1 key, revision 1 -> 2]",
                        "XiniChange[SET, 1 key, revision 2 -> 3]"),
                () -> assertThat(handled).hasSize(4),
                () -> assertThat(handled.get(0)).isSameAs(exception),
                () -> assertThat(handled.get(1)).isSameAs(error),
                () -> assertThat(handled.get(2)).isSameAs(exception),
                () -> assertThat(handled.get(3)).isSameAs(error));
    }

    @Test
    @DisplayName("a handler that throws changes nothing")
    void throwingHandlerChangesNothing() throws Exception {
        final XiniConfig config = Xini.parse("#xini 1\na = 1\n");
        final List<String> calls = new CopyOnWriteArrayList<>();
        config.onChange(change -> {
            throw new IllegalStateException("listener");
        });
        config.onChange(change -> calls.add(change.changedPaths().toString()));

        final boolean returned = write(config, (thread, failure) -> {
            throw new IllegalStateException("handler", failure);
        });

        assertAll(
                () -> assertThat(returned).isTrue(),
                () -> assertThat(config.getInt("a")).isEqualTo(3),
                () -> assertThat(calls).containsExactly("[a]", "[a]"));
    }

    /**
     * Writes twice on an own thread with an own handler.
     *
     * @param config configuration to write
     * @param handler uncaught-exception handler of the thread
     * @return whether both writes returned normally
     * @throws InterruptedException if the test is interrupted
     */
    private static boolean write(@NotNull final XiniConfig config,
                                 @NotNull final Thread.UncaughtExceptionHandler handler) throws InterruptedException {
        final AtomicBoolean returned = new AtomicBoolean();
        final Thread writer = new Thread(() -> {
            config.set("a", 2);
            config.set("a", 3);
            returned.set(true);
        }, "listener-failure");
        writer.setDaemon(true);
        writer.setUncaughtExceptionHandler(handler);
        writer.start();
        writer.join(60_000L);
        assertThat(writer.isAlive()).isFalse();
        return returned.get();
    }
}
