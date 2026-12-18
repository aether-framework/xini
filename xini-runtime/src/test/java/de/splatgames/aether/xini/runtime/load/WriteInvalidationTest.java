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
package de.splatgames.aether.xini.runtime.load;

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.eval.ComputedCells;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static de.splatgames.aether.xini.runtime.load.MutFunctionTest.show;
import static de.splatgames.aether.xini.runtime.load.MutFunctionTest.writes;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests the commit of a call's writes: the next state drops exactly the transitive readers of the written keys and
 * keeps every other settled cell.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class WriteInvalidationTest {

    @Test
    @DisplayName("a commit drops the transitive readers of the written key and keeps an unrelated cell")
    void dropsTheReaders() {
        try (LoadFixture load = LoadFixture.withPolicy(writes(), "app.xini", LoadFixture.ALLOW + """

                [r]
                volatile k: int = 1
                other: int = 7
                a: int = ${ self.k + 1 }
                b: int = ${ self.a * 10 }
                c: long = ${ match self.get("k") { Some(Value::Int(v)) => v * 100L, _ => 0L } }
                u: int = ${ self.other * 3 }
                mut fn set(n: int) {
                    self.k = n;
                }
                """); Transactions states = new Transactions(load)) {
            assertThat(load.errors()).isEmpty();
            for (final String key : new String[] {"r.b", "r.c", "r.u"}) {
                assertThat(states.read(key)).isNotNull();
            }
            final long hits = load.cells.log().hits(path("r.u"));

            final ScriptOutcome outcome = states.call("r.set", XiniValue.of(4));
            final ComputedCells next = states.cells();

            assertAll(
                    () -> assertThat(show(outcome)).isEqualTo("nothing"),
                    () -> assertThat(next.isSettled(path("r.a"))).isFalse(),
                    () -> assertThat(next.isSettled(path("r.b"))).isFalse(),
                    () -> assertThat(next.isSettled(path("r.c"))).as("read by get").isFalse(),
                    () -> assertThat(next.isSettled(path("r.u"))).isTrue(),
                    () -> assertThat(show(states.read("r.b"))).isEqualTo("50"),
                    () -> assertThat(show(states.read("r.c"))).isEqualTo("400"),
                    () -> assertThat(show(states.read("r.u"))).isEqualTo("21"),
                    () -> assertThat(next.log().hits(path("r.u")) - hits).isEqualTo(1L),
                    () -> assertThat(next.log().evaluations(path("r.u"))).isEqualTo(1L));
        }
    }

    @Test
    @DisplayName("a trapped call commits nothing and every cell stays")
    void keepsEverythingAfterATrap() {
        try (LoadFixture load = LoadFixture.withPolicy(writes(), "app.xini", LoadFixture.ALLOW + """

                [r]
                volatile k: int = 1
                a: int = ${ self.k + 1 }
                mut fn crash() -> int {
                    self.k = 0;
                    1 / self.k
                }
                """); Transactions states = new Transactions(load)) {
            assertThat(show(states.read("r.a"))).isEqualTo("2");

            final ScriptOutcome outcome = states.call("r.crash");

            assertAll(
                    () -> assertThat(show(outcome)).startsWith("XINI3002"),
                    () -> assertThat(states.cells()).isSameAs(load.cells),
                    () -> assertThat(show(states.read("r.a"))).isEqualTo("2"),
                    () -> assertThat(load.cells.log().evaluations(path("r.a"))).isEqualTo(1L));
        }
    }

    /**
     * Parses a dotted path.
     *
     * @param text the path
     * @return the path
     */
    @NotNull
    private static XiniPath path(@NotNull final String text) {
        return XiniPath.parse(text);
    }
}
