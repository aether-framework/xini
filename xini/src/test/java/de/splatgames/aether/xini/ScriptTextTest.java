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

import de.splatgames.aether.xini.exception.XiniMissingKeyException;
import de.splatgames.aether.xini.exception.XiniScriptDeniedException;
import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.internal.call.ScriptQuestionsTest;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.value.ScriptText;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests {@code getScriptText} and {@code findScriptText} across the script modes and the shapes of a key.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptTextTest {

    @ParameterizedTest
    @EnumSource(value = ScriptMode.class, names = {"TEXT", "ALLOW"})
    @DisplayName("text and allow give the source of every script with its position")
    void givesSources(@NotNull final ScriptMode mode) {
        final XiniConfig config = ScriptQuestionsTest.load(ScriptQuestionsTest.SHAPES, mode);

        final ScriptText computed = config.getScriptText("x");
        assertAll(
                () -> assertThat(computed.source()).isEqualTo(" 1 "),
                () -> assertThat(computed.line()).isEqualTo(4),
                () -> assertThat(computed.column()).isEqualTo(7),
                () -> assertThat(config.getScriptText("f").source()).isEqualTo("fn f() -> int = 1"),
                () -> assertThat(config.getScriptText("f").line()).isEqualTo(7),
                () -> assertThat(config.getScriptText("f").column()).isEqualTo(1),
                () -> assertThat(config.getScriptText("m").source()).isEqualTo("mut fn m() { }"),
                () -> assertThat(config.getScriptText("c").source()).isEqualTo("check c = root.d > 0"),
                () -> assertThat(config.findScriptText("x")).isEqualTo(computed),
                () -> assertThat(config.findScriptText("absent")).isNull());
    }

    @Test
    @DisplayName("a file without a header requests no scripts and keeps no script text")
    void silentHeaderKeepsNoText() {
        final XiniConfig config = Xini.loader().scripts(ScriptMode.TEXT)
                .load(XiniSource.text("app.xini", "x = ${ 1 }\n"));

        final XiniScriptDeniedException exception = assertThrows(
                XiniScriptDeniedException.class, () -> config.getScriptText("x"));
        assertThat(exception.reason()).isEqualTo(XiniScriptDeniedException.Reason.HEADER_SILENT);
    }

    @Test
    @DisplayName("deny keeps no source of a computed value, function, mutating function or check")
    void denyKeepsNoSource() {
        final XiniConfig config = ScriptQuestionsTest.load(ScriptQuestionsTest.SHAPES, ScriptMode.DENY);

        final XiniScriptDeniedException computed = assertThrows(
                XiniScriptDeniedException.class, () -> config.getScriptText("x"));
        final XiniScriptDeniedException function = assertThrows(
                XiniScriptDeniedException.class, () -> config.getScriptText("f"));
        assertAll(
                () -> assertThat(computed.code()).isEqualTo("XINI5004"),
                () -> assertThat(computed.reason()).isEqualTo(XiniScriptDeniedException.Reason.HOST_GRANTS_DENY),
                () -> assertThat(function.code()).isEqualTo("XINI5004"),
                () -> assertThat(function.effectiveMode()).isEqualTo(ScriptMode.DENY),
                () -> assertThat(function.getMessage()).doesNotContain("fn f"),
                () -> assertThrows(XiniScriptDeniedException.class, () -> config.findScriptText("m")),
                () -> assertThrows(XiniScriptDeniedException.class, () -> config.getScriptText("c")));
    }

    @ParameterizedTest
    @EnumSource(ScriptMode.class)
    @DisplayName("data and a symbol reference are not computed and an absent path is missing")
    void dataAndAbsent(@NotNull final ScriptMode mode) {
        final XiniConfig config = ScriptQuestionsTest.load(ScriptQuestionsTest.SHAPES, mode);

        final XiniTypeException data = assertThrows(XiniTypeException.class, () -> config.getScriptText("d"));
        final XiniTypeException symbol = assertThrows(XiniTypeException.class, () -> config.getScriptText("s"));
        final XiniMissingKeyException absent = assertThrows(
                XiniMissingKeyException.class, () -> config.getScriptText("absent"));
        assertAll(
                () -> assertThat(data.code()).isEqualTo("XINI5008"),
                () -> assertThat(symbol.code()).isEqualTo("XINI5008"),
                () -> assertThat(absent.code()).isEqualTo("XINI5000"),
                () -> assertThat(config.findScriptText("absent")).isNull(),
                () -> assertThrows(XiniTypeException.class, () -> config.findScriptText("d")));
    }

    @Test
    @DisplayName("a secret computed key gives its masked source with its position and stays masked in every view")
    void secretSource() {
        final XiniConfig config = ScriptQuestionsTest.load(
                "#xini 1\n#scripts text\nsecret token = ${ \"hunter2\" }\n", ScriptMode.TEXT);

        final XiniScriptDeniedException denied = assertThrows(
                XiniScriptDeniedException.class, () -> config.getString("token"));
        final ScriptText text = config.getScriptText("token");
        assertAll(
                () -> assertThat(text.source()).isEqualTo("***"),
                () -> assertThat(text.line()).isEqualTo(3),
                () -> assertThat(text.column()).isEqualTo(18),
                () -> assertThat(config.findScriptText("token")).isEqualTo(text),
                () -> assertThat(config.isComputed("token")).isTrue(),
                () -> assertThat(denied.getMessage()).doesNotContain("hunter2"),
                () -> assertThat(String.valueOf(config.getValue("token"))).doesNotContain("hunter2"),
                () -> assertThat(config.toString()).doesNotContain("hunter2"));
    }

    @ParameterizedTest
    @EnumSource(value = ScriptMode.class, names = {"TEXT", "ALLOW"})
    @DisplayName("a secret function and a function of a secret file give their masked source")
    void secretFunctionSource(@NotNull final ScriptMode mode) {
        final XiniConfig config = ScriptQuestionsTest.load("#xini 1\n#scripts allow\n"
                + "secret fn f() -> string = \"hunter2\"\nfn g() -> string = \"open\"\n", mode);

        assertAll(
                () -> assertThat(config.getScriptText("f").source()).isEqualTo("***"),
                () -> assertThat(config.getScriptText("f").line()).isEqualTo(3),
                () -> assertThat(config.findScriptText("f").source()).isEqualTo("***"),
                () -> assertThat(config.getScriptText("g").source()).isEqualTo("fn g() -> string = \"open\""));
    }

    @Test
    @DisplayName("a section view resolves the path against its section")
    void sectionView() {
        final XiniConfig config = ScriptQuestionsTest.load(
                "#xini 1\n#scripts text\n[s]\nk = ${ self.j }\nj = 1\n", ScriptMode.TEXT);

        assertAll(
                () -> assertThat(config.section("s").getScriptText("k").source()).isEqualTo(" self.j "),
                () -> assertThat(config.section("s").isComputed("k")).isTrue(),
                () -> assertThat(config.snapshot().getScriptText("s.k").line()).isEqualTo(4),
                () -> assertThrows(XiniMissingKeyException.class, () -> config.section("s").getScriptText("")));
    }
}
