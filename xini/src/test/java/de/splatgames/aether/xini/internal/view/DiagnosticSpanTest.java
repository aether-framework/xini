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


package de.splatgames.aether.xini.internal.view;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.source.SourceMap;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.diagnostic.XiniAccessCodes;
import de.splatgames.aether.xini.internal.render.RenderPlan;
import de.splatgames.aether.xini.internal.render.ShownDiagnostic;
import de.splatgames.aether.xini.model.header.ScriptMode;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InvalidObjectException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.ObjectStreamClass;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the end of a diagnostic's span and its help: the exclusive code-point end in every shape of text, the
 * conservative end of a plan that masks, and the checks on the values that carry them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class DiagnosticSpanTest {

    @Test
    @DisplayName("the end is counted in code points after an astral character")
    void endAfterAstral() {
        final XiniDiagnostic diagnostic = shown("a\uD83D\uDE00b\uD83D\uDE00c\n", 1, 6);
        assertThat(positions(diagnostic)).containsExactly(1, 2, 1, 5);
    }

    @Test
    @DisplayName("a span over several lines ends on its end line")
    void endOnAnotherLine() {
        assertThat(positions(shown("ab\ncd\n", 1, 4))).containsExactly(1, 2, 2, 2);
    }

    @Test
    @DisplayName("an end at the line terminator is the column after the last character")
    void endAtTerminator() {
        assertThat(positions(shown("ab\ncd", 0, 2))).containsExactly(1, 1, 1, 3);
    }

    @Test
    @DisplayName("an end at the end of the text is the column after the last character")
    void endAtEndOfText() {
        assertThat(positions(shown("ab", 0, 2))).containsExactly(1, 1, 1, 3);
    }

    @Test
    @DisplayName("with CRLF a span ending at the next line start ends in column one of that line")
    void crlf() {
        assertAll(
                () -> assertThat(positions(shown("ab\r\ncd", 0, 4))).containsExactly(1, 1, 2, 1),
                () -> assertThat(positions(shown("ab\r\ncd", 1, 6))).containsExactly(1, 2, 2, 3));
    }

    @Test
    @DisplayName("an empty span ends where it starts")
    void emptySpan() {
        assertThat(positions(shown("a\uD83D\uDE00b\n", 3, 3))).containsExactly(1, 3, 1, 3);
    }

    @Test
    @DisplayName("a load that writes a secret and succeeds keeps the real end and the help")
    void successfulSecretKeepsTheEnd(@TempDir @NotNull final Path directory) throws IOException {
        final Path file = directory.resolve("a.xini");
        Files.writeString(file, "#inlcude 'x'\nsecret s: int = 4242\n");
        final List<XiniDiagnostic> diagnostics = Xini.loader().root(directory).scripts(ScriptMode.DENY)
                .tryLoad(file).diagnostics();
        final XiniDiagnostic marker = diagnostics.stream()
                .filter(diagnostic -> diagnostic.code().equals("XINI0005")).findFirst().orElseThrow();
        final XiniDiagnostic nearMiss = diagnostics.stream()
                .filter(diagnostic -> diagnostic.code().equals("XINI0230")).findFirst().orElseThrow();
        assertAll(
                () -> assertThat(marker.help()).isEqualTo("add `#xini 1` as the first line"),
                () -> assertThat(nearMiss.endLine()).isEqualTo(1),
                () -> assertThat(nearMiss.endColumn()).isEqualTo(9),
                () -> assertThat(nearMiss.sourceLine()).isEqualTo("#inlcude 'x'"),
                () -> assertThat(diagnostics).allSatisfy(diagnostic -> {
                    assertThat(diagnostic.render()).doesNotContain("4242");
                    assertThat(diagnostic.help() == null ? "" : diagnostic.help()).doesNotContain("4242");
                    assertThat(diagnostic.sourceLine() == null ? "" : diagnostic.sourceLine())
                            .doesNotContain("4242");
                }));
    }

    @Test
    @DisplayName("a plan that masks because of a secret reports no span length")
    void maskingPlansReportNoLength(@TempDir @NotNull final Path directory) throws IOException {
        final Path summary = directory.resolve("summary.xini");
        Files.writeString(summary, "#xini 1\n#inlcude 'x'\nsecret s: int = QZJWVKQZJW\n");
        Files.writeString(directory.resolve("b.xini"), "#xini 1\nsecret s: int = 5\n");
        final Path included = directory.resolve("a.xini");
        Files.writeString(included, "#xini 1\n#include 'b.xini'\n#inlcude 'x'\n");
        for (final Path file : List.of(summary, included)) {
            final List<XiniDiagnostic> diagnostics = Xini.loader().root(directory).scripts(ScriptMode.DENY)
                    .tryLoad(file).diagnostics();
            final XiniDiagnostic nearMiss = diagnostics.stream()
                    .filter(diagnostic -> diagnostic.code().equals("XINI0230")).findFirst().orElseThrow();
            assertAll(file.toString(),
                    () -> assertThat(nearMiss.line()).isPositive(),
                    () -> assertThat(nearMiss.endLine()).isEqualTo(nearMiss.line()),
                    () -> assertThat(nearMiss.endColumn()).isEqualTo(nearMiss.column()));
        }
    }

    @Test
    @DisplayName("a view needs an end at or after its start and a line for a located diagnostic")
    void shownDiagnosticChecksTheEnd() {
        final ShownDiagnostic base = raw("ab\ncd\n", 4, 5);
        assertAll(
                () -> assertThat(base.line()).isEqualTo(2),
                () -> assertThatThrownBy(() -> copy(base, 1, 3)).isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> copy(base, 2, 0)).isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> copy(base, 0, 0)).isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> copy(base, 2, 1)).isInstanceOf(IllegalArgumentException.class),
                () -> assertThat(copy(base, 2, 2).endColumn()).isEqualTo(2),
                () -> assertThat(copy(base, 3, 1).endLine()).isEqualTo(3));
    }

    @Test
    @DisplayName("the serial form is a new version and a stream whose end precedes its start is refused")
    void serializedEndIsChecked() throws IOException, ClassNotFoundException {
        final XiniDiagnostic diagnostic = shown("ab\ncd\n", 4, 5);
        final byte[] valid = bytes(diagnostic);
        final ByteBuffer ints = ByteBuffer.allocate(16).putInt(diagnostic.column()).putInt(diagnostic.endColumn())
                .putInt(diagnostic.endLine()).putInt(diagnostic.line());
        final byte[] marker = ints.array();
        final int at = indexOf(valid, marker);
        final byte[] forged = valid.clone();
        ByteBuffer.wrap(forged).putInt(at + 8, 1);
        assertAll(
                () -> assertThat(ObjectStreamClass.lookup(Class.forName(
                        "de.splatgames.aether.xini.internal.view.DiagnosticView"))
                        .getSerialVersionUID()).isNotEqualTo(1L),
                () -> assertThat(at).isPositive(),
                () -> assertThat(read(valid)).isEqualTo(diagnostic),
                () -> assertThatThrownBy(() -> read(forged)).isInstanceOf(InvalidObjectException.class));
    }

    /**
     * Writes an object stream.
     *
     * @param value the value
     * @return the bytes
     * @throws IOException on a write failure
     */
    private static byte @NotNull [] bytes(@NotNull final Object value) throws IOException {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
            output.writeObject(value);
        }
        return bytes.toByteArray();
    }

    /**
     * Reads an object stream.
     *
     * @param bytes the stream
     * @return the object
     * @throws IOException on a read failure
     * @throws ClassNotFoundException if a class is missing
     */
    @NotNull
    private static Object read(@NotNull final byte @NotNull [] bytes) throws IOException, ClassNotFoundException {
        try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
            return input.readObject();
        }
    }

    /**
     * Finds a byte sequence.
     *
     * @param data the bytes
     * @param part the sequence
     * @return the first index, or -1
     */
    private static int indexOf(@NotNull final byte @NotNull [] data, @NotNull final byte @NotNull [] part) {
        for (int index = 0; index + part.length <= data.length; index++) {
            boolean same = true;
            for (int offset = 0; same && offset < part.length; offset++) {
                same = data[index + offset] == part[offset];
            }
            if (same) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Copies a view with another end.
     *
     * @param base the view
     * @param endLine the end line
     * @param endColumn the end column
     * @return the copy
     */
    @NotNull
    private static ShownDiagnostic copy(@NotNull final ShownDiagnostic base, final int endLine, final int endColumn) {
        return new ShownDiagnostic(base.source(), base.shown(), base.code(), base.severity(), base.message(),
                base.file(), base.resource(), base.line(), base.column(), endLine, endColumn, base.help(),
                base.block(), base.sourceLine(), base.hostShown(), base.hostSources(), base.note());
    }

    /**
     * Returns the start and end of a diagnostic.
     *
     * @param diagnostic the diagnostic
     * @return line, column, end line and end column
     */
    @NotNull
    private static List<Integer> positions(@NotNull final XiniDiagnostic diagnostic) {
        return List.of(diagnostic.line(), diagnostic.column(), diagnostic.endLine(), diagnostic.endColumn());
    }

    /**
     * Shows a diagnostic over a span of a text through a human plan.
     *
     * @param text the text
     * @param start the UTF-16 start
     * @param end the UTF-16 end
     * @return the internal projection
     */
    @NotNull
    private static ShownDiagnostic raw(@NotNull final String text, final int start, final int end) {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("s.xini", text));
        final Diagnostic source = Diagnostic.builder(de.splatgames.aether.nodes.diagnostic.Severity.ERROR,
                Message.text("m")).code(XiniAccessCodes.REPORT_LIMIT_REACHED)
                .primary(unit.span(start, end), null).build();
        return RenderPlan.human(sources).show(DiagnosticList.of(List.of(source))).getFirst();
    }

    /**
     * Shows a diagnostic over a span of a text as a facade diagnostic.
     *
     * @param text the text
     * @param start the UTF-16 start
     * @param end the UTF-16 end
     * @return the facade diagnostic
     */
    @NotNull
    private static XiniDiagnostic shown(@NotNull final String text, final int start, final int end) {
        return new DiagnosticView(raw(text, start, end));
    }
}
