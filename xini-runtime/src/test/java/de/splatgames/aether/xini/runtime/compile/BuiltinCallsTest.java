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

package de.splatgames.aether.xini.runtime.compile;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.backend.CompiledFunction;
import de.splatgames.aether.xini.runtime.backend.CompiledScript;
import de.splatgames.aether.xini.runtime.builtin.BuiltinFunction;
import de.splatgames.aether.xini.runtime.builtin.BuiltinTable;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.CallOutcome;
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies that scripts reach every built-in function that has an implementation, and no other.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BuiltinCallsTest {

    /**
     * Parameters of the function the cases stand in; there is no literal for these types.
     */
    @NotNull
    private static final String PARAMETERS = "da: date, ti: time, dt: datetime, od: offsetdatetime, pe: period";

    /**
     * Values of the {@link #PARAMETERS}.
     */
    @NotNull
    private static final List<XiniValue> VALUES = List.of(
            new XiniValue.Temporal(LocalDate.of(2026, 3, 2), XiniType.DATE, null),
            new XiniValue.Temporal(LocalTime.of(13, 14, 15, 16), XiniType.TIME, null),
            new XiniValue.Temporal(LocalDateTime.of(2026, 3, 2, 13, 14, 15, 16), XiniType.DATETIME, null),
            new XiniValue.Temporal(OffsetDateTime.parse("2025-12-31T23:14:15.000000016-05:30"),
                    XiniType.OFFSET_DATETIME, null),
            new XiniValue.PeriodValue(Period.of(1, 14, 3), null));

    /**
     * One call of every function: its id, an expression and the text of its value.
     */
    @NotNull
    private static final String CALLS = """
            Any.to_string ~ [80, 443].to_string() ~ [80, 443]
            Any.type_name ~ [80, 443].type_name() ~ List<int>
            List.concat ~ [1].concat([2, 3])[2] ~ 3
            List.all ~ [2, 4].all(|x| x % 2 == 0) ~ true
            List.any ~ [1, 2].any(|x| x > 1) ~ true
            List.contains ~ ["a", "b"].contains("b") ~ true
            List.enumerate ~ ["a", "b"].enumerate()[1].0 ~ 1
            List.filter ~ [1, 2, 3].filter(|x| x != 2).len() ~ 2
            List.find ~ ([1, 2, 3].find(|x| x > 1) ?? 0) ~ 2
            List.first ~ ([4, 5].first() ?? 0) ~ 4
            List.flat_map ~ [1, 2].flat_map(|x| [x, x]).len() ~ 4
            List.fold ~ [1, 2, 3].fold(10, |a, x| a + x) ~ 16
            List.get ~ ([4, 5].get(2) ?? 7) ~ 7
            List.index_of ~ ([4.5, 5.5].index_of(5.5) ?? 9) ~ 1
            List.insert ~ { let mut l = [1, 3]; l.insert(1, 2); l[1] } ~ 2
            List.is_empty ~ [1 == 1].is_empty() ~ false
            List.join ~ ["a", "b"].join(", ") ~ a, b
            List.last ~ ([4, 5].last() ?? 0) ~ 5
            List.len ~ [1, 2].len() ~ 2
            List.map ~ [1, 2].map(|x| x * 3)[1] ~ 6
            List.max ~ ([4, 5].max() ?? 0) ~ 5
            List.min ~ (["b", "a"].min() ?? "") ~ a
            List.product ~ [1.5, 2.0].product() ~ 3.0
            List.push ~ { let mut l = [1]; l.push(2); l.len() } ~ 2
            List.remove ~ { let mut l = [1, 2]; l.remove(0); l[0] } ~ 2
            List.reverse ~ [4, 5].reverse()[0] ~ 5
            List.skip ~ [4, 5].skip(1)[0] ~ 5
            List.slice ~ [4, 5, 6].slice(1, 2)[0] ~ 5
            List.sorted ~ ["b", "a"].sorted()[0] ~ a
            List.sorted_by_key ~ ["bb", "a"].sorted_by_key(|s| s.len())[0] ~ a
            List.sum ~ [200.to<u8>(), 55.to<u8>()].sum() ~ 255
            List.take ~ [4, 5].take(1).len() ~ 1
            List.zip ~ [4, 5].zip(["a", "b"])[1].1 ~ b
            Map.contains_key ~ ["a": 1].contains_key("a") ~ true
            Map.entries ~ ["a": 1, "b": 2].entries()[1].0 ~ b
            Map.filter ~ ["a": 1, "b": 2].filter(|k, v| v > 1).len() ~ 1
            Map.get ~ (["a": 1].get("b") ?? 7) ~ 7
            Map.insert ~ { let mut m = ["a": 1]; m.insert("b", 2); m.len() } ~ 2
            Map.is_empty ~ ["a": 1].is_empty() ~ false
            Map.keys ~ ["b": 1, "a": 2].keys()[1] ~ a
            Map.len ~ ["a": 1, "b": 2].len() ~ 2
            Map.map_values ~ ["a": 1].map_values(|v| v * 2)["a"] ~ 2
            Map.merge ~ ["a": 1].merge(["a": 5, "c": 3])["a"] ~ 5
            Map.remove ~ { let mut m = ["a": 1, "b": 2]; m.remove("a"); m.keys()[0] } ~ b
            Map.values ~ ["b": 1, "a": 2].values()[1] ~ 2
            Option.and_then ~ ([4].first().and_then(|x| Some(x + 1)) ?? 0) ~ 5
            Option.expect ~ [1 == 1].first().expect("one") ~ true
            Option.is_none ~ [4].first().is_none() ~ false
            Option.is_some ~ [4].first().is_some() ~ true
            Option.map ~ ([4].first().map(|x| x * 2) ?? 0) ~ 8
            Option.ok_or ~ [4].first().ok_or("none").is_ok() ~ true
            Option.unwrap ~ [4.5].first().unwrap() ~ 4.5
            Option.unwrap_or ~ [4].get(1).unwrap_or(6) ~ 6
            Result.and_then ~ "7".parse<int>().and_then(|n| "1".parse<int>()).unwrap() ~ 1
            Result.expect ~ "7".parse<int>().expect("a number") ~ 7
            Result.is_err ~ "x".parse<int>().is_err() ~ true
            Result.is_ok ~ "x".parse<int>().is_ok() ~ false
            Result.map ~ "7".parse<int>().map(|n| n * 2).unwrap() ~ 14
            Result.map_err ~ "x".parse<int>().map_err(|e| e.len()).is_err() ~ true
            Result.ok ~ ("7".parse<int>().ok() ?? 0) ~ 7
            Result.unwrap ~ "7".parse<int>().unwrap() ~ 7
            Result.unwrap_or ~ "x".parse<int>().unwrap_or(3) ~ 3
            char.is_alphabetic ~ "a".chars()[0].is_alphabetic() ~ true
            char.is_alphanumeric ~ "-".chars()[0].is_alphanumeric() ~ false
            char.is_ascii ~ "a".chars()[0].is_ascii() ~ true
            char.is_digit ~ "7".chars()[0].is_digit() ~ true
            char.is_whitespace ~ " ".chars()[0].is_whitespace() ~ true
            char.to ~ "a".chars()[0].to<u32>() ~ 97
            char.to_lower ~ "A".chars()[0].to_lower() ~ a
            char.to_upper ~ "a".chars()[0].to_upper() ~ A
            char.try_to ~ "a".chars()[0].try_to<u32>() ?? 0 ~ 97
            date.day ~ da.day() ~ 2
            date.month ~ da.month() ~ 3
            date.year ~ da.year() ~ 2026
            datetime.day ~ dt.day() ~ 2
            datetime.hour ~ dt.hour() ~ 13
            datetime.minute ~ dt.minute() ~ 14
            datetime.month ~ dt.month() ~ 3
            datetime.nanosecond ~ dt.nanosecond() ~ 16
            datetime.second ~ dt.second() ~ 15
            datetime.year ~ dt.year() ~ 2026
            displayable.to_string ~ (-1.50).to_string() ~ -1.5
            duration.as_millis ~ 2s.as_millis() ~ 2000
            duration.as_nanos ~ 2s.as_nanos() ~ 2000000000
            duration.as_seconds ~ 2500ms.as_seconds() ~ 2
            float.abs ~ (-1.5).abs() ~ 1.5
            float.acos ~ 1.0.acos() ~ 0.0
            float.asin ~ 1.0.asin() ~ 1.5707963267948966
            float.atan ~ 1.0.atan() ~ 0.7853981633974483
            float.atan2 ~ 1.0.atan2(-1.0) ~ 2.356194490192345
            float.ceil ~ 1.2.ceil() ~ 2.0
            float.cos ~ 0.0.cos() ~ 1.0
            float.exp ~ 0.0.exp() ~ 1.0
            float.floor ~ 1.8.floor() ~ 1.0
            float.is_finite ~ 1.8.is_finite() ~ true
            float.is_infinite ~ (1.0 / 0.0).is_infinite() ~ true
            float.is_nan ~ (0.0 / 0.0).is_nan() ~ true
            float.ln ~ 1.0.ln() ~ 0.0
            float.log10 ~ 1000.0.log10() ~ 3.0
            float.log2 ~ 8.0.log2() ~ 3.0
            float.pow ~ 2.0.pow(0.5) ~ 1.4142135623730951
            float.round ~ 2.5.round() ~ 3.0
            float.round_even ~ 2.5.round_even() ~ 2.0
            float.signum ~ (-2.5).signum() ~ -1.0
            float.sin ~ 1.0.sin() ~ 0.8414709848078965
            float.sqrt ~ 9.0.sqrt() ~ 3.0
            float.tan ~ 1.0.tan() ~ 1.5574077246549023
            float.trunc ~ (-1.7).trunc() ~ -1.0
            integer.abs ~ (-5).abs() ~ 5
            integer.checked_add ~ int::MAX.checked_add(1) ?? -7 ~ -7
            integer.checked_div ~ 7.checked_div(2) ?? -7 ~ 3
            integer.checked_mul ~ 7.checked_mul(2) ?? -7 ~ 14
            integer.checked_neg ~ int::MIN.checked_neg() ?? -7 ~ -7
            integer.checked_pow ~ 2.checked_pow(10) ?? -7 ~ 1024
            integer.checked_rem ~ 7.checked_rem(0) ?? -7 ~ -7
            integer.checked_shl ~ 1.checked_shl(4) ?? -7 ~ 16
            integer.checked_shr ~ 16.checked_shr(32) ?? -7 ~ -7
            integer.checked_sub ~ 7.checked_sub(9) ?? -7 ~ -2
            integer.count_ones ~ 7.count_ones() ~ 3
            integer.count_zeros ~ 7.count_zeros() ~ 29
            integer.div_floor ~ (-7).div_floor(2) ~ -4
            integer.leading_zeros ~ 1.leading_zeros() ~ 31
            integer.pow ~ 2.pow(10) ~ 1024
            integer.rem_floor ~ (-7).rem_floor(2) ~ 1
            integer.rotate_left ~ 1.rotate_left(33) ~ 2
            integer.rotate_right ~ 2.rotate_right(1) ~ 1
            integer.signum ~ (-9).signum() ~ -1
            integer.swap_bytes ~ 1.swap_bytes() ~ 16777216
            integer.to_string_radix ~ (-255).to_string_radix(16) ~ -ff
            integer.trailing_zeros ~ 8.trailing_zeros() ~ 3
            integer.wrapping_to ~ 300.wrapping_to<u8>() ~ 44
            numeric.rounding_to ~ 16777217.rounding_to<float>() ~ 1.6777216E7
            numeric.saturating_to ~ 300.saturating_to<u8>() ~ 255
            numeric.to ~ 3.to<double>() ~ 3.0
            numeric.try_to ~ 2.5.try_to<int>() ?? -7 ~ -7
            offsetdatetime.day ~ od.day() ~ 31
            offsetdatetime.hour ~ od.hour() ~ 23
            offsetdatetime.minute ~ od.minute() ~ 14
            offsetdatetime.month ~ od.month() ~ 12
            offsetdatetime.nanosecond ~ od.nanosecond() ~ 16
            offsetdatetime.offset_seconds ~ od.offset_seconds() ~ -19800
            offsetdatetime.second ~ od.second() ~ 15
            offsetdatetime.year ~ od.year() ~ 2025
            period.days ~ pe.days() ~ 3
            period.months ~ pe.months() ~ 14
            period.years ~ pe.years() ~ 1
            prelude.assert ~ { assert(1 < 2, "no"); 7 } ~ 7
            prelude.clamp ~ clamp(9, 1, 5) ~ 5
            prelude.debug ~ { debug([1]); 7 } ~ 7
            prelude.max ~ max("a", "b") ~ b
            prelude.min ~ min(2.5, 1.5) ~ 1.5
            size.as_bytes ~ 2KB.as_bytes() ~ 2000
            string.char_at ~ match "abc".char_at(1) { Some(c) => c.to_string(), None => "none" } ~ b
            string.chars ~ "abc".chars()[2] ~ c
            string.contains ~ "abc".contains("bc") ~ true
            string.ends_with ~ "abc".ends_with("ab") ~ false
            string.find ~ "abc".find("c") ?? -7 ~ 2
            string.is_empty ~ "".is_empty() ~ true
            string.len ~ "abc".len() ~ 3
            string.lines ~ "a\\nb".lines()[1] ~ b
            string.matches_glob ~ "main.xini".matches_glob("*.xini") ~ true
            string.pad_end ~ "ab".pad_end(4, ".") ~ ab..
            string.pad_start ~ "ab".pad_start(4, ".") ~ ..ab
            string.parse ~ match "8080".parse<int>() { Ok(n) => n.to_string(), Err(e) => e } ~ 8080
            string.repeat ~ "ab".repeat(3) ~ ababab
            string.replace ~ "aXb".replace("X", "--") ~ a--b
            string.split ~ "a,b,c".split(",")[2] ~ c
            string.starts_with ~ "abc".starts_with("ab") ~ true
            string.substring ~ "abcd".substring(1, 3) ~ bc
            string.to_lower ~ "ABC".to_lower() ~ abc
            string.to_upper ~ "abc".to_upper() ~ ABC
            string.trim ~ " a ".trim() ~ a
            string.trim_end ~ " a".trim_end().len() ~ 2
            string.trim_start ~ "a ".trim_start().len() ~ 2
            time.hour ~ ti.hour() ~ 13
            time.minute ~ ti.minute() ~ 14
            time.nanosecond ~ ti.nanosecond() ~ 16
            time.second ~ ti.second() ~ 15
            Section.get ~ root.get("a").is_some() ~ true
            Section.has ~ root.has("b") ~ false
            Section.keys ~ root.keys()[0] ~ a
            Section.sections ~ root.sections().len() ~ 0
            """;

    /**
     * Directives and unit declarations of the programs that parse quantities.
     */
    @NotNull
    private static final String UNITS = "#include 'base.xini'\nunit Ticks: long { t = 1, sec = 20t, minute = 60sec }\n"
            + "unit Px: u16 { px = 1 }\n";

    /**
     * An included module whose {@code Ticks} the programs import under another name.
     */
    @NotNull
    private static final String BASE_UNITS = "#xini 1\n#module app.base\n"
            + "pub unit Ticks: long { t = 1, sec = 20t, minute = 60sec }\n";

    /**
     * Functions that never return, with their call and the text of their trap.
     */
    @NotNull
    private static final String FAILURES = """
            prelude.fail ~ fail("no port") ~ no port
            prelude.todo ~ todo() ~ not yet implemented
            prelude.unreachable ~ unreachable() ~ unreachable code was reached
            """;

    @Test
    @DisplayName("every function gives its value as an operand, a result, a stored and a dropped value")
    void runsEveryFunction() {
        for (final String[] row : rows(CALLS)) {
            assertThat(row[1]).contains(row[0].substring(row[0].indexOf('.') + 1));
            for (final String body : List.of(
                    "\"\\{" + row[1] + "}\"",
                    "let f = || " + row[1] + "; \"\\{f()}\"",
                    "let v = " + row[1] + "; let _ = " + row[1] + "; \"\\{v}\"")) {
                final CompiledFunction function = function("string", body);
                for (int run = 0; run < 2; run++) {
                    assertThat(call(function)).as(row[0] + ": " + body).isEqualTo(row[2]);
                }
            }
        }
    }

    @Test
    @DisplayName("the cases name every function of the standard table once")
    void coversTheTable() {
        final List<String> covered = new ArrayList<>();
        for (final String[] row : rows(CALLS + FAILURES)) {
            covered.add(row[0]);
        }
        Collections.sort(covered);
        assertThat(covered).isEqualTo(BuiltinTable.standard().functions().stream().map(BuiltinFunction::name)
                .toList());
    }

    @Test
    @DisplayName("every signature is either implemented, or pending and refused in every position of a tree")
    void refusesPendingFunctions() {
        final Set<String> groups = new TreeSet<>();
        int pending = 0;
        for (final BuiltinSignature signature : BuiltinSignatures.standard().all()) {
            if (signature.form() == BuiltinSignature.Form.CONSTANT
                    || BuiltinTable.standard().find(signature.id()) != null) {
                continue;
            }
            pending++;
            groups.add(signature.id().substring(0, signature.id().indexOf('.')));
            if (signature.isMutating()) {
                continue;
            }
            final HirExpr unit = new HirExpr.Unit(CompileSupport.SPAN);
            final HirExpr leaves = new HirExpr.Return(unit, CompileSupport.SPAN);
            for (final HirExpr call : List.of(
                    builtin(signature, List.of(unit), CheckType.INT),
                    builtin(signature, List.of(unit), CheckType.NEVER),
                    builtin(signature, List.of(leaves), CheckType.NEVER),
                    builtin(signature, List.of(unit, leaves), CheckType.NEVER))) {
                assertThatExceptionOfType(UnsupportedFormException.class).as(signature.id())
                        .isThrownBy(() -> CompileSupport.run(call))
                        .satisfies(refusal -> assertThat(refusal.form()).isEqualTo("CallBuiltin"));
            }
        }
        assertThat(groups).isEmpty();
        assertThat(pending).isZero();
    }

    @Test
    @DisplayName("a function that never returns traps at its call as a value, an operand, an argument and a result")
    void runsFailures() {
        for (final String[] row : rows(FAILURES)) {
            for (final String body : List.of(row[1], "1 + " + row[1], row[1] + "; 1", "let v = " + row[1] + "; 1",
                    "let v: int = " + row[1] + "; v", "return " + row[1], "min(1, " + row[1] + ")", "[1, " + row[1]
                    + "][0]", "if 1 == 1 { " + row[1] + " } else { 2 }", "match 1 { 1 => " + row[1] + ", _ => 2 }",
                    "let f = || -> int { " + row[1] + " }; f()", "for _ in 0..3 { " + row[1] + " } 1",
                    "id(" + row[1] + ")", "let v = \"\\{" + row[1] + "}\"; 1", "None ?? " + row[1])) {
                final Program program = Program.of("fn id(n: int) -> int { n } fn t() -> int { " + body + " }");
                final XiniTrap trap = trap(program);
                assertThat(trap.code().id()).as(body).isEqualTo("XINI3009");
                assertThat(trap.trapMessage().toPlainString()).as(body).isEqualTo(row[2]);
                assertThat(program.at(trap.location())).as(body).isEqualTo(row[1]);
            }
        }
    }

    @Test
    @DisplayName("a function that never returns has no value, whatever it is asked for")
    void refusesValuesOfFailures() {
        final HirExpr todo = builtin("prelude.todo", List.of(), CheckType.NEVER);
        final HirExpr abs = builtin("integer.abs", List.of(new HirExpr.Literal(XiniValue.of(1), CheckType.INT,
                CompileSupport.SPAN)), CheckType.NEVER);

        assertThat(CompileSupport.run(todo)).isEqualTo("XINI3009");
        assertThatIllegalArgumentException().isThrownBy(() -> CompileSupport.run(abs));
    }

    @Test
    @DisplayName("a call whose value has another type than the function is refused")
    void refusesUnfitResults() {
        final HirExpr one = new HirExpr.Literal(XiniValue.of(1), CheckType.INT, CompileSupport.SPAN);
        for (final CheckType type : List.of(CheckType.DOUBLE, CheckType.BOOLEAN, CheckType.STRING)) {
            assertThatIllegalArgumentException().as(type.name())
                    .isThrownBy(() -> CompileSupport.run(builtin("integer.abs", List.of(one), type)));
        }
        assertThatIllegalArgumentException()
                .isThrownBy(() -> CompileSupport.run(builtin("prelude.debug", List.of(one), CheckType.INT)));
    }

    @Test
    @DisplayName("a method that gives the value of its receiver is refused where the call has another type")
    void refusesUnfitValues() {
        for (final String name : List.of("Option.unwrap", "Result.unwrap")) {
            final CheckType receiver = name.startsWith("Option") ? CheckType.optionalOf(CheckType.INT)
                    : CheckType.resultOf(CheckType.INT, CheckType.STRING);
            final HirExpr value = new HirExpr.Local(new LocalId(0, "v"), receiver, CompileSupport.SPAN);
            assertThatIllegalArgumentException().as(name)
                    .isThrownBy(() -> CompileSupport.run(builtin(name, List.of(value), CheckType.STRING)))
                    .withMessage("the function takes int, not string");
        }
    }

    @Test
    @DisplayName("a call with too few or too many arguments is refused, also where it is never reached")
    void refusesWrongCounts() {
        final HirExpr one = new HirExpr.Literal(XiniValue.of(1), CheckType.INT, CompileSupport.SPAN);
        final HirExpr leaves = new HirExpr.Return(one, CompileSupport.SPAN);
        for (final List<HirExpr> arguments : List.of(List.<HirExpr>of(), List.of(one), List.of(one, one, one))) {
            assertThatIllegalArgumentException().isThrownBy(
                    () -> CompileSupport.run(builtin("prelude.min", arguments, CheckType.INT)));
        }
        assertThatIllegalArgumentException().isThrownBy(
                () -> CompileSupport.run(builtin("prelude.min", List.of(leaves), CheckType.NEVER)));
    }

    @Test
    @DisplayName("an argument that never completes in any position ends the call after the arguments before it")
    void leavesFromEveryPosition() {
        final HirExpr one = new HirExpr.Literal(XiniValue.of(1), CheckType.INT, CompileSupport.SPAN);
        final HirExpr zero = new HirExpr.Literal(XiniValue.of(0), CheckType.INT, CompileSupport.SPAN);
        final HirExpr leaves = new HirExpr.Return(new HirExpr.Literal(XiniValue.of(7), CheckType.INT,
                CompileSupport.SPAN), CompileSupport.SPAN);
        final HirExpr traps = new HirExpr.Binary(BinaryOperator.DIVIDE, one,
                zero, CheckType.INT, CompileSupport.SPAN);

        for (final BuiltinFunction function : BuiltinTable.standard().functions()) {
            final BuiltinSignature signature = Objects.requireNonNull(
                    BuiltinSignatures.standard().find(function.name()), function.name());
            if (signature.isMutating()) {
                // the receiver of a change is a variable; UpdateBuiltinTest leaves from its other operands
                continue;
            }
            final int count = signature.parameters().size()
                    + (signature.form() == BuiltinSignature.Form.METHOD ? 1 : 0);
            for (int position = 0; position < count; position++) {
                final List<HirExpr> arguments = new ArrayList<>(Collections.nCopies(count, traps));
                arguments.set(position, leaves);
                Collections.fill(arguments.subList(0, position), one);
                assertThat(CompileSupport.run(builtin(function.name(), arguments, CheckType.NEVER)))
                        .as(function.name() + " " + position).isEqualTo("7");
                if (position > 0) {
                    arguments.set(position - 1, traps);
                    assertThat(CompileSupport.run(builtin(function.name(), arguments, CheckType.NEVER)))
                            .as(function.name() + " " + position).isEqualTo("XINI3002");
                }
            }
        }
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("a script leaves a call from any of its arguments")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            7 ~ min(return 7, 2)
            7 ~ min(2, return 7)
            7 ~ clamp(return 7, 2, 3)
            7 ~ clamp(1, return 7, 3)
            7 ~ clamp(1, 2, return 7)
            7 ~ 1 + min(2, return 7)
            7 ~ "abc".substring(return 7, 2); 1
            7 ~ "abc".substring(0, { return 7; }).len()
            7 ~ "ab".pad_end(return 7, "x"); 1
            7 ~ debug(return 7); 1
            7 ~ assert(return 7, "no"); 1
            7 ~ assert(true, return 7); 1
            7 ~ fail(return 7)
            7 ~ min(return 7, return 8)
            7 ~ let mut n = 7; min({ n = 8; 1 }, 2); n - 1
            5 ~ for i in 0..9 { max(i, if i == 5 { return i } else { 0 }); } 1
            3 ~ let mut n = 0; while true { n += 1; max(n, if n == 3 { break } else { 0 }); } n
            """)
    void leavesFromArguments(@NotNull final String expected, @NotNull final String body) {
        assertThat(Program.of("fn t() -> int { " + body + " }").run(ExecutionContext.create())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("arguments run once each, from left to right, before the function")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            ab   ~ clamp({ l += "a"; 1 }, { l += "b"; 2 }, 3);
            abc  ~ clamp({ l += "a"; 1 }, { l += "b"; 2 }, { l += "c"; 3 });
            abc  ~ ({ l += "a"; "xyz" }).substring({ l += "b"; 0 }, { l += "c"; 1 });
            ab   ~ min({ l += "a"; "x" }, { l += "b"; "y" });
            ab   ~ min({ l += "a"; 1.5 }, { l += "b"; 2.5 });
            ab   ~ assert({ l += "a"; true }, { l += "b"; "no" });
            a    ~ debug({ l += "a"; 1 });
            ab   ~ ({ l += "a"; [1] }).contains({ l += "b"; 1 });
            abc  ~ ({ l += "a"; [1] }).slice({ l += "b"; 0 }, { l += "c"; 1 });
            ab   ~ ({ l += "a"; [1] }).concat({ l += "b"; [2] });
            ab   ~ ({ l += "a"; [1].first() }).unwrap_or({ l += "b"; 2 });
            ab   ~ ({ l += "a"; [1].first() }).expect({ l += "b"; "no" });
            abc  ~ ({ l += "a"; [1] }).fold({ l += "b"; 0 }, { l += "c"; |a: int, x: int| a });
            ab   ~ ({ l += "a"; [1] }).map({ l += "b"; |x: int| x });
            ab   ~ ({ l += "a"; [1].first() }).map({ l += "b"; |x: int| x });
            ab   ~ ({ l += "a"; ["k": 1] }).filter({ l += "b"; |k: string, v: int| true });
            a    ~ ({ l += "a"; 1 }).to_string();
            """)
    void evaluatesInOrder(@NotNull final String expected, @NotNull final String statement) {
        assertThat(Program.of("fn t() -> string { let mut l = \"\"; " + statement + " l }")
                .run(ExecutionContext.create())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{3}")
    @DisplayName("a trap names the innermost call that failed, and a trap of an argument its own place")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            XINI3009 ~ clamp(1, 3, 2)      ~ 1 + clamp(1, 3, 2)
            XINI3002 ~ 1 / z               ~ min(1, 1 / z)
            XINI3001 ~ int::MIN.abs()      ~ max(1, int::MIN.abs())
            XINI3006 ~ 300.to<u8>()        ~ 300.to<u8>().to<int>()
            XINI3004 ~ "ab".substring(1, 3) ~ "ab".substring(1, 3).trim().len()
            XINI3009 ~ "a".split("")       ~ "a".split("")[0].len()
            XINI3004 ~ [1].slice(0, 2)     ~ [1].slice(0, 2).len()
            XINI3009 ~ [1].take(-1)        ~ [1].take(-1).len()
            XINI3002 ~ 1 / z               ~ [1].get(1 / z).unwrap()
            XINI3007 ~ [1].get(1).unwrap() ~ 1 + [1].get(1).unwrap()
            XINI3013 ~ "ab".repeat(99999)  ~ "ab".repeat(99999).len()
            XINI3013 ~ s.pad_end(200000, "x") ~ s.pad_end(200000, "x").len()
            """)
    void locatesTraps(@NotNull final String code, @NotNull final String location, @NotNull final String body) {
        final Program program = Program.of("fn t() -> int { let z = 0; let s = \"\"; " + body + " }");
        final XiniTrap trap = trap(program);

        assertThat(trap.code().id()).isEqualTo(code);
        assertThat(program.at(trap.location())).isEqualTo(location);
    }

    @Test
    @DisplayName("a call charges the steps of its function and the length of the text it returns")
    void chargesCalls() {
        Program.of("fn t() -> int { min(1, 2) }").requireCharges("1", 1, 0);
        Program.of("fn t() -> int { min(1, max(2, 3)) }").requireCharges("1", 2, 0);
        Program.of("fn t() -> int { \"abc\".len() }").requireCharges("3", 4, 0);
        Program.of("fn t() -> string { 12345.to_string() }").requireCharges("12345", 1, 5);
        Program.of("fn t() -> string { \"abc\".to_string() }").requireCharges("abc", 1, 3);
        Program.of("fn t() -> string { \"\".to_string() }").requireCharges("", 1, 0);
        Program.of("fn t() -> int { min(return 4, 2) }").requireCharges("4", 0, 0);
    }

    @ParameterizedTest(name = "{3}")
    @DisplayName("a method of a list, an optional value or a result charges its own steps and units in a script")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            3     ~ 1  ~ 4  ~ l.len()
            false ~ 1  ~ 4  ~ l.is_empty()
            true  ~ 2  ~ 6  ~ l.get(0).is_some()
            true  ~ 3  ~ 4  ~ l.contains(1)
            1     ~ 4  ~ 6  ~ l.index_of(1).unwrap()
            4     ~ 6  ~ 11 ~ l.concat([7]).len()
            1     ~ 3  ~ 6  ~ l.slice(1, 2).len()
            2     ~ 4  ~ 7  ~ l.take(2).len()
            1     ~ 3  ~ 6  ~ l.skip(2).len()
            3     ~ 5  ~ 8  ~ l.reverse().len()
            3     ~ 5  ~ 17 ~ l.enumerate().len()
            3     ~ 5  ~ 17 ~ l.zip(l).len()
            6     ~ 4  ~ 4  ~ l.sum()
            6     ~ 4  ~ 4  ~ l.product()
            1     ~ 5  ~ 6  ~ l.min().unwrap()
            3     ~ 5  ~ 6  ~ l.max().unwrap()
            3     ~ 8  ~ 8  ~ l.sorted().len()
            3     ~ 2  ~ 6  ~ l.first().unwrap_or(9)
            true  ~ 3  ~ 8  ~ l.first().ok_or(1).is_ok()
            2     ~ 2  ~ 6  ~ l.last().expect("no")
            """)
    void chargesCollections(@NotNull final String expected, final long steps, final long units,
                            @NotNull final String expression) {
        final String type = expected.equals("true") || expected.equals("false") ? "boolean" : "int";
        Program.of("fn t() -> " + type + " { let l = [3, 1, 2]; " + expression + " }")
                .requireCharges(expected, steps, units);
    }

    @ParameterizedTest(name = "{3}")
    @DisplayName("a method of a map, and a method that changes a list or a map, charges its own steps and units")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            2     ~ 4  ~ 9  ~ m.len()
            false ~ 4  ~ 9  ~ m.is_empty()
            true  ~ 7  ~ 11 ~ m.get("bc").is_some()
            true  ~ 6  ~ 9  ~ m.contains_key("bc")
            2     ~ 7  ~ 12 ~ m.keys().len()
            2     ~ 7  ~ 12 ~ m.values().len()
            2     ~ 7  ~ 18 ~ m.entries().len()
            3     ~ 13 ~ 19 ~ m.merge(["d": 4]).len()
            4     ~ 5  ~ 13 ~ l.push(4); l.len()
            4     ~ 8  ~ 16 ~ l.insert(0, 9); l.len()
            2     ~ 7  ~ 15 ~ l.remove(0); l.len()
            3     ~ 6  ~ 12 ~ m.insert("e", 5); m.len()
            1     ~ 9  ~ 12 ~ m.remove("bc"); m.len()
            2     ~ 7  ~ 9  ~ m.remove("zz"); m.len()
            """)
    void chargesMapsAndChanges(@NotNull final String expected, final long steps, final long units,
                               @NotNull final String statements) {
        final String type = expected.equals("true") || expected.equals("false") ? "boolean" : "int";
        Program.of("fn t() -> " + type + " { let mut l = [3, 1, 2]; let mut m = [\"a\": 1, \"bc\": 2]; "
                + statements + " }").requireCharges(expected, steps, units);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("to_string gives the text that a string with the value inside shows")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            1 == 1               ~ true
            255.to<u8>()         ~ 255
            u64::MAX             ~ 18446744073709551615
            -0.0                 ~ -0.0
            0.1                  ~ 0.1
            0.1.rounding_to<float>() ~ 0.1
            "a".chars()[0]       ~ a
            "a b"                ~ a b
            90s                  ~ 90s
            1048576B             ~ 1MiB
            da                   ~ 2026-03-02
            ti                   ~ 13:14:15.000000016
            dt                   ~ 2026-03-02T13:14:15.000000016
            od                   ~ 2025-12-31T23:14:15.000000016-05:30
            pe                   ~ P1Y14M3D
            """)
    void convertsToText(@NotNull final String expression, @NotNull final String expected) {
        assertThat(call(function("string", "let v = " + expression + "; v.to_string()"))).isEqualTo(expected);
        assertThat(call(function("string", "let v = " + expression + "; \"\\{v}\""))).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("parse reads a quantity type from its literal and names why a text is none")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            "1minute30sec".parse<Ticks>() ~ Ok 90sec
            "90sec".parse<Ticks>()        ~ Ok 90sec
            "1800".parse<Ticks>()         ~ Err '1800' has no unit of Ticks
            "-1minute".parse<Ticks>()     ~ Ok -1minute
            "-5px".parse<Px>()            ~ Err '-5px' does not fit Px
            "5hp".parse<Ticks>()          ~ Err '5hp' is not a Ticks
            "1minute30sec".parse<GT>()    ~ Ok 90sec
            "1800".parse<GT>()            ~ Err '1800' has no unit of Ticks
            """)
    void parsesQuantities(@NotNull final String parse, @NotNull final String expected) {
        final Program program = Program.withUnits(UNITS, "use app.base::Ticks as GT; fn t() -> string { match "
                + parse + " { Ok(v) => \"Ok \\{v}\", Err(e) => \"Err \" + e } }", Map.of("base.xini", BASE_UNITS));

        final CallOutcome outcome = ClosureBackend.create(program).compileFunction(program.item("t"))
                .call(ExecutionContext.create(), CompileSupport.ENVIRONMENT, List.of());

        assertThat(outcome).isInstanceOf(CallOutcome.Value.class);
        assertThat(CompileSupport.show(((CallOutcome.Value) outcome).value())).isEqualTo(expected);
    }

    @Test
    @DisplayName("the error of parse quotes the text, and a secret value loses it")
    void hidesParsedSecrets() {
        final Program program = Program.withUnits(UNITS, "fn t() -> Ticks { let v = \"hunter2\";"
                + " match v.parse<Ticks>() { Ok(n) => n, Err(e) => fail(e) } }", Map.of("base.xini", BASE_UNITS));

        final XiniTrap open = assertThatExceptionOfType(XiniTrap.class).isThrownBy(() -> ClosureBackend
                .create(program).compileBody(program.body("t"), "wait", false, false)
                .evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT)).actual();
        final XiniTrap hidden = assertThatExceptionOfType(XiniTrap.class).isThrownBy(() -> ClosureBackend
                .create(program).compileBody(program.body("t"), "wait", true, false)
                .evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT)).actual();

        assertThat(open.trapMessage().toPlainString()).contains("'hunter2' is not a Ticks");
        assertThat(hidden.code()).isEqualTo(open.code());
        assertThat(hidden.trapMessage().toPlainString()).doesNotContain("hunter2")
                .isEqualTo(open.code().summary());
    }

    /**
     * Splits the lines of a table.
     *
     * @param table lines with cells between {@code ~}
     * @return cells of each line
     */
    @NotNull
    private static List<String[]> rows(@NotNull final String table) {
        return table.lines().map(line -> {
            final String[] cells = line.split(" ~ ", -1);
            assertThat(cells).as(line).hasSize(3);
            return cells;
        }).collect(Collectors.toList());
    }

    /**
     * Compiles a function with the {@link #PARAMETERS} in a file of the newest version.
     *
     * @param type result type as written in source
     * @param body text between the braces
     * @return the function
     */
    @NotNull
    private static CompiledFunction function(@NotNull final String type, @NotNull final String body) {
        final Program program = Program.newer("fn t(" + PARAMETERS + ") -> " + type + " { " + body + " }");
        return ClosureBackend.create(program).compileFunction(program.item("t"));
    }

    /**
     * Calls a function with the {@link #VALUES}.
     *
     * @param function function
     * @return text of the value it returns
     */
    @NotNull
    private static String call(@NotNull final CompiledFunction function) {
        final CallOutcome outcome = function.call(ExecutionContext.create(), CompileSupport.ENVIRONMENT, VALUES);
        assertThat(outcome).isInstanceOf(CallOutcome.Value.class);
        return CompileSupport.show(((CallOutcome.Value) outcome).value());
    }

    /**
     * Runs the function {@code t}, which must trap, twice.
     *
     * @param program program
     * @return the trap of the second run
     */
    @NotNull
    private static XiniTrap trap(@NotNull final Program program) {
        final CompiledScript script = program.compile();
        assertThatExceptionOfType(XiniTrap.class).isThrownBy(
                () -> script.evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT));
        return assertThatExceptionOfType(XiniTrap.class).isThrownBy(
                () -> script.evaluate(ExecutionContext.create(), CompileSupport.ENVIRONMENT)).actual();
    }

    /**
     * Creates a call by hand.
     *
     * @param name id of the function
     * @param arguments arguments
     * @param type type of the call
     * @return the node
     */
    @NotNull
    private static HirExpr builtin(@NotNull final String name, @NotNull final List<HirExpr> arguments,
                                   @NotNull final CheckType type) {
        return builtin(Objects.requireNonNull(BuiltinSignatures.standard().find(name), name), arguments,
                type);
    }

    /**
     * Creates a call by hand.
     *
     * @param signature function
     * @param arguments arguments
     * @param type type of the call
     * @return the node
     */
    @NotNull
    private static HirExpr builtin(@NotNull final BuiltinSignature signature, @NotNull final List<HirExpr> arguments,
                                   @NotNull final CheckType type) {
        return new HirExpr.CallBuiltin(signature, arguments, null, type, CompileSupport.SPAN);
    }
}
