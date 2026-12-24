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

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Exercises formatter safety over deterministic mixtures of valid, malformed and recovered source lines.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RandomLinesPropertyTest {

    /**
     * Independent source-line alphabet covering every formatter rule family and recovery paths.
     */
    @NotNull
    private static final List<String> ATOMS = List.of(
            "#xini 1", "#xini 1.0", "#xini one", " #xini 1", "#! /usr/bin/xini",
            "#include \"a.xini\"", "#include 'b.xini'", "#include? \"c\\\\d.xini\"", "#define X 1",
            "#define   Y   two words", "#undef X", "#region a  b", "#endregion", "#scripts allow",
            "#module app.main", "#if X>1&&defined(Y)", "#elif !defined(Z)", "#else", "#endif",
            "#error failed", "#warning warning", "#pragma once", "[a]", "[a.b]", "required [c]",
            "secret read-only [secure]", "k=v", "port:int=5432", "= nokey", "empty =", "colon: value",
            "t = hello world;x", "u = hello world ;x", "quoted = \"value\"", "raw = 'value'",
            "computed = ${ 1+  2 }", "list=[1,2,3]", "list = [1,", "2,", "3]", "map={a=1,b=2}",
            "map = {a = [1,2]", "}", "unit Time: long {", "t=1,", "minute = 60t", "}",
            "fn f() {", "return  1+2", "}", "check ok {", "true", "}", "tb = \"\"\"", "text",
            "\"\"\"", "# own comment", "; own comment", "", "   ", "\u001A");

    /**
     * Candidate physical line separators, deliberately mixed per generated file.
     */
    @NotNull
    private static final List<String> TERMINATORS = List.of("\n", "\r\n", "\r");

    @Test
    @Timeout(value = 60, unit = TimeUnit.SECONDS)
    @DisplayName("six thousand deterministic random files never expose unverified output")
    void randomFilesRemainSafeAndStable() {
        final List<String> keptWhole = new ArrayList<>();
        for (long seed = 1; seed <= 3; seed++) {
            final Random random = new Random(seed);
            for (int sample = 0; sample < 2_000; sample++) {
                final String input = source(random);
                final int profile = random.nextInt(4);
                final XiniFormatOptions.Builder options = XiniFormatOptions.builder()
                        .indentBranches(random.nextBoolean())
                        .maxBlankLines(random.nextInt(3))
                        .useTabs(random.nextBoolean())
                        .addMarker(random.nextBoolean());
                final String name;
                if (profile == 0) {
                    name = "random.xini";
                } else {
                    name = "random.ini";
                    options.iniLevel(XiniFormatOptions.IniLevel.FORMAT);
                    if (profile == 2) {
                        options.parseOptions(XiniParseOptions.defaults().withProfile(XiniProfile.WINDOWS));
                    } else if (profile == 3) {
                        options.parseOptions(XiniParseOptions.defaults().withProfile(XiniProfile.CONFIGPARSER));
                    }
                }
                final XiniFormatter formatter = XiniFormatter.create(options.build());
                final XiniFormatResult result = formatter.format(unit(name, input));
                final String label = "seed=" + seed + ", sample=" + sample + ", profile=" + profile;

                if (result.diagnostics().stream().flatMap(diagnostic -> diagnostic.notes().stream()).anyMatch(
                        note -> note.message().toPlainString().startsWith("another layout of this file"))) {
                    keptWhole.add(label);
                }
                assertThat(result.diagnostics()).as(label).allSatisfy(diagnostic ->
                        assertThat(diagnostic.severity()).isNotEqualTo(Severity.BUG));
                final XiniFormatOptions structuralOptions =
                        FormatStructureAssertions.structurePreservingOptions(formatter.options());
                final XiniFormatResult structural = XiniFormatter.create(structuralOptions).format(unit(name, input));
                FormatStructureAssertions.assertPreserved(name, input, structural.text(), structuralOptions);
                if (result.status() == XiniFormatResult.Status.REFUSED) {
                    assertThat(result.diagnostics()).as(label).extracting(diagnostic -> diagnostic.code().id())
                            .contains("XINI7005");
                    assertThat(result.text()).as(label).isEqualTo(input);
                } else {
                    assertThat(formatter.format(unit(name, result.text())).text()).as(label).isEqualTo(result.text());
                }
            }
        }
        // a layout changes the end of a list without its bracket in these two only, so another one is a mistake
        assertThat(keptWhole).containsExactly("seed=2, sample=96, profile=0", "seed=3, sample=1844, profile=0");
    }

    @NotNull
    private static String source(@NotNull final Random random) {
        final StringBuilder builder = new StringBuilder();
        if (random.nextInt(20) == 0) {
            builder.append('﻿');
        }
        final int lines = 1 + random.nextInt(12);
        for (int line = 0; line < lines; line++) {
            builder.append(ATOMS.get(random.nextInt(ATOMS.size())));
            if (line + 1 < lines || random.nextInt(4) != 0) {
                builder.append(TERMINATORS.get(random.nextInt(TERMINATORS.size())));
            }
        }
        return builder.toString();
    }

    @NotNull
    private static SourceUnit unit(@NotNull final String name, @NotNull final String text) {
        return SourceUnit.standalone(SourceText.of(name, text));
    }
}
