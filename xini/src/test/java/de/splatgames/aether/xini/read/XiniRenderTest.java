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

package de.splatgames.aether.xini.read;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests immutable diagnostic rendering options and their finite bounds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniRenderTest {

    @Test
    @DisplayName("defaults expose plain and terminal rendering styles")
    void defaultsExposePlainAndTerminalStyles() {
        assertAll(
                () -> assertThat(XiniRender.plain().isTerminal()).isFalse(),
                () -> assertThat(XiniRender.terminal().isTerminal()).isTrue(),
                () -> assertThat(XiniRender.plain().maxDiagnostics()).isEqualTo(10_000),
                () -> assertThat(XiniRender.plain().toString()).isEqualTo("XiniRender[plain, max 10000]"),
                () -> assertThat(XiniRender.terminal().toString()).isEqualTo("XiniRender[terminal, max 10000]"));
    }

    @Test
    @DisplayName("the maximum range is closed and each change creates a value")
    void maximumRangeIsClosedAndEachChangeCreatesAValue() {
        final XiniRender one = XiniRender.plain().withMaxDiagnostics(1);
        final XiniRender maximum = XiniRender.terminal().withMaxDiagnostics(10_000);
        assertAll(
                () -> assertThat(one.maxDiagnostics()).isOne(),
                () -> assertThat(one).isNotSameAs(XiniRender.plain()),
                () -> assertThat(maximum.maxDiagnostics()).isEqualTo(10_000),
                () -> assertThatThrownBy(() -> XiniRender.plain().withMaxDiagnostics(0))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> XiniRender.plain().withMaxDiagnostics(10_001))
                        .isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    @DisplayName("equality and hashing preserve rendering options")
    void equalityAndHashingPreserveOptions() {
        final XiniRender first = XiniRender.terminal().withMaxDiagnostics(17);
        final XiniRender equal = XiniRender.terminal().withMaxDiagnostics(17);
        final XiniRender different = XiniRender.plain().withMaxDiagnostics(17);
        assertAll(
                () -> assertThat(first).isEqualTo(equal),
                () -> assertThat(first.hashCode()).isEqualTo(equal.hashCode()),
                () -> assertThat(first).isNotEqualTo(different),
                () -> assertThat(first).isNotEqualTo(null),
                () -> assertThat(first).isNotEqualTo("render"));
    }
}
