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
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests that a computed value and a function read the {@code local} keys of their own file, and only of it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class LocalKeyReadTest {

    @Test
    @DisplayName("a computed value reads a local key of its own file and a function does the same")
    void readsOwnLocal() {
        try (LoadFixture load = LoadFixture.of("app.xini", LoadFixture.ALLOW + """

                [l]
                local hidden: int = 1
                x: int = ${ self.hidden + 1 }
                y: int = ${ self.bump() }
                fn bump() -> int = self.hidden + 10
                """)) {
            assertThat(load.errors()).isEmpty();

            assertAll(
                    () -> assertThat(MutFunctionTest.show(load.read("l.x"))).isEqualTo("2"),
                    () -> assertThat(MutFunctionTest.show(load.read("l.y"))).isEqualTo("11"));
        }
    }

    @Test
    @DisplayName("a computed value that reads a secret local key is secret as a whole")
    void secretLocalMakesTheValueSecret() {
        try (LoadFixture load = LoadFixture.of("app.xini", LoadFixture.ALLOW + """

                [l]
                local secret hidden = "QZJVWKQZJVWK"
                secret x: string = ${ self.hidden }
                """)) {
            assertThat(load.errors()).isEmpty();

            final ScriptOutcome outcome = load.read("l.x");

            assertAll(
                    () -> assertThat(MutFunctionTest.show(outcome)).doesNotStartWith("XINI"),
                    () -> assertThat(outcome.toString()).doesNotContain("QZJVWKQZJVWK"));
        }
    }

    @Test
    @DisplayName("a local key of an included file is not visible to the including file")
    void otherFileStaysClosed() {
        try (LoadFixture load = LoadFixture.of("app.xini", LoadFixture.ALLOW + """
                #include 'lib.xini'
                [l]
                x: int = ${ self.hidden }
                """, "lib.xini", LoadFixture.ALLOW + """
                [l]
                local hidden: int = 4
                """)) {
            assertThat(load.errors()).hasSize(1).first().asString().startsWith("XINI2501 ");
        }
    }

    /**
     * Reads a key of a load made of the given files.
     *
     * @param key the key
     * @param namesAndTexts names and texts of the files, the root first
     * @return the shown outcome
     */
    @NotNull
    private static String shown(@NotNull final String key, @NotNull final String... namesAndTexts) {
        try (LoadFixture load = LoadFixture.of(namesAndTexts)) {
            assertThat(load.errors()).isEmpty();
            return MutFunctionTest.show(load.read(key));
        }
    }

    @Test
    @DisplayName("a local float declared with an int literal reads as a float, like a public key")
    void floatLocalIsTyped() {
        assertThat(shown("l.x", "app.xini", LoadFixture.ALLOW + """

                [l]
                local h: float = 1
                x: float = ${ self.h * 2.0 }
                """)).isEqualTo("2.0");
    }

    @Test
    @DisplayName("a local string declared with a number literal reads as a string")
    void stringLocalIsTyped() {
        assertThat(shown("l.x", "app.xini", LoadFixture.ALLOW + """

                [l]
                local s: string = 5
                x: string = ${ self.s + "!" }
                """)).isEqualTo("5!");
    }

    @Test
    @DisplayName("a secret local float is typed like a public one")
    void secretFloatLocalIsTyped() {
        assertThat(shown("l.x", "app.xini", LoadFixture.ALLOW + """

                [l]
                local secret h: float = 1
                secret x: float = ${ self.h * 2.0 }
                """)).doesNotStartWith("XINI");
    }

    @Test
    @DisplayName("a computed local is read by a computed value and by a root path of its file")
    void computedLocalAndRootPath() {
        assertAll(
                () -> assertThat(shown("l.x", "app.xini", LoadFixture.ALLOW + """

                        [l]
                        local c: int = ${ 3 + 1 }
                        x: int = ${ self.c }
                        """)).isEqualTo("4"),
                () -> assertThat(shown("l.x", "app.xini", LoadFixture.ALLOW + """

                        [l]
                        local c: int = 7
                        x: int = ${ root.l.c }
                        """)).isEqualTo("7"));
    }

    @Test
    @DisplayName("an including file's public key and an included file's local key of one path each keep their value")
    void publicAndLocalOfOnePath() {
        final String app = "app.xini";
        final String root = LoadFixture.ALLOW + """
                #include 'lib.xini'
                [l]
                hidden: int = 9
                w: int = ${ self.hidden }
                """;
        final String lib = LoadFixture.ALLOW + """
                [l]
                local hidden: int = 4
                v: int = ${ self.hidden }
                """;
        assertAll(
                () -> assertThat(shown("l.w", app, root, "lib.xini", lib)).isEqualTo("9"),
                () -> assertThat(shown("l.v", app, root, "lib.xini", lib)).isEqualTo("4"));
    }

    @Test
    @DisplayName("two included files with a local key of one path each read their own")
    void twoFilesOneLocalPath() {
        final String root = LoadFixture.ALLOW + """
                #include 'one.xini'
                #include 'two.xini'
                """;
        final String one = LoadFixture.ALLOW + """
                [l]
                local hidden: int = 1
                a: int = ${ self.hidden }
                """;
        final String two = LoadFixture.ALLOW + """
                [l]
                local hidden: int = 2
                b: int = ${ self.hidden }
                """;
        assertAll(
                () -> assertThat(shown("l.a", "app.xini", root, "one.xini", one, "two.xini", two)).isEqualTo("1"),
                () -> assertThat(shown("l.b", "app.xini", root, "one.xini", one, "two.xini", two)).isEqualTo("2"));
    }

    @Test
    @DisplayName("an overlay on a public path never answers the read of a local key of that path")
    void overlayDoesNotReachLocal() {
        try (LoadFixture load = LoadFixture.of("app.xini", LoadFixture.ALLOW + """
                #include 'lib.xini'
                [l]
                hidden: int = 9
                """, "lib.xini", LoadFixture.ALLOW + """
                [l]
                local hidden: int = 4
                v: int = ${ self.hidden }
                """)) {
            assertThat(load.errors()).isEmpty();

            final ScriptOutcome outcome = load.run(ExecutionRequest.evaluate(XiniPath.parse("l.v"))
                    .withOverlay(Map.of(XiniPath.parse("l.hidden"), XiniValue.of(100))));

            assertThat(MutFunctionTest.show(outcome)).isEqualTo("4");
        }
    }
}
