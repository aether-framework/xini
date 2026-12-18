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

package de.splatgames.aether.xini.script.internal;

import de.splatgames.aether.nodes.source.load.MalformedInputPolicy;
import de.splatgames.aether.nodes.source.load.SourceLoader;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.model.load.LoadLimits;
import de.splatgames.aether.xini.model.source.ContentHash;
import de.splatgames.aether.xini.script.audit.AuditedFile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that the audit hashes the bytes that the resolver returned, before they are decoded.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AuditHashTest {

    /**
     * Audits one file given as bytes.
     *
     * @param bytes the bytes of the file
     * @param charset the charset of the decoder
     * @return the row of the file
     */
    @NotNull
    private static AuditedFile audit(@NotNull final byte @NotNull [] bytes, @NotNull final Charset charset) {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("root.ini", bytes);
        return AuditLoads.bytes(files, charset, XiniSymbols.builder().build(), ScriptCeiling.of(ScriptMode.ALLOW),
                LoadLimits.defaults()).file("root.ini");
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            LF          | 61203d20310a         | cb78bd8a17f7b751fe0d4663366dcbc257204033ef7ddd64b1f2969573b5b2e2
            CRLF        | 61203d20310d0a       | d49f8f6ed83b8b37d4e7e1b63868a58e4301e22244b65fc0f92a590e38e35d35
            UTF-8 BOM   | efbbbf61203d20310a   | deee8f48e4404d481f18e8b339187f15cd9e039e8d511dbec9a02692f4d165a5
            lone CR     | 61203d20310d         | bd3ac524d71eaa497070bfebe7c6101b8ef6b2235b62aabcc89096ba086d3bb7
            """)
    @DisplayName("the hash is that of the exact bytes, line endings and byte-order mark included")
    void hashesExactBytes(@NotNull final String label, @NotNull final String bytes, @NotNull final String hex) {
        final AuditedFile file = audit(HexFormat.of().parseHex(bytes), StandardCharsets.UTF_8);

        assertAll(
                () -> assertThat(file.contentHash()).isEqualTo(ContentHash.parse(hex)),
                () -> assertThat(file.rawBytes()).isTrue());
    }

    @Test
    @DisplayName("an ISO-8859-1 file whose text equals a UTF-8 file's text has another hash")
    void hashesBytesBeforeDecoding() {
        final AuditedFile latin = audit(HexFormat.of().parseHex("61203d20e90a"), StandardCharsets.ISO_8859_1);
        final AuditedFile utf8 = audit(HexFormat.of().parseHex("61203d20c3a90a"), StandardCharsets.UTF_8);

        assertAll(
                () -> assertThat(latin.contentHash()).isEqualTo(ContentHash.parse(
                        "cf017ff58d8ea2c6bd0da565aa02b18510371186c43b53c80a1fd2d18020a323")),
                () -> assertThat(utf8.contentHash()).isEqualTo(ContentHash.parse(
                        "09e9ee8a4391c5f04c3d280d559bd137d5aac65a93c642545a831dabee715e96")));
    }

    @Test
    @DisplayName("malformed input that the decoder replaces still hashes the raw bytes")
    void hashesMalformedBytes() {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("root.ini", HexFormat.of().parseHex("61203d20ff0a"));
        final AuditedFile file = AuditLoads.bytes(files, SourceLoader.strict().withCharset(StandardCharsets.UTF_8)
                        .withMalformedInput(MalformedInputPolicy.REPLACE), XiniSymbols.builder().build(),
                ScriptCeiling.of(ScriptMode.ALLOW), LoadLimits.defaults()).file("root.ini");

        assertThat(file.contentHash()).isEqualTo(ContentHash.parse(
                "66205d42e87307f472dddd7ccb1f7371efb907f008a6d0a7cd8a9872d6e6b36c"));
    }

    @Test
    @DisplayName("a host that supplies text gives no raw bytes and the hash of the text encoded again")
    void hashesHostText() {
        final AuditLoads loads = AuditLoads.of(new AuditLoads.HostResolver(Map.of("root.ini", "a = 1\n"),
                Set.of(), Set.of()), "root.ini", XiniSymbols.builder().build(), ScriptCeiling.of(ScriptMode.ALLOW),
                LoadLimits.defaults());
        final AuditedFile file = loads.file("root.ini");

        assertAll(
                () -> assertThat(file.rawBytes()).isFalse(),
                () -> assertThat(file.contentHash()).isEqualTo(ContentHash.parse(
                        "cb78bd8a17f7b751fe0d4663366dcbc257204033ef7ddd64b1f2969573b5b2e2")));
    }

    @Test
    @DisplayName("one changed byte changes the hash of its file and of no other file")
    void changesOnlyTheChangedFile() {
        final AuditLoads before = AuditLoads.files("root.xini", "#xini 1\n#include 'b.xini'\na = 1\n",
                "b.xini", "#xini 1\nb = 1\n");
        final AuditLoads after = AuditLoads.files("root.xini", "#xini 1\n#include 'b.xini'\na = 2\n",
                "b.xini", "#xini 1\nb = 1\n");

        assertAll(
                () -> assertThat(after.file("b.xini")).isEqualTo(before.file("b.xini")),
                () -> assertThat(after.file("root.xini").contentHash())
                        .isNotEqualTo(before.file("root.xini").contentHash()));
    }
}
