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

import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Types every built-in function, method and constant once as it is meant, once with a wrong number of arguments and
 * once with a wrong type.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class BuiltinTypingTest {

    private static final String PARAMETERS = "b: u8, n: int, u: u32, x: double, c: char, s: string, t: duration, "
            + "z: size, da: date, ti: time, dt: datetime, od: offsetdatetime, pe: period, ss: List<string>, "
            + "o: int?, r: Result<int, string>, sec: Section";

    /*
     * ids ~ call as meant ~ type ~ wrong number ~ its code ~ wrong type ~ its code; the dollar sign stands for the name
     */
    private static final String ROWS = """
            prelude.min max ~ $(n, 1) ~ int ~ $(n) ~ XINI2305 ~ $(n, "a") ~ XINI2301
            prelude.clamp ~ $(x, 0, 1) ~ double ~ $(x, 0) ~ XINI2305 ~ $(x, 0, true) ~ XINI2301
            prelude.fail ~ $("a") ~ never ~ $() ~ XINI2305 ~ $(1) ~ XINI2301
            prelude.todo unreachable ~ $() ~ never ~ $(1) ~ XINI2305 ~ $ ~ XINI2208
            prelude.assert ~ $(true, "a") ~ () ~ $(true) ~ XINI2305 ~ $(1, "a") ~ XINI2301
            prelude.debug ~ $(s) ~ () ~ $(s, s) ~ XINI2305 ~ $(|| 1) ~ XINI2301
            integer.MIN MAX ~ u8::$ ~ u8 ~ u8::$() ~ XINI2306 ~ string::$ ~ XINI2209
            integer.BITS ~ u8::$ ~ u32 ~ u8::$() ~ XINI2306 ~ double::$ ~ XINI2209
            integer.abs signum ~ b.$() ~ u8 ~ b.$(1) ~ XINI2305 ~ s.$() ~ XINI2209
            integer.swap_bytes ~ b.$() ~ u8 ~ b.$(1) ~ XINI2305 ~ x.$() ~ XINI2209
            integer.pow ~ b.$(2) ~ u8 ~ b.$() ~ XINI2305 ~ b.$(n) ~ XINI2301
            integer.div_floor rem_floor ~ b.$(2) ~ u8 ~ b.$() ~ XINI2305 ~ b.$(n) ~ XINI2301
            integer.checked_add checked_sub checked_mul checked_div checked_rem ~ b.$(2) ~ u8? ~ b.$() ~ XINI2305 ~ \
            b.$(n) ~ XINI2301
            integer.checked_neg ~ b.$() ~ u8? ~ b.$(1) ~ XINI2305 ~ x.$() ~ XINI2209
            integer.checked_shl checked_shr checked_pow ~ b.$(u) ~ u8? ~ b.$() ~ XINI2305 ~ b.$(n) ~ XINI2301
            integer.count_ones count_zeros leading_zeros trailing_zeros ~ b.$() ~ u32 ~ b.$(1) ~ XINI2305 ~ \
            x.$() ~ XINI2209
            integer.rotate_left rotate_right ~ b.$(u) ~ u8 ~ b.$() ~ XINI2305 ~ b.$(n) ~ XINI2301
            integer.to_string_radix ~ b.$(16) ~ string ~ b.$() ~ XINI2305 ~ b.$("a") ~ XINI2301
            integer.wrapping_to ~ n.$<u8>() ~ u8 ~ n.$<u8>(1) ~ XINI2305 ~ n.$<double>() ~ XINI2321
            float.abs signum floor ceil round round_even trunc sqrt exp ln log2 log10 ~ x.$() ~ double ~ x.$(1) ~ \
            XINI2305 ~ s.$() ~ XINI2209
            float.sin cos tan asin acos atan ~ x.$() ~ double ~ x.$(1) ~ XINI2305 ~ n.$() ~ XINI2209
            float.pow atan2 ~ x.$(2) ~ double ~ x.$() ~ XINI2305 ~ x.$(true) ~ XINI2301
            float.is_nan is_finite is_infinite ~ x.$() ~ boolean ~ x.$(1) ~ XINI2305 ~ n.$() ~ XINI2209
            numeric.to ~ n.$<double>() ~ double ~ n.$<double>(1) ~ XINI2305 ~ n.$<string>() ~ XINI2321
            numeric.try_to ~ n.$<u8>() ~ u8? ~ n.$<u8>(1) ~ XINI2305 ~ n.$<duration>() ~ XINI2321
            numeric.saturating_to ~ x.$<u8>() ~ u8 ~ x.$<u8>(1) ~ XINI2305 ~ x.$<double>() ~ XINI2321
            numeric.rounding_to ~ n.$<float>() ~ float ~ n.$<float>(1) ~ XINI2305 ~ n.$<int>() ~ XINI2321
            displayable.to_string ~ t.$() ~ string ~ t.$(1) ~ XINI2305 ~ t.$<int>() ~ XINI2208
            char.is_alphabetic is_digit is_alphanumeric is_whitespace is_ascii ~ c.$() ~ boolean ~ c.$(1) ~ XINI2305 ~ \
            s.$() ~ XINI2209
            char.to_upper to_lower ~ c.$() ~ char ~ c.$(1) ~ XINI2305 ~ n.$() ~ XINI2209
            char.to ~ c.$<u32>() ~ u32 ~ c.$<u32>(1) ~ XINI2305 ~ c.$<int>() ~ XINI2321
            char.try_to ~ c.$<u32>() ~ u32? ~ c.$<u32>(1) ~ XINI2305 ~ c.$<int>() ~ XINI2321
            string.len ~ s.$() ~ int ~ s.$(1) ~ XINI2305 ~ n.$() ~ XINI2209
            string.is_empty ~ s.$() ~ boolean ~ s.$(1) ~ XINI2305 ~ n.$() ~ XINI2209
            string.chars ~ s.$() ~ List<char> ~ s.$(1) ~ XINI2305 ~ n.$() ~ XINI2209
            string.char_at ~ s.$(0) ~ char? ~ s.$() ~ XINI2305 ~ s.$("a") ~ XINI2301
            string.substring ~ s.$(0, 1) ~ string ~ s.$(0) ~ XINI2305 ~ s.$(0, "a") ~ XINI2301
            string.contains starts_with ends_with matches_glob ~ s.$("a") ~ boolean ~ s.$() ~ XINI2305 ~ s.$(1) ~ \
            XINI2301
            string.find ~ s.$("a") ~ int? ~ s.$() ~ XINI2305 ~ s.$(1) ~ XINI2301
            string.replace ~ s.$("a", "b") ~ string ~ s.$("a") ~ XINI2305 ~ s.$("a", 1) ~ XINI2301
            string.trim trim_start trim_end to_upper to_lower ~ s.$() ~ string ~ s.$(1) ~ XINI2305 ~ n.$() ~ XINI2209
            string.repeat ~ s.$(2) ~ string ~ s.$() ~ XINI2305 ~ s.$("a") ~ XINI2301
            string.pad_start pad_end ~ s.$(2, "a") ~ string ~ s.$(2) ~ XINI2305 ~ s.$(2, s) ~ XINI2301
            string.split ~ s.$(",") ~ List<string> ~ s.$() ~ XINI2305 ~ s.$(1) ~ XINI2301
            string.lines ~ s.$() ~ List<string> ~ s.$(1) ~ XINI2305 ~ n.$() ~ XINI2209
            string.parse ~ s.$<int>() ~ Result<int, string> ~ s.$<int>(1) ~ XINI2305 ~ s.$<List<int>>() ~ XINI2301
            List.len ~ ss.$() ~ int ~ ss.$(1) ~ XINI2305 ~ n.$() ~ XINI2209
            List.is_empty ~ ss.$() ~ boolean ~ ss.$(1) ~ XINI2305 ~ n.$() ~ XINI2209
            List.get ~ ss.$(0) ~ string? ~ ss.$() ~ XINI2305 ~ ss.$("a") ~ XINI2301
            List.first last ~ ss.$() ~ string? ~ ss.$(1) ~ XINI2305 ~ n.$() ~ XINI2209
            List.contains ~ ss.$("a") ~ boolean ~ ss.$() ~ XINI2305 ~ ss.$(1) ~ XINI2301
            List.index_of ~ ss.$("a") ~ int? ~ ss.$() ~ XINI2305 ~ ss.$(1) ~ XINI2301
            List.push ~ ml.$(2) ~ () ~ ml.$() ~ XINI2305 ~ ml.$("a") ~ XINI2301
            List.insert ~ ml.$(0, 2) ~ () ~ ml.$(0) ~ XINI2305 ~ ml.$(0, "a") ~ XINI2301
            List.remove ~ ml.$(0) ~ () ~ ml.$() ~ XINI2305 ~ ml.$("a") ~ XINI2301
            List.concat ~ ss.$(["a"]) ~ List<string> ~ ss.$() ~ XINI2305 ~ ss.$(1) ~ XINI2301
            List.slice ~ ss.$(0, 1) ~ List<string> ~ ss.$(0) ~ XINI2305 ~ ss.$(0, "a") ~ XINI2301
            List.reverse ~ ss.$() ~ List<string> ~ ss.$(1) ~ XINI2305 ~ n.$() ~ XINI2209
            List.take skip ~ ss.$(1) ~ List<string> ~ ss.$() ~ XINI2305 ~ ss.$("a") ~ XINI2301
            List.map ~ ss.$(|v| v.len()) ~ List<int> ~ ss.$() ~ XINI2305 ~ ss.$(1) ~ XINI2301
            List.flat_map ~ ss.$(|v| v.chars()) ~ List<char> ~ ss.$() ~ XINI2305 ~ ss.$(1) ~ XINI2301
            List.filter ~ ss.$(|v| v.is_empty()) ~ List<string> ~ ss.$() ~ XINI2305 ~ ss.$(|v| v) ~ XINI2301
            List.fold ~ ss.$(0, |sum, v| sum + v.len()) ~ int ~ ss.$(0) ~ XINI2305 ~ ss.$(0, 1) ~ XINI2301
            List.any all ~ ss.$(|v| v.is_empty()) ~ boolean ~ ss.$() ~ XINI2305 ~ ss.$(|v| v) ~ XINI2301
            List.find ~ ss.$(|v| v.is_empty()) ~ string? ~ ss.$() ~ XINI2305 ~ ss.$(|v| v) ~ XINI2301
            List.zip ~ ss.$([true]) ~ List<(string, boolean)> ~ ss.$() ~ XINI2305 ~ ss.$(1) ~ XINI2301
            List.enumerate ~ ss.$() ~ List<(int, string)> ~ ss.$(1) ~ XINI2305 ~ n.$() ~ XINI2209
            List.sum product ~ [x].$() ~ double ~ [x].$(1) ~ XINI2305 ~ ss.$() ~ XINI2301
            List.min max ~ ss.$() ~ string? ~ ss.$(1) ~ XINI2305 ~ [ss].$() ~ XINI2301
            List.sorted ~ ss.$() ~ List<string> ~ ss.$(1) ~ XINI2305 ~ [ss].$() ~ XINI2301
            List.sorted_by_key ~ ss.$(|v| v.len()) ~ List<string> ~ ss.$() ~ XINI2305 ~ ss.$(|v| [v]) ~ XINI2301
            List.join ~ ss.$(",") ~ string ~ ss.$() ~ XINI2305 ~ [n].$(",") ~ XINI2301
            Map.len ~ mm.$() ~ int ~ mm.$(1) ~ XINI2305 ~ n.$() ~ XINI2209
            Map.is_empty ~ mm.$() ~ boolean ~ mm.$(1) ~ XINI2305 ~ n.$() ~ XINI2209
            Map.get ~ mm.$("a") ~ double? ~ mm.$() ~ XINI2305 ~ mm.$(1) ~ XINI2301
            Map.contains_key ~ mm.$("a") ~ boolean ~ mm.$() ~ XINI2305 ~ mm.$(1) ~ XINI2301
            Map.keys ~ mm.$() ~ List<string> ~ mm.$(1) ~ XINI2305 ~ n.$() ~ XINI2209
            Map.values ~ mm.$() ~ List<double> ~ mm.$(1) ~ XINI2305 ~ n.$() ~ XINI2209
            Map.entries ~ mm.$() ~ List<(string, double)> ~ mm.$(1) ~ XINI2305 ~ n.$() ~ XINI2209
            Map.insert ~ mm.$("a", 2) ~ () ~ mm.$("a") ~ XINI2305 ~ mm.$(1, 2) ~ XINI2301
            Map.remove ~ mm.$("a") ~ () ~ mm.$() ~ XINI2305 ~ mm.$(1) ~ XINI2301
            Map.merge ~ mm.$(mm) ~ Map<string, double> ~ mm.$() ~ XINI2305 ~ mm.$(1) ~ XINI2301
            Map.map_values ~ mm.$(|v| v.is_nan()) ~ Map<string, boolean> ~ mm.$() ~ XINI2305 ~ mm.$(1) ~ XINI2301
            Map.filter ~ mm.$(|k, v| k.is_empty() && v > 1) ~ Map<string, double> ~ mm.$() ~ XINI2305 ~ \
            mm.$(|k, v| v) ~ XINI2301
            Option.is_some is_none ~ o.$() ~ boolean ~ o.$(1) ~ XINI2305 ~ n.$() ~ XINI2209
            Option.map ~ o.$(|v| v > 1) ~ boolean? ~ o.$() ~ XINI2305 ~ o.$(1) ~ XINI2301
            Option.and_then ~ o.$(|v| Some(v > 1)) ~ boolean? ~ o.$() ~ XINI2305 ~ o.$(1) ~ XINI2301
            Option.unwrap_or ~ o.$(1) ~ int ~ o.$() ~ XINI2305 ~ o.$("a") ~ XINI2301
            Option.ok_or ~ o.$("a") ~ Result<int, string> ~ o.$() ~ XINI2305 ~ n.$("a") ~ XINI2209
            Option.unwrap ~ o.$() ~ int ~ o.$(1) ~ XINI2305 ~ n.$() ~ XINI2209
            Option.expect ~ o.$("a") ~ int ~ o.$() ~ XINI2305 ~ o.$(1) ~ XINI2301
            Result.is_ok is_err ~ r.$() ~ boolean ~ r.$(1) ~ XINI2305 ~ n.$() ~ XINI2209
            Result.map ~ r.$(|v| v > 1) ~ Result<boolean, string> ~ r.$() ~ XINI2305 ~ r.$(1) ~ XINI2301
            Result.map_err ~ r.$(|e| e.len()) ~ Result<int, int> ~ r.$() ~ XINI2305 ~ r.$(1) ~ XINI2301
            Result.and_then ~ r.$(|v| s.parse<bool>()) ~ Result<boolean, string> ~ r.$() ~ XINI2305 ~ r.$(1) ~ XINI2301
            Result.unwrap_or ~ r.$(1) ~ int ~ r.$() ~ XINI2305 ~ r.$("a") ~ XINI2301
            Result.ok ~ r.$() ~ int? ~ r.$(1) ~ XINI2305 ~ n.$() ~ XINI2209
            Result.unwrap ~ r.$() ~ int ~ r.$(1) ~ XINI2305 ~ n.$() ~ XINI2209
            Result.expect ~ r.$("a") ~ int ~ r.$() ~ XINI2305 ~ r.$(1) ~ XINI2301
            duration.ZERO MIN MAX ~ duration::$ ~ duration ~ duration::$() ~ XINI2306 ~ date::$ ~ XINI2209
            duration.as_nanos as_millis as_seconds ~ t.$() ~ long ~ t.$(1) ~ XINI2305 ~ z.$() ~ XINI2209
            size.ZERO MIN MAX ~ size::$ ~ size ~ size::$() ~ XINI2306 ~ date::$ ~ XINI2209
            size.as_bytes ~ z.$() ~ long ~ z.$(1) ~ XINI2305 ~ t.$() ~ XINI2209
            date.year month day ~ da.$() ~ int ~ da.$(1) ~ XINI2305 ~ ti.$() ~ XINI2209
            time.hour minute second nanosecond ~ ti.$() ~ int ~ ti.$(1) ~ XINI2305 ~ da.$() ~ XINI2209
            datetime.year month day hour minute second nanosecond ~ dt.$() ~ int ~ dt.$(1) ~ XINI2305 ~ \
            pe.$() ~ XINI2209
            offsetdatetime.year month day hour minute second nanosecond ~ od.$() ~ int ~ od.$(1) ~ XINI2305 ~ \
            pe.$() ~ XINI2209
            offsetdatetime.offset_seconds ~ od.$() ~ int ~ od.$(1) ~ XINI2305 ~ dt.$() ~ XINI2209
            period.years months days ~ pe.$() ~ int ~ pe.$(1) ~ XINI2305 ~ da.$() ~ XINI2209
            """;
    /*
     * the same columns for the built-ins that need version 1.1
     */
    private static final String NEWER = """
            Any.to_string type_name ~ ss.$() ~ string ~ ss.$(1) ~ XINI2305 ~ n.$<int>() ~ XINI2208
            """;

    /**
     * Uses of one built-in.
     *
     * @param id its id
     * @param right a use as it is meant
     * @param type the type of that use
     * @param count a use with a wrong number of arguments
     * @param countCode the code of the report
     * @param wrong a use with a wrong type
     * @param wrongCode the code of the report
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Use(@NotNull String id, @NotNull String right, @NotNull String type, @NotNull String count,
                       @NotNull String countCode, @NotNull String wrong, @NotNull String wrongCode) {

        @Override
        @NotNull
        public String toString() {
            return this.id;
        }
    }

    @NotNull
    private static List<Use> uses() {
        final List<Use> result = new ArrayList<>();
        for (final String row : (ROWS + NEWER).split("\n")) {
            final String[] cells = row.split(" ~ ");
            assertThat(cells).as(row).hasSize(7);
            final String receiver = cells[0].substring(0, cells[0].indexOf('.'));
            for (final String name : cells[0].substring(receiver.length() + 1).split(" ")) {
                result.add(new Use(receiver + "." + name, cells[1].replace("$", name), cells[2],
                        cells[3].replace("$", name), cells[4], cells[5].replace("$", name), cells[6]));
            }
        }
        return result;
    }

    @NotNull
    private static CheckSupport.Outcome check(@NotNull final String use) {
        return CheckSupport.newer("", PARAMETERS, "int", "let mut ml = [1]; let mut mm = [\"a\": 1.5]; let v = " + use
                + "; 0");
    }

    @Test
    @DisplayName("every built-in has its uses here, except the sections that need the configuration")
    void coversEverySignature() {
        assertThat(uses()).extracting(Use::id).doesNotHaveDuplicates()
                .containsExactlyInAnyOrderElementsOf(BuiltinSignatures.standard().all().stream()
                        .map(BuiltinSignature::id).filter(id -> !id.startsWith("Section.")).toList());
    }

    @ParameterizedTest
    @DisplayName("a use as it is meant has its type")
    @MethodSource("uses")
    void typesUse(@NotNull final Use use) {
        final CheckSupport.Outcome outcome = check(use.right());

        assertThat(outcome.errors()).as(use.right()).isEmpty();
        assertThat(CheckSupport.letValue(outcome, 2).type().name()).isEqualTo(use.type());
        assertThat(CheckSupport.errorNodes(outcome.function().body())).isEmpty();
        assertThat(BuiltinSignatures.standard().find(use.id())).isNotNull();
    }

    @ParameterizedTest
    @DisplayName("a wrong number of arguments leaves one report")
    @MethodSource("uses")
    void rejectsCount(@NotNull final Use use) {
        assertThat(check(use.count()).errors()).as(use.count()).extracting(Objects::toString).hasSize(1);
        assertThat(check(use.count()).first(use.countCode())).isNotNull();
    }

    @ParameterizedTest
    @DisplayName("a wrong type leaves one report")
    @MethodSource("uses")
    void rejectsType(@NotNull final Use use) {
        assertThat(check(use.wrong()).errors()).as(use.wrong()).extracting(Objects::toString).hasSize(1);
        assertThat(check(use.wrong()).first(use.wrongCode())).isNotNull();
    }

    @ParameterizedTest
    @DisplayName("a section that a function gets has its methods")
    @ValueSource(strings = {"sec.keys()", "sec.sections()", "sec.has(\"a\")", "sec.get(\"a\")"})
    void acceptsSections(@NotNull final String use) {
        assertThat(check(use).codes()).containsOnly("XINI2801");
        assertThat(check("sec.get(1, gone)").codes()).contains("XINI2305", "XINI2301", "XINI2201")
                .doesNotContain("BUG");
    }
}
