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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.ide.IdeSettings;
import de.splatgames.aether.xini.model.condition.SymbolValue;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies how editor settings below {@code xini.symbols.} become host symbols of an editor load.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EditorSymbolsTest {

    @Test
    @DisplayName("settings values are typed by their spelling and every symbol may be redefined by a file")
    void typesValuesBySpelling() {
        final XiniSymbols symbols = EditorSymbols.from(IdeSettings.of(Map.of(
                "xini.symbols.DEBUG", "true",
                "xini.symbols.RELEASE", "false",
                "xini.symbols.LEVEL", "-3",
                "xini.symbols.HUGE", "9223372036854775808",
                "xini.symbols.FLAG", "",
                "xini.symbols.STAGE", "prod",
                "xini.symbols.app.mode", "dark")));

        assertAll(
                () -> assertThat(symbols.find("DEBUG")).isEqualTo(SymbolValue.ofBool(true)),
                () -> assertThat(symbols.find("RELEASE")).isEqualTo(SymbolValue.ofBool(false)),
                () -> assertThat(symbols.find("LEVEL")).isEqualTo(SymbolValue.ofLong(-3L)),
                () -> assertThat(symbols.find("HUGE")).isEqualTo(SymbolValue.ofString("9223372036854775808")),
                () -> assertThat(symbols.find("FLAG")).isEqualTo(SymbolValue.ofBool(true)),
                () -> assertThat(symbols.find("STAGE")).isEqualTo(SymbolValue.ofString("prod")),
                () -> assertThat(symbols.find("app.mode")).isEqualTo(SymbolValue.ofString("dark")),
                () -> assertThat(symbols.originOf("DEBUG")).isEqualTo(XiniSymbols.Origin.HOST),
                () -> assertThat(symbols.isOverridable("DEBUG")).isTrue(),
                () -> assertThat(symbols.isOverridable("HUGE")).isTrue(),
                () -> assertThat(symbols.isOverridable("FLAG")).isTrue());
    }

    @Test
    @DisplayName("invalid and reserved names, ill-formed values, other settings and the bare prefix are skipped")
    void skipsNamesThatCannotBeSymbols() {
        final XiniSymbols symbols = EditorSymbols.from(IdeSettings.of(Map.of(
                "xini.symbols.9lives", "true",
                "xini.symbols.true", "true",
                "xini.symbols.os.name", "plan9",
                "xini.symbols.env.HOME", "x",
                "xini.symbols", "true",
                "xini.other", "true",
                "editor.DEBUG", "true",
                "xini.symbols.LONE", "a\uD800",
                "xini.symbols.PAIR", "\uD83D\uDE00",
                "xini.symbols.KEPT", "1")));

        assertAll(
                () -> assertThat(symbols.find("KEPT")).isEqualTo(SymbolValue.ofLong(1L)),
                () -> assertThat(symbols.isDefined("DEBUG")).isFalse(),
                () -> assertThat(symbols.isDefined("other")).isFalse(),
                () -> assertThat(symbols.find("os.name")).isNotEqualTo(SymbolValue.ofString("plan9")),
                () -> assertThat(symbols.originOf("os.name")).isEqualTo(XiniSymbols.Origin.BUILT_IN),
                () -> assertThat(symbols.isDefined("env.HOME")).isFalse(),
                () -> assertThat(symbols.isDefined("LONE")).isFalse(),
                () -> assertThat(symbols.find("PAIR")).isEqualTo(SymbolValue.ofString("\uD83D\uDE00")),
                () -> assertThat(symbols.names()).doesNotContain("9lives", "true"));
    }

    @Test
    @DisplayName("empty settings give the platform built-ins only")
    void emptySettingsGivePlatformSymbols() {
        assertThat(EditorSymbols.from(IdeSettings.empty())).isEqualTo(XiniSymbols.platform());
    }
}
