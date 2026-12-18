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
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.eval.EvaluationLog;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Map;

import static de.splatgames.aether.xini.runtime.load.MutFunctionTest.call;
import static de.splatgames.aether.xini.runtime.load.MutFunctionTest.show;
import static de.splatgames.aether.xini.runtime.load.MutFunctionTest.writes;
import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests computed reads inside a mutating call: before the first write the shared cells answer and settle as for any
 * other run; after it a cell that no written key reaches still answers, and every other key is evaluated for the call
 * alone, again after each write, and never settled.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class TransactionReadsTest {

    /**
     * A pool whose free size depends on the written key, beside keys that do not.
     */
    @NotNull
    private static final String POOL = LoadFixture.ALLOW + """

            [pool]
            volatile current: int = 0
            volatile label: string = "small"
            max: int = 64
            free: int = ${ self.max - self.current }
            cap: int = ${ self.max * 2 }
            tag: string = ${ self.label + "!" }
            check fits = self.free > 60
            mut fn grow(n: int) -> int {
                self.current = n;
                self.free + self.cap
            }
            mut fn twice(a: int, b: int) -> int {
                self.current = a;
                let first = self.free;
                self.current = b;
                first * 1000 + self.free
            }
            mut fn crash() -> int {
                let before = self.free;
                self.current = 1;
                before / (self.current - 1)
            }
            mut fn late() -> string {
                self.current = 3;
                self.tag
            }
            """;

    @Test
    @DisplayName("before the first write a read settles in the shared cells and stays settled after a rollback")
    void settlesBeforeTheFirstWrite() {
        try (LoadFixture load = LoadFixture.withPolicy(writes(), "app.xini", POOL)) {
            assertThat(load.errors()).isEmpty();

            final ScriptOutcome outcome = call(load, "pool.crash");
            final boolean settled = load.cells.isSettled(path("pool.free"));
            final ScriptOutcome after = load.read("pool.free");

            assertAll(
                    () -> assertThat(show(outcome)).startsWith("XINI3002"),
                    () -> assertThat(outcome.writes()).isEmpty(),
                    () -> assertThat(settled).isTrue(),
                    () -> assertThat(show(after)).isEqualTo("64"),
                    () -> assertThat(load.cells.log().evaluations(path("pool.free"))).isEqualTo(1L));
        }
    }

    @Test
    @DisplayName("after a write the dependent key sees the write, its shared cell keeps the old value, and a clean "
            + "cell answers")
    void readsTheWriteAndHitsCleanCells() {
        try (LoadFixture load = LoadFixture.withPolicy(writes(), "app.xini", POOL)) {
            assertThat(show(load.read("pool.free"))).isEqualTo("64");
            assertThat(show(load.read("pool.cap"))).isEqualTo("128");
            final EvaluationLog log = load.cells.log();
            final long capHits = log.hits(path("pool.cap"));

            final ScriptOutcome outcome = call(load, "pool.grow", XiniValue.of(5));

            assertAll(
                    () -> assertThat(show(outcome)).as("59 + 128").isEqualTo("187"),
                    () -> assertThat(log.hits(path("pool.cap")) - capHits).isEqualTo(1L),
                    () -> assertThat(log.evaluations(path("pool.cap"))).isEqualTo(1L),
                    () -> assertThat(log.evaluations(path("pool.free"))).isEqualTo(2L),
                    () -> assertThat(show(load.read("pool.free"))).isEqualTo("64"),
                    () -> assertThat(log.evaluations(path("pool.free"))).as("the shared cell answered").isEqualTo(2L));
        }
    }

    @Test
    @DisplayName("a key first read after a write is evaluated for the call alone and not settled")
    void keepsNothingAfterAWrite() {
        try (LoadFixture load = LoadFixture.withPolicy(writes(), "app.xini", POOL)) {
            final ScriptOutcome outcome = call(load, "pool.late");

            assertAll(
                    () -> assertThat(show(outcome)).isEqualTo("small!"),
                    () -> assertThat(outcome.writes()).hasSize(1),
                    () -> assertThat(load.cells.isSettled(path("pool.tag"))).isFalse(),
                    () -> assertThat(load.cells.log().evaluations(path("pool.tag"))).isEqualTo(1L));
        }
    }

    @Test
    @DisplayName("write, read, write, read: the second read sees the second write")
    void dropsLocalValuesAtEveryWrite() {
        try (LoadFixture load = LoadFixture.withPolicy(writes(), "app.xini", POOL)) {
            final ScriptOutcome outcome = call(load, "pool.twice", XiniValue.of(5), XiniValue.of(10));

            assertAll(
                    () -> assertThat(show(outcome)).as("59 then 54").isEqualTo("59054"),
                    () -> assertThat(load.cells.isSettled(path("pool.free"))).isFalse(),
                    () -> assertThat(load.cells.log().evaluations(path("pool.free"))).isEqualTo(2L));
        }
    }

    @Test
    @DisplayName("keys settled earlier in the same call that reach the written key are evaluated again")
    void reachesPendingSettlements() {
        try (LoadFixture load = LoadFixture.withPolicy(writes(), "app.xini", LoadFixture.ALLOW + """

                [r]
                volatile k: int = 1
                a: int = ${ self.k + 1 }
                b: int = ${ self.a * 10 }
                mut fn go() -> int {
                    let before = self.b;
                    self.k = 5;
                    before + self.b
                }
                """)) {
            assertThat(load.errors()).isEmpty();

            final ScriptOutcome outcome = call(load, "r.go");

            assertAll(
                    () -> assertThat(show(outcome)).as("20 + 60").isEqualTo("80"),
                    () -> assertThat(load.cells.log().evaluations(path("r.a"))).isEqualTo(2L),
                    () -> assertThat(load.cells.log().evaluations(path("r.b"))).isEqualTo(2L),
                    () -> assertThat(show(load.read("r.b"))).as("settled before the write").isEqualTo("20"),
                    () -> assertThat(load.cells.log().evaluations(path("r.b"))).isEqualTo(2L));
        }
    }

    @Test
    @DisplayName("a check with an overlay never takes a settled cell that read an overlaid key")
    void checksTheOverlay() {
        try (LoadFixture load = LoadFixture.withPolicy(writes(), "app.xini", POOL)) {
            assertThat(show(load.read("pool.free"))).isEqualTo("64");

            final ScriptOutcome plain = load.run(ExecutionRequest.check(List.of(path("pool.fits"))));
            final ScriptOutcome overlaid = load.run(ExecutionRequest.check(List.of(path("pool.fits")))
                    .withOverlay(Map.of(path("pool.current"), XiniValue.of(10))));

            assertAll(
                    () -> assertThat(show(plain)).isEqualTo("true"),
                    () -> assertThat(show(overlaid)).startsWith("XINI3022"),
                    () -> assertThat(show(load.read("pool.free"))).isEqualTo("64"));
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
