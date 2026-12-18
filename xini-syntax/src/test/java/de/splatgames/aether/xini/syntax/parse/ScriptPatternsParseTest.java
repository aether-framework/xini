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

package de.splatgames.aether.xini.syntax.parse;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies structured script pattern forms through match arms.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ScriptPatternsParseTest {

    /**
     * Parses representative pattern forms without diagnostics.
     *
     * @param pattern pattern source
     * @param kind expected pattern kind
     */
    @ParameterizedTest(name = "{1}: {0}")
    @MethodSource("patterns")
    @DisplayName("every script pattern family produces its dedicated node")
    void parsesPatternFamilies(@NotNull final String pattern, @NotNull final String kind) {
        final String text = "x = ${ match value { " + pattern + " => 1 } }\nk = 1\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).as(pattern).isEmpty();
        assertThat(parsed.dump()).as(pattern).contains(kind).contains("MATCH_ARM@").contains("ENTRY@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Reports malformed pattern forms at their precise recovery anchors.
     *
     * @param pattern malformed pattern source
     * @param diagnostic expected code and anchor range
     */
    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("invalidPatterns")
    @DisplayName("malformed script patterns produce one bounded diagnostic")
    void rejectsMalformedPatterns(@NotNull final String pattern, @NotNull final String diagnostic) {
        final String text = "x = ${ match value { " + pattern + " => 1 } }\nk = 1\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).containsExactly(diagnostic);
        assertThat(parsed.dump()).contains("MATCH_ARM@").contains("SCRIPT_CLOSE@").contains("ENTRY@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Reports a missing comma or arrow without consuming the following arm syntax.
     *
     * @param arms malformed arm-list source
     * @param diagnostic expected code and anchor range
     */
    @ParameterizedTest(name = "{0}: {1}")
    @MethodSource("invalidArms")
    @DisplayName("malformed match arms report at the first missing separator")
    void rejectsMalformedArms(@NotNull final String arms, @NotNull final String diagnostic) {
        final String text = "x = ${ match x { " + arms + " } }\nk = 1\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).containsExactly(diagnostic);
        assertThat(parsed.dump()).contains("MATCH_ARM@").contains("SCRIPT_CLOSE@").contains("ENTRY@");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Reports a missing first name behind a namespace separator without losing the arm arrow.
     */
    @Test
    @DisplayName("a qualified pattern requires a name after its first separator")
    void qualifiedPatternRequiresName() {
        final String text = "x = ${ match x { a:: => 1 } }\nk = 1\n";
        final ScriptParseSupport.Parsed parsed = ScriptParseSupport.parse(text);

        assertThat(parsed.diagnostics()).containsExactly("XINI2100@21..23");
        assertThat(parsed.dump()).containsSubsequence(
                "NAME_PATTERN@17..21",
                "ERROR@21..21",
                "FAT_ARROW@21..23",
                "SCRIPT_CLOSE@28..29",
                "ENTRY@30..36");
        assertThat(parsed.tree().text()).isEqualTo(text);
    }

    /**
     * Supplies malformed pattern sources with literal diagnostic anchors.
     *
     * @return malformed pattern cases
     */
    @NotNull
    private static Stream<Arguments> invalidPatterns() {
        return Stream.of(
                Arguments.of("-512MiB", "XINI2100@22..28"),
                Arguments.of("..= 9", "XINI2100@21..24"),
                Arguments.of("(a)", "XINI2100@23..23"),
                Arguments.of("Endpoint { .., host }", "XINI2100@36..40"),
                Arguments.of("| 1", "XINI2100@21..22"),
                Arguments.of("\"a\\{x}\"", "XINI2100@21..22"));
    }

    /**
     * Supplies malformed arm lists with literal diagnostic anchors.
     *
     * @return malformed arm cases
     */
    @NotNull
    private static Stream<Arguments> invalidArms() {
        return Stream.of(
                Arguments.of("p => e q => f", "XINI2100@24..25"),
                Arguments.of("p e", "XINI2100@19..20"));
    }

    /**
     * Supplies representative pattern source and kind pairs.
     *
     * @return pattern cases
     */
    @NotNull
    private static Stream<Arguments> patterns() {
        return Stream.of(
                Arguments.of("_", "WILDCARD_PATTERN"),
                Arguments.of("0", "LITERAL_PATTERN"),
                Arguments.of("-1", "LITERAL_PATTERN"),
                Arguments.of("\"prod\"", "LITERAL_PATTERN"),
                Arguments.of("'p'", "LITERAL_PATTERN"),
                Arguments.of("true", "LITERAL_PATTERN"),
                Arguments.of("-30s", "LITERAL_PATTERN"),
                Arguments.of("-40t", "LITERAL_PATTERN"),
                Arguments.of("512MiB", "LITERAL_PATTERN"),
                Arguments.of("1 ..= 9", "RANGE_PATTERN"),
                Arguments.of("\"a\" ..= \"z\"", "RANGE_PATTERN"),
                Arguments.of("MIN ..= MAX", "RANGE_PATTERN"),
                Arguments.of("n @ 1 ..= 9", "BINDING_PATTERN"),
                Arguments.of("MAX_PORT", "BINDING_PATTERN"),
                Arguments.of("Sink::Console", "NAME_PATTERN"),
                Arguments.of("Sink::Syslog(h, p)", "TUPLE_STRUCT_PATTERN"),
                Arguments.of("Some(1 | 2)", "TUPLE_STRUCT_PATTERN"),
                Arguments.of("Endpoint { host, port: 443 }", "STRUCT_PATTERN"),
                Arguments.of("Sink::File { path, .. }", "STRUCT_PATTERN"),
                Arguments.of("(a, _)", "TUPLE_PATTERN"),
                Arguments.of("()", "TUPLE_PATTERN"),
                Arguments.of("\"dev\" | \"test\"", "OR_PATTERN"));
    }
}
