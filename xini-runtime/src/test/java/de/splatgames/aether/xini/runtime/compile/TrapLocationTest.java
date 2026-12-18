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

package de.splatgames.aether.xini.runtime.compile;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.GuestFrame;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

/**
 * Verifies where a trap is located and which calls its stack names.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TrapLocationTest {

    /**
     * Unit declarations before the script block.
     */
    @NotNull
    private static final String UNITS = "unit Health: int { hp = 1, heart = 2hp }";

    /**
     * Functions the bodies use.
     */
    @NotNull
    private static final String ITEMS = "fn one(x: int) -> int { x }"
            + " fn over(x: int) -> int { x + 2147483647 }"
            + " fn outer(x: int) -> int { 1 + over(x) } fn apply(f: fn(int) -> int) -> int { f(1) }\n";

    @ParameterizedTest(name = "{0}")
    @DisplayName("a trap stands at its operator, and outer frames at their calls")
    @CsvSource(delimiter = '~', textBlock = """
            one(1) + 2147483647     ~ one(1) + 2147483647 ~ <main>
            2147483647 + one(1)     ~ 2147483647 + one(1) ~ <main>
            one(one(1) / 0)                  ~ one(1) / 0                   ~ <main>
            over(1)                          ~ x + 2147483647      ~ over, <main> at over(1)
            one(over(1))                     ~ x + 2147483647      ~ over, <main> at over(1)
            one(1) + outer(2)                ~ x + 2147483647      ~ over, outer at over(x), <main> at outer(2)
            let f = |x: int| x / 0; one(1) + f(1) ~ x / 0                   ~ <closure>, <main> at f(1)
            apply(|x| x / 0) ~ x / 0 ~ <closure>, apply at f(1), <main> at apply(|x| x / 0)
            apply(over)                      ~ x + 2147483647      ~ <closure>, apply at f(1), <main> at apply(over)
            let v = Health::MAX; one(1) + (v + 1hp).count() ~ v + 1hp ~ <main>
            one(Health::MAX.count().heart.count()) ~ Health::MAX.count().heart ~ <main>
            one(Health::heart(Health::MAX.count()).count()) ~ Health::heart(Health::MAX.count()) ~ <main>
            let s = (-1).KB; 1               ~ (-1).KB             ~ <main>
            let n: int = 2147483647; n.heart / 1hp ~ n.heart ~ <main>
            """)
    void locatesTraps(@NotNull final String body, @NotNull final String location, @NotNull final String frames) {
        final Program program = Program.withUnits(UNITS, ITEMS + "fn t() -> int { " + body + " }");
        final XiniTrap trap = assertThatExceptionOfType(XiniTrap.class)
                .isThrownBy(() -> program.run(ExecutionContext.create())).actual();

        assertThat(program.at(trap.location())).isEqualTo(location);
        assertThat(String.join(", ", callers(program, trap))).isEqualTo(frames);
    }

    @Test
    @DisplayName("a call from the host appears in the stack without a location")
    void locatesTrapsOfHostCalls() {
        final Program program = Program.of(ITEMS);
        final XiniTrap trap = assertThatExceptionOfType(XiniTrap.class)
                .isThrownBy(() -> ClosureBackend.create(program).compileFunction(program.item("outer"))
                        .call(ExecutionContext.create(), CompileSupport.ENVIRONMENT, List.of(XiniValue.of(1))))
                .actual();

        assertThat(program.at(trap.location())).isEqualTo("x + 2147483647");
        assertThat(callers(program, trap)).containsExactly("over", "outer at over(x)", "<main>");
    }

    /**
     * Writes the frames of a trap; the innermost one without its position, which the location of the trap tells.
     *
     * @param program program that trapped
     * @param trap trap
     * @return one text per frame
     */
    @NotNull
    private static List<String> callers(@NotNull final Program program, @NotNull final XiniTrap trap) {
        final List<GuestFrame> frames = trap.guestStack().frames();
        return frames.stream().map(frame -> frame == frames.getFirst() || frame.location() == null
                ? frame.functionName() : frame.functionName() + " at " + program.at(frame.location())).toList();
    }
}
