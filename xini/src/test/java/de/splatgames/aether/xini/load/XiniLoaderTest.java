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

package de.splatgames.aether.xini.load;

import de.splatgames.aether.xini.Xini;
import de.splatgames.aether.xini.XiniConfig;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.exception.XiniLoadException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests builder settings, failures and reusable loader isolation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniLoaderTest {

    /**
     * Isolated missing-file fixture.
     */
    @TempDir
    private Path tempDir;

    @Test
    void defaultsAndBuiltCopiesKeepIniSectionsOpaque() {
        final XiniSource source = XiniSource.text("app.ini", "[server.tls]\ncert = c\n");
        final XiniLoader.Builder builder = Xini.loader();
        final XiniLoader opaque = builder.build();
        assertThat(builder.iniSectionSeparator('.')).isSameAs(builder);
        assertAll(
                () -> assertThat(opaque.load(source).getString("\"server.tls\".cert")).isEqualTo("c"),
                () -> assertThat(builder.load(source).getString("server.tls.cert")).isEqualTo("c"),
                () -> assertThat(builder.build().toBuilder().load(source).getString("server.tls.cert"))
                        .isEqualTo("c"));
    }

    @Test
    void iniSectionSeparatorRefusesInvisibleCharacters() {
        final char[] invalid = {' ', '\t', '\n', '\u007F', '\u0085', '\uD800'};
        for (final char separator : invalid) {
            final String codePoint = String.format(Locale.ROOT, "U+%04X", (int) separator);
            assertThatThrownBy(() -> Xini.loader().iniSectionSeparator(separator))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("iniSectionSeparator must be a visible character: " + codePoint);
        }
    }

    @Test
    void charsetDecodesBytesOnly() {
        final byte[] latin = {(byte) 'k', (byte) ' ', (byte) '=', (byte) ' ', (byte) 0xE4, (byte) '\n'};
        final XiniLoader latinLoader = Xini.loader().charset(StandardCharsets.ISO_8859_1).build();
        assertThat(latinLoader.load(XiniSource.bytes("a.xini", latin)).getString("k")).isEqualTo("ä");
        assertThat(latinLoader.load(XiniSource.text("a.xini", "k = ä\n")).getString("k")).isEqualTo("ä");
        assertThatThrownBy(() -> Xini.load(XiniSource.bytes("a.xini", latin)))
                .isInstanceOf(XiniLoadException.class).extracting("code").isEqualTo("XINI0010");
    }

    @Test
    void byteOrderMarksOverrideTheFallbackCharset() {
        final byte[] utf8 = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, (byte) 'k', (byte) '=',
                (byte) 0xC3, (byte) 0xA4, (byte) '\n'};
        final byte[] utf16 = {(byte) 0xFF, (byte) 0xFE, (byte) 'k', 0, (byte) '=', 0,
                (byte) 0xE4, 0, (byte) '\n', 0};
        final XiniLoader loader = Xini.loader().charset(StandardCharsets.ISO_8859_1).build();
        assertAll(
                () -> assertThat(loader.load(XiniSource.bytes("a.xini", utf8)).getString("k")).isEqualTo("ä"),
                () -> assertThat(loader.load(XiniSource.bytes("a.xini", utf16)).getString("k")).isEqualTo("ä"));
    }

    @Test
    void warningOnlyLoadsAndErrorsThrow() {
        final XiniConfig warning = Xini.load(XiniSource.text("a.ini", "[s]\nport = first\nport = second\n"));
        assertThat(warning.getString("s.port")).isEqualTo("second");
        assertThatThrownBy(() -> Xini.load(XiniSource.text("a.xini", "[s]\n = one\n = two\n")))
                .isInstanceOf(XiniLoadException.class).satisfies(exception -> {
                    final XiniLoadException load = (XiniLoadException) exception;
                    assertThat(load.code()).isEqualTo("XINI0024");
                    assertThat(load.getMessage()).contains(
                            " --> mem:/a.xini:2:2",
                            " --> mem:/a.xini:3:2");
                });
    }

    @Test
    void missingFileAndDirectoryBecomeLoadFailures() {
        final Path missing = this.tempDir.resolve("missing.ini");
        assertThatThrownBy(() -> Xini.load(missing)).isInstanceOf(XiniLoadException.class)
                .satisfies(exception -> assertThat(((XiniLoadException) exception).code()).isEqualTo("XINI1405"));
        assertThatThrownBy(() -> Xini.load(this.tempDir)).isInstanceOf(XiniLoadException.class)
                .hasMessageContaining("cannot be read");
    }

    @Test
    void sizeLimitAcceptsTheBoundaryAndRejectsTheNextByte() {
        final byte[] boundary = new byte[1_048_576];
        Arrays.fill(boundary, (byte) ' ');
        boundary[0] = ';';
        assertThat(Xini.load(XiniSource.bytes("boundary.ini", boundary)).snapshot().files()).hasSize(1);
        final byte[] oversize = Arrays.copyOf(boundary, boundary.length + 1);
        assertThatThrownBy(() -> Xini.load(XiniSource.bytes("oversize.ini", oversize)))
                .isInstanceOf(XiniLoadException.class)
                .satisfies(exception -> {
                    final XiniLoadException load = (XiniLoadException) exception;
                    assertThat(load.code()).isEqualTo("XINI1409");
                    assertThat(load.getMessage()).contains("`LoadLimits.withMaxFileBytes(int)`");
                });
    }

    @Test
    void keyLimitLoadsTheBoundaryAndRejectsOneMoreKey() {
        final StringBuilder text = new StringBuilder(800_000);
        for (int index = 0; index < 100_001; index++) {
            text.append(Integer.toString(index, 36)).append("=v\n");
        }
        final int finalLine = text.lastIndexOf(Integer.toString(100_000, 36) + "=v\n");
        final String boundary = text.substring(0, finalLine);
        assertThat(Xini.load(XiniSource.text("boundary.ini", boundary)).snapshot().files()).hasSize(1);
        assertThatThrownBy(() -> Xini.load(XiniSource.text("oversize.ini", text.toString())))
                .isInstanceOf(XiniLoadException.class)
                .satisfies(exception -> {
                    final XiniLoadException load = (XiniLoadException) exception;
                    assertThat(load.code()).isEqualTo("XINI0040");
                    assertThat(load.getMessage()).contains("`LoadLimits.withMaxKeys(");
                });
    }

    @Test
    @DisplayName("parser nesting limits remain XINI load failures")
    void parserNestingLimitsRemainXiniLoadFailures() {
        final List<String> inputs = List.of(nestedList(300), unclosedList(5_000), nestedMap(300));
        for (int index = 0; index < inputs.size(); index++) {
            final boolean closedList = index == 0;
            final XiniSource source = XiniSource.text("deep-" + index + ".xini", inputs.get(index));
            final XiniLoadResult result = Xini.tryLoad(source);

            assertAll(
                    () -> assertThat(result.hasErrors()).isTrue(),
                    () -> assertThat(result.codes()).contains("XINI0040"),
                    () -> assertThat(result.render()).contains("framework code: AN0202"));
            assertThatThrownBy(() -> Xini.load(source))
                    .isInstanceOf(XiniLoadException.class)
                    .satisfies(exception -> {
                        final XiniLoadException load = (XiniLoadException) exception;
                        assertThat(load.code()).startsWith("XINI");
                        if (closedList) {
                            assertThat(load.code()).isEqualTo("XINI0040");
                        }
                        assertThat(load.diagnostics()).extracting(XiniDiagnostic::code).contains("XINI0040");
                    });
        }
    }

    /**
     * Creates a value beyond the parser's configured nesting limit.
     *
     * @param depth number of matched list delimiters
     * @return a complete XINI document containing the deep value
     */
    @NotNull
    private static String nestedList(final int depth) {
        final StringBuilder text = new StringBuilder("#xini 1\nk = ");
        text.append("[".repeat(depth));
        text.append("]".repeat(depth));
        return text.toString();
    }

    /**
     * Creates an unterminated value beyond the parser's configured nesting limit.
     *
     * @param depth number of unmatched list delimiters
     * @return a XINI document containing the deep incomplete value
     */
    @NotNull
    private static String unclosedList(final int depth) {
        return "#xini 1\nk = " + "[".repeat(depth);
    }

    /**
     * Creates nested map entries beyond the parser's configured nesting limit.
     *
     * @param depth number of nested map entries
     * @return a XINI document containing the deep map
     */
    @NotNull
    private static String nestedMap(final int depth) {
        return "#xini 1\nk = {" + "a = {".repeat(depth);
    }

    @Test
    void foreignSourceIsRefused() {
        final XiniSource foreign = new XiniSource() {
            @NotNull
            @Override
            public String name() {
                return "foreign";
            }
        };
        assertThatThrownBy(() -> Xini.load(foreign)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the source was not created by XiniSource");
    }

    @Test
    void twoLoadsAreIndependentAndConcurrentLoadsAgree() throws Exception {
        final XiniSource source = XiniSource.text("a.xini", "k = value\n");
        final XiniLoader loader = Xini.loader().build();
        assertThat(loader.load(source)).isNotSameAs(loader.load(source));
        final CountDownLatch start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(8)) {
            final List<Future<String>> futures = java.util.stream.IntStream.range(0, 8)
                    .mapToObj(index -> executor.submit(() -> {
                        if (!start.await(30, TimeUnit.SECONDS)) {
                            throw new IllegalStateException("load start timed out");
                        }
                        return loader.load(source).getString("k");
                    })).toList();
            start.countDown();
            for (final Future<String> future : futures) {
                assertThat(future.get(60, TimeUnit.SECONDS)).isEqualTo("value");
            }
            executor.shutdown();
            assertThat(executor.awaitTermination(60, TimeUnit.SECONDS)).isTrue();
        }
    }
}
