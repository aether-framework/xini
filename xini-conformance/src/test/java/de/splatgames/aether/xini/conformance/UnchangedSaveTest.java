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

package de.splatgames.aether.xini.conformance;

import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.load.XiniLoadOptions;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.function.UnaryOperator;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies that the unchanged-save plan returns the exact bytes a save writes and classifies every outcome.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class UnchangedSaveTest {

    @Test
    @DisplayName("a BOM, CRLF, a lone CR and a missing final terminator are planned byte for byte")
    void plansLineEndingsAndMarkUnchanged() {
        final byte[] input = {
            (byte) 0xEF, (byte) 0xBB, (byte) 0xBF, 'a', ' ', '=', ' ', '1', '\r', '\n',
            '[', 's', ']', '\r', 'k', '=', 'v', ' ', ' '
        };

        assertThat(UnchangedSave.plan(input, "input.ini", UnaryOperator.identity())).containsExactly(
                0xEF, 0xBB, 0xBF, 'a', ' ', '=', ' ', '1', '\r', '\n', '[', 's', ']', '\r', 'k', '=', 'v', ' ', ' ');
    }

    @Test
    @DisplayName("a trailing U+001A at INI level is planned byte for byte")
    void plansEndOfFileCharacterUnchanged() {
        assertThat(UnchangedSave.plan(bytes("a=1\n\u001a"), "input.ini", UnaryOperator.identity()))
                .containsExactly('a', '=', '1', '\n', 0x1A);
    }

    @Test
    @DisplayName("a XINI-level root is planned byte for byte")
    void plansXiniLevelUnchanged() {
        assertThat(UnchangedSave.plan(bytes("#xini 1\n[app]\nport = 8080\n"), "input.xini",
                UnaryOperator.identity()))
                .containsExactly(bytes("#xini 1\n[app]\nport = 8080\n"));
    }

    @Test
    @DisplayName("the empty file plans to zero bytes")
    void plansTheEmptyFileToZeroBytes() {
        assertThat(UnchangedSave.plan(new byte[0], "input.ini", UnaryOperator.identity())).isEmpty();
    }

    @Test
    @DisplayName("a null input is rejected naming the parameter")
    void rejectsNullBytes() {
        assertThatThrownBy(() -> UnchangedSave.plan(null, "input.ini", UnaryOperator.identity()))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("bytes");
    }

    @Test
    @DisplayName("planning twice on one evaluator gives equal arrays that the caller owns")
    void plansTwiceOnOneEvaluator() {
        final UnchangedSave.Loaded loaded = UnchangedSave.load(bytes("[s]\r\nk = v\r\n"), "input.ini",
                UnaryOperator.identity());

        final byte[] first = UnchangedSave.plan(loaded);
        final byte[] second = UnchangedSave.plan(loaded);

        assertThat(first).containsExactly(bytes("[s]\r\nk = v\r\n"));
        assertThat(second).containsExactly(bytes("[s]\r\nk = v\r\n")).isNotSameAs(first);
    }

    @Test
    @DisplayName("an unchanged well-formed file is EQUAL")
    void classifiesEqual() {
        assertThat(UnchangedSave.classify(bytes("a=1\n"), "input.ini", UnaryOperator.identity()))
                .isEqualTo(new UnchangedSave.Outcome(UnchangedSave.Kind.EQUAL, null));
    }

    @Test
    @DisplayName("malformed UTF-8 fails the strict read, is NOT_LOADED, and plan refuses it")
    void classifiesMalformedUtf8AsNotLoaded() {
        final byte[] input = {'a', '=', (byte) 0xFF, '\n'};

        assertThat(UnchangedSave.classify(input, "input.ini", UnaryOperator.identity()))
                .isEqualTo(new UnchangedSave.Outcome(UnchangedSave.Kind.NOT_LOADED, null));
        assertThatThrownBy(() -> UnchangedSave.plan(input, "input.ini", UnaryOperator.identity()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("a root over the file limit is NOT_LOADED, and plan refuses it")
    void classifiesAnUnreadRootAsNotLoaded() {
        final UnaryOperator<XiniLoadOptions> tiny = options ->
                options.withLimits(LoadLimits.defaults().withMaxFileBytes(4));

        assertThat(UnchangedSave.classify(bytes("a=1\nb=2\n"), "input.ini", tiny))
                .isEqualTo(new UnchangedSave.Outcome(UnchangedSave.Kind.NOT_LOADED, null));
        assertThatThrownBy(() -> UnchangedSave.plan(bytes("a=1\nb=2\n"), "input.ini", tiny))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("a load truncated by the key limit is NOT_LOADED")
    void classifiesATruncatedLoadAsNotLoaded() {
        final UnaryOperator<XiniLoadOptions> oneKey = options ->
                options.withLimits(LoadLimits.defaults().withMaxKeys(1));

        assertThat(UnchangedSave.classify(bytes("a=1\nb=2\nc=3\n"), "input.ini", oneKey))
                .isEqualTo(new UnchangedSave.Outcome(UnchangedSave.Kind.NOT_LOADED, null));
    }

    @Test
    @DisplayName("planned bytes that differ from the compared bytes are DIFFERENT")
    void classifiesDifferentBytes() {
        final UnchangedSave.Loaded loaded = UnchangedSave.load(bytes("a=1\n"), "input.ini",
                UnaryOperator.identity());

        assertThat(UnchangedSave.classify(loaded, bytes("a=1\r\n")))
                .isEqualTo(new UnchangedSave.Outcome(UnchangedSave.Kind.DIFFERENT, null));
        assertThat(UnchangedSave.classify(loaded, bytes("a=1\n")))
                .isEqualTo(new UnchangedSave.Outcome(UnchangedSave.Kind.EQUAL, null));
    }

    @Test
    @DisplayName("a root with an include is planned from a map of files without touching the include")
    void plansARootOfSeveralFiles() {
        final UnchangedSave.Loaded loaded = UnchangedSave.load(Map.of(
                        "input.xini", bytes("#xini 1\n#include 'base.xini'\n[app]\nname = x\n"),
                        "base.xini", bytes("#xini 1\n[base]\nk = 1\n")),
                "input.xini", UnaryOperator.identity());

        assertThat(UnchangedSave.plan(loaded))
                .containsExactly(bytes("#xini 1\n#include 'base.xini'\n[app]\nname = x\n"));
    }

    /**
     * Encodes literal fixture text as UTF-8.
     *
     * @param text exact text
     * @return UTF-8 bytes
     */
    private static byte @NotNull [] bytes(@NotNull final String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
