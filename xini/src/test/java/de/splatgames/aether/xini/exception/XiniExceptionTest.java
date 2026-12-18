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

package de.splatgames.aether.xini.exception;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.load.XiniLoadResult;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.read.XiniRender;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.lang.reflect.Modifier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests stable exception metadata, rendering and hierarchy.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniExceptionTest {

    @Test
    @DisplayName("a missing key carries its code, summary, path, suggestion and bounded rendering")
    void missingKeyCarriesCodeSummaryPathSuggestionAndBoundedRendering() {
        final XiniConfig config = Xini.load(XiniSource.text("app.xini", "[server]\nport = 8080\n"));
        final XiniMissingKeyException exception = (XiniMissingKeyException) catchThrowable(
                () -> config.getString("server.prot"));
        assertAll(
                () -> assertThat(exception.code()).isEqualTo("XINI5000"),
                () -> assertThat(exception.summary())
                        .isEqualTo(exception.getMessage().lines().findFirst().orElseThrow()),
                () -> assertThat(exception.summary()).isEqualTo(
                        "error[XINI5000]: key `server.prot` does not exist"),
                () -> assertThat(exception.path().toString()).isEqualTo("server.prot"),
                () -> assertThat(exception.suggestion()).isEqualTo("server.port"),
                () -> assertThat(exception.getMessage()).isEqualTo("""
                        error[XINI5000]: key `server.prot` does not exist
                        error[XINI5000]: key `server.prot` does not exist
                          |
                          | = note: read by getString("server.prot")
                          | = help: a key with a similar name exists: `server.port` (mem:/app.xini:2:1)"""));
    }

    @Test
    @DisplayName("a load failure renders both errors in source order")
    void loadFailureRendersBothErrorsInOrder() {
        final XiniLoadException exception = (XiniLoadException) catchThrowable(
                () -> Xini.load(XiniSource.text("bad.xini", "[s]\n = one\n = two\n")));
        assertThat(exception.getMessage()).isEqualTo("""
                error[XINI0024]: empty key before `=` (mem:/bad.xini:2:2)
                error[XINI0024]: empty key before `=`
                 --> mem:/bad.xini:2:2
                  |
                2 |  = one
                  |  ^

                error[XINI0024]: empty key before `=`
                 --> mem:/bad.xini:3:2
                  |
                3 |  = two
                  |  ^""");
    }

    @Test
    @DisplayName("a load failure message uses the human source block")
    void loadFailureMessageUsesTheHumanSourceBlock() {
        final String marker = "zQ7vK9mR2pL4";
        final XiniLoadException exception = (XiniLoadException) catchThrowable(
                () -> Xini.load(XiniSource.text("bad.xini", "[s]\n = " + marker + "\n")));
        assertThat(exception.getMessage()).contains(marker, "|", "error[XINI0024]");
    }

    @Test
    @DisplayName("summaries and messages keep long and multiline source names on one line")
    void summaryAndMessageKeepLongAndMultilineSourceNamesOnOneLine() {
        final String multilineName = "a: error[x\ny.ini";
        final XiniLoadException multiline = (XiniLoadException) catchThrowable(
                () -> Xini.load(XiniSource.text(multilineName, " = v\n")));
        final String longName = "n".repeat(10_000) + ".ini";
        final XiniLoadException longNameFailure = (XiniLoadException) catchThrowable(
                () -> Xini.load(XiniSource.text(longName, " = v\n")));
        assertAll(
                () -> assertThat(multiline.summary()).doesNotContain("\n", "\r", "\u0085", " ", " "),
                () -> assertThat(multiline.summary()).contains(
                        "error[XINI0024]: empty key before `=` (mem:/a: error[x\\ny.ini:1:2)"),
                () -> assertThat(longNameFailure.summary()).hasSizeLessThanOrEqualTo(120)
                        .contains("error[XINI0024]"),
                () -> assertThat(longNameFailure.getMessage()).startsWith(longNameFailure.summary() + "\n")
                        .contains("error[XINI0024]").hasSizeLessThanOrEqualTo(8_192));
    }

    @Test
    @DisplayName("human diagnostic headers escape a line separator in the source name")
    void humanDiagnosticHeadersEscapeLineSeparatorsInSourceNames() {
        final XiniLoadException exception = (XiniLoadException) catchThrowable(
                () -> Xini.load(XiniSource.text("bad\u2028name.xini", " = value\n")));
        assertAll(
                () -> assertThat(exception.getMessage()).contains("mem:/bad\\u2028name.xini"),
                () -> assertThat(exception.render()).contains("mem:/bad\\u2028name.xini"),
                () -> assertThat(exception.getMessage()).doesNotContain("\u2028"),
                () -> assertThat(exception.render()).doesNotContain("\u2028"));
    }

    @Test
    @DisplayName("deserialization preserves summary-only diagnostic block separation")
    void deserializationPreservesSummaryOnlyDiagnosticBlockSeparation() throws IOException, ClassNotFoundException {
        final XiniLoadResult result = Xini.tryLoad(XiniSource.text(
                "secret.xini", "#xini 1\nsecret k \"hunter2\"\n = x\n"));
        final XiniLoadException original = (XiniLoadException) catchThrowable(result::configOrThrow);
        final XiniLoadException restored = roundTrip(original);
        assertAll(
                () -> assertThat(restored.render()).isEqualTo(original.render()),
                () -> assertThat(restored.result().render()).isEqualTo(original.result().render()),
                () -> assertThat(restored.render(XiniRender.terminal())).isEqualTo(restored.render()));
    }

    @Test
    @DisplayName("the exception hierarchy is abstract where specified and has no public construction")
    void hierarchyIsAbstractWhereSpecifiedAndHasNoPublicConstruction() {
        assertAll(
                () -> assertThat(XiniLoadException.class.getSuperclass()).isEqualTo(XiniException.class),
                () -> assertThat(XiniMissingKeyException.class.getSuperclass()).isEqualTo(XiniAccessException.class),
                () -> assertThat(XiniScriptDeniedException.class.getSuperclass()).isEqualTo(XiniScriptException.class),
                () -> assertThat(XiniScriptException.class.getSuperclass()).isEqualTo(XiniAccessException.class),
                () -> assertThat(XiniAccessException.class.getSuperclass()).isEqualTo(XiniException.class),
                () -> assertThat(XiniException.class.getSuperclass()).isEqualTo(RuntimeException.class),
                () -> assertThat(Modifier.isAbstract(XiniException.class.getModifiers())).isTrue(),
                () -> assertThat(Modifier.isAbstract(XiniAccessException.class.getModifiers())).isTrue(),
                () -> assertThat(Modifier.isAbstract(XiniScriptException.class.getModifiers())).isTrue(),
                () -> assertThat(XiniLoadException.class.getConstructors()).isEmpty(),
                () -> assertThat(XiniMissingKeyException.class.getConstructors()).isEmpty(),
                () -> assertThat(XiniScriptDeniedException.class.getConstructors()).isEmpty());
    }

    /**
     * Serializes and restores one load exception through its public serialization form.
     *
     * @param exception source exception
     * @return restored equivalent exception
     * @throws IOException if serialization fails
     * @throws ClassNotFoundException if deserialization cannot resolve a class
     */
    @NotNull
    private static XiniLoadException roundTrip(@NotNull final XiniLoadException exception)
            throws IOException, ClassNotFoundException {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream output = new ObjectOutputStream(bytes)) {
            output.writeObject(exception);
        }
        try (ObjectInputStream input = new ObjectInputStream(new ByteArrayInputStream(bytes.toByteArray()))) {
            return (XiniLoadException) input.readObject();
        }
    }
}
