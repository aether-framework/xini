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

import de.splatgames.aether.nodes.diagnostic.Note;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.runtime.ExecutionRequest;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.eval.CheckVerdict;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests the verdict of a check over the production queries: a check that holds passes, {@code false} and {@code Err}
 * fail with {@code XINI3022} and the values the check read, a trap is its own failure, and a secret never shows.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class CheckVerdictTest {

    /**
     * A section whose checks hold, fail and trap.
     */
    private static final String CHECKS = LoadFixture.ALLOW + "\n[s]\nn: int = 3\nc: int = ${ self.n * 2 }\n"
            + "check holds = self.n == 3\n"
            + "check ok = { if self.n == 4 { Err(\"four\") } else { Ok(()) } }\n"
            + "check falls = self.n > 5 && self.c > 0\n"
            + "check errs = { if self.c == 6 { Err(\"c is \\{self.c}\") } else { Ok(()) } }\n"
            + "check traps = 1 / (self.n - 3) == 0\n";

    @Test
    @DisplayName("a check that holds, as true or as Ok(()), passes")
    void passes() {
        try (LoadFixture load = LoadFixture.of("app.xini", CHECKS)) {
            assertAll(
                    () -> assertThat(verdict(load, "s.holds")).isNull(),
                    () -> assertThat(verdict(load, "s.ok")).isNull());
        }
    }

    @Test
    @DisplayName("false fails with XINI3022 at the check, with one note per key it read")
    void falseFails() {
        try (LoadFixture load = LoadFixture.of("app.xini", CHECKS)) {
            final ScriptFailure failure = verdict(load, "s.falls");

            assertThat(failure).isNotNull();
            assertAll(
                    () -> assertThat(failure.code().spec().id()).isEqualTo("XINI3022"),
                    () -> assertThat(failure.message()).isEqualTo("check `s.falls` failed: the check is false"),
                    () -> assertThat(failure.diagnostic().anchorSpan()).as("the location of the check").isNotNull(),
                    () -> assertThat(notes(failure)).containsExactly("`s.n` = 3"));
        }
    }

    @Test
    @DisplayName("Err(msg) fails with XINI3022 and the message; a computed key it read shows its value")
    void errFails() {
        try (LoadFixture load = LoadFixture.of("app.xini", CHECKS)) {
            final ScriptFailure failure = verdict(load, "s.errs");

            assertThat(failure).isNotNull();
            assertAll(
                    () -> assertThat(failure.code().spec().id()).isEqualTo("XINI3022"),
                    () -> assertThat(failure.message()).isEqualTo("check `s.errs` failed: c is 6"),
                    () -> assertThat(failure.diagnostic().anchorSpan()).isNotNull(),
                    () -> assertThat(notes(failure)).containsExactly("`s.c` = 6"));
        }
    }

    @Test
    @DisplayName("a trap is returned as its own failure")
    void trapIsItsOwnFailure() {
        try (LoadFixture load = LoadFixture.of("app.xini", CHECKS)) {
            final ScriptFailure failure = verdict(load, "s.traps");

            assertThat(failure).isNotNull();
            assertThat(failure.code().spec().id()).isEqualTo("XINI3002");
        }
    }

    @Test
    @DisplayName("a check that reads a secret masks its value: two secrets give equal failures")
    void masksSecrets() {
        final String first = shown(secretCheck("hunter2"));
        final String second = shown(secretCheck("swordfish"));
        final String open = shown(LoadFixture.ALLOW
                + "\n[s]\npw: string = \"hunter2\"\ncheck long = self.pw == \"x\"\n");

        assertAll(
                () -> assertThat(first).contains("XINI3022").contains("`s.pw` = ***").doesNotContain("hunter2"),
                () -> assertThat(second).doesNotContain("swordfish"),
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(open).as("positive control").contains("hunter2"));
    }

    @Test
    @DisplayName("a loop of a thousand turns costs a thousand steps")
    void loopSteps() {
        try (LoadFixture load = LoadFixture.of("app.xini", LoadFixture.ALLOW
                + "\n[s]\ncheck spin = { let mut i = 0; while i < 1000 { i += 1; } i == 1000 }\n")) {
            final ScriptOutcome outcome = load.run(ExecutionRequest.check(List.of(XiniPath.parse("s.spin"))));

            assertThat(outcome.stats().steps()).isEqualTo(1000L);
        }
    }

    /**
     * Returns the text of a file whose check reads a secret and fails.
     *
     * @param secret the secret
     * @return the file text
     */
    @NotNull
    private static String secretCheck(@NotNull final String secret) {
        return LoadFixture.ALLOW + "\n[s]\nsecret pw: string = \"" + secret + "\"\ncheck long = self.pw == \"x\"\n";
    }

    /**
     * Runs the check {@code s.long} of a file and shows its failure.
     *
     * @param text the file text
     * @return code, message and notes of the failure
     */
    @NotNull
    private static String shown(@NotNull final String text) {
        try (LoadFixture load = LoadFixture.of("app.xini", text)) {
            assertThat(load.errors()).isEmpty();
            final ScriptFailure failure = verdict(load, "s.long");
            assertThat(failure).isNotNull();
            return failure.code().spec().id() + ' ' + failure.message() + ' ' + notes(failure) + ' '
                    + failure.diagnostic().notes().size();
        }
    }

    /**
     * Runs a check and judges its outcome.
     *
     * @param load the load
     * @param check path of the check
     * @return the failure, or {@code null} if the check passed
     */
    @Nullable
    private static ScriptFailure verdict(@NotNull final LoadFixture load, @NotNull final String check) {
        final XiniPath path = XiniPath.parse(check);
        final ScriptOutcome outcome = load.run(ExecutionRequest.check(List.of(path)));
        return CheckVerdict.of(path, outcome, load.cells);
    }

    /**
     * Returns the texts of the notes of a failure.
     *
     * @param failure the failure
     * @return the plain texts
     */
    @NotNull
    private static List<String> notes(@NotNull final ScriptFailure failure) {
        return failure.diagnostic().notes().stream().map(Note::message)
                .map(message -> message.toPlainString()).toList();
    }
}
