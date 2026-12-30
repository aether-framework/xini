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

package de.splatgames.aether.xini.host;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.DiagnosticList;
import de.splatgames.aether.nodes.diagnostic.render.HumanRenderer;
import de.splatgames.aether.nodes.diagnostic.render.ShortRenderer;
import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniSource;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Tests the framework diagnostics and renderings that the host package hands out.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniHostTest {

    @Test
    @DisplayName("the framework diagnostics of a secret key's failure are masked, two secrets and a control")
    void secretFailureDiagnosticsAreMasked() {
        final List<String> first = frameworkTexts(failure("secret ", "hunter2"));
        final List<String> second = frameworkTexts(failure("secret ", "qZ7vK9mR"));
        final List<String> control = frameworkTexts(failure("", "visible9"));

        assertAll(
                () -> assertThat(first).isNotEmpty(),
                () -> assertThat(String.join("\n", first)).doesNotContain("hunter2"),
                () -> assertThat(second).isNotEmpty(),
                () -> assertThat(String.join("\n", second)).doesNotContain("qZ7vK9mR"),
                () -> assertThat(String.join("\n", control)).contains("visible9"));
    }

    @Test
    @DisplayName("the framework diagnostics keep the codes and the order of the facade diagnostics")
    void frameworkDiagnosticsKeepCodesAndOrder() {
        final XiniLoadResult result = failure("", "visible9");
        final DiagnosticList list = XiniHost.diagnostics(result.diagnostics());

        assertAll(
                () -> assertThat(list.size()).isEqualTo(result.diagnostics().size()),
                () -> assertThat(list.codeIds()).isEqualTo(result.codes()),
                () -> assertThat(list.hasErrors()).isTrue());
    }

    @Test
    @DisplayName("an empty list gives an empty framework list and an empty rendering")
    void emptyListGivesEmptyResults() {
        assertAll(
                () -> assertThat(XiniHost.diagnostics(List.of()).isEmpty()).isTrue(),
                () -> assertThat(XiniHost.render(List.of(), HumanRenderer.forTesting())).isEmpty());
    }

    @Test
    @DisplayName("a diagnostic that did not come from XINI is refused")
    void foreignDiagnosticIsRefused() {
        final List<XiniDiagnostic> foreign = List.of(new Foreign());

        assertAll(
                () -> assertThrows(IllegalArgumentException.class, () -> XiniHost.diagnostics(foreign)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> XiniHost.render(foreign, HumanRenderer.forTesting())));
    }

    @Test
    @DisplayName("a deserialised diagnostic is refused")
    void deserialisedDiagnosticIsRefused() throws IOException, ClassNotFoundException {
        final XiniDiagnostic original = failure("", "visible9").diagnostics().getFirst();
        final List<XiniDiagnostic> copied = List.of(roundTrip(original));

        assertAll(
                () -> assertThat(copied.getFirst()).isEqualTo(original),
                () -> assertThrows(IllegalArgumentException.class, () -> XiniHost.diagnostics(copied)),
                () -> assertThrows(IllegalArgumentException.class,
                        () -> XiniHost.render(copied, ShortRenderer.standard())));
    }

    @Test
    @DisplayName("null lists, elements and renderers are rejected")
    void nullsAreRejected() {
        final List<XiniDiagnostic> withNull = new ArrayList<>();
        withNull.add(null);

        assertAll(
                () -> assertThrows(NullPointerException.class, () -> XiniHost.diagnostics(null)),
                () -> assertThrows(NullPointerException.class, () -> XiniHost.diagnostics(withNull)),
                () -> assertThrows(NullPointerException.class,
                        () -> XiniHost.render(null, HumanRenderer.forTesting())),
                () -> assertThrows(NullPointerException.class, () -> XiniHost.render(List.of(), null)));
    }

    @Test
    @DisplayName("a host renderer sees masked source lines of a secret, two secrets and a control")
    void hostRendererSeesMaskedSourceLines() {
        final String first = renderedWarning("secret password = \"zQ7vK9mR2pL4\"\n");
        final String second = renderedWarning("secret password = \"aB3dE5fG7hJ9\"\n");
        final String control = renderedWarning("password = \"cD4eF6gH8jK0\"\n");

        assertAll(
                () -> assertThat(first).contains("XINI0005").contains("*").doesNotContain("zQ7vK9mR2pL4"),
                () -> assertThat(second).contains("XINI0005").contains("*").doesNotContain("aB3dE5fG7hJ9"),
                () -> assertThat(control).contains("XINI0005").contains("cD4eF6gH8jK0"));
    }

    @Test
    @DisplayName("a host renderer never sees source lines of a load that renders without them")
    void hostRendererNeverSeesSourceLinesOfShortPlans() {
        final XiniLoadResult result = Xini.tryLoad(XiniSource.text(
                "residue.xini", "#xini 1\nsecret k \"hunter2\"\n"));
        final String rendered = XiniHost.render(result.diagnostics(), HumanRenderer.forTesting());

        assertAll(
                () -> assertThat(result.hasErrors()).isTrue(),
                () -> assertThat(rendered).isNotEmpty().doesNotContain("hunter2"));
    }

    @Test
    @DisplayName("a rendering with shortened messages says so once")
    void hostRendererShowsTheNoteAboutShortenedMessagesOnce() {
        final XiniLoadResult result = Xini.tryLoad(XiniSource.text(
                "note.xini", "#xini 1\nsecret s: int = \"hunter2\"\nn: bool = maybe\n[broken\n"));

        final String rendered = XiniHost.render(result.diagnostics(), HumanRenderer.forTesting());

        assertThat(rendered.split("some messages are shortened", -1)).hasSize(2);
    }

    /**
     * Loads a file whose typed key holds a value of the wrong kind.
     *
     * @param modifier modifier text before the key, empty or {@code "secret "}
     * @param value quoted text of the value
     * @return the failed load
     */
    @NotNull
    private static XiniLoadResult failure(@NotNull final String modifier, @NotNull final String value) {
        final XiniLoadResult result = Xini.tryLoad(XiniSource.text(
                "typed.xini", "#xini 1\n" + modifier + "port: int = \"" + value + "\"\n"));
        assertThat(result.hasErrors()).isTrue();
        return result;
    }

    /**
     * Collects the messages and label texts of the framework diagnostics behind a result.
     *
     * @param result failed load
     * @return messages, label messages and note texts
     */
    @NotNull
    private static List<String> frameworkTexts(@NotNull final XiniLoadResult result) {
        final List<String> texts = new ArrayList<>();
        for (final Diagnostic diagnostic : XiniHost.diagnostics(result.diagnostics())) {
            texts.add(diagnostic.message().toPlainString());
            texts.add(diagnostic.toString());
        }
        return texts;
    }

    /**
     * Renders the warnings of a load without a version marker with a host renderer.
     *
     * @param text file text
     * @return host rendering of the warnings
     */
    @NotNull
    private static String renderedWarning(@NotNull final String text) {
        final XiniLoadResult result = Xini.tryLoad(XiniSource.text("secret.xini", text));
        assertThat(result.hasErrors()).isFalse();
        return XiniHost.render(result.diagnostics(), HumanRenderer.forTesting());
    }

    /**
     * Serialises and deserialises one diagnostic.
     *
     * @param diagnostic facade diagnostic
     * @return the copy
     * @throws IOException if a stream fails
     * @throws ClassNotFoundException if the class cannot be read back
     */
    @NotNull
    private static XiniDiagnostic roundTrip(@NotNull final XiniDiagnostic diagnostic)
            throws IOException, ClassNotFoundException {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream out = new ObjectOutputStream(bytes)) {
            out.writeObject(diagnostic);
        }
        try (ObjectInputStream in = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return (XiniDiagnostic) in.readObject();
        }
    }

    /**
     * A diagnostic that an application wrote itself.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Foreign implements XiniDiagnostic {

        /**
         * Returns a fixed code.
         *
         * @return the code
         */
        @NotNull
        @Override
        public String code() {
            return "XINI0001";
        }

        /**
         * Returns a fixed severity.
         *
         * @return the severity
         */
        @NotNull
        @Override
        public Severity severity() {
            return Severity.ERROR;
        }

        /**
         * Returns a fixed message.
         *
         * @return the message
         */
        @NotNull
        @Override
        public String message() {
            return "foreign";
        }

        /**
         * Returns no file.
         *
         * @return {@code null}
         */
        @Nullable
        @Override
        public String file() {
            return null;
        }

        /**
         * Returns no line.
         *
         * @return zero
         */
        @Override
        public int line() {
            return 0;
        }

        /**
         * Returns no column.
         *
         * @return zero
         */
        @Override
        public int column() {
            return 0;
        }

        /**
         * Returns no end line.
         *
         * @return zero
         */
        @Override
        public int endLine() {
            return 0;
        }

        /**
         * Returns no end column.
         *
         * @return zero
         */
        @Override
        public int endColumn() {
            return 0;
        }

        /**
         * Returns no help.
         *
         * @return {@code null}
         */
        @Nullable
        @Override
        public String help() {
            return null;
        }

        /**
         * Returns the message as its rendering.
         *
         * @return the rendering
         */
        @NotNull
        @Override
        public String render() {
            return "error[XINI0001]: foreign";
        }

        /**
         * Returns no source line.
         *
         * @return {@code null}
         */
        @Nullable
        @Override
        public String sourceLine() {
            return null;
        }

        /**
         * Returns no resource name.
         *
         * @return {@code null}
         */
        @Nullable
        @Override
        public String resource() {
            return null;
        }
    }
}
