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
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniMemoryFiles;
import de.splatgames.aether.xini.load.XiniSource;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests that a diagnostic's source line never shows more than the facade's own rendering of it.
 *
 * <p>Every masked or omitted case has a positive control: the same input without {@code secret} shows the marker in
 * the source line, so an oracle that never matches cannot pass the test.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class SourceLineTest {

    @Test
    @DisplayName("an ordinary load returns the real line without its terminator")
    void ordinaryLoadReturnsRealLine() {
        final XiniDiagnostic lf = first(Xini.tryLoad(XiniSource.text(
                "plain.xini", "#xini 1\nclient_secret: int = visible-data\n")));
        final XiniDiagnostic crlf = first(Xini.tryLoad(XiniSource.text(
                "crlf.xini", "#xini 1\r\nclient_secret: int = visible-data\r\n")));
        assertAll(
                () -> assertThat(lf.line()).isEqualTo(2),
                () -> assertThat(lf.sourceLine()).isEqualTo("client_secret: int = visible-data"),
                () -> assertThat(lf.render()).contains("client_secret: int = visible-data"),
                () -> assertThat(crlf.line()).isEqualTo(2),
                () -> assertThat(crlf.sourceLine()).isEqualTo("client_secret: int = visible-data"));
    }

    @Test
    @DisplayName("a masked load returns the masked line with equal code-point length")
    void maskedLoadReturnsMaskedLine() {
        final XiniLoadResult masked = Xini.tryLoad(XiniSource.text(
                "secret.xini", "secret password = \"zQ7vK9mR2pL4\"\n"));
        final XiniLoadResult control = Xini.tryLoad(XiniSource.text(
                "control.xini", "password = \"zQ7vK9mR2pL4\"\n"));
        final XiniDiagnostic diagnostic = first(masked);
        assertAll(
                () -> assertThat(masked.hasErrors()).isFalse(),
                () -> assertThat(diagnostic.code()).isEqualTo("XINI0005"),
                () -> assertThat(diagnostic.sourceLine()).isEqualTo("secret password =***************"),
                () -> assertThat(diagnostic.render()).contains(diagnostic.sourceLine()),
                () -> assertThat(hasWindow(String.valueOf(diagnostic.sourceLine()), "zQ7vK9mR2pL4")).isFalse(),
                () -> assertThat(first(control).sourceLine()).isEqualTo("password = \"zQ7vK9mR2pL4\""),
                () -> assertThat(hasWindow(String.valueOf(first(control).sourceLine()), "zQ7vK9mR2pL4")).isTrue());
    }

    @Test
    @DisplayName("an astral secret is masked without changing the code-point length of the line")
    void astralSecretKeepsCodePointLength() {
        final XiniDiagnostic diagnostic = first(Xini.tryLoad(XiniSource.text(
                "astral.xini", "secret password = \"😀aB3dE5fG7hJ9\"\n")));
        final String line = String.valueOf(diagnostic.sourceLine());
        assertAll(
                () -> assertThat(diagnostic.sourceLine()).isNotNull(),
                () -> assertThat(line.codePointCount(0, line.length())).isEqualTo(33),
                () -> assertThat(line).startsWith("secret password ="),
                () -> assertThat(hasWindow(line, "aB3dE5fG7hJ9")).isFalse(),
                () -> assertThat(line).doesNotContain("😀"));
    }

    @Test
    @DisplayName("a failed load that defines a secret prints no source line under the summary plan")
    void summaryPlanReturnsNull() {
        final XiniLoadResult result = Xini.tryLoad(XiniSource.text(
                "residue.xini", "#xini 1\nsecret k \"hunter2\"\n"));
        final XiniLoadResult control = Xini.tryLoad(XiniSource.text(
                "control.xini", "#xini 1\nk = \"hunter2\n"));
        assertAll(
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(result.diagnostics()).anyMatch(diagnostic -> diagnostic.line() > 0),
                () -> assertThat(result.diagnostics()).allMatch(diagnostic -> diagnostic.sourceLine() == null),
                () -> assertThat(control.hasErrors()).isTrue(),
                () -> assertThat(control.diagnostics()).anyMatch(
                        diagnostic -> hasWindow(String.valueOf(diagnostic.sourceLine()), "hunter2")));
    }

    @Test
    @DisplayName("a multi-file load with a secret prints no source line under the short plan")
    void shortPlanReturnsNull() {
        final XiniLoadResult result = Xini.tryLoad(XiniSource.memory(XiniMemoryFiles.of(Map.of(
                "root.xini", "#xini 1\n#include 'child.xini'\nsecret password = \"root\"\n",
                "child.xini", "password = \"hunter3\"\n")), "root.xini"));
        final XiniLoadResult control = Xini.tryLoad(XiniSource.memory(XiniMemoryFiles.of(Map.of(
                "root.xini", "#xini 1\n#include 'child.xini'\npassword = \"root\"\n",
                "child.xini", "password = \"hunter3\"\n")), "root.xini"));
        assertAll(
                () -> assertThat(result.hasErrors()).isFalse(),
                () -> assertThat(result.diagnostics()).anyMatch(diagnostic -> diagnostic.line() > 0),
                () -> assertThat(result.diagnostics()).allMatch(diagnostic -> diagnostic.sourceLine() == null),
                () -> assertThat(control.diagnostics()).anyMatch(
                        diagnostic -> "password = \"hunter3\"".equals(diagnostic.sourceLine())));
    }

    @Test
    @DisplayName("a short plan and a locationless diagnostic have no source line, a human plan has one")
    void planDecidesSourceLine() {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("view.xini", "first\nsecond line\n"));
        final DiagnosticList positioned = DiagnosticList.of(List.of(Diagnostic.builder(
                XiniAccessCodes.REPORT_LIMIT_REACHED, Message.text("diagnostic"))
                .primary(unit.span(8, 9), null).build()));
        final DiagnosticList locationless = DiagnosticList.of(List.of(Diagnostic.builder(
                XiniAccessCodes.REPORT_LIMIT_REACHED, Message.text("diagnostic")).build()));
        assertAll(
                () -> assertThat(view(RenderPlan.human(sources), positioned).sourceLine())
                        .isEqualTo("second line"),
                () -> assertThat(view(RenderPlan.human(sources), positioned).column()).isEqualTo(3),
                () -> assertThat(view(RenderPlan.shortPlan(sources), positioned).sourceLine()).isNull(),
                () -> assertThat(view(RenderPlan.human(sources), locationless).sourceLine()).isNull());
    }

    @Test
    @DisplayName("serialization keeps the source line and equality distinguishes it")
    void serializationKeepsSourceLine() throws IOException, ClassNotFoundException {
        final SourceMap sources = SourceMap.create();
        final SourceUnit unit = sources.addRoot(SourceText.of("view.xini", "x\n"));
        final DiagnosticList diagnostics = DiagnosticList.of(List.of(Diagnostic.builder(
                XiniAccessCodes.REPORT_LIMIT_REACHED, Message.text("diagnostic"))
                .primary(unit.span(0, 1), null).build()));
        final XiniDiagnostic human = view(RenderPlan.human(sources), diagnostics);
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
            output.writeObject(human);
        }
        final Object copy;
        try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            copy = input.readObject();
        }
        assertAll(
                () -> assertThat(((XiniDiagnostic) copy).sourceLine()).isEqualTo("x"),
                () -> assertThat(copy).isEqualTo(human),
                () -> assertThat(view(RenderPlan.shortPlan(sources), diagnostics)).isNotEqualTo(human));
    }

    /**
     * Returns the first diagnostic of a load.
     *
     * @param result load result with at least one diagnostic
     * @return first facade diagnostic
     */
    @NotNull
    private static XiniDiagnostic first(@NotNull final XiniLoadResult result) {
        assertThat(result.diagnostics()).isNotEmpty();
        return result.diagnostics().getFirst();
    }

    /**
     * Projects the first diagnostic through a plan into a facade view.
     *
     * @param plan rendering plan
     * @param diagnostics framework diagnostics
     * @return facade view of the first diagnostic
     */
    @NotNull
    private static XiniDiagnostic view(@NotNull final RenderPlan plan, @NotNull final DiagnosticList diagnostics) {
        return new DiagnosticView(plan.show(diagnostics).getFirst());
    }

    /**
     * Tests the four-character marker oracle after removing SGR sequences.
     *
     * @param text candidate text
     * @param marker secret marker of at least four characters
     * @return whether any four-character window of the marker occurs
     */
    private static boolean hasWindow(@NotNull final String text, @NotNull final String marker) {
        final String plain = text.replaceAll("\\u001B\\[[0-?]*[ -/]*[@-~]", "");
        for (int offset = 0; offset <= marker.length() - 4; offset++) {
            if (plain.contains(marker.substring(offset, offset + 4))) {
                return true;
            }
        }
        return false;
    }
}
