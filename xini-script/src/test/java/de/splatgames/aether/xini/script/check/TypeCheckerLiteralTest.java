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

package de.splatgames.aether.xini.script.check;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies how the checker types and adapts every literal form.
 *
 * <p>Each case binds one literal with {@code let v: A = L; v} (or {@code let v = L; v} without an annotation) in a
 * function that returns the type of the local, so only the literal produces findings.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeCheckerLiteralTest {

    /**
     * One literal case.
     *
     * @param literal source text of the literal
     * @param annotation annotation of the local, or an empty string for none
     * @param result function result type
     * @param expected description of the initialiser: {@code type:value}, or {@code Error}
     * @param codes the diagnostic codes in report order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Case(@NotNull String literal, @NotNull String annotation, @NotNull String result,
                @NotNull String expected, @NotNull List<String> codes) {
    }

    @NotNull
    private static Case of(@NotNull final String literal, @NotNull final String annotation,
                           @NotNull final String result, @NotNull final String expected,
                           @NotNull final String... codes) {
        return new Case(literal, annotation, result, expected, List.of(codes));
    }

    @NotNull
    static Stream<Case> cases() {
        return Stream.of(
                of("42", "", "int", "int:42"),
                of("42", "u8", "u8", "u8:42"),
                of("256", "u8", "u8", "Error", "XINI2303"),
                of("3000000000", "", "long", "long:3000000000"),
                of("0xFFFFFFFF", "", "long", "long:4294967295"),
                of("0xFFFFFFFF", "int", "int", "Error", "XINI2303"),
                of("0xFFFFFFFF", "u32", "u32", "u32:4294967295"),
                of("18_446_744_073_709_551_615", "", "long", "Error", "XINI2303"),
                of("18_446_744_073_709_551_615", "u64", "u64", "u64:18446744073709551615"),
                of("18_446_744_073_709_551_616", "u64", "u64", "Error", "XINI2303"),
                of("3", "double", "double", "double:3.0"),
                of("0.1", "float", "float", "float:0.1"),
                of("1.0", "int", "int", "Error", "XINI2301"),
                of("5L", "int", "int", "Error", "XINI2301"),
                of("0.1D", "float", "float", "Error", "XINI2301"),
                of("9_007_199_254_740_993", "double", "double", "Error", "XINI2303"),
                of("16_777_217", "float", "float", "Error", "XINI2303"),
                of("1e3", "", "double", "double:1000.0"),
                of("1e3", "float", "float", "float:1000.0"),
                of("1e3", "int", "int", "Error", "XINI2301"),
                of("0x1F", "", "int", "int:31"),
                of("0o17", "", "int", "int:15"),
                of("0b1010", "", "int", "int:10"),
                of("1_000", "", "int", "int:1000"),
                of("0x1FL", "", "long", "long:31"),
                of("-128", "i8", "i8", "i8:-128"),
                of("-0x80", "", "int", "int:-128"),
                of("-0x80", "i8", "i8", "i8:-128"),
                of("-2147483649", "", "long", "long:-2147483649"),
                of("-9223372036854775808", "", "long", "long:-9223372036854775808"),
                of("-9223372036854775809", "", "long", "Error", "XINI2303"),
                of("-1", "u8", "u8", "Error", "XINI2303"),
                of("-1.5", "", "double", "double:-1.5"),
                of("-1L", "", "long", "long:-1"),
                of("-2F", "", "float", "float:-2.0"),
                of("30d", "", "double", "double:30.0", "XINI1023"),
                of("42l", "", "long", "long:42", "XINI1022"),
                of("5L", "", "long", "long:5"),
                of("2F", "", "float", "float:2.0"),
                of("true", "", "boolean", "boolean:true"),
                of("false", "boolean", "boolean", "boolean:false"),
                of("1h30min", "", "duration", "duration:PT1H30M"),
                of("512MiB", "", "size", "size:536870912"),
                of("30min1h", "", "duration", "Error", "XINI2324"),
                of("1h1h", "", "duration", "Error", "XINI2324"),
                of("1.5h1min", "", "duration", "Error", "XINI2324"),
                of("-30min1h", "", "duration", "Error", "XINI2324"),
                of("0.5ns", "", "duration", "Error", "XINI2324"),
                of("-0.5ns", "", "duration", "Error", "XINI2324"),
                of("-1h30min", "", "duration", "duration:PT-1H-30M"),
                of("999999999999h", "", "duration", "Error", "XINI2303"),
                of("1KB1MB", "", "size", "Error", "XINI2324"),
                of("1KB1000B", "", "size", "Error", "XINI2324"),
                of("1000B1KB", "", "size", "Error", "XINI2324"),
                of("1KB1KB", "", "size", "Error", "XINI2324"),
                of("1.5MB1KB", "", "size", "Error", "XINI2324"),
                of("-1KB", "", "size", "Error", "XINI2303"),
                of("-1MB1KB", "", "size", "Error", "XINI2324"),
                of("\"x\"", "", "string", "string:x"),
                of("\"x\"", "char", "char", "char:x"),
                of("\"\\u{1F600}\"", "char", "char", "char:\uD83D\uDE00"),
                of("\"xy\"", "char", "char", "Error", "XINI2322"),
                of("\"\"", "char", "char", "Error", "XINI2322"),
                of("'x'", "char", "char", "Error", "XINI2301"),
                of("\"x\"", "int", "int", "Error", "XINI2301"),
                of("5", "string", "string", "Error", "XINI2301"),
                of("5", "char", "char", "Error", "XINI2301"),
                of("1.5", "boolean", "boolean", "Error", "XINI2301"),
                of("5", "duration", "duration", "Error", "XINI2301"),
                of("\"a\\tb\"", "", "string", "string:a\tb"),
                of("\"\\q\"", "", "string", "Error", "XINI1001"),
                of("\"\\uD800\"", "", "string", "Error", "XINI1001"),
                of("\"\\u{110000}\"", "", "string", "Error", "XINI1001"),
                of("NaN", "float", "float", "float:NaN"),
                of("NaN", "int", "int", "Error", "XINI2301"),
                of("Infinity", "", "double", "double:Infinity"),
                of("Infinity", "double", "double", "double:Infinity"));
    }

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '~', textBlock = """
            30min1h  ~ duration ~ units not in descending order      ~ from the largest unit to the smallest
            1h1h     ~ duration ~ units not in descending order      ~ each unit at most once
            1KB1MB   ~ size     ~ more than one amount               ~ write one amount with one unit
            1.5h1min ~ duration ~ a fraction before the last amount  ~ only the last amount
            1.5MB1KB ~ size     ~ more than one amount               ~ write one amount with one unit
            """)
    @DisplayName("a refused duration or size says what to write instead")
    void unitOrderHelp(@NotNull final String literal, @NotNull final String type, @NotNull final String reason,
                       @NotNull final String help) {
        final CheckSupport.Reported report = CheckSupport.body("", type, literal).first("XINI2324");

        assertThat(report.message()).isEqualTo("`" + literal + "` is not a valid `" + type + "`: " + reason);
        assertThat(report.helps()).singleElement().asString().contains(help);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    @DisplayName("a literal takes the type and value that its position gives it")
    void adaptsLiterals(@NotNull final Case literalCase) {
        final String declaration = literalCase.annotation().isEmpty() ? "" : ": " + literalCase.annotation();
        final CheckSupport.Outcome outcome = CheckSupport.body("", literalCase.result(),
                "let v" + declaration + " = " + literalCase.literal() + "; v");

        assertThat(CheckSupport.show(CheckSupport.letValue(outcome, 0))).isEqualTo(literalCase.expected());
        assertThat(outcome.codes()).isEqualTo(literalCase.codes());
    }

    @Test
    @DisplayName("a parenthesised literal is not folded with a minus sign")
    void doesNotFoldThroughParentheses() {
        final CheckSupport.Outcome outcome = CheckSupport.body("", "i8", "let b: i8 = -(128); b");

        assertThat(outcome.codes()).containsExactly("XINI2303");
        assertThat(outcome.first("XINI2303").message()).isEqualTo("`128` does not fit `i8`");
    }

    @Test
    @DisplayName("an unsuffixed literal does not fit when it is out of range, and says which type")
    void namesTheTypeThatDoesNotFit() {
        final CheckSupport.Outcome outcome = CheckSupport.body("", "u8", "let b: u8 = 256; b");

        assertThat(outcome.first("XINI2303").message()).isEqualTo("`256` does not fit `u8`");
        assertThat(outcome.first("XINI2303").line()).isEqualTo(7);
        assertThat(outcome.first("XINI2303").column()).isEqualTo(14);
    }

    @Test
    @DisplayName("two literals of one expression share a type that the larger one decides")
    void joinsLiteralDefaults() {
        final CheckSupport.Outcome outcome = CheckSupport.body("", "long", "let x = 3_000_000_000 + 1; x");

        assertThat(outcome.codes()).isEmpty();
        assertThat(CheckSupport.show(((de.splatgames.aether.xini.script.hir.HirExpr.Binary)
                CheckSupport.letValue(outcome, 0)).right())).isEqualTo("long:1");
    }

    @Test
    @DisplayName("a literal bound by let takes its default before later uses")
    void bindsDefaultAtLet() {
        final CheckSupport.Outcome outcome = CheckSupport.body("", "long", "let mut x = 1; x += 2L; 0");

        assertThat(outcome.errors()).containsExactly("XINI2302");
    }

    @Test
    @DisplayName("a preprocessor symbol adapts like a literal and a name never shows its value")
    void adaptsSymbols() {
        final String header = "#define PORT 8080\n#define TLS\n#define HOST 'example.org'\n";
        final CheckSupport.Outcome u16 = CheckSupport.run(
                CheckSupport.wrapWithHeader(header, "", "u16", "let p: u16 = PORT; p"), CheckSupport.NAME);
        final CheckSupport.Outcome u8 = CheckSupport.run(
                CheckSupport.wrapWithHeader(header, "", "u8", "let b: u8 = PORT; b"), CheckSupport.NAME);
        final CheckSupport.Outcome plain = CheckSupport.run(
                CheckSupport.wrapWithHeader(header, "", "int", "let q = PORT; q"), CheckSupport.NAME);
        final CheckSupport.Outcome flag = CheckSupport.run(
                CheckSupport.wrapWithHeader(header, "", "boolean", "TLS"), CheckSupport.NAME);
        final CheckSupport.Outcome text = CheckSupport.run(
                CheckSupport.wrapWithHeader(header, "", "string", "HOST"), CheckSupport.NAME);

        assertThat(CheckSupport.show(CheckSupport.letValue(u16, 0))).isEqualTo("symbol u16:8080");
        assertThat(u16.codes()).isEmpty();
        assertThat(u8.codes()).containsExactly("XINI2303");
        assertThat(u8.first("XINI2303").message()).isEqualTo("`PORT` does not fit `u8`")
                .doesNotContain("8080");
        assertThat(CheckSupport.show(CheckSupport.letValue(plain, 0))).isEqualTo("symbol int:8080");
        assertThat(CheckSupport.show(CheckSupport.tail(flag))).isEqualTo("symbol boolean:true");
        assertThat(CheckSupport.show(CheckSupport.tail(text))).isEqualTo("symbol string:example.org");
        assertThat(flag.codes()).isEmpty();
        assertThat(text.codes()).isEmpty();
    }

    @Test
    @DisplayName("a local named NaN shadows the contextual literal")
    void shadowsNaN() {
        final CheckSupport.Outcome outcome = CheckSupport.body("", "int", "let NaN = 1; NaN");

        assertThat(outcome.codes()).isEmpty();
        assertThat(CheckSupport.show(CheckSupport.tail(outcome))).isEqualTo("Local");
    }

    @Test
    @DisplayName("a string with an escape reports its position inside the token")
    void positionsEscapes() {
        final CheckSupport.Outcome outcome = CheckSupport.body("", "int", "let s = \"ab\\qc\"; 1");

        assertThat(outcome.first("XINI1001").line()).isEqualTo(7);
        assertThat(outcome.first("XINI1001").column()).isEqualTo(13);
    }

    @Test
    @DisplayName("a suspicious escape in a path-like string is a warning with the value chapter's code")
    void warnsAboutSuspiciousEscapes() {
        final CheckSupport.Outcome outcome = CheckSupport.body("", "string", "\"C:\\temp\"");

        assertThat(outcome.codes()).containsExactly("XINI1030");
        assertThat(outcome.first("XINI1030").severity()).isEqualTo("WARNING");
        assertThat(CheckSupport.show(CheckSupport.tail(outcome))).isEqualTo("string:C:\temp");
    }
}
