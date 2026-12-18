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

package de.splatgames.aether.xini.store.internal;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies validated entry-line style rendering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LineStyleTest {

    /**
     * Exposes exact fields and renders ordinary and empty values.
     */
    @Test
    void rendersEntryLines() {
        final LineStyle style = LineStyle.of("\t", "  ", ':', "\t", "\r\n");
        assertAll(
                () -> assertThat(style.indentation()).isEqualTo("\t"),
                () -> assertThat(style.beforeDelimiter()).isEqualTo("  "),
                () -> assertThat(style.delimiter()).isEqualTo(':'),
                () -> assertThat(style.afterDelimiter()).isEqualTo("\t"),
                () -> assertThat(style.lineEnding()).isEqualTo("\r\n"),
                () -> assertThat(style.entryLine("key", "42")).isEqualTo("\tkey  :\t42"),
                () -> assertThat(style.entryLine("key", "")).isEqualTo("\tkey  :"),
                () -> assertThat(style.delimiterAndValue("42")).isEqualTo("  :\t42"),
                () -> assertThat(style.delimiterAndValue("")).isEqualTo("  :"),
                () -> assertThat(style.toString())
                        .isEqualTo("LineStyle[indent=1, before=2, delimiter=:, after=1, eol=CRLF]"));
    }

    /**
     * Rejects unsupported horizontal, delimiter and terminator text.
     */
    @Test
    void rejectsInvalidStyles() {
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> LineStyle.of("x", "", '=', "", "\n")),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> LineStyle.of("", "x", '=', "", "\n")),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> LineStyle.of("", "", ';', "", "\n")),
                () -> assertThatIllegalArgumentException().isThrownBy(
                        () -> LineStyle.of("", "", '=', "", "")));
    }

    /**
     * Copies one selected immutable field.
     */
    @Test
    void copiesIndentationAndEnding() {
        final LineStyle standard = LineStyle.standard("\n");
        assertAll(
                () -> assertThat(standard.withIndentation("  ").entryLine("k", "v")).isEqualTo("  k = v"),
                () -> assertThat(standard.withLineEnding("\r").lineEnding()).isEqualTo("\r"),
                () -> assertThat(standard).isEqualTo(LineStyle.of("", " ", '=', " ", "\n")));
    }

    /**
     * Permits line terminators only in a recognized text-block literal.
     */
    @Test
    void validatesRenderedText() {
        final LineStyle style = LineStyle.standard("\n");
        assertAll(
                () -> assertThatIllegalArgumentException().isThrownBy(() -> style.entryLine("", "v")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> style.entryLine("k\n", "v")),
                () -> assertThatIllegalArgumentException().isThrownBy(() -> style.entryLine("k", "a\nb")),
                () -> assertThat(style.entryLine("k", "\"\"\"\na\n\"\"\""))
                        .isEqualTo("k = \"\"\"\na\n\"\"\""));
    }
}
