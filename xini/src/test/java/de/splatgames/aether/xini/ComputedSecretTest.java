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

import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.read.XiniResult;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests the reads of a {@code secret} computed key: typed getters and {@code getString} give the real result, every
 * other view masks it, and a failure never shows the source of the script.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class ComputedSecretTest {

    /**
     * Header of a file that asks to run its scripts.
     */
    private static final String ALLOW = "#xini 1\n#scripts allow\n";

    @Test
    @DisplayName("typed getters and getString give the real result, getValue the secret wrapper")
    void realResultThroughTypedGetters() {
        final XiniConfig config = load(ALLOW + "[s]\nsecret pw: string = ${ \"hun\" + \"ter2\" }\n"
                + "secret n: int = ${ 40 + 2 }\n");

        final XiniValue value = config.getValue("s.pw");

        assertAll(
                () -> assertThat(config.getString("s.pw")).isEqualTo("hunter2"),
                () -> assertThat(config.get("s.pw", String.class)).isEqualTo("hunter2"),
                () -> assertThat(config.getInt("s.n")).isEqualTo(42),
                () -> assertThat(config.findInt("s.n")).isEqualTo(42),
                () -> assertThat(config.tryGet("s.n", Integer.class).valueOrThrow()).isEqualTo(42),
                () -> assertThat(value).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(value.toString()).doesNotContain("hunter2"),
                () -> assertThat(SecretPayloads.reveal((XiniValue.Secret) value)).isEqualTo(XiniValue.of("hunter2")),
                () -> assertThat(config.getValue("s.n")).isInstanceOf(XiniValue.Secret.class));
    }

    @Test
    @DisplayName("lenient getString is a typed getter: a secret computed key reads as a secret data key does")
    void lenientGetString() {
        final XiniConfig config = load(ALLOW + "[s]\nsecret data: string = \"hunter2\"\n"
                + "secret computed: string = ${ \"hun\" + \"ter2\" }\n");

        assertAll(
                () -> assertThat(config.lenient().getString("s.data")).isEqualTo("hunter2"),
                () -> assertThat(config.lenient().getString("s.computed"))
                        .isEqualTo(config.lenient().getString("s.data")),
                () -> assertThat(config.lenient().getString("s.computed")).isEqualTo("hunter2"));
    }

    @Test
    @DisplayName("a secret script that reads a secret key is secret as a whole")
    void readerOfASecretIsSecret() {
        final XiniConfig config = load(ALLOW + "[s]\nsecret pw = \"hunter2\"\nsecret len: int = ${ self.pw.len() }\n");

        assertAll(
                () -> assertThat(config.getInt("s.len")).isEqualTo(7),
                () -> assertThat(config.getValue("s.len")).isInstanceOf(XiniValue.Secret.class),
                () -> assertThat(config.getValue("s.len").toString()).doesNotContain("7"));
    }

    @Test
    @DisplayName("a type error on a secret computed result never shows the value")
    void typeErrorMasksTheValue() {
        final XiniConfig config = load(ALLOW + "[s]\nsecret pw: string = ${ \"hun\" + \"ter2\" }\n");

        final XiniTypeException mismatch = assertThrows(XiniTypeException.class, () -> config.getInt("s.pw"));

        assertAll(
                () -> assertThat(mismatch.getMessage()).doesNotContain("hunter2"),
                () -> assertThat(mismatch.render()).doesNotContain("hunter2"));
    }

    @Test
    @DisplayName("the failure of a secret key shows no source: two bodies give equal output, the open key shows it")
    void failureShowsNoSource() {
        final String first = failure("secret ", "1111");
        final String second = failure("secret ", "2222");
        final String open = failure("", "1111");

        assertAll(
                () -> assertThat(first).contains("XINI3002").doesNotContain("1111"),
                () -> assertThat(second).doesNotContain("2222"),
                () -> assertThat(first).isEqualTo(second),
                () -> assertThat(open).as("positive control").contains("1111"));
    }

    @Test
    @DisplayName("the failure of a secret key carries a redacted script failure")
    void failureIsRedacted() {
        final XiniConfig config = load(ALLOW + "[s]\nz: int = 0\nsecret pw: int = ${ 1111 / self.z }\n");

        final XiniScriptFailedException failed = assertThrows(XiniScriptFailedException.class,
                () -> config.getInt("s.pw"));

        assertAll(
                () -> assertThat(failed.code()).isEqualTo("XINI3002"),
                () -> assertThat(failed.failure()).isNotNull(),
                () -> assertThat(failed.failure().isRedacted()).isTrue());
    }

    /**
     * Reads a key whose script divides a literal by zero and renders every view of the failure.
     *
     * @param modifier {@code "secret "} or nothing
     * @param literal the literal the script divides
     * @return the message, the rendering, the diagnostics and the failure text
     */
    @NotNull
    private static String failure(@NotNull final String modifier, @NotNull final String literal) {
        final XiniConfig config = load(ALLOW + "[s]\nz: int = 0\n" + modifier + "pw: int = ${ " + literal
                + " / self.z }\n");
        final XiniScriptFailedException failed = assertThrows(XiniScriptFailedException.class,
                () -> config.getInt("s.pw"));
        final XiniResult<Integer> result = config.tryGet("s.pw", Integer.class);
        return failed.getMessage() + '\n' + failed.render() + '\n' + failed.summary() + '\n' + failed.diagnostics()
                .stream().map(XiniDiagnostic::render).toList() + '\n' + result.render() + '\n'
                + failed.failure() + '\n' + failed;
    }

    /**
     * Loads a text with scripts granted.
     *
     * @param text the file
     * @return the configuration
     */
    @NotNull
    private static XiniConfig load(@NotNull final String text) {
        return Xini.loader().scripts(ScriptMode.ALLOW).load(XiniSource.text("app.xini", text));
    }
}
