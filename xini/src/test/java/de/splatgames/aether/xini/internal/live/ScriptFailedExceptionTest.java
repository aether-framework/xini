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
package de.splatgames.aether.xini.internal.live;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.exception.XiniScriptException;
import de.splatgames.aether.xini.exception.XiniScriptFailedException;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.read.XiniResult;
import de.splatgames.aether.xini.runtime.ScriptFailure;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests how a script failure reaches the host: its trap code, the key chain, the message, the memo of a value trap
 * and the copy that serialisation leaves.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class ScriptFailedExceptionTest {

    /**
     * Header of a file that asks to run its scripts.
     */
    private static final String ALLOW = "#xini 1\n#scripts allow\n";

    /**
     * A key that reads a key whose script divides by zero.
     */
    private static final String TRAP = ALLOW + "[s]\nz: int = 0\na: int = ${ self.b + 1 }\nb: int = ${ 1 / self.z }\n";

    @Test
    @DisplayName("a trap gives XINI3002 with the key chain, the requested key and a message naming key and file")
    void trapReachesTheHost() {
        final XiniConfig config = load(TRAP);

        final XiniScriptFailedException failed = assertThrows(XiniScriptFailedException.class,
                () -> config.getInt("s.a"));

        final ScriptFailure failure = failed.failure();
        assertThat(failure).isNotNull();
        assertAll(
                () -> assertThat(failed.code()).isEqualTo("XINI3002"),
                () -> assertThat(failed.path()).isEqualTo(XiniPath.parse("s.a")),
                () -> assertThat(failure.isRedacted()).isFalse(),
                () -> assertThat(failure.keyChain()).containsExactly(XiniPath.parse("s.a"), XiniPath.parse("s.b")),
                () -> assertThat(failed.getMessage()).contains("app.xini").contains("s.a"),
                () -> assertThat(failed.render()).contains("while evaluating s.a -> s.b"),
                () -> assertThat(failed.diagnostics()).extracting(XiniDiagnostic::code).containsExactly("XINI3002"),
                () -> assertThat(failed).isInstanceOf(XiniScriptException.class));
    }

    @Test
    @DisplayName("a second read rethrows the memoised trap without evaluating again")
    void secondReadRethrows() {
        final XiniConfig config = load(TRAP);
        final XiniScriptFailedException first = assertThrows(XiniScriptFailedException.class,
                () -> config.getInt("s.a"));

        final XiniScriptFailedException second = assertThrows(XiniScriptFailedException.class,
                () -> config.getString("s.a"));
        final XiniScriptFailedException inner = assertThrows(XiniScriptFailedException.class,
                () -> config.getValue("s.b"));

        assertAll(
                () -> assertThat(second.code()).isEqualTo(first.code()),
                () -> assertThat(inner.code()).isEqualTo("XINI3002"),
                () -> assertThat(state(config).scripts().log().evaluations(XiniPath.parse("s.a"))).isEqualTo(1L),
                () -> assertThat(state(config).scripts().log().evaluations(XiniPath.parse("s.b"))).isEqualTo(1L));
    }

    @Test
    @DisplayName("tryGet carries the trap diagnostic and throws nothing")
    void tryGetCarriesTheTrap() {
        final XiniResult<Integer> result = load(TRAP).tryGet("s.a", Integer.class);

        assertAll(
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.codes()).containsExactly("XINI3002"),
                () -> assertThat(result.valueOrNull()).isNull());
    }

    @Test
    @DisplayName("fallback and find forms throw the failure: the key exists")
    void fallbackDoesNotApply() {
        final XiniConfig config = load(TRAP);

        assertAll(
                () -> assertThrows(XiniScriptFailedException.class, () -> config.getInt("s.a", 7)),
                () -> assertThrows(XiniScriptFailedException.class, () -> config.findInt("s.a")),
                () -> assertThrows(XiniScriptFailedException.class, () -> config.get("s.a", Integer.class, 7)));
    }

    @Test
    @DisplayName("a deserialised copy keeps code, path and message and has no failure")
    void serialisedCopyHasNoFailure() throws IOException, ClassNotFoundException {
        final XiniScriptFailedException failed = assertThrows(XiniScriptFailedException.class,
                () -> load(TRAP).getInt("s.a"));

        final XiniScriptFailedException copy = roundTrip(failed);

        assertAll(
                () -> assertThat(copy.failure()).isNull(),
                () -> assertThat(copy.code()).isEqualTo("XINI3002"),
                () -> assertThat(copy.path()).isEqualTo(XiniPath.parse("s.a")),
                () -> assertThat(copy.getMessage()).isEqualTo(failed.getMessage()));
    }

    @Test
    @DisplayName("a dynamic read of a computed key of a file whose scripts do not run traps with XINI3019, memoised")
    void dynamicReadOfDeniedScript() {
        final XiniMemoryFiles files = XiniMemoryFiles.of(Map.of("base.xini", "#xini 1\n[d]\nv = ${ 1 }\n"));
        final String root = "#xini 1\n#include 'base.xini'\n#scripts allow\n[s]\nr = ${ root.get(\"d.v\") == None }\n";
        final XiniConfig config = Xini.loader().scripts(ScriptMode.ALLOW).files(files)
                .load(XiniSource.text("app.xini", root));

        final XiniScriptFailedException first = assertThrows(XiniScriptFailedException.class,
                () -> config.getBoolean("s.r"));
        final XiniScriptFailedException second = assertThrows(XiniScriptFailedException.class,
                () -> config.getBoolean("s.r"));

        assertAll(
                () -> assertThat(first.code()).isEqualTo("XINI3019"),
                () -> assertThat(second.code()).isEqualTo("XINI3019"),
                () -> assertThat(state(config).scripts().log().evaluations(XiniPath.parse("s.r"))).isEqualTo(1L));
    }

    @Test
    @DisplayName("a dynamic read of a secret key from a script that is not secret traps with XINI3020, memoised")
    void dynamicReadOfSecret() {
        final XiniConfig config = load(ALLOW + "[s]\nsecret pw = \"x\"\nr = ${ root.get(\"s.pw\") == None }\n");

        final XiniScriptFailedException first = assertThrows(XiniScriptFailedException.class,
                () -> config.getBoolean("s.r"));
        final XiniScriptFailedException second = assertThrows(XiniScriptFailedException.class,
                () -> config.getBoolean("s.r"));

        assertAll(
                () -> assertThat(first.code()).isEqualTo("XINI3020"),
                () -> assertThat(second.code()).isEqualTo("XINI3020"),
                () -> assertThat(state(config).scripts().log().evaluations(XiniPath.parse("s.r"))).isEqualTo(1L));
    }

    @Test
    @DisplayName("a static read of a declared key without a value fails the load or traps, never with XINI3026")
    void readOfDeclaredKeyWithoutValue() {
        final String text = ALLOW + "[s]\nx: int\nr: int = ${ self.x + 1 }\n";
        final XiniLoadResult result = Xini.loader().scripts(ScriptMode.ALLOW)
                .tryLoad(XiniSource.text("app.xini", text));

        if (result.hasErrors()) {
            assertThat(result.codes()).doesNotContain("XINI3026");
        } else {
            final XiniScriptFailedException failed = assertThrows(XiniScriptFailedException.class,
                    () -> result.configOrThrow().getInt("s.r"));
            assertThat(failed.code()).isNotEqualTo("XINI3026");
        }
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

    /**
     * Returns the published state of a configuration.
     *
     * @param config the configuration
     * @return its current state
     */
    @NotNull
    private static PublishedState state(@NotNull final XiniConfig config) {
        return ((LiveConfig) config).state();
    }

    /**
     * Serialises and deserialises an exception.
     *
     * @param exception the exception
     * @return the deserialised copy
     * @throws IOException if the stream fails
     * @throws ClassNotFoundException if the class cannot be resolved
     */
    @NotNull
    private static XiniScriptFailedException roundTrip(@NotNull final XiniScriptFailedException exception)
            throws IOException, ClassNotFoundException {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
            output.writeObject(exception);
        }
        try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return (XiniScriptFailedException) input.readObject();
        }
    }
}
