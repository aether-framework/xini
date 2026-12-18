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

package de.splatgames.aether.xini.internal.call;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.exception.XiniWriteException;
import de.splatgames.aether.xini.internal.live.LiveConfig;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests the questions a host asks about scripts and modifiers: {@code isComputed}, {@code isReadOnly},
 * {@code isVolatile}, and the reason a denied script carries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ScriptQuestionsTest {

    /**
     * File with every shape of script, a data key and a symbol reference.
     */
    public static final String SHAPES = """
            #xini 1
            #scripts allow
            #define MAX 64
            x = ${ 1 }
            d = 2
            s = ${MAX}
            fn f() -> int = 1
            mut fn m() { }
            check c = root.d > 0
            """;

    @ParameterizedTest
    @EnumSource(ScriptMode.class)
    @DisplayName("scripts are computed in every mode; data, a symbol reference and an absent path are not")
    void computedInEveryMode(@NotNull final ScriptMode mode) {
        final XiniConfig config = load(SHAPES, mode);

        assertAll(
                () -> assertThat(config.isComputed("x")).isTrue(),
                () -> assertThat(config.isComputed("f")).isTrue(),
                () -> assertThat(config.isComputed("m")).isTrue(),
                () -> assertThat(config.isComputed("c")).isTrue(),
                () -> assertThat(config.isComputed("d")).isFalse(),
                () -> assertThat(config.isComputed("s")).isFalse(),
                () -> assertThat(config.isComputed("absent")).isFalse(),
                () -> assertThat(config.isComputed("x.below")).isFalse());
    }

    @Test
    @DisplayName("the questions reject a null and a malformed path like has")
    @SuppressWarnings("NullArgumentForNonNullParameter")
    void rejectsBadPaths() {
        final XiniConfig config = load(SHAPES, ScriptMode.TEXT);

        assertAll(
                () -> assertThatNullPointerException().isThrownBy(() -> config.isComputed(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> config.isReadOnly(null)),
                () -> assertThatNullPointerException().isThrownBy(() -> config.isVolatile(null)),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> config.isComputed("a..b")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> config.isReadOnly("a..b")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> config.isVolatile("a..b")));
    }

    @Test
    @DisplayName("a read-only section makes itself and everything below read-only; a read-only key only itself")
    void readOnly() {
        final XiniConfig config = load("""
                #xini 1
                read-only k = 1
                j = 2
                read-only [s]
                k = 3
                [s.t]
                k = 4
                [ro]
                a = 5
                """, ScriptMode.DENY);

        assertAll(
                () -> assertThat(config.isReadOnly("s")).isTrue(),
                () -> assertThat(config.isReadOnly("s.k")).isTrue(),
                () -> assertThat(config.isReadOnly("s.t.k")).isTrue(),
                () -> assertThat(config.section("s").isReadOnly("t.k")).isTrue(),
                () -> assertThat(config.section("s").isReadOnly("")).isTrue(),
                () -> assertThat(config.isReadOnly("k")).isTrue(),
                () -> assertThat(config.isReadOnly("j")).isFalse(),
                () -> assertThat(config.isReadOnly("ro.a")).isFalse(),
                () -> assertThat(config.isReadOnly("s.absent")).isFalse(),
                () -> assertThat(config.isReadOnly("")).isFalse(),
                () -> assertThat(config.isVolatile("s.k")).isFalse());
    }

    @Test
    @DisplayName("a volatile section reaches a key that set inserted, but not an absent path")
    void volatileSection() {
        final XiniConfig config = load("""
                #xini 1
                volatile k = 1
                volatile [v]
                a = 2
                [v.w]
                b = 3
                """, ScriptMode.DENY);
        config.set("v.inserted", 4);

        assertAll(
                () -> assertThat(config.isVolatile("v")).isTrue(),
                () -> assertThat(config.isVolatile("v.a")).isTrue(),
                () -> assertThat(config.isVolatile("v.w.b")).isTrue(),
                () -> assertThat(config.isVolatile("v.inserted")).isTrue(),
                () -> assertThat(config.isVolatile("v.absent")).isFalse(),
                () -> assertThat(config.isVolatile("k")).isTrue(),
                () -> assertThat(config.isReadOnly("v.a")).isFalse());
    }

    @Test
    @DisplayName("replaceScript turns a computed key into data until reset restores it")
    void replaceAndReset() {
        final XiniConfig config = load("#xini 1\n#scripts text\nx = ${ 1 }\n", ScriptMode.TEXT);

        config.replaceScript("x", 5);
        final XiniTypeException replaced = assertThrows(XiniTypeException.class, () -> config.getScriptText("x"));
        final boolean computedAfterReplace = config.isComputed("x");
        config.reset("x");

        assertAll(
                () -> assertThat(computedAfterReplace).isFalse(),
                () -> assertThat(replaced.code()).isEqualTo("XINI5008"),
                () -> assertThat(config.isComputed("x")).isTrue(),
                () -> assertThat(config.getScriptText("x").source()).isEqualTo(" 1 "));
    }

    @Test
    @DisplayName("a denied script names the mode of its file and the side that set it")
    void reasons() {
        final String body = "x = ${ 1 }\n";
        final XiniScriptDeniedException silent = denied("#xini 1\n" + body, ScriptMode.ALLOW);
        final XiniScriptDeniedException deny = denied("#xini 1\n#scripts deny\n" + body, ScriptMode.ALLOW);
        final XiniScriptDeniedException text = denied("#xini 1\n#scripts text\n" + body, ScriptMode.ALLOW);
        final XiniScriptDeniedException hostDeny = denied("#xini 1\n#scripts allow\n" + body, ScriptMode.DENY);
        final XiniScriptDeniedException hostText = denied("#xini 1\n#scripts allow\n" + body, ScriptMode.TEXT);

        assertAll(
                () -> assertThat(silent.reason()).isEqualTo(XiniScriptDeniedException.Reason.HEADER_SILENT),
                () -> assertThat(silent.effectiveMode()).isEqualTo(ScriptMode.DENY),
                () -> assertThat(deny.reason()).isEqualTo(XiniScriptDeniedException.Reason.HEADER_REQUESTS_DENY),
                () -> assertThat(deny.effectiveMode()).isEqualTo(ScriptMode.DENY),
                () -> assertThat(text.reason()).isEqualTo(XiniScriptDeniedException.Reason.HEADER_REQUESTS_TEXT),
                () -> assertThat(text.effectiveMode()).isEqualTo(ScriptMode.TEXT),
                () -> assertThat(hostDeny.reason()).isEqualTo(XiniScriptDeniedException.Reason.HOST_GRANTS_DENY),
                () -> assertThat(hostDeny.effectiveMode()).isEqualTo(ScriptMode.DENY),
                () -> assertThat(hostText.reason()).isEqualTo(XiniScriptDeniedException.Reason.HOST_GRANTS_TEXT),
                () -> assertThat(hostText.effectiveMode()).isEqualTo(ScriptMode.TEXT),
                () -> assertThat(text.getMessage()).contains("the source is available through `getScriptText`"),
                () -> assertThat(deny.getMessage()).doesNotContain("getScriptText"));
    }

    @Test
    @DisplayName("set and remove on a function, mutating function or check are refused as not settable")
    void itemsAreNotSettable() {
        final XiniConfig config = load(SHAPES, ScriptMode.TEXT);

        final XiniWriteException setFunction = assertThrows(XiniWriteException.class, () -> config.set("f", 1));
        final XiniWriteException removeFunction = assertThrows(XiniWriteException.class, () -> config.remove("f"));
        final XiniWriteException setMutating = assertThrows(XiniWriteException.class, () -> config.set("m", 1));
        final XiniWriteException setCheck = assertThrows(XiniWriteException.class, () -> config.set("c", true));

        assertAll(
                () -> assertThat(setFunction.code()).isEqualTo("XINI4002"),
                () -> assertThat(removeFunction.code()).isEqualTo("XINI4002"),
                () -> assertThat(setMutating.code()).isEqualTo("XINI4002"),
                () -> assertThat(setCheck.code()).isEqualTo("XINI4002"),
                () -> assertThat(config.isComputed("f")).isTrue());
    }

    @Test
    @DisplayName("questions about a load of INI-level files run no query")
    void iniLoadRunsNoQuery() {
        final XiniConfig config = Xini.loader().load(XiniSource.text("app.ini", "[a]\nk = v\n"));
        final long before = ((LiveConfig) config).state().evaluator().statistics().executions();

        final boolean computed = config.isComputed("a.k");
        final boolean absent = config.isComputed("a.absent");
        final boolean readOnly = config.isReadOnly("a.k");
        final boolean volatileKey = config.isVolatile("a.k");
        final Object text = config.findScriptText("a.absent");

        assertAll(
                () -> assertThat(computed).isFalse(),
                () -> assertThat(absent).isFalse(),
                () -> assertThat(readOnly).isFalse(),
                () -> assertThat(volatileKey).isFalse(),
                () -> assertThat(text).isNull(),
                () -> assertThat(((LiveConfig) config).state().evaluator().statistics().executions())
                        .isEqualTo(before));
    }

    @Test
    @DisplayName("the forms of the scripts are asked for only when a question needs them")
    void formsOnDemand() {
        final XiniConfig config = load(SHAPES, ScriptMode.TEXT);
        final LiveConfig live = (LiveConfig) config;
        final long loaded = live.state().evaluator().statistics().executions();

        final boolean computed = config.isComputed("x");
        final long afterEntry = live.state().evaluator().statistics().executions();
        final boolean function = config.isComputed("f");
        final long afterItem = live.state().evaluator().statistics().executions();

        assertAll(
                () -> assertThat(computed).isTrue(),
                () -> assertThat(function).isTrue(),
                () -> assertThat(afterEntry).isEqualTo(loaded),
                () -> assertThat(afterItem).isGreaterThan(afterEntry));
    }

    /**
     * Loads one text under a host ceiling.
     *
     * @param text the file text
     * @param mode the host ceiling
     * @return the live configuration
     */
    @NotNull
    public static XiniConfig load(@NotNull final String text, @NotNull final ScriptMode mode) {
        return Xini.loader().scripts(mode).load(XiniSource.text("app.xini", text));
    }

    /**
     * Reads the computed key {@code x} with a typed getter and returns the denial.
     *
     * @param text the file text
     * @param mode the host ceiling
     * @return the denial
     */
    @NotNull
    private static XiniScriptDeniedException denied(@NotNull final String text, @NotNull final ScriptMode mode) {
        final XiniConfig config = load(text, mode);
        return assertThrows(XiniScriptDeniedException.class, () -> config.getInt("x"));
    }
}
