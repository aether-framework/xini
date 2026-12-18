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
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks formatter safety and stability over representative committed XINI inputs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CorpusPropertyTest {

    /**
     * Resource names fixed independently of formatter output.
     */
    @NotNull
    private static final List<String> CORPUS = List.of(
            "01-empty.xini", "02-basic.xini", "03-root.xini", "04-sections.xini", "05-condition.xini",
            "06-includes.xini", "07-directives.xini", "08-comments.xini", "09-lists.xini", "10-maps.xini",
            "11-units.xini", "12-scripts.xini", "13-text-block.xini", "14-recovery.xini", "15-bom-crlf.xini",
            "16-crlf.xini", "17-malformed-marker.xini", "18-modifiers.xini", "19-types.xini",
            "20-nested-condition.xini", "21-ini-1.ini", "22-windows.ini");

    @Test
    @Timeout(value = 120, unit = TimeUnit.SECONDS)
    @DisplayName("representative inputs preserve tokens findings comments marks separators and idempotence")
    void corpusSatisfiesProperties() throws IOException {
        for (final String name : CORPUS) {
            final String input = resource(name);
            for (final boolean indentBranches : List.of(false, true)) {
                final XiniFormatter formatter = formatter(name, indentBranches);
                final XiniFormatResult first = formatter.format(unit(name, input));
                final XiniFormatResult second = formatter.format(unit(name, first.text()));

                assertThat(first.status()).as(name + " branch indentation " + indentBranches)
                        .isNotEqualTo(XiniFormatResult.Status.REFUSED);
                final XiniFormatOptions structuralOptions =
                        FormatStructureAssertions.structurePreservingOptions(formatter.options());
                final XiniFormatResult structural = XiniFormatter.create(structuralOptions).format(unit(name, input));
                FormatStructureAssertions.assertPreserved(name, input, structural.text(), structuralOptions);
                assertThat(first.diagnostics()).allSatisfy(diagnostic -> {
                    assertThat(diagnostic.code()).isNotNull();
                    assertThat(diagnostic.code().id()).startsWith("XINI");
                    assertThat(diagnostic.severity()).isNotEqualTo(Severity.BUG);
                });
                assertThat(second.text()).as(name).isEqualTo(first.text());
                assertThat(second.status()).as(name).isEqualTo(XiniFormatResult.Status.UNCHANGED);
                assertThat(first.text().startsWith("﻿")).isEqualTo(input.startsWith("﻿"));
                assertUniformTerminators(name, input, first.text());
            }
        }
    }

    /**
     * Configures INI-level corpus cases to exercise their opt-in profile rather than the default keep policy.
     *
     * @param name corpus resource name
     * @param indentBranches whether conditional bodies receive an indentation step
     * @return formatter for the resource's language level and profile
     */
    @NotNull
    private static XiniFormatter formatter(@NotNull final String name, final boolean indentBranches) {
        final XiniFormatOptions.Builder options = XiniFormatOptions.builder().indentBranches(indentBranches);
        if (name.endsWith(".ini")) {
            options.iniLevel(XiniFormatOptions.IniLevel.FORMAT);
        }
        if (name.equals("22-windows.ini")) {
            options.parseOptions(XiniParseOptions.defaults().withProfile(XiniProfile.WINDOWS));
        }
        return XiniFormatter.create(options.build());
    }

    private static void assertUniformTerminators(@NotNull final String name, @NotNull final String input,
                                                 @NotNull final String output) {
        final String expected = firstTerminator(input);
        for (int index = 0; index < output.length(); index++) {
            final char character = output.charAt(index);
            if (character == '\r') {
                final boolean crlf = index + 1 < output.length() && output.charAt(index + 1) == '\n';
                assertThat(crlf ? "\r\n" : "\r").as(name).isEqualTo(expected);
                if (crlf) {
                    index++;
                }
            } else if (character == '\n') {
                assertThat("\n").as(name).isEqualTo(expected);
            }
        }
    }

    @NotNull
    private static String firstTerminator(@NotNull final String input) {
        for (int index = 0; index < input.length(); index++) {
            final char character = input.charAt(index);
            if (character == '\r') {
                return index + 1 < input.length() && input.charAt(index + 1) == '\n' ? "\r\n" : "\r";
            }
            if (character == '\n') {
                return "\n";
            }
        }
        return "\n";
    }

    @NotNull
    private static String resource(@NotNull final String name) throws IOException {
        final String path = "/de/splatgames/aether/xini/format/corpus/" + name;
        try (InputStream stream = CorpusPropertyTest.class.getResourceAsStream(path)) {
            assertThat(stream).as(path).isNotNull();
            return new String(stream.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    @NotNull
    private static SourceUnit unit(@NotNull final String name, @NotNull final String text) {
        return SourceUnit.standalone(SourceText.of(name, text));
    }
}
