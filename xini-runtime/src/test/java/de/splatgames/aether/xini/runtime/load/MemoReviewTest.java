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
import de.splatgames.aether.xini.runtime.ExecutionResponse;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Tests the memoisation of limit traps, the compilation of checks, the secrecy of frames that read dynamically,
 * overlays with several targets and the other points of the review of the cells, each from a configuration of the
 * real load.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MemoReviewTest {

    /**
     * Two keys of a section, the second reading the first, where the first needs a recursion of known size.
     */
    private static final String CHAIN = LoadFixture.ALLOW + """
            script { fn spin(n: long) -> long { if n <= 0L { 0L } else { spin(n - 1L) + 1L } } }
            [m]
            d: long = 1
            a: long = ${ spin(50L) }
            b: long = ${ self.a + self.d }
            """;

    /**
     * A key whose value grows with the length limit of the request.
     */
    private static final String GROWING = LoadFixture.ALLOW + """
            [g]
            x = "abcd"
            s: string = ${ self.x + "efgh" }
            t: string = ${ self.s + "!" }
            """;

    @Test
    @DisplayName("a trap of a step limit is never kept, for the target and for every key of the chain")
    void keepsNoStepTrap() {
        for (final long steps : new long[] {3L, 10L, 25L, 60L, 120L, 200L, 400L}) {
            try (LoadFixture load = LoadFixture.of("app.xini", CHAIN)) {
                final ExecutionRequest small = ExecutionRequest.evaluate(path("m.b"))
                        .withLimits(ScriptLimits.defaults().withMaxSteps(steps));
                final ScriptOutcome first = load.run(small);
                final ScriptOutcome second = load.read("m.b");

                assertThat(show(second)).as("default limits after %d steps", steps).isEqualTo("51");
                assertThat(show(first)).as("under %d steps", steps).satisfiesAnyOf(
                        shown -> assertThat(shown).isEqualTo("51"), shown -> assertThat(shown).startsWith("XINI3011"));
            }
        }
    }

    @Test
    @DisplayName("a limit below a changed key leaves no cell that a derived state would carry")
    void keepsNoLimitTrapAcrossDerive() {
        try (LoadFixture load = LoadFixture.of("app.xini", CHAIN)) {
            final ScriptOutcome limited = load.run(ExecutionRequest.evaluate(path("m.b"))
                    .withLimits(ScriptLimits.defaults().withMaxSteps(10L)));
            assertThat(show(limited)).startsWith("XINI3011");
            assertThat(load.cells.isSettled(path("m.b"))).isFalse();

            final String changed = CHAIN.replace("d: long = 1", "d: long = 2");
            try (LoadFixture next = load.next(List.of("m.d"), "app.xini", changed)) {
                assertThat(show(next.read("m.b"))).isEqualTo("52");
            }
        }
    }

    @Test
    @DisplayName("a trap of an allocation limit is never kept; a value once computed is served without charge")
    void keepsNoAllocationTrap() {
        try (LoadFixture load = LoadFixture.of("app.xini", GROWING)) {
            final ScriptLimits tight = ScriptLimits.defaults().withMaxLength(6);
            final ScriptOutcome first = load.run(ExecutionRequest.evaluate(path("g.t")).withLimits(tight));
            assertThat(show(first)).startsWith("XINI3013");
            assertThat(load.cells.isSettled(path("g.t"))).isFalse();
            assertThat(show(load.read("g.t"))).isEqualTo("abcdefgh!");

            final ScriptOutcome served = load.run(ExecutionRequest.evaluate(path("g.t")).withLimits(tight));
            assertThat(show(served)).isEqualTo("abcdefgh!");
        }
    }

    @Test
    @DisplayName("the order of two reads under limits does not change what either of them gives")
    void doesNotDependOnTheOrder() {
        final ScriptLimits small = ScriptLimits.defaults().withMaxSteps(60L);
        final List<String> forward;
        final List<String> backward;
        try (LoadFixture load = LoadFixture.of("app.xini", CHAIN)) {
            final String a = show(load.run(ExecutionRequest.evaluate(path("m.a")).withLimits(small)));
            final String b = show(load.run(ExecutionRequest.evaluate(path("m.b")).withLimits(small)));
            forward = List.of(a, b, show(load.read("m.a")), show(load.read("m.b")));
        }
        try (LoadFixture load = LoadFixture.of("app.xini", CHAIN)) {
            final String b = show(load.run(ExecutionRequest.evaluate(path("m.b")).withLimits(small)));
            final String a = show(load.run(ExecutionRequest.evaluate(path("m.a")).withLimits(small)));
            backward = List.of(a, b, show(load.read("m.a")), show(load.read("m.b")));
        }
        assertThat(forward.subList(2, 4)).isEqualTo(backward.subList(2, 4)).containsExactly("50", "51");
    }

    @Test
    @DisplayName("checks are compiled as checks: a boolean and a Result pass or give XINI3022")
    void compilesChecks() {
        try (LoadFixture load = LoadFixture.of("app.xini", LoadFixture.ALLOW + """
                [c]
                x: int = 1
                check okBool = self.x == 1
                check badBool = self.x == 2
                check okResult = if self.x == 1 { Ok(()) } else { Err("not one") }
                check badResult = if self.x == 2 { Ok(()) } else { Err("not two") }
                """)) {
            assertThat(load.errors()).isEmpty();

            assertThat(show(load.run(ExecutionRequest.check(List.of(path("c.okBool")))))).isEqualTo("true");
            assertThat(show(load.run(ExecutionRequest.check(List.of(path("c.okResult")))))).isEqualTo("true");
            assertThat(show(load.run(ExecutionRequest.check(List.of(path("c.badBool"))))))
                    .startsWith("XINI3022 check `c.badBool` failed");
            assertThat(show(load.run(ExecutionRequest.check(List.of(path("c.badResult"))))))
                    .isEqualTo("XINI3022 check `c.badResult` failed: not two");
        }
    }

    @Test
    @DisplayName("a check that reads a secret dynamically is secret as a whole: fail, parse and Err show nothing")
    void masksChecksThatReadSecrets() {
        try (LoadFixture load = LoadFixture.of("app.xini", LoadFixture.ALLOW + """
                [s]
                secret pw: string = "hunter2"
                check viaFail = match root.get("s.pw") { Some(Value::Text(t)) => fail(t), _ => true }
                check viaParse = match root.get("s.pw") { Some(Value::Text(t)) => t.parse<int>().is_ok(), _ => true }
                check viaErr = match root.get("s.pw") { Some(Value::Text(t)) => Err(t), _ => Ok(()) }
                """)) {
            assertThat(load.errors()).isEmpty();

            for (final String check : List.of("s.viaFail", "s.viaParse", "s.viaErr")) {
                final ScriptOutcome outcome = load.run(ExecutionRequest.check(List.of(path(check))));
                assertThat(outcome.isSecret()).as(check).isTrue();
                assertThat(outcome.toString()).as(check).doesNotContain("hunter2");
                if (outcome instanceof final ScriptOutcome.Trapped trapped) {
                    assertThat(trapped.failure().message()).as(check).doesNotContain("hunter2");
                    assertThat(trapped.failure().diagnostic().toString()).as(check).doesNotContain("hunter2");
                }
            }
        }
    }

    @Test
    @DisplayName("a chain that reads a secret key through root.get is secret in every frame, and nothing is shown")
    void masksChainsThatReadSecrets() {
        try (LoadFixture load = LoadFixture.blockedBy(_ -> false, "app.xini", LoadFixture.ALLOW + """
                [s]
                secret pw: string = "hunter2"
                mid: string = ${ self.pw }
                dyn: string = ${ match root.get("s.mid") { Some(Value::Text(t)) => fail(t), _ => "" } }
                top: string = ${ match root.get("s.dyn") { Some(Value::Text(t)) => t, _ => "" } }
                """)) {
            assertThat(load.errors()).anyMatch(error -> error.contains("XINI2506"));
            for (final String key : List.of("s.top", "s.dyn", "s.mid")) {
                final ScriptOutcome outcome = load.read(key);
                assertThat(outcome.toString()).as(key).doesNotContain("hunter2");
                if (outcome instanceof final ScriptOutcome.Trapped trapped) {
                    assertThat(trapped.failure().message()).as(key).doesNotContain("hunter2");
                }
            }
            final ScriptOutcome again = load.read("s.top");
            assertThat(again.toString()).doesNotContain("hunter2");
            assertThat(again.isSecret()).isTrue();
        }
    }

    @Test
    @DisplayName("an overlay with several targets evaluates every target under the overlay")
    void evaluatesEveryOverlaidTarget() {
        try (LoadFixture load = LoadFixture.of("app.xini", LoadFixture.ALLOW + """
                [o]
                n: int = 1
                p: int = ${ self.n + 1 }
                q: int = ${ self.n + 2 }
                """)) {
            final ExecutionResponse response = load.runAll(ExecutionRequest.evaluate(List.of(path("o.p"), path("o.q")))
                    .withOverlay(Map.of(path("o.n"), XiniValue.of(10))));
            assertThat(response.outcomes().stream().map(MemoReviewTest::show)).containsExactly("11", "12");
            assertThat(show(load.read("o.p"))).as("the overlay settled nothing").isEqualTo("2");
        }
    }

    @Test
    @DisplayName("a kept cycle trap names the cycle in the same order whichever key was read first")
    void namesCyclesCanonically() {
        final String text = LoadFixture.ALLOW + """

                x: long = ${ match root.get("y") { Some(Value::Int(v)) => v, _ => 0L } }
                y: long = ${ match root.get("x") { Some(Value::Int(v)) => v, _ => 0L } }
                """;
        final String viaX;
        final String viaY;
        try (LoadFixture load = LoadFixture.of("app.xini", text)) {
            viaX = show(load.read("x"));
            load.read("y");
        }
        try (LoadFixture load = LoadFixture.of("app.xini", text)) {
            load.read("y");
            viaY = show(load.read("x"));
        }
        assertThat(viaX).isEqualTo(viaY).isEqualTo("XINI3010 `x` needs its own value: x -> y -> x");
    }

    @Test
    @DisplayName("a constant that needs a failed constant gives XINI3024 with a note naming it")
    void notesFailedConstants() {
        try (LoadFixture load = LoadFixture.of("app.xini", LoadFixture.ALLOW
                + "\nscript {\n const D: int = 0;\n const Z: int = 10 / D;\n const W: int = Z + 1;\n}\n"
                + "[s]\nx: int = ${ 1 }\n")) {
            assertThat(load.scripts.constantFailures()).hasSize(2);
            assertThat(load.scripts.constantFailures().get(1).code().id()).isEqualTo("XINI3024");
            assertThat(load.scripts.constantFailures().get(1).message().toPlainString()).contains("`W`")
                    .contains("`Z`");
            assertThat(load.scripts.constantFailures().get(1).notes())
                    .anyMatch(note -> note.message().toPlainString().contains("`Z`"));
        }
    }

    @Test
    @DisplayName("a listing of a section is charged before it is built")
    void chargesListingsFirst() {
        final StringBuilder keys = new StringBuilder();
        for (int index = 0; index < 400; index++) {
            keys.append("k").append(index).append(" = 1\n");
        }
        try (LoadFixture load = LoadFixture.of("app.xini", LoadFixture.ALLOW + "[big]\n" + keys
                + "[probe]\nn: int = ${ root.big.keys().len() }\n")) {
            final ScriptOutcome outcome = load.run(ExecutionRequest.evaluate(path("probe.n"))
                    .withLimits(ScriptLimits.defaults().withMaxSteps(50L)));
            assertThat(show(outcome)).startsWith("XINI3011");
            assertThat(outcome.stats().steps()).isLessThanOrEqualTo(60L);
        }
    }

    @Test
    @DisplayName("an overlay value of the wrong type is rejected with the key and the expected type")
    void rejectsWrongOverlayTypes() {
        try (LoadFixture load = LoadFixture.of("app.xini", LoadFixture.ALLOW + """
                [o]
                n: int = 1
                p: int = ${ self.n + 1 }
                """)) {
            final ExecutionRequest request = ExecutionRequest.evaluate(path("o.p"))
                    .withOverlay(Map.of(path("o.n"), XiniValue.of("text")));
            assertThatThrownBy(() -> load.run(request)).isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("o.n").hasMessageContaining("int");
        }
    }

    /**
     * Describes an outcome by its value or by its code and message.
     *
     * @param outcome outcome
     * @return the text
     */
    @NotNull
    private static String show(@NotNull final ScriptOutcome outcome) {
        return switch (outcome) {
            case ScriptOutcome.Value value -> value.value().text();
            case ScriptOutcome.Nothing _ -> "nothing";
            case ScriptOutcome.ReturnedError error -> "error " + error.error().text();
            case ScriptOutcome.Trapped trapped -> trapped.failure().code().id() + " " + trapped.failure().message();
        };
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
