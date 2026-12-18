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
package de.splatgames.aether.xini.model.internal.entry;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.path.internal.PathScanner;
import de.splatgames.aether.xini.model.load.XiniDocument;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.view.entry.EntryView;
import de.splatgames.aether.xini.syntax.view.FileView;
import de.splatgames.aether.xini.syntax.view.SectionView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies syntax-to-model path decoding and recovery filtering.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class PathReaderTest {

    @Test
    @DisplayName("XINI headers decode dotted and quoted segments")
    void readsXiniSectionPath() {
        final SectionView section = section("[a.\"b.c\"]\nk = 1\n", XiniLevel.XINI);
        final PathReader.Reading reading = PathReader.section(
                section, XiniLevel.XINI, -1, 32, Cancellation.NONE);

        assertAll(
                () -> assertThat(reading.outcome()).isEqualTo(PathReader.Outcome.PATH),
                () -> assertThat(reading.path()).isEqualTo(XiniPath.of("a", "b.c")),
                () -> assertThat(reading.span()).isEqualTo(section.path().syntax().span()));
    }

    @Test
    @DisplayName("INI section separators split names literally and reject empty parts")
    void splitsIniSections() {
        final SectionView valid = section("[server.http]\nk = 1\n", XiniLevel.INI);
        final SectionView empty = section("[a..b]\nk = 1\n", XiniLevel.INI);

        assertAll(
                () -> assertThat(PathReader.section(valid, XiniLevel.INI, '.', 32, Cancellation.NONE).path())
                        .isEqualTo(XiniPath.of("server", "http")),
                () -> assertThat(PathReader.section(empty, XiniLevel.INI, '.', 32, Cancellation.NONE).outcome())
                        .isEqualTo(PathReader.Outcome.EMPTY_SEGMENT),
                () -> assertThat(PathReader.section(valid, XiniLevel.INI, -1, 32, Cancellation.NONE).path())
                        .isEqualTo(XiniPath.of("server.http")));
    }

    @Test
    @DisplayName("unknown escapes and malformed UTF-16 are distinguished")
    void distinguishesDecoderProblems() {
        final EntryView escape = entry("\"k\\q\" = 1\n");
        final EntryView surrogate = entry("\"a\uD800b\" = 1\n");

        assertAll(
                () -> assertThat(PathReader.key(escape, XiniLevel.XINI, 32, Cancellation.NONE).outcome())
                        .isEqualTo(PathReader.Outcome.UNKNOWN_ESCAPE),
                () -> assertThat(PathReader.key(surrogate, XiniLevel.XINI, 32, Cancellation.NONE).outcome())
                        .isEqualTo(PathReader.Outcome.MALFORMED_UTF16));
    }

    @Test
    @DisplayName("unknown escapes cover the complete astral character")
    void unknownEscapeCoversAstralCharacter() {
        final PathReader.Reading key = readKey("\"k\\😀\" = 1\n");
        final PathReader.Reading header = PathReader.section(
                section("[\"\\😀\"]\nk = 1\n", XiniLevel.XINI), XiniLevel.XINI, -1, 32, Cancellation.NONE);

        assertAll(
                () -> assertThat(key.outcome()).isEqualTo(PathReader.Outcome.UNKNOWN_ESCAPE),
                () -> assertThat(key.problemStart()).isEqualTo(2),
                () -> assertThat(key.problemEnd()).isEqualTo(5),
                () -> assertThat(header.outcome()).isEqualTo(PathReader.Outcome.UNKNOWN_ESCAPE),
                () -> assertThat(header.problemStart()).isEqualTo(2),
                () -> assertThat(header.problemEnd()).isEqualTo(5));
    }

    @Test
    @DisplayName("path depth is rejected before a path is constructed")
    void countsSegmentsBeforeBuilding() {
        final String path = dottedPath(1_025);
        final PathReader.Reading key = readKey(path + " = 1\n");
        final PathReader.Reading header = PathReader.section(
                section("[" + path + "]\nk = 1\n", XiniLevel.XINI), XiniLevel.XINI, -1, 1_024,
                Cancellation.NONE);

        assertAll(
                () -> assertThat(key.outcome()).isEqualTo(PathReader.Outcome.TOO_DEEP),
                () -> assertThat(key.problemStart()).isZero(),
                () -> assertThat(key.problemEnd()).isEqualTo(path.length()),
                () -> assertThat(header.outcome()).isEqualTo(PathReader.Outcome.TOO_DEEP),
                () -> assertThat(header.problemStart()).isEqualTo(1),
                () -> assertThat(header.problemEnd()).isEqualTo(path.length() + 1));
    }

    @Test
    @DisplayName("header path recovery distinguishes root and frontend-reported shapes")
    void classifiesHeaderRecoveryShapes() {
        assertAll(
                () -> assertThat(PathReader.section(section("[]\n", XiniLevel.INI), XiniLevel.INI, -1, 32,
                        Cancellation.NONE).outcome()).isEqualTo(PathReader.Outcome.ROOT),
                () -> assertThat(PathReader.section(section("[]\n", XiniLevel.XINI), XiniLevel.XINI, -1, 32,
                        Cancellation.NONE).outcome()).isEqualTo(PathReader.Outcome.REPORTED),
                () -> assertThat(PathReader.section(section("[a..b]\n", XiniLevel.XINI), XiniLevel.XINI, -1, 32,
                        Cancellation.NONE).outcome()).isEqualTo(PathReader.Outcome.REPORTED),
                () -> assertThat(PathReader.section(section("[[x]]\n", XiniLevel.XINI), XiniLevel.XINI, -1, 32,
                        Cancellation.NONE).outcome()).isEqualTo(PathReader.Outcome.REPORTED),
                () -> assertThat(PathReader.section(section("[remote \"origin\"]\n", XiniLevel.XINI), XiniLevel.XINI,
                        -1, 32, Cancellation.NONE).outcome()).isEqualTo(PathReader.Outcome.REPORTED),
                () -> assertThat(PathReader.section(section("[*.md]\n", XiniLevel.XINI), XiniLevel.XINI, -1, 32,
                        Cancellation.NONE).outcome()).isEqualTo(PathReader.Outcome.REPORTED));
    }

    @Test
    @DisplayName("decoder records source tokens whose decoded spelling is not NFC")
    void recordsNotNormalizedTokens() {
        final PathReader.Reading reading = readKey("\"a\\u0065\\u0301\" = 1\n");

        assertAll(
                () -> assertThat(reading.outcome()).isEqualTo(PathReader.Outcome.PATH),
                () -> assertThat(reading.path()).isEqualTo(XiniPath.of("aé")),
                () -> assertThat(reading.notNormalized()).hasSize(1));
    }

    @Test
    @DisplayName("cancelled path decoding aborts before scanning a long key")
    void cancelsLongPath() {
        final EntryView entry = entry(dottedPath(2_000) + " = 1\n");

        assertThatThrownBy(() -> PathReader.key(entry, XiniLevel.XINI, 2_000, () -> true))
                .isInstanceOf(CancelledException.class);
    }

    @Test
    @DisplayName("INI section loops poll cancellation by code point and part")
    void cancelsIniSectionLoops() {
        final SectionView astralName = section("[a" + "😀".repeat(1_024) + "]\n", XiniLevel.INI);
        final SectionView splitName = section("[a.b]\n", XiniLevel.INI);

        assertAll(
                () -> assertThatThrownBy(() -> PathReader.section(
                        astralName, XiniLevel.INI, '.', 32, cancellationOnThirdPoll()))
                        .isInstanceOf(CancelledException.class),
                () -> assertThatThrownBy(() -> PathReader.section(
                        splitName, XiniLevel.INI, '.', 32, cancellationOnThirdPoll()))
                        .isInstanceOf(CancelledException.class));
    }

    @Test
    @DisplayName("recovered key remainders and unknown modifier words define nothing")
    void rulesK1toK3() {
        assertAll(
                () -> assertThat(readKey("٣a = 1\n").outcome()).isEqualTo(PathReader.Outcome.REPORTED),
                () -> assertThat(readKey("*.md = 1\n").outcome()).isEqualTo(PathReader.Outcome.REPORTED),
                () -> assertThat(readKey("a\uD800 = 1\n").outcome()).isEqualTo(PathReader.Outcome.REPORTED),
                () -> assertThat(readKey("a/b = 1\n").outcome()).isEqualTo(PathReader.Outcome.REPORTED),
                () -> assertThat(readKey("hosts += 1\n").outcome()).isEqualTo(PathReader.Outcome.REPORTED),
                () -> assertThat(readKey("http://host = 1\n").outcome()).isEqualTo(PathReader.Outcome.REPORTED),
                () -> assertThat(readKey("C:\\dir = 1\n").outcome()).isEqualTo(PathReader.Outcome.REPORTED),
                () -> assertThat(readKey("indent size = 2\n").outcome()).isEqualTo(PathReader.Outcome.REPORTED),
                () -> assertThat(readKey("secret port = 1\n").path()).isEqualTo(XiniPath.of("port")),
                () -> assertThat(readKey("k: = 1\n").path()).isEqualTo(XiniPath.of("k")),
                () -> assertThat(readKey("c = \"x\" y\n").path()).isEqualTo(XiniPath.of("c")));
    }

    @Test
    @DisplayName("segment scanner reason constants remain exact")
    void reasonConstantsMatchTheScanner() {
        assertAll(
                () -> assertThat(PathScanner.scanSegment("\"k\\q\"").errorReason())
                        .isEqualTo(PathReader.INVALID_ESCAPE_REASON),
                () -> assertThat(PathScanner.scanSegment("\"a\uD800b\"").errorReason())
                        .startsWith(PathReader.UNPAIRED_SURROGATE_REASON));
    }

    /**
     * Creates a token that permits two cancellation polls and rejects the third.
     *
     * @return cancellation token that aborts from its third poll
     */
    @NotNull
    private static Cancellation cancellationOnThirdPoll() {
        final AtomicInteger polls = new AtomicInteger();
        return () -> polls.getAndIncrement() > 1;
    }

    /**
     * Creates a dotted path with the requested number of one-character segments.
     *
     * @param count number of segments
     * @return dotted path text
     */
    @NotNull
    private static String dottedPath(final int count) {
        return "a.".repeat(count - 1) + "a";
    }

    /**
     * Parses one XINI entry and reads its key.
     *
     * @param text complete one-entry input
     * @return path reading
     */
    @NotNull
    private static PathReader.Reading readKey(@NotNull final String text) {
        return PathReader.key(entry(text), XiniLevel.XINI, 32, Cancellation.NONE);
    }

    /**
     * Parses one root XINI entry.
     *
     * @param text complete input
     * @return first entry view
     */
    @NotNull
    private static EntryView entry(@NotNull final String text) {
        final FileView file = new FileView(XiniDocument.parse("app.xini", text).syntax().root());
        return file.rootSection().entries().getFirst();
    }

    /**
     * Parses one ordinary section at the requested level.
     *
     * @param text complete input
     * @param level forced grammar level
     * @return first ordinary section
     */
    @NotNull
    private static SectionView section(@NotNull final String text, @NotNull final XiniLevel level) {
        final String name = level == XiniLevel.XINI ? "app.xini" : "app.ini";
        final FileView file = new FileView(XiniDocument.parse(name, text).syntax().root());
        return file.sections().getFirst();
    }
}
