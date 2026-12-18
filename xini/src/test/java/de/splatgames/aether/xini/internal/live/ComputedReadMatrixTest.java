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
import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.read.XiniResult;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests the reads of a computed key in a file whose scripts run: every getter evaluates the key on its first read,
 * converts the result like a value of its type and answers later reads from the memo.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Timeout(60)
final class ComputedReadMatrixTest {

    /**
     * A file that runs its scripts, with computed keys of several types.
     */
    private static final String FILE = "#xini 1\n#scripts allow\n[s]\n"
            + "a: int = ${ 40 + 2 }\n"
            + "t = ${ \"x\" + \"y\" }\n"
            + "l = ${ [1, 2] }\n"
            + "m = ${ [\"k\": true] }\n"
            + "n: int? = ${ None }\n";

    @Test
    @DisplayName("typed getters, get(path, Class), fallback and find forms evaluate the key")
    void typedReadsEvaluate() {
        final XiniConfig config = load(FILE);

        assertAll(
                () -> assertThat(config.getInt("s.a")).isEqualTo(42),
                () -> assertThat(config.getLong("s.a")).isEqualTo(42L),
                () -> assertThat(config.get("s.a", Integer.class)).isEqualTo(42),
                () -> assertThat(config.getInt("s.a", 7)).isEqualTo(42),
                () -> assertThat(config.get("s.a", Integer.class, 7)).isEqualTo(42),
                () -> assertThat(config.findInt("s.a")).isEqualTo(42),
                () -> assertThat(config.find("s.a", Long.class)).isEqualTo(42L),
                () -> assertThat(config.get(XiniPath.parse("s.a"), Integer.class)).isEqualTo(42),
                () -> assertThat(config.getList("s.l", Integer.class)).isEqualTo(List.of(1, 2)),
                () -> assertThat(config.getMap("s.m", Boolean.class)).isEqualTo(Map.of("k", true)),
                () -> assertThat(config.section("s").getInt("a")).isEqualTo(42));
    }

    @Test
    @DisplayName("tryGet carries the evaluated value")
    void tryGetCarriesTheValue() {
        final XiniResult<Integer> result = load(FILE).tryGet("s.a", Integer.class);

        assertAll(
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.valueOrThrow()).isEqualTo(42));
    }

    @Test
    @DisplayName("getString gives the canonical literal of the result and getValue the evaluated value")
    void untypedReadsEvaluate() {
        final XiniConfig config = load(FILE);

        assertAll(
                () -> assertThat(config.getString("s.a")).isEqualTo("42"),
                () -> assertThat(config.getString("s.t")).isEqualTo("xy"),
                () -> assertThat(config.findString("s.t")).isEqualTo("xy"),
                () -> assertThat(config.getString("s.t", "fallback")).isEqualTo("xy"),
                () -> assertThat(config.getValue("s.a")).isEqualTo(XiniValue.of(42)),
                () -> assertThat(config.getValue("s.t")).isEqualTo(XiniValue.of("xy")));
    }

    @Test
    @DisplayName("a key is evaluated once per state, however often and however it is read")
    void evaluatesOnce() {
        final XiniConfig config = load(FILE);

        config.getInt("s.a");
        config.getString("s.a");
        config.getValue("s.a");
        final XiniResult<Long> tried = config.tryGet("s.a", Long.class);

        assertAll(
                () -> assertThat(tried.valueOrThrow()).isEqualTo(42L),
                () -> assertThat(state(config).scripts().log().evaluations(XiniPath.parse("s.a"))).isEqualTo(1L),
                () -> assertThat(state(config).scripts().log().total()).isEqualTo(1L));
    }

    @Test
    @DisplayName("None of an optional computed key reads as a key without a value")
    void noneReadsAsNoValue() {
        final XiniConfig config = load(FILE);

        final XiniMissingKeyException missing = assertThrows(XiniMissingKeyException.class,
                () -> config.getInt("s.n"));

        assertAll(
                () -> assertThat(missing.code()).isEqualTo("XINI5000"),
                () -> assertThat(missing.path()).isEqualTo(XiniPath.parse("s.n")),
                () -> assertThat(missing.render()).contains("the computed value is None"),
                () -> assertThat(config.getInt("s.n", 7)).isEqualTo(7),
                () -> assertThat(config.findInt("s.n")).isNull(),
                () -> assertThat(config.getValue("s.n", XiniValue.of(3))).isEqualTo(XiniValue.of(3)),
                () -> assertThat(config.tryGet("s.n", Integer.class).codes()).containsExactly("XINI5000"),
                () -> assertThat(config.hasKey("s.n")).isTrue(),
                () -> assertThat(state(config).scripts().log().evaluations(XiniPath.parse("s.n"))).isEqualTo(1L));
    }

    @Test
    @DisplayName("a computed result that does not fit the getter is a type error, not a script failure")
    void mismatchIsATypeError() {
        final XiniTypeException mismatch = assertThrows(XiniTypeException.class, () -> load(FILE).getInt("s.t"));

        assertThat(mismatch.code()).isEqualTo("XINI5001");
    }

    @Test
    @DisplayName("the same text under a host that grants text keeps denying the reads")
    void textCeilingStillDenies() {
        final XiniConfig config = Xini.loader().scripts(ScriptMode.TEXT).load(XiniSource.text("app.xini", FILE));

        final XiniScriptDeniedException denied = assertThrows(XiniScriptDeniedException.class,
                () -> config.getInt("s.a"));

        assertAll(
                () -> assertThat(denied.code()).isEqualTo("XINI5004"),
                () -> assertThat(denied.reason()).isEqualTo(XiniScriptDeniedException.Reason.HOST_GRANTS_TEXT),
                () -> assertThat(state(config).scripts().log().total()).isZero());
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
}
