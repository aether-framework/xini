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

package de.splatgames.aether.xini.script.internal;

import de.splatgames.aether.xini.script.internal.key.KeyLoads;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies postfix units whose receiver is a configuration path or a preprocessor symbol: the longest path is read
 * first, and what remains after it is a unit name.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
class PostfixUnitPathTest {
    /**
     * Header, symbols and unit declarations of the root file.
     */
    private static final String HEADER = """
            #xini 1
            #module app.main
            #scripts allow
            #define PORT 8080
            #define BIG 3000000000
            unit Ticks: long { t = 1, sec = 20t, minute = 60sec }
            unit Health: int { hp = 1, heart = 2hp }
            """;
    /**
     * Keys and sections that the scripts read; the script under test is the key {@code t.v}.
     */
    private static final String KEYS = """
            rounds: int = 3
            fn f() -> int = 1
            [x]
            a: int = 1
            [server]
            port: u16 = 8080
            w = ${ self.port.ms }
            [t]
            v = ${ %s }
            """;

    /**
     * Describes the key {@code t.v} whose script is the given expression.
     *
     * @param expression the expression
     * @return its type, or its diagnostics
     */
    @NotNull
    private static String verdict(@NotNull final String expression) {
        return KeyLoads.files("root.xini", HEADER + KEYS.formatted(expression)).verdict("t.v");
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("post-path-wins: the longest path is read first and the rest is a unit")
    @CsvSource(delimiter = '|', textBlock = """
            root.rounds.minute | Ticks
            root.rounds.sec    | Ticks
            root.rounds.min    | duration
            root.x.a.ms        | duration
            root.f().ms        | duration
            root.rounds.hp     | Health
            """)
    void pathWins(@NotNull final String expression, @NotNull final String expected) {
        assertThat(verdict(expression)).isEqualTo(expected);
    }

    @Test
    @DisplayName("post-path-wins: self.port.ms in its own section is a duration")
    void ownSection() {
        assertThat(KeyLoads.files("root.xini", HEADER + KEYS.formatted("1")).verdict("server.w"))
                .isEqualTo("duration");
    }

    @Test
    @DisplayName("post-path-prefix-key: a key named like a unit wins over the unit")
    void prefixKey() {
        final KeyLoads loads = KeyLoads.files("root.xini", HEADER + """
                v = ${ self.rounds.min }
                w = ${ (self.rounds).min }
                [rounds]
                min: int = 5
                """);

        assertAll(
                () -> assertThat(loads.verdict("v")).isEqualTo("int"),
                () -> assertThat(loads.verdict("w")).startsWith("XINI2"));
    }

    @Test
    @DisplayName("post-parens-end-path: parentheses end the path, and the name after them is a unit")
    void parenthesesEndPath() {
        assertAll(
                () -> assertThat(verdict("(root.rounds).min")).isEqualTo("duration"),
                () -> assertThat(verdict("(root.x.a).sec")).isEqualTo("Ticks"),
                () -> assertThat(verdict("(root.x.a).b")).isEqualTo(
                        "XINI2209 no field, method or unit `b` on type `int`"));
    }

    @Test
    @DisplayName("post-quoted-segment: a quoted segment is a path segment and never a unit")
    void quotedSegment() {
        assertThat(verdict("root.rounds.\"min\"")).isEqualTo("XINI2209 no field or method `\"...\"` on type `int`");
    }

    @Test
    @DisplayName("post-dotted-symbol: a chain of names that is a preprocessor symbol stays the symbol")
    void dottedSymbol() {
        assertThat(verdict("os.family")).isEqualTo("string");
    }

    @Test
    @DisplayName("post-symbol: an integer symbol is a receiver that adapts to the base type")
    void symbol() {
        assertAll(
                () -> assertThat(verdict("PORT.ms")).isEqualTo("duration"),
                () -> assertThat(verdict("PORT.hp")).isEqualTo("Health"),
                () -> assertThat(verdict("BIG.t")).isEqualTo("Ticks"));
    }

    @Test
    @DisplayName("post-symbol-range: a symbol that the base type cannot hold is XINI2303 and names the symbol")
    void symbolRange() {
        assertThat(verdict("BIG.hp")).isEqualTo("XINI2303 literal `BIG` does not fit `int`");
    }

    @Test
    @DisplayName("post-other-operand: a key of a type that is not imported decides a postfix operand")
    void otherOperand() {
        final KeyLoads loads = KeyLoads.files("root.xini", """
                #xini 1
                #module app.main
                #scripts allow
                #include 'game.xini'
                unit Ticks: long { t = 1, sec = 20t }
                unit Frames: long { fr = 1, sec = 24fr }
                respawn: app.game::Ticks = 3t
                v = ${ self.respawn + 5.sec }
                w = ${ 5.sec - self.respawn }
                total: Ticks = ${ 3.sec + 3.sec }
                u = ${ 5.sec + 5.sec }
                """, "game.xini", "#xini 1\n#module app.game\npub unit Ticks: long { t = 1, sec = 10t }\n");

        assertAll(
                () -> assertThat(loads.verdict("v")).isEqualTo("Ticks"),
                () -> assertThat(loads.verdict("w")).isEqualTo("Ticks"),
                () -> assertThat(loads.verdict("total")).isEqualTo("Ticks"),
                () -> assertThat(loads.verdict("u")).startsWith("XINI2212").doesNotContain("\n"));
    }

    @Test
    @DisplayName("post-other-operand: a bare decimal literal beside a postfix unit is shown with the unit as help")
    void bareLiteralHelp() {
        assertAll(
                () -> assertThat(verdict("root.rounds.minute + 30")).startsWith("XINI2302")
                        .endsWith(" | write `30t` or `30.t`"),
                () -> assertThat(verdict("root.rounds.minute + 0x1E")).startsWith("XINI2302")
                        .doesNotContain("write", "give the number"));
    }
}
