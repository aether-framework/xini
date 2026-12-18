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
import de.splatgames.aether.xini.runtime.KeyWrite;
import de.splatgames.aether.xini.runtime.ScriptLimits;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.host.ScriptPolicy;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests host calls of section functions over the production queries: a {@code mut fn} collects its writes, recursion
 * shares one log, arguments are adapted before anything runs, and a pure function runs as a plain call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class MutFunctionTest {

    /**
     * The pool of the examples, with a {@code mut fn} that returns the old size.
     */
    @NotNull
    private static final String POOL = LoadFixture.ALLOW + """

            [pool]
            volatile current: int = 0
            volatile label: string = "small"
            max: int = 64
            mut fn resize(target: int) -> int {
                let old = self.current;
                self.current = target;
                old
            }
            mut fn crash(target: int) -> int {
                self.current = target;
                self.label = "big";
                target / (self.current - target)
            }
            fn twice(x: int) -> int = x * 2
            """;

    @Test
    @DisplayName("resize(32) returns the old size 0 and writes pool.current = 32")
    void resizes() {
        try (LoadFixture load = LoadFixture.withPolicy(writes(), "app.xini", POOL)) {
            assertThat(load.errors()).isEmpty();

            final ScriptOutcome outcome = call(load, "pool.resize", XiniValue.of(32));

            assertAll(
                    () -> assertThat(show(outcome)).isEqualTo("0"),
                    () -> assertThat(outcome.writes())
                            .containsExactly(new KeyWrite(XiniPath.parse("pool.current"), XiniValue.of(32), false)));
        }
    }

    @Test
    @DisplayName("a mut fn that writes two keys and then divides by zero traps with XINI3002 and writes nothing")
    void rollsBackATrap() {
        try (LoadFixture load = LoadFixture.withPolicy(writes(), "app.xini", POOL)) {
            final ScriptOutcome outcome = call(load, "pool.crash", XiniValue.of(5));

            assertAll(
                    () -> assertThat(show(outcome)).startsWith("XINI3002 "),
                    () -> assertThat(outcome.writes()).isEmpty());
        }
    }

    @Test
    @DisplayName("without a write grant the mut fn is refused with XINI3021 before it runs")
    void refusesWithoutGrant() {
        try (LoadFixture load = LoadFixture.withPolicy(ScriptPolicy.allow().build(), "app.xini", POOL)) {
            final ScriptOutcome outcome = call(load, "pool.resize", XiniValue.of(32));

            assertAll(
                    () -> assertThat(show(outcome)).startsWith("XINI3021 "),
                    () -> assertThat(outcome.stats().steps()).isEqualTo(0L),
                    () -> assertThat(outcome.writes()).isEmpty());
        }
    }

    @Test
    @DisplayName("a recursion down to 0 leaves k = 0 in the log; at the call depth limit XINI3012 and no writes")
    void recursesOnOneLog() {
        try (LoadFixture load = LoadFixture.withPolicy(writes(), "app.xini", LoadFixture.ALLOW + """

                [r]
                volatile k: int = 99
                mut fn down(n: int) {
                    self.k = n;
                    if n > 0 {
                        self.down(n - 1);
                    }
                }
                """)) {
            assertThat(load.errors()).isEmpty();

            final ScriptOutcome done = call(load, "r.down", XiniValue.of(10));
            final ScriptOutcome deep = load.run(ExecutionRequest.call(XiniPath.parse("r.down"),
                    List.of(XiniValue.of(10))).withLimits(ScriptLimits.defaults().withMaxCallDepth(5)));

            assertAll(
                    () -> assertThat(show(done)).isEqualTo("nothing"),
                    () -> assertThat(done.writes())
                            .containsExactly(new KeyWrite(XiniPath.parse("r.k"), XiniValue.of(0), false)),
                    () -> assertThat(show(deep)).startsWith("XINI3012 "),
                    () -> assertThat(deep.writes()).isEmpty());
        }
    }

    @Test
    @DisplayName("an int argument is adapted to a long parameter; a wrong arity throws before anything runs")
    void adaptsArguments() {
        try (LoadFixture load = LoadFixture.withPolicy(writes(), "app.xini", LoadFixture.ALLOW + """

                [t]
                volatile total: long = 1
                mut fn grow(by: long) {
                    self.total = self.total + by;
                }
                """)) {
            assertThat(load.errors()).isEmpty();

            final ScriptOutcome grown = call(load, "t.grow", XiniValue.of(5));

            assertAll(
                    () -> assertThat(grown.writes())
                            .containsExactly(new KeyWrite(XiniPath.parse("t.total"), XiniValue.of(6L), false)),
                    () -> assertThatThrownBy(() -> call(load, "t.grow"))
                            .isInstanceOf(IllegalArgumentException.class)
                            .hasMessageContaining("takes 1 arguments, not 0"));
        }
    }

    @Test
    @DisplayName("a section fn that writes nothing runs as a pure call with no writes")
    void runsPureFunctions() {
        try (LoadFixture load = LoadFixture.of("app.xini", POOL)) {
            final ScriptOutcome outcome = call(load, "pool.twice", XiniValue.of(2));

            assertAll(
                    () -> assertThat(show(outcome)).isEqualTo("4"),
                    () -> assertThat(outcome.writes()).isEmpty(),
                    () -> assertThat(load.program.writeTargets(XiniPath.parse("pool.twice"))).isEmpty());
        }
    }

    @Test
    @DisplayName("self.opt = None on an optional key writes an absent value; the key reads None afterwards")
    void writesNoneToAnOptionalKey() {
        try (LoadFixture load = LoadFixture.withPolicy(writes(), "app.xini", LoadFixture.ALLOW + """

                [o]
                volatile opt: int? = 5
                mut fn clear() -> boolean {
                    self.opt = None;
                    match self.opt {
                        None => true,
                        Some(_) => false,
                    }
                }
                """)) {
            assertThat(load.errors()).isEmpty();

            final ScriptOutcome outcome = call(load, "o.clear");

            assertAll(
                    () -> assertThat(show(outcome)).isEqualTo("true"),
                    () -> assertThat(outcome.writes())
                            .containsExactly(new KeyWrite(XiniPath.parse("o.opt"), null, false)));
        }
    }

    @Test
    @DisplayName("a write to a local key is refused by the checker as not writable, never at run time")
    void refusesALocalKey() {
        try (LoadFixture load = LoadFixture.withPolicy(writes(), "app.xini", LoadFixture.ALLOW + """

                [l]
                local hidden: int = 1
                volatile shown: int = 2
                mut fn poke() {
                    self.hidden = 3;
                }
                """)) {
            assertThat(load.errors()).anyMatch(error -> error.contains("XINI2605"));
        }
    }

    /**
     * Returns a policy that grants every write.
     *
     * @return the policy
     */
    @NotNull
    static ScriptPolicy writes() {
        return ScriptPolicy.allow().allowWrites().build();
    }

    /**
     * Calls a function of a load.
     *
     * @param load the load
     * @param function dotted path
     * @param arguments arguments
     * @return the outcome
     */
    @NotNull
    static ScriptOutcome call(@NotNull final LoadFixture load, @NotNull final String function,
                              @NotNull final XiniValue... arguments) {
        return load.run(ExecutionRequest.call(XiniPath.parse(function), List.of(arguments)));
    }

    /**
     * Describes an outcome by its value, its error or its code and message.
     *
     * @param outcome the outcome
     * @return the description
     */
    @NotNull
    static String show(@NotNull final ScriptOutcome outcome) {
        return switch (outcome) {
            case ScriptOutcome.Value value -> value.value().text();
            case ScriptOutcome.Nothing _ -> "nothing";
            case ScriptOutcome.ReturnedError error -> "error " + error.error().text();
            case ScriptOutcome.Trapped trapped -> trapped.failure().code().id() + " " + trapped.failure().message();
        };
    }
}
