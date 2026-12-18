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

package de.splatgames.aether.xini.model.path;

import com.code_intelligence.jazzer.junit.FuzzTest;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Fuzzes path parsing and literal-source round trips with committed structural seeds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniPathFuzzTest {

    /**
     * Maximum UTF-16 input units inspected by one fuzz invocation.
     */
    private static final int MAX_INPUT_LENGTH = 4_096;

    @FuzzTest
    @DisplayName("path parsing is total and every accepted path reads back")
    void parseIsTotalAndReadsBack(@NotNull final byte[] data) {
        final String text = text(data);
        final XiniPath parsed = XiniPath.tryParse(text);
        if (parsed == null) {
            assertThatThrownBy(() -> XiniPath.parse(text))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageMatching("malformed path at offset \\d+: .+")
                    .satisfies(exception -> {
                        final String message = exception.getMessage();
                        final int separator = message.indexOf(':');
                        final int offset = Integer.parseInt(message.substring("malformed path at offset ".length(),
                                separator));
                        assertThat(offset).isBetween(0, text.length());
                    });
            return;
        }

        assertAll(
                () -> assertThat(parsed.length()).isLessThanOrEqualTo(XiniPath.MAX_LENGTH),
                () -> assertThat(parsed.segments()).allSatisfy(name -> {
                    assertThat(name).isNotEmpty();
                    assertThat(PathSegment.isNormalized(name)).isTrue();
                    assertThat(name.codePoints()).noneMatch(codePoint -> codePoint >= 0xD800 && codePoint <= 0xDFFF);
                }),
                () -> assertThat(XiniPath.parse(parsed.toString())).isEqualTo(parsed)
                        .hasSameHashCodeAs(parsed),
                () -> assertThat(XiniPath.parse(parsed.toString()).compareTo(parsed)).isZero(),
                () -> assertThat(XiniPath.of(parsed.segments().toArray(String[]::new))).isEqualTo(parsed));
    }

    @FuzzTest
    @DisplayName("literal segments always have canonical parseable source forms")
    void literalSegmentsReadBack(@NotNull final byte[] data) {
        final String text = text(data);
        final List<String> names = splitNames(text);
        final XiniPath path = XiniPath.of(names.toArray(String[]::new));

        assertThat(XiniPath.parse(path.toString())).isEqualTo(path);
        for (final String name : names) {
            final PathSegment segment = PathSegment.of(name);
            assertThat(PathSegment.parse(segment.toString())).isEqualTo(segment);
        }
    }

    @Test
    @DisplayName("committed seeds reach dotted quoted malformed normalized and deep shapes")
    void seedsReachTheirShapes() throws IOException {
        final Path root = Path.of("src/test/resources/de/splatgames/aether/xini/model/path",
                "XiniPathFuzzTestInputs", "parseIsTotalAndReadsBack");
        final XiniPath quoted = XiniPath.tryParse(read(root.resolve("quoted")));
        final XiniPath escapes = XiniPath.tryParse(read(root.resolve("escapes")));
        final XiniPath decomposed = XiniPath.tryParse(read(root.resolve("decomposed")));
        final XiniPath deep = XiniPath.tryParse(read(root.resolve("deep")));

        assertAll(
                () -> assertThat(quoted).isNotNull().extracting(XiniPath::length).isEqualTo(2),
                () -> assertThat(escapes).isNotNull().satisfies(path ->
                        assertThat(path.segments().getFirst()).contains(new String(Character.toChars(0x1F600)))),
                () -> assertThat(XiniPath.tryParse(read(root.resolve("double-dot")))).isNull(),
                () -> assertThat(XiniPath.tryParse(read(root.resolve("unterminated")))).isNull(),
                () -> assertThat(decomposed).isNotNull().satisfies(path ->
                        assertThat(path.segments().getFirst().codePointCount(0,
                                path.segments().getFirst().length())).isEqualTo(1)),
                () -> assertThat(deep).isNotNull().extracting(XiniPath::length).isEqualTo(33));
    }

    /**
     * Converts fuzz bytes to bounded UTF-8 text without cutting a surrogate pair.
     *
     * @param data arbitrary input bytes
     * @return text of at most {@link #MAX_INPUT_LENGTH} UTF-16 units
     */
    @NotNull
    private static String text(@NotNull final byte[] data) {
        final String decoded = new String(data, StandardCharsets.UTF_8);
        if (decoded.length() <= MAX_INPUT_LENGTH) {
            return decoded;
        }
        final int end = Character.isHighSurrogate(decoded.charAt(MAX_INPUT_LENGTH - 1))
                ? MAX_INPUT_LENGTH - 1 : MAX_INPUT_LENGTH;
        return decoded.substring(0, end);
    }

    /**
     * Splits at U+0000 into at most sixteen non-empty literal names.
     *
     * @param text bounded fuzz text
     * @return names in source order
     */
    @NotNull
    private static List<String> splitNames(@NotNull final String text) {
        final List<String> names = new ArrayList<>();
        int start = 0;
        while (start <= text.length() && names.size() < 16) {
            final int found = text.indexOf('\0', start);
            final int end = found < 0 ? text.length() : found;
            if (end > start) {
                names.add(text.substring(start, end));
            }
            if (found < 0) {
                break;
            }
            start = found + 1;
        }
        return List.copyOf(names);
    }

    /**
     * Reads one committed UTF-8 seed.
     *
     * @param path seed path
     * @return complete seed text
     * @throws IOException if the seed cannot be read
     */
    @NotNull
    private static String read(@NotNull final Path path) throws IOException {
        return Files.readString(path, StandardCharsets.UTF_8);
    }
}
