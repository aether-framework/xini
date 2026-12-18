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

package de.splatgames.aether.xini.store.export;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the content cases of an export entry and the result type.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ExportContentTest {

    @Test
    @DisplayName("a value content rejects null, scripts and secret carriers")
    void valueRejectsCarriers() {
        final XiniValue secret = XiniValue.secret(XiniValue.of(1));
        assertAll(
                () -> assertThatThrownBy(() -> new ExportContent.Value(null))
                        .isInstanceOf(NullPointerException.class).hasMessageContaining("value"),
                () -> assertThatThrownBy(() -> new ExportContent.Value(secret))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new ExportContent.Source(null))
                        .isInstanceOf(NullPointerException.class).hasMessageContaining("body"),
                () -> assertThat(new ExportContent.Value(XiniValue.of(1)).value()).isEqualTo(XiniValue.of(1)));
    }

    @Test
    @DisplayName("a script value cannot be exported content")
    void valueRejectsScripts() {
        final var snapshot = ExportFixtures.load("#xini 1\nc = ${ 1 }\n");
        final XiniValue script = snapshot.entries().getFirst().value();
        assertThat(script).isInstanceOf(XiniValue.Script.class);
        assertThatThrownBy(() -> new ExportContent.Value(script)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("source and redacted contents are equal by their fields")
    void equality() {
        assertAll(
                () -> assertThat(new ExportContent.Source("1")).isEqualTo(new ExportContent.Source("1"))
                        .hasSameHashCodeAs(new ExportContent.Source("1")),
                () -> assertThat(new ExportContent.Source("1")).isNotEqualTo(new ExportContent.Source("2")),
                () -> assertThat(new ExportContent.Redacted()).isEqualTo(new ExportContent.Redacted()),
                () -> assertThat(new ExportContent.Redacted()).isNotEqualTo(new ExportContent.Source("")));
    }

    @Test
    @DisplayName("a written result holds its text and no diagnostics")
    void writtenResult() {
        final ExportResult result = ExportResult.written("{}\n");
        assertAll(
                () -> assertThat(result.isWritten()).isTrue(),
                () -> assertThat(result.text()).isEqualTo("{}\n"),
                () -> assertThat(result.utf8()).containsExactly('{', '}', '\n'),
                () -> assertThat(result.diagnostics()).isEmpty(),
                () -> assertThat(result).hasToString("ExportResult[written, length=3]"),
                () -> assertThatThrownBy(() -> ExportResult.written(null)).isInstanceOf(NullPointerException.class));
    }

    @Test
    @DisplayName("utf8 encodes non-ASCII text as UTF-8")
    void utf8Encoding() {
        assertThat(ExportResult.written("é\n").utf8()).containsExactly(0xC3, 0xA9, '\n');
    }

    @Test
    @DisplayName("a refused result needs a non-empty list with an error")
    void refusedNeedsAnError() {
        final Diagnostic warning = Diagnostic.builder(Severity.WARNING, Message.text("careful")).build();
        assertAll(
                () -> assertThatThrownBy(() -> ExportResult.refused(List.of()))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> ExportResult.refused(List.of(warning)))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> ExportResult.refused(null)).isInstanceOf(NullPointerException.class));
    }

    @Test
    @DisplayName("a struct is accepted as content because the sinks decide what they can write")
    void structIsContent() {
        final XiniValue struct = new XiniValue.Struct(XiniType.named("Mode"), "Fast", List.of());
        assertThat(new ExportContent.Value(struct)).hasToString("Value[struct]");
    }
}
