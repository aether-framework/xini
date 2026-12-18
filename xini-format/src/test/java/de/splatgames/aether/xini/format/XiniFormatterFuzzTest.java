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

package de.splatgames.aether.xini.format;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.source.SourceUnit;
import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes the complete formatter pipeline with a bounded XINI-oriented source alphabet.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniFormatterFuzzTest {

    /**
     * Single-character atoms from which arbitrary fuzz bytes construct source text.
     */
    @NotNull
    private static final String CHARACTER_ALPHABET = "\n\r\t ﻿\u001A#;!=<>+-*/&|.,:()[]{}'\"?$@_"
            + "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";

    /**
     * Multi-character atoms that make complete script forms and lexical traps reachable.
     */
    @NotNull
    private static final List<String> SCRIPT_ATOMS = List.of(
            "#scripts allow", "${", "}", "fn f(a: int) -> int = ", "script {", "let x = ",
            "match x {", "=>", "|v|", "\"\\{x}\"", "// c\n", "/* c */", "..", "- -", "os . null");

    /**
     * Maximum generated UTF-16 length charged before construction.
     */
    private static final int MAX_SOURCE_LENGTH = 4_096;

    @FuzzTest(maxDuration = "30s")
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("arbitrary bounded formatter input returns stable verified output at every supported level")
    void formatsWithoutBugs(@NotNull final byte[] data) {
        final String input = decode(data);
        assertSafe(XiniFormatter.create(), "fuzz.xini", input);
        assertSafe(XiniFormatter.create(XiniFormatOptions.builder()
                .iniLevel(XiniFormatOptions.IniLevel.FORMAT)
                .build()), "fuzz.ini", input);
        assertSafe(XiniFormatter.create(XiniFormatOptions.builder()
                .iniLevel(XiniFormatOptions.IniLevel.FORMAT)
                .parseOptions(XiniParseOptions.defaults().withProfile(XiniProfile.WINDOWS))
                .build()), "fuzz.ini", input);
        assertSafe(XiniFormatter.create(XiniFormatOptions.builder()
                .iniLevel(XiniFormatOptions.IniLevel.FORMAT)
                .parseOptions(XiniParseOptions.defaults().withProfile(XiniProfile.CONFIGPARSER))
                .build()), "fuzz.ini", input);
    }

    @Test
    @DisplayName("committed seeds decode to configuration and script trap shapes")
    void seedsDecodeToTheirShapes() throws IOException {
        assertThat(List.of(
                decode(seed("final-terminator")),
                decode(seed("marker-creation")),
                decode(seed("keyless-entry")),
                decode(seed("configparser-shape")),
                decode(seed("mixed-text-block")),
                decode(seed("script-symbol-chain")),
                decode(seed("script-glue")),
                decode(seed("script-line-body")),
                decode(seed("script-dangling-comment"))))
                .containsExactly(
                        "tb = \"\"\"",
                        "\n#xini 1\n",
                        "= nokey",
                        "  open('p') final z = 3\r\n  , ]\r\n",
                        "tb = \"\"\"\n; c\r#endif\r",
                        "#xini 1\n#scripts allow\nx = ${ os . null }\n",
                        "#xini 1\n#scripts allow\nx = ${ for i in 0 .. 10 {} }\n",
                        "#xini 1\n#scripts allow\nfn f(a: int) -> int = a+1\n",
                        "#xini 1\n#scripts allow\nx = ${ f(/* none */) }\n");
    }

    @Test
    @DisplayName("configparser seed runs under its indentation-preserving profile")
    void configparserSeedUsesConfigparserProfile() throws IOException {
        final String input = decode(seed("configparser-shape"));
        final XiniFormatter formatter = XiniFormatter.create(XiniFormatOptions.builder()
                .iniLevel(XiniFormatOptions.IniLevel.FORMAT)
                .parseOptions(XiniParseOptions.defaults().withProfile(XiniProfile.CONFIGPARSER))
                .build());
        final XiniFormatResult result = formatter.format(unit("configparser.ini", input));

        assertThat(result.status()).isEqualTo(XiniFormatResult.Status.INI_LEVEL_KEPT);
        assertThat(result.text()).isEqualTo(input);
    }

    /**
     * Checks one profile-specific run without sharing its safety oracle with production code.
     *
     * @param formatter formatter configured for one language level and profile
     * @param name unit name used for level detection
     * @param input input passed unchanged to the first run
     */
    private static void assertSafe(@NotNull final XiniFormatter formatter, @NotNull final String name,
                                   @NotNull final String input) {
        final XiniFormatResult result = formatter.format(unit(name, input));
        final XiniFormatOptions structuralOptions =
                FormatStructureAssertions.structurePreservingOptions(formatter.options());
        final XiniFormatResult structural = XiniFormatter.create(structuralOptions).format(unit(name, input));
        FormatStructureAssertions.assertPreserved(name, input, structural.text(), structuralOptions);
        assertThat(result.diagnostics()).allSatisfy(diagnostic ->
                assertThat(diagnostic.severity()).isNotEqualTo(Severity.BUG));
        if (result.status() == XiniFormatResult.Status.REFUSED) {
            assertThat(result.diagnostics()).extracting(diagnostic -> diagnostic.code().id()).contains("XINI7005");
            assertThat(result.text()).isEqualTo(input);
        } else {
            assertThat(formatter.format(unit(name, result.text())).text()).isEqualTo(result.text());
        }
    }

    @NotNull
    private static String decode(@NotNull final byte[] data) {
        final int length = Math.min(data.length, MAX_SOURCE_LENGTH);
        final int choices = CHARACTER_ALPHABET.length() + SCRIPT_ATOMS.size();
        final StringBuilder builder = new StringBuilder(MAX_SOURCE_LENGTH);
        for (int index = 0; index < length; index++) {
            final int choice = Byte.toUnsignedInt(data[index]) % choices;
            final String atom = choice < CHARACTER_ALPHABET.length()
                    ? String.valueOf(CHARACTER_ALPHABET.charAt(choice))
                    : SCRIPT_ATOMS.get(choice - CHARACTER_ALPHABET.length());
            if (builder.length() + atom.length() > MAX_SOURCE_LENGTH) {
                break;
            }
            builder.append(atom);
        }
        return builder.toString();
    }

    @NotNull
    private static byte[] seed(@NotNull final String name) throws IOException {
        final String path = "XiniFormatterFuzzTestInputs/formatsWithoutBugs/" + name;
        try (InputStream input = XiniFormatterFuzzTest.class.getResourceAsStream(path)) {
            if (input == null) {
                throw new IOException("missing fuzz seed: " + name);
            }
            return input.readAllBytes();
        }
    }

    @NotNull
    private static SourceUnit unit(@NotNull final String name, @NotNull final String text) {
        return SourceUnit.standalone(SourceText.of(name, text));
    }
}
