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

package de.splatgames.aether.xini.syntax;

import de.splatgames.aether.nodes.parse.InputStatus;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies XINI-owned classification of complete, empty, open-ended and invalid input.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class InputStatusTest {

    @ParameterizedTest(name = "{0}")
    @MethodSource("xiniCases")
    @DisplayName("XINI input is classified by repairability at the input end")
    void classifiesXiniInput(@NotNull final String name,
                             @NotNull final String input,
                             @NotNull final InputStatus expected) {
        final XiniParseOptions options = XiniParseOptions.defaults()
                .withScriptStructure(ScriptStructure.STRUCTURED);
        final XiniParse parse = XiniLanguage.xini(options).parse(ParserSupport.unit(input));

        assertThat(parse.status()).as("%s: %s", name, ParserSupport.codes(parse)).isEqualTo(expected);
        assertThat(parse.tree().text()).isEqualTo(input);
    }

    @Test
    @DisplayName("INI profiles classify ordinary and empty input consistently")
    void classifiesIniProfiles() {
        for (final XiniProfile profile : XiniProfile.values()) {
            final String input = profile == XiniProfile.CONFIGPARSER ? "[s]\na = 1\n" : "a = 1\n";
            assertThat(ParserSupport.parse(profile, input).status()).as(profile.id())
                    .isEqualTo(InputStatus.COMPLETE);
            assertThat(ParserSupport.parse(profile, "").status()).as(profile.id())
                    .isEqualTo(InputStatus.EMPTY);
        }
    }

    @Test
    @DisplayName("warnings do not prevent a complete status")
    void warningsRemainComplete() {
        assertThat(ParserSupport.parse(XiniProfile.INI_1, "flag\n").status())
                .isEqualTo(InputStatus.COMPLETE);
        assertThat(ParserSupport.parseXini("x = ; note\n").status())
                .isEqualTo(InputStatus.COMPLETE);
    }

    @Test
    @DisplayName("frontend limits are always invalid")
    void frontendLimitsAreInvalid() {
        final XiniParse tokenLimited = ParserSupport.parseXini(
                "k = [1, 2, 3, 4, 5, 6]\n", SyntaxLimits.defaults().withMaxTokens(7));
        final XiniParse nestingLimited = ParserSupport.parseXini(
                "x = [[[1]]]", SyntaxLimits.defaults().withMaxNesting(2));

        assertThat(tokenLimited.status()).isEqualTo(InputStatus.INVALID);
        assertThat(nestingLimited.status()).isEqualTo(InputStatus.INVALID);
    }

    /**
     * Supplies representative XINI inputs and their literal status contracts.
     *
     * @return named input and expected-status rows
     */
    @NotNull
    private static Stream<Arguments> xiniCases() {
        return Stream.of(
                Arguments.of("computed expression at operator", "x = ${ a +", InputStatus.INCOMPLETE),
                Arguments.of("computed expression before newline", "x = ${ a + \n", InputStatus.INCOMPLETE),
                Arguments.of("open list", "x = [1,", InputStatus.INCOMPLETE),
                Arguments.of("open list before newline", "x = [1,\n", InputStatus.INCOMPLETE),
                Arguments.of("open string in list", "x = [1, \"ab", InputStatus.INCOMPLETE),
                Arguments.of("open text block", "x = \"\"\"\nabc", InputStatus.INCOMPLETE),
                Arguments.of("open raw text block", "x = '''\nabc", InputStatus.INCOMPLETE),
                Arguments.of("open string", "s = \"abc", InputStatus.INCOMPLETE),
                Arguments.of("line-bounded open string", "s = \"abc\n", InputStatus.INVALID),
                Arguments.of("conditional opener", "#if a", InputStatus.INCOMPLETE),
                Arguments.of("conditional group", "#if a\n[s]\n", InputStatus.INCOMPLETE),
                Arguments.of("function body", "fn f() {", InputStatus.INCOMPLETE),
                Arguments.of("later computed expression", "x = ${ 1 }\ny = ${ (", InputStatus.INCOMPLETE),
                Arguments.of("string in computed expression", "x = ${ \"abc", InputStatus.INCOMPLETE),
                Arguments.of("comment in computed expression", "x = ${ /* c", InputStatus.INCOMPLETE),
                Arguments.of("unit body", "unit u {", InputStatus.INCOMPLETE),
                Arguments.of("unit body after a newline", "unit u {\n", InputStatus.INCOMPLETE),
                Arguments.of("unit body after a member", "unit u {\n  m = 1\n", InputStatus.INCOMPLETE),
                Arguments.of("unit body after trailing whitespace", "unit u { ", InputStatus.INCOMPLETE),
                Arguments.of("name without equals before trailing whitespace", "b ", InputStatus.INCOMPLETE),
                Arguments.of("condition operator before trailing whitespace", "#if a == ", InputStatus.INCOMPLETE),
                Arguments.of("header directive before trailing whitespace", "#xini 1\n#include ",
                        InputStatus.INCOMPLETE),
                Arguments.of("header definition without its name", "#define", InputStatus.INCOMPLETE),
                Arguments.of("scripts directive without its setting", "#xini 1\n#scripts", InputStatus.INCOMPLETE),
                Arguments.of("header directive at input end", "#xini 1\n#include", InputStatus.INCOMPLETE),
                Arguments.of("list owns later lines", "x = [1\ny = 2\n", InputStatus.INCOMPLETE),
                Arguments.of("unclosed section header", "[a", InputStatus.INVALID),
                Arguments.of("closed-line errors", "[a\n= x\n", InputStatus.INVALID),
                Arguments.of("stray closer", "}\n", InputStatus.INVALID),
                Arguments.of("closed list without separator", "x = [1 2]\ny = 1\n", InputStatus.INVALID),
                Arguments.of("closed map without separator", "x = {a = 1 b = 2}\ny = 1\n", InputStatus.INVALID),
                Arguments.of("stray group closer", "#endif\n", InputStatus.INVALID),
                Arguments.of("second group closer", "x = 1\n#if a\n#endif\n#endif", InputStatus.INVALID),
                Arguments.of("second alternative branch", "#if a\n#else\n#else\n", InputStatus.INVALID),
                Arguments.of("stray condition closer", "#if (a))", InputStatus.INVALID),
                Arguments.of("balanced condition with stray closer",
                        "#if ((((((((((a)))))))))))", InputStatus.INVALID),
                Arguments.of("equals at the input end", "=", InputStatus.INVALID),
                Arguments.of("equals after an entry at the input end", "a = 1\n=", InputStatus.INVALID),
                Arguments.of("equals on a completed line", "=\n", InputStatus.INVALID),
                Arguments.of("equals after an entry", "a = 1\n=\n", InputStatus.INVALID),
                Arguments.of("name without equals", "a = 1\nb\n", InputStatus.INVALID),
                Arguments.of("text after group closer", "#if a\n#endif extra", InputStatus.INVALID),
                Arguments.of("ordinary entry", "a = 1\n", InputStatus.COMPLETE),
                Arguments.of("empty", "", InputStatus.EMPTY),
                Arguments.of("comment only", "; c\n", InputStatus.EMPTY),
                Arguments.of("byte-order mark only", Character.toString(0xFEFF), InputStatus.EMPTY),
                Arguments.of("marked file", "#xini 1\n", InputStatus.COMPLETE),
                Arguments.of("comment after byte-order mark", "﻿; c\n", InputStatus.EMPTY));
    }
}
