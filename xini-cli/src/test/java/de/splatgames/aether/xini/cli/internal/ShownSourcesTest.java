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


package de.splatgames.aether.xini.cli.internal;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.nodes.source.text.ColumnUnit;
import de.splatgames.aether.nodes.source.text.LineColumn;
import de.splatgames.aether.nodes.source.text.LineMap;
import de.splatgames.aether.xini.XiniDiagnostic;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that the synthetic spans of a check carry the UTF-16 columns of the real file in every mode.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ShownSourcesTest {

    @Test
    @DisplayName("columns after an astral character are UTF-16 columns of the real file, with no facade line")
    void astralBeforeStart() {
        final List<LineColumn> span = span("a\uD83D\uDE00b\uD83D\uDE00cd", new Pos(1, 4, 1, 5, null));
        assertThat(span).containsExactly(new LineColumn(0, 4), new LineColumn(0, 6));
    }

    @Test
    @DisplayName("a span over several lines ends at the UTF-16 column of its end line")
    void multiLine() {
        final List<LineColumn> span = span("a\uD83D\uDE00bc\n\uD83D\uDE00\uD83D\uDE00x", new Pos(1, 3, 2, 3, null));
        assertThat(span).containsExactly(new LineColumn(0, 3), new LineColumn(1, 4));
    }

    @Test
    @DisplayName("an end at the line terminator is the UTF-16 end of the line")
    void endAtTerminator() {
        final List<LineColumn> span = span("ab\uD83D\uDE00\ncd", new Pos(1, 2, 1, 4, null));
        assertThat(span).containsExactly(new LineColumn(0, 1), new LineColumn(0, 4));
    }

    @Test
    @DisplayName("an end at the end of the file is the UTF-16 end of the last line")
    void endAtEndOfFile() {
        final List<LineColumn> span = span("ab\uD83D\uDE00", new Pos(1, 2, 1, 4, null));
        assertThat(span).containsExactly(new LineColumn(0, 1), new LineColumn(0, 4));
    }

    @Test
    @DisplayName("a CRLF file keeps the lines and the UTF-16 columns")
    void crlf() {
        final String text = "a\uD83D\uDE00\r\nb\uD83D\uDE00c";
        assertAll(
                () -> assertThat(span(text, new Pos(1, 2, 1, 3, null)))
                        .containsExactly(new LineColumn(0, 1), new LineColumn(0, 3)),
                () -> assertThat(span(text, new Pos(2, 2, 2, 3, null)))
                        .containsExactly(new LineColumn(1, 1), new LineColumn(1, 3)));
    }

    @Test
    @DisplayName("an empty span covers the code point at its start, or nothing at the line end")
    void emptySpan() {
        final String text = "a\uD83D\uDE00";
        assertAll(
                () -> assertThat(span(text, new Pos(1, 2, 1, 2, null)))
                        .containsExactly(new LineColumn(0, 1), new LineColumn(0, 3)),
                () -> assertThat(span(text, new Pos(1, 3, 1, 3, null)))
                        .containsExactly(new LineColumn(0, 3), new LineColumn(0, 3)));
    }

    @Test
    @DisplayName("a facade line of other widths than the real line is not used for the columns")
    void maskedLineOfOtherWidths() {
        final List<LineColumn> span = span("a\uD83D\uDE00b", new Pos(1, 3, 1, 4, "a#b"));
        assertThat(span).containsExactly(new LineColumn(0, 3), new LineColumn(0, 4));
    }

    @Test
    @DisplayName("a facade line that is as wide as the real one up to the last column is shown")
    void maskedLineWithAnotherEnd() {
        for (final String real : List.of("port: Portt = 5", "port: Portt = 5432", "port: Portt = \uD83D\uDE00")) {
            final Pos position = new Pos(1, 7, 1, 12, "port: Portt = ***");
            final SourceMap sources = SourceMap.create();
            final Span span = ShownSources.build(List.of(position), sources, Cancellation.NONE,
                    XiniDiagnostic::resource, _ -> real).span(position);
            assertThat(span).isNotNull();
            assertThat(sources.unit(span.unit()).text().asString()).isEqualTo("port: Portt = ***");
            assertThat(span.start()).isEqualTo(6);
            assertThat(span.end()).isEqualTo(11);
        }
    }

    /**
     * Builds the synthetic span of a diagnostic over a real text.
     *
     * @param real real file text
     * @param position diagnostic position
     * @return UTF-16 line and column of the start and of the end
     */
    @NotNull
    private static List<LineColumn> span(@NotNull final String real, @NotNull final Pos position) {
        final SourceMap sources = SourceMap.create();
        final ShownSources shown = ShownSources.build(List.of(position), sources, Cancellation.NONE,
                XiniDiagnostic::resource, _ -> real);
        final Span span = shown.span(position);
        assertThat(span).isNotNull();
        final LineMap lines = sources.unit(span.unit()).text().lines();
        return List.of(lines.lineColumn(span.start(), ColumnUnit.UTF16),
                lines.lineColumn(span.end(), ColumnUnit.UTF16));
    }

    /**
     * Facade diagnostic with a fixed position.
     *
     * @param line start line
     * @param column start column
     * @param endLine end line
     * @param endColumn exclusive end column
     * @param sourceLine facade line or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Pos(int line, int column, int endLine, int endColumn,
                       @Nullable String sourceLine) implements XiniDiagnostic {

        /**
         * Returns a code.
         *
         * @return the code
         */
        @Override
        @NotNull
        public String code() {
            return "XINI1102";
        }

        /**
         * Returns a severity.
         *
         * @return error
         */
        @Override
        @NotNull
        public Severity severity() {
            return Severity.ERROR;
        }

        /**
         * Returns a message.
         *
         * @return the message
         */
        @Override
        @NotNull
        public String message() {
            return "m";
        }

        /**
         * Returns a file.
         *
         * @return the file
         */
        @Override
        @Nullable
        public String file() {
            return "/r/a.xini";
        }

        /**
         * Returns the full file.
         *
         * @return the file
         */
        @Override
        @Nullable
        public String resource() {
            return "/r/a.xini";
        }

        /**
         * Returns no help.
         *
         * @return {@code null}
         */
        @Override
        @Nullable
        public String help() {
            return null;
        }

        /**
         * Returns a rendering.
         *
         * @return the message
         */
        @Override
        @NotNull
        public String render() {
            return "m";
        }
    }
}
