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

import de.splatgames.aether.xini.event.XiniSubscription;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests listeners that use the configuration they listen to.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class ListenerReentrancyTest {

    @Test
    @DisplayName("a write in a listener returns first and is delivered after the current change")
    void writeInListenerIsDeliveredAfterwards() {
        final XiniConfig config = Xini.parse("#xini 1\na = 1\nb = 1\n");
        final List<String> log = new ArrayList<>();
        config.onChange("a", change -> {
            log.add("first enters " + change.changedPaths());
            config.set("b", 2);
            log.add("first leaves with b=" + config.getInt("b"));
        });
        config.onChange(change -> log.add("second " + change.changedPaths()
                + " b=" + change.current().getInt("b")));

        config.set("a", 2);

        assertThat(log).containsExactly("first enters [a]", "first leaves with b=2", "second [a] b=1",
                "second [b] b=2");
    }

    @Test
    @DisplayName("a chain of 5,000 writes does not deepen the stack")
    void chainOfWritesKeepsStackFlat() {
        final XiniConfig config = Xini.parse("#xini 1\nvolatile n = 0\n");
        final AtomicInteger smallest = new AtomicInteger(Integer.MAX_VALUE);
        final AtomicInteger deepest = new AtomicInteger();
        config.onChange(change -> {
            final int depth = (int) (long) StackWalker.getInstance().walk(frames -> frames.count());
            smallest.accumulateAndGet(depth, Math::min);
            deepest.accumulateAndGet(depth, Math::max);
            final int value = change.current().getInt("n");
            if (value < 5_000) {
                config.set("n", value + 1);
            }
        });

        config.set("n", 1);

        assertAll(
                () -> assertThat(config.getInt("n")).isEqualTo(5_000),
                () -> assertThat(deepest.get()).isEqualTo(smallest.get()));
    }

    @Test
    @DisplayName("a listener may edit, register and close; a new listener misses what is already published")
    void listenerEditsRegistersAndCloses() {
        final XiniConfig config = Xini.parse("#xini 1\na = 1\nb = 1\nc = 1\n");
        final List<String> log = new ArrayList<>();
        final List<XiniSubscription> own = new ArrayList<>();
        own.add(config.onChange(change -> {
            log.add("outer " + change.changedPaths());
            config.edit(tx -> {
                tx.set("b", 2);
                tx.set("c", 2);
            });
            config.onChange(later -> log.add("inner " + later.changedPaths()));
            own.getFirst().close();
        }));
        config.onChange(change -> log.add("last " + change.changedPaths()));

        config.set("a", 2);
        config.set("a", 3);

        assertThat(log).containsExactly("outer [a]", "last [a]", "last [b, c]", "last [a]", "inner [a]");
    }
}
