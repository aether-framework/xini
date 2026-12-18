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

package de.splatgames.aether.xini.model.header;

import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.XiniLevel;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable interpreted header facts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniHeaderTest {

    @Test
    @DisplayName("INI and silent XINI headers expose literal defaults")
    void defaults() {
        final XiniHeader ini = XiniHeader.ini();
        final XiniHeader xini = XiniHeader.xini(1, 0, false, true);

        assertAll(
                () -> assertThat(ini.level()).isEqualTo(XiniLevel.INI),
                () -> assertThat(ini.versionMajor()).isZero(),
                () -> assertThat(ini.versionMinor()).isZero(),
                () -> assertThat(ini.hasMarker()).isFalse(),
                () -> assertThat(ini.isVersionSupported()).isTrue(),
                () -> assertThat(ini.scriptRequest()).isEqualTo(ScriptMode.DENY),
                () -> assertThat(ini.hasScriptRequest()).isFalse(),
                () -> assertThat(ini.scriptRequestSpan()).isNull(),
                () -> assertThat(ini.moduleName()).isNull(),
                () -> assertThat(ini.moduleNameSpan()).isNull(),
                () -> assertThat(ini).hasToString("XiniHeader[INI]"),
                () -> assertThat(xini.level()).isEqualTo(XiniLevel.XINI),
                () -> assertThat(xini.versionMajor()).isEqualTo(1),
                () -> assertThat(xini.versionMinor()).isZero(),
                () -> assertThat(xini.hasMarker()).isFalse(),
                () -> assertThat(xini.isVersionSupported()).isTrue(),
                () -> assertThat(xini).hasToString("XiniHeader[XINI 1.0, no marker, scripts=none]"));
    }

    @Test
    @DisplayName("an explicit script request retains its exact mode span")
    void explicitRequest() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("app.xini", "#scripts allow\n"));
        final Span span = Span.of(unit.id(), 9, 14);
        final XiniHeader header = XiniHeader.xini(1, 0, true, true)
                .withScriptRequest(ScriptMode.ALLOW, span);
        final XiniHeader equal = XiniHeader.xini(1, 0, true, true)
                .withScriptRequest(ScriptMode.ALLOW, span);
        final XiniHeader moved = XiniHeader.xini(1, 0, true, true)
                .withScriptRequest(ScriptMode.ALLOW, Span.of(unit.id(), 8, 13));

        assertAll(
                () -> assertThat(header.scriptRequest()).isEqualTo(ScriptMode.ALLOW),
                () -> assertThat(header.hasScriptRequest()).isTrue(),
                () -> assertThat(header.scriptRequestSpan()).isEqualTo(span),
                () -> assertThat(header).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(header).isNotEqualTo(moved),
                () -> assertThat(header).hasToString("XiniHeader[XINI 1.0, marker, scripts=allow]"),
                () -> assertThat(header.hashCode()).isNotEqualTo(
                        header.withScriptRequest(ScriptMode.TEXT, span).hashCode()));
    }

    @Test
    @DisplayName("module and script facts survive both copy orders")
    void moduleNameAndCopyOrder() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of(
                "app.xini", "#module app.base\n#scripts allow\n"));
        final ModuleName name = ModuleName.of("app.base");
        final Span nameSpan = Span.of(unit.id(), 8, 16);
        final Span requestSpan = Span.of(unit.id(), 26, 31);
        final XiniHeader nameFirst = XiniHeader.xini(1, 0, true, true)
                .withModuleName(name, nameSpan)
                .withScriptRequest(ScriptMode.ALLOW, requestSpan);
        final XiniHeader requestFirst = XiniHeader.xini(1, 0, true, true)
                .withScriptRequest(ScriptMode.ALLOW, requestSpan)
                .withModuleName(name, nameSpan);
        final XiniHeader otherName = XiniHeader.xini(1, 0, true, true)
                .withScriptRequest(ScriptMode.ALLOW, requestSpan)
                .withModuleName(ModuleName.of("app.other"), nameSpan);
        final XiniHeader moved = XiniHeader.xini(1, 0, true, true)
                .withScriptRequest(ScriptMode.ALLOW, requestSpan)
                .withModuleName(name, Span.of(unit.id(), 9, 17));

        assertAll(
                () -> assertThat(nameFirst.moduleName()).isSameAs(name),
                () -> assertThat(nameFirst.moduleNameSpan()).isEqualTo(nameSpan),
                () -> assertThat(nameFirst.scriptRequest()).isEqualTo(ScriptMode.ALLOW),
                () -> assertThat(nameFirst).isEqualTo(requestFirst).hasSameHashCodeAs(requestFirst),
                () -> assertThat(nameFirst).isNotEqualTo(otherName),
                () -> assertThat(nameFirst).isNotEqualTo(moved),
                () -> assertThat(nameFirst)
                        .hasToString("XiniHeader[XINI 1.0, marker, scripts=allow, module=app.base]"));
    }

    @Test
    @DisplayName("invalid module copy states are rejected")
    void rejectsInvalidModuleStates() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("app.xini", "#module app.base\n"));
        final Span span = Span.of(unit.id(), 8, 16);
        final ModuleName name = ModuleName.of("app.base");
        final XiniHeader supported = XiniHeader.xini(1, 0, true, true);
        final XiniHeader unsupported = XiniHeader.xini(2, 0, true, false);
        assertAll(
                () -> assertThatIllegalStateException().isThrownBy(() -> XiniHeader.ini().withModuleName(name, span))
                        .withMessage("an INI-level file has no header"),
                () -> assertThatIllegalStateException().isThrownBy(() -> unsupported.withModuleName(name, span))
                        .withMessage("an unsupported XINI version contributes no header facts"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> supported.withModuleName(name, span).withModuleName(name, span))
                        .withMessage("the header already has a module name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> supported.withModuleName(null, span)).withMessage("name"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> supported.withModuleName(name, null)).withMessage("span"));
    }

    @Test
    @DisplayName("invalid versions and requests are rejected")
    void rejectsInvalidStates() {
        final SourceUnit unit = SourceUnit.standalone(SourceText.of("app.xini", "#scripts allow\n"));
        final Span span = Span.of(unit.id(), 9, 14);
        final XiniHeader supported = XiniHeader.xini(1, 0, true, true);
        final XiniHeader unsupported = XiniHeader.xini(2, 0, true, false);

        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> XiniHeader.xini(0, 0, true, true))
                        .withMessage("versionMajor must be at least 1: 0"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> XiniHeader.xini(1, -1, true, true))
                        .withMessage("versionMinor must be at least 0: -1"),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> XiniHeader.xini(2, 0, false, false))
                        .withMessage("a file without a marker is version 1 and supported"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> XiniHeader.ini().withScriptRequest(ScriptMode.ALLOW, span))
                        .withMessage("an INI-level file has no header"),
                () -> assertThatIllegalStateException()
                        .isThrownBy(() -> unsupported.withScriptRequest(ScriptMode.ALLOW, span))
                        .withMessage("an unsupported XINI version contributes no header facts"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> supported.withScriptRequest(null, span)).withMessage("request"),
                () -> assertThatNullPointerException()
                        .isThrownBy(() -> supported.withScriptRequest(ScriptMode.ALLOW, null)).withMessage("span"));
    }
}
