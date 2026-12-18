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
import de.splatgames.aether.xini.runtime.KeyWrite;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static de.splatgames.aether.xini.runtime.load.MutFunctionTest.call;
import static de.splatgames.aether.xini.runtime.load.MutFunctionTest.show;
import static de.splatgames.aether.xini.runtime.load.MutFunctionTest.writes;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests a {@code mut fn} that calls another one: both write into the one log of the outermost call, and the keys the
 * outer may write are the union over everything it can call, found once.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class NestedWritesTest {

    @Test
    @DisplayName("resize called from another mut fn writes through the shared log; each key appears once")
    void sharesTheLog() {
        try (LoadFixture load = LoadFixture.withPolicy(writes(), "app.xini", LoadFixture.ALLOW + """

                [pool]
                volatile current: int = 0
                volatile label: string = "small"
                mut fn resize(target: int) -> int {
                    let old = self.current;
                    self.current = target;
                    old
                }
                mut fn setup() -> int {
                    self.current = 4;
                    self.label = "big";
                    self.resize(32) + self.current
                }
                """)) {
            assertThat(load.errors()).isEmpty();

            final ScriptOutcome outcome = call(load, "pool.setup");

            assertAll(
                    () -> assertThat(show(outcome)).as("4 from resize, then 32 read back").isEqualTo("36"),
                    () -> assertThat(outcome.writes()).containsExactly(
                            new KeyWrite(XiniPath.parse("pool.current"), XiniValue.of(32), false),
                            new KeyWrite(XiniPath.parse("pool.label"), XiniValue.of("big"), false)));
        }
    }

    @Test
    @DisplayName("the write targets of c -> b -> a are the union, a ring ends, and the second ask walks no more")
    void collectsTargets() {
        try (LoadFixture load = LoadFixture.withPolicy(writes(), "app.xini", LoadFixture.ALLOW + """

                [w]
                volatile x: int = 0
                volatile y: int = 0
                volatile z: int = 0
                mut fn a() {
                    self.x = 1;
                }
                mut fn b() {
                    self.y = 1;
                    self.a();
                }
                mut fn c() {
                    self.z = 1;
                    self.b();
                }
                mut fn r1(n: int) {
                    self.x = n;
                    if n > 0 {
                        self.r2(n - 1);
                    }
                }
                mut fn r2(n: int) {
                    self.y = n;
                    if n > 0 {
                        self.r3(n - 1);
                    }
                }
                mut fn r3(n: int) {
                    if n > 0 {
                        self.r1(n - 1);
                    }
                }
                """)) {
            assertThat(load.errors()).isEmpty();
            final long before = load.scripts.writeTargetWalks();

            assertAll(
                    () -> assertThat(load.program.writeTargets(path("w.c")))
                            .containsExactlyInAnyOrder(path("w.x"), path("w.y"), path("w.z")),
                    () -> assertThat(load.program.writeTargets(path("w.a"))).containsExactly(path("w.x")),
                    () -> assertThat(load.program.writeTargets(path("w.r3")))
                            .containsExactlyInAnyOrder(path("w.x"), path("w.y")),
                    () -> assertThat(load.scripts.writeTargetWalks() - before).isEqualTo(3L),
                    () -> assertThat(load.program.writeTargets(path("w.c")))
                            .containsExactlyInAnyOrder(path("w.x"), path("w.y"), path("w.z")),
                    () -> assertThat(load.scripts.writeTargetWalks() - before).as("cached").isEqualTo(3L));
        }
    }

    @Test
    @DisplayName("writes of an inner mut fn that returned Err stay when the outer handles it and ends with a value")
    void keepsWritesOfAHandledErr() {
        try (LoadFixture load = LoadFixture.withPolicy(writes(), "app.xini", LoadFixture.ALLOW + """

                [p]
                volatile k: int = 0
                volatile j: int = 0
                mut fn risky() -> Result<int, string> {
                    self.j = 2;
                    Err("no")
                }
                mut fn safe() -> int {
                    self.k = 1;
                    match self.risky() {
                        Ok(v) => v,
                        Err(_) => 0,
                    }
                }
                """)) {
            assertThat(load.errors()).isEmpty();

            final ScriptOutcome outcome = call(load, "p.safe");

            assertAll(
                    () -> assertThat(show(outcome)).isEqualTo("0"),
                    () -> assertThat(outcome.writes()).containsExactly(
                            new KeyWrite(XiniPath.parse("p.k"), XiniValue.of(1), false),
                            new KeyWrite(XiniPath.parse("p.j"), XiniValue.of(2), false)));
        }
    }

    /**
     * Parses a path.
     *
     * @param text dotted path
     * @return the path
     */
    @NotNull
    private static XiniPath path(@NotNull final String text) {
        return XiniPath.parse(text);
    }
}
