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

package de.splatgames.aether.xini.runtime.builtin;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies the texts that every type accepts, the ones next to its bounds and the words of the errors.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ScalarParserTest {

    /**
     * Lines of a type, a text and the result; integers are carriers, so the largest {@code u64} is {@code -1}.
     */
    private static final String CASES = """
            boolean ~ true ~ true
            boolean ~ false ~ false
            boolean ~ True ~ 'True' is not a boolean
            boolean ~ yes ~ 'yes' is not a boolean
            boolean ~ 1 ~ '1' is not a boolean
            boolean ~  ~ '' is not a boolean
            i8 ~ 127 ~ 127
            i8 ~ 128 ~ '128' does not fit i8
            i8 ~ -128 ~ -128
            i8 ~ -129 ~ '-129' does not fit i8
            i8 ~ 0xFF ~ '0xFF' does not fit i8
            i8 ~ abc ~ 'abc' is not an i8
            i16 ~ 32767 ~ 32767
            i16 ~ 32768 ~ '32768' does not fit i16
            i16 ~ -32768 ~ -32768
            i16 ~ -32769 ~ '-32769' does not fit i16
            int ~ 2147483647 ~ 2147483647
            int ~ 2147483648 ~ '2147483648' does not fit int
            int ~ -2147483648 ~ -2147483648
            int ~ -2147483649 ~ '-2147483649' does not fit int
            int ~ 99999999999999999999999 ~ '99999999999999999999999' does not fit int
            int ~ +5 ~ 5
            int ~ -0 ~ 0
            int ~ 0x1F ~ 31
            int ~ -0b101 ~ -5
            int ~ 0o17 ~ 15
            int ~ 1_000 ~ 1000
            int ~ 1__000 ~ '1__000' is not an int
            int ~ 5L ~ '5L' is not an int
            int ~ 1.0 ~ '1.0' is not an int
            int ~ 1e3 ~ '1e3' is not an int
            int ~ - ~ '-' is not an int
            int ~ 08080 ~ leading zero in '08080'
            int ~ -007 ~ leading zero in '-007'
            int ~ 00 ~ leading zero in '00'
            int ~ 0_1 ~ '0_1' is not an int
            int ~ 08x ~ '08x' is not an int
            int ~ 5 int ~ '5 int' is not an int
            long ~ 5L ~ 5
            long ~ 9223372036854775807 ~ 9223372036854775807
            long ~ 9223372036854775808 ~ '9223372036854775808' does not fit long
            long ~ 9223372036854775808L ~ '9223372036854775808L' does not fit long
            long ~ -9223372036854775808 ~ -9223372036854775808
            long ~ -9223372036854775809 ~ '-9223372036854775809' does not fit long
            u8 ~ 0 ~ 0
            u8 ~ 255 ~ 255
            u8 ~ 256 ~ '256' does not fit u8
            u8 ~ 300 ~ '300' does not fit u8
            u8 ~ -1 ~ '-1' does not fit u8
            u8 ~ abc ~ 'abc' is not a u8
            u8 ~ 0300 ~ leading zero in '0300'
            u16 ~ 65535 ~ 65535
            u16 ~ 65536 ~ '65536' does not fit u16
            u32 ~ 4294967295 ~ 4294967295
            u32 ~ 4294967296 ~ '4294967296' does not fit u32
            u64 ~ 18446744073709551615 ~ -1
            u64 ~ 18446744073709551616 ~ '18446744073709551616' does not fit u64
            u64 ~ -1 ~ '-1' does not fit u64
            float ~ 0.1 ~ 0.10000000149011612
            float ~ 16777216 ~ 1.6777216E7
            float ~ 16777217 ~ '16777217' is not exactly a float
            float ~ 1.5F ~ 1.5
            float ~ 1.5D ~ '1.5D' is not a float
            float ~ 3.4028235e38 ~ 3.4028234663852886E38
            float ~ 3.5e38 ~ '3.5e38' does not fit float
            double ~ 1.7976931348623157e308 ~ 1.7976931348623157E308
            double ~ 1.8e308 ~ '1.8e308' does not fit double
            double ~ 1e999 ~ '1e999' does not fit double
            double ~ -0.0 ~ -0.0
            double ~ 8080 ~ 8080.0
            double ~ 9007199254740993 ~ '9007199254740993' is not exactly a double
            double ~ NaN ~ NaN
            double ~ -Infinity ~ -Infinity
            double ~ nan ~ 'nan' is not a double
            double ~ .5 ~ '.5' is not a double
            double ~ 01.5 ~ leading zero in '01.5'
            char ~ a ~ 97
            char ~ 5 ~ 53
            char ~ 😀 ~ 128512
            char ~  ~ '' is not a char
            char ~ ab ~ 'ab' is not a char
            char ~ é ~ 'é' is not a char
            duration ~ 30s ~ 30000000000
            duration ~ 1h30min ~ 5400000000000
            duration ~ -5ms ~ -5000000
            duration ~ 1.5us ~ 1500
            duration ~ 9223372036854775807ns ~ 9223372036854775807
            duration ~ 9223372036854775808ns ~ '9223372036854775808ns' does not fit duration
            duration ~ -9223372036854775808ns ~ -9223372036854775808
            duration ~ -9223372036854775809ns ~ '-9223372036854775809ns' does not fit duration
            duration ~ 0.5ns ~ '0.5ns' is not exactly a duration
            duration ~ 1800 ~ '1800' has no unit of duration
            duration ~ 0 ~ '0' has no unit of duration
            duration ~ 1.5 ~ '1.5' has no unit of duration
            duration ~ Infinity ~ 'Infinity' is not a duration
            duration ~ 5L ~ '5L' is not a duration
            duration ~ 5kb ~ '5kb' is not a duration
            duration ~ 5KB ~ '5KB' is not a duration
            duration ~ 30s1h ~ '30s1h' is not a duration
            duration ~ 030s ~ leading zero in '030s'
            duration ~ P1D ~ 'P1D' is not a duration
            size ~ 64KiB ~ 65536
            size ~ 1.5KB ~ 1500
            size ~ 0B ~ 0
            size ~ 9223372036854775807B ~ 9223372036854775807
            size ~ 9223372036854775808B ~ '9223372036854775808B' does not fit size
            size ~ 0.5B ~ '0.5B' is not exactly a size
            size ~ 1024 ~ '1024' has no unit of size
            size ~ -1B ~ '-1B' is not a size
            size ~ 5kb ~ '5kb' is not a size
            size ~ 5s ~ '5s' is not a size
            Ticks ~ 1minute30sec ~ 1800
            Ticks ~ -2sec ~ -40
            Ticks ~ 1800 ~ '1800' has no unit of Ticks
            Ticks ~ 2147483647t ~ 2147483647
            Ticks ~ 2147483648t ~ '2147483648t' does not fit Ticks
            Ticks ~ 0.5t ~ '0.5t' is not exactly a Ticks
            Ticks ~ 5s ~ '5s' is not a Ticks
            Ticks ~ 05t ~ leading zero in '05t'
            Amps ~ 5V ~ '5V' is not an Amps
            """;

    @Test
    @DisplayName("every type accepts exactly its literals and names the reason for every other text")
    void parsesLiterals() {
        CASES.lines().forEach(line -> {
            final String[] parts = line.split(" ~ ", -1);
            assertThat(parts).as(line).hasSize(3);
            assertThat(parse(parts[0], parts[1])).as(line).isEqualTo(parts[2]);
        });
    }

    @ParameterizedTest
    @DisplayName("white space around a number is part of the text")
    @ValueSource(strings = {" 5", "5 ", "5\n", "\t5"})
    void keepsWhitespace(@NotNull final String text) {
        assertThat(parse("int", text)).isEqualTo("'" + text + "' is not an int");
    }

    @Test
    @DisplayName("a white space character and a quotation mark are characters")
    void parsesSpecialCharacters() {
        assertThat(parse("char", " ")).isEqualTo("32");
        assertThat(parse("char", "\n")).isEqualTo("10");
        assertThat(parse("char", "\"")).isEqualTo("34");
    }

    @Test
    @DisplayName("an error quotes forty characters and no half of a pair")
    void cutsQuotedText() {
        final String pair = "😀";
        assertThat(parse("int", "x".repeat(40))).isEqualTo("'" + "x".repeat(40) + "' is not an int");
        assertThat(parse("int", "x".repeat(41))).isEqualTo("'" + "x".repeat(40) + "...' is not an int");
        assertThat(parse("int", pair.repeat(40))).isEqualTo("'" + pair.repeat(40) + "' is not an int");
        assertThat(parse("int", pair.repeat(41))).isEqualTo("'" + pair.repeat(40) + "...' is not an int");
        assertThat(parse("int", "0" + "7".repeat(60))).isEqualTo("leading zero in '0" + "7".repeat(39) + "...'");
    }

    @Test
    @DisplayName("a text of more than 4,096 units is refused before it is read")
    void refusesLongTexts() {
        for (final String type : List.of("boolean", "int", "u64", "double", "float", "char", "duration", "size",
                "Ticks")) {
            assertThat(parse(type, "0".repeat(4_097))).as(type).isEqualTo("the text is too long");
            for (final String text : List.of("9".repeat(1_000_000), "0".repeat(1_000_000), "1s".repeat(500_000))) {
                final ScalarParser parser = ScalarParser.of(type(type));
                final ExecutionContext context = ExecutionContext.create();
                final long before = StringRowsTest.allocatedBytes();
                final XiniVariant result = parser.parse(context, text, 1_000_000);
                assertThat(StringRowsTest.allocatedBytes() - before).as(type).isLessThan(100_000L);
                assertThat(result.field(0)).as(type).isEqualTo("the text is too long");
            }
        }
        assertThat(parse("int", "9".repeat(4_096))).isEqualTo("'" + "9".repeat(40) + "...' does not fit int");
        assertThat(parse("int", "0".repeat(4_096))).isEqualTo("leading zero in '" + "0".repeat(40) + "...'");
        assertThat(parse("double", "0." + "0".repeat(4_093) + "1"))
                .isEqualTo("'0." + "0".repeat(38) + "...' does not fit double");
    }

    @ParameterizedTest
    @DisplayName("a type without literals of its own is refused")
    @ValueSource(strings = {"string", "bigint", "decimal", "date", "time", "datetime", "period", "path", "uri"})
    void refusesOtherTypes(@NotNull final String name) {
        assertThatIllegalArgumentException().isThrownBy(() -> ScalarParser.of(type(name)));
    }

    /**
     * Parses a text.
     *
     * @param type name of the type
     * @param text text to parse
     * @return the carrier as text, or the words of the error
     */
    @NotNull
    private static String parse(@NotNull final String type, @NotNull final String text) {
        final XiniVariant result = ScalarParser.of(type(type)).parse(ExecutionContext.create(), text, 1_000_000);
        if (result.isErr()) {
            assertThat(result.field(0)).isInstanceOf(String.class);
        } else {
            assertThat(result.isOk()).isTrue();
            assertThat(result.field(0)).isNotInstanceOf(String.class);
        }
        return result.field(0).toString();
    }

    /**
     * Reads a type.
     *
     * @param name name of the type
     * @return the type
     */
    @NotNull
    private static XiniType type(@NotNull final String name) {
        return switch (name) {
            case "Ticks" -> XiniType.quantity("Ticks", XiniType.INT,
                    List.of(XiniUnit.of("t", 1L), XiniUnit.of("sec", 20L), XiniUnit.of("minute", 1_200L)));
            case "Amps" -> XiniType.quantity("Amps", XiniType.INT, List.of(XiniUnit.of("mA", 1L)));
            default -> Objects.requireNonNull(XiniType.builtIn(name), name);
        };
    }
}
