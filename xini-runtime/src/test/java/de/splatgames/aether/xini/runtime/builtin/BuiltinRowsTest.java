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

import de.splatgames.aether.nodes.runtime.AllocationLimitExceeded;
import de.splatgames.aether.nodes.runtime.EvaluationCancelled;
import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.nodes.runtime.ExecutionLimits;
import de.splatgames.aether.nodes.runtime.StepLimitExceeded;
import de.splatgames.aether.nodes.source.SourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import de.splatgames.aether.xini.runtime.value.SectionLookup;
import de.splatgames.aether.xini.runtime.value.SectionRef;
import de.splatgames.aether.xini.runtime.value.XiniList;
import de.splatgames.aether.xini.runtime.value.XiniMap;
import de.splatgames.aether.xini.runtime.value.XiniVariant;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.temporal.TemporalAccessor;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TimeZone;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies every row of the standard table against literal results, steps and allocation units.
 *
 * <p>A line of {@link #CASES} reads {@code name<type argument> ~ arguments ~ result ~ steps ~ units}. An argument is a
 * type and a value, several are separated by {@code ;}. Characters are written as code points, durations in
 * nanoseconds. A result that is an integer is the carrier, so the largest {@code u64} is {@code -1}. A trap is its code
 * and its message. The elements of a list stand between {@code |}. A string may hold the escapes of Java. An argument
 * {@code fn.name} is a function of {@link #HOSTS}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class BuiltinRowsTest {

    /**
     * Cases of all rows.
     */
    private static final String CASES = """
            prelude.min ~ int 3 ; int -5 ~ -5 ~ 1 ~ 0
            prelude.min ~ u64 18446744073709551615 ; u64 1 ~ 1 ~ 1 ~ 0
            prelude.min ~ double 0.0 ; double -0.0 ~ -0.0 ~ 1 ~ 0
            prelude.min ~ double NaN ; double 1.0 ~ NaN ~ 1 ~ 0
            prelude.min ~ float 1.5 ; float 2.5 ~ 1.5 ~ 1 ~ 0
            prelude.min ~ char U+0062 ; char U+0061 ~ 97 ~ 1 ~ 0
            prelude.min ~ duration -7 ; duration 2 ~ -7 ~ 1 ~ 0
            prelude.min ~ size 7 ; size 2 ~ 2 ~ 1 ~ 0
            prelude.min ~ voltage -7 ; voltage 2 ~ -7 ~ 1 ~ 0
            prelude.min ~ string a ; string b ~ a ~ 2 ~ 0
            prelude.min ~ string abd ; string abc ~ abc ~ 4 ~ 0
            prelude.min ~ string ab ; string ab ~ ab ~ 4 ~ 0
            prelude.min ~ bigint 99999999999999999999 ; bigint -1 ~ -1 ~ 1 ~ 0
            prelude.min ~ decimal 1.0 ; decimal 1.00 ~ 1.0 ~ 1 ~ 0
            prelude.min ~ decimal 1.00 ; decimal 1.0 ~ 1.00 ~ 1 ~ 0
            prelude.min ~ date 2026-03-02 ; date 2026-02-03 ~ 2026-02-03 ~ 1 ~ 0
            prelude.min ~ time 10:30 ; time 10:29:59 ~ 10:29:59 ~ 1 ~ 0
            prelude.min ~ datetime 2026-01-01T00:00 ; datetime 2025-12-31T23:59 ~ 2025-12-31T23:59 ~ 1 ~ 0
            prelude.min ~ offsetdatetime 2026-01-01T01:00+02:00 ; offsetdatetime 2026-01-01T00:00Z \
            ~ 2026-01-01T01:00+02:00 ~ 1 ~ 0
            prelude.max ~ int 3 ; int -5 ~ 3 ~ 1 ~ 0
            prelude.max ~ u64 18446744073709551615 ; u64 1 ~ -1 ~ 1 ~ 0
            prelude.max ~ double -0.0 ; double 0.0 ~ 0.0 ~ 1 ~ 0
            prelude.max ~ double 1.0 ; double NaN ~ NaN ~ 1 ~ 0
            prelude.max ~ char U+0062 ; char U+0061 ~ 98 ~ 1 ~ 0
            prelude.max ~ string a ; string b ~ b ~ 2 ~ 0
            prelude.max ~ string ; string a ~ a ~ 2 ~ 0
            prelude.max ~ decimal 1.0 ; decimal 1.00 ~ 1.0 ~ 1 ~ 0
            prelude.max ~ date 2026-03-02 ; date 2026-02-03 ~ 2026-03-02 ~ 1 ~ 0
            prelude.clamp ~ int 5 ; int 0 ; int 3 ~ 3 ~ 1 ~ 0
            prelude.clamp ~ int -5 ; int 0 ; int 3 ~ 0 ~ 1 ~ 0
            prelude.clamp ~ int 2 ; int 0 ; int 3 ~ 2 ~ 1 ~ 0
            prelude.clamp ~ int 2 ; int 2 ; int 2 ~ 2 ~ 1 ~ 0
            prelude.clamp ~ u64 5 ; u64 1 ; u64 18446744073709551615 ~ 5 ~ 1 ~ 0
            prelude.clamp ~ int 2 ; int 4 ; int 3 ~ XINI3009: the lower bound is greater than the upper bound ~ 1 ~ 0
            prelude.clamp ~ double 2.5 ; double 0.0 ; double 1.0 ~ 1.0 ~ 1 ~ 0
            prelude.clamp ~ double NaN ; double 0.0 ; double 1.0 ~ NaN ~ 1 ~ 0
            prelude.clamp ~ double 0.5 ; double NaN ; double 1.0 ~ NaN ~ 1 ~ 0
            prelude.clamp ~ double 0.5 ; double 0.0 ; double NaN ~ NaN ~ 1 ~ 0
            prelude.clamp ~ double 2.0 ; double 1.0 ; double 0.0 \
            ~ XINI3009: the lower bound is greater than the upper bound ~ 1 ~ 0
            prelude.clamp ~ string c ; string b ; string d ~ c ~ 4 ~ 0
            prelude.clamp ~ string a ; string b ; string d ~ b ~ 3 ~ 0
            prelude.clamp ~ string e ; string b ; string d ~ d ~ 4 ~ 0
            prelude.clamp ~ string c ; string d ; string b \
            ~ XINI3009: the lower bound is greater than the upper bound ~ 2 ~ 0
            prelude.clamp ~ date 2026-03-02 ; date 2026-01-01 ; date 2026-02-01 ~ 2026-02-01 ~ 1 ~ 0
            prelude.fail ~ string no port is free ~ XINI3009: no port is free ~ 1 ~ 0
            prelude.todo ~ ~ XINI3009: not yet implemented ~ 1 ~ 0
            prelude.unreachable ~ ~ XINI3009: unreachable code was reached ~ 1 ~ 0
            prelude.assert ~ boolean true ; string never shown ~ () ~ 1 ~ 0
            prelude.assert ~ boolean false ; string the port is taken ~ XINI3009: the port is taken ~ 1 ~ 0
            prelude.debug ~ int 3 ~ () ~ 1 ~ 0
            prelude.debug ~ double 3.5 ~ () ~ 1 ~ 0
            prelude.debug ~ float 3.5 ~ () ~ 1 ~ 0
            prelude.debug ~ boolean true ~ () ~ 1 ~ 0
            prelude.debug ~ char U+0061 ~ () ~ 1 ~ 0
            prelude.debug ~ duration 5 ~ () ~ 1 ~ 0
            prelude.debug ~ size 5 ~ () ~ 1 ~ 0
            prelude.debug ~ voltage 5 ~ () ~ 1 ~ 0
            prelude.debug ~ string a ~ () ~ 1 ~ 0
            prelude.debug ~ bigint 5 ~ () ~ 1 ~ 0
            prelude.debug ~ unit ~ () ~ 1 ~ 0
            prelude.debug ~ list ~ () ~ 1 ~ 0
            integer.abs ~ i8 -5 ~ 5 ~ 1 ~ 0
            integer.abs ~ u64 18446744073709551615 ~ -1 ~ 1 ~ 0
            integer.abs ~ i8 -128 ~ XINI3001: `i8` overflow in `abs` ~ 1 ~ 0
            integer.abs ~ int -2147483648 ~ XINI3001: `int` overflow in `abs` ~ 1 ~ 0
            integer.signum ~ int -9 ~ -1 ~ 1 ~ 0
            integer.signum ~ u64 18446744073709551615 ~ 1 ~ 1 ~ 0
            integer.signum ~ u8 0 ~ 0 ~ 1 ~ 0
            integer.swap_bytes ~ u16 1 ~ 256 ~ 1 ~ 0
            integer.swap_bytes ~ i16 128 ~ -32768 ~ 1 ~ 0
            integer.swap_bytes ~ i8 -2 ~ -2 ~ 1 ~ 0
            integer.pow ~ int 2 ; u32 10 ~ 1024 ~ 5 ~ 0
            integer.pow ~ int 0 ; u32 0 ~ 1 ~ 1 ~ 0
            integer.pow ~ int -2 ; u32 31 ~ -2147483648 ~ 6 ~ 0
            integer.pow ~ int 2 ; u32 31 ~ XINI3001: `int` overflow in `pow` ~ 6 ~ 0
            integer.pow ~ i8 -1 ; u32 4294967295 ~ -1 ~ 33 ~ 0
            integer.div_floor ~ int -7 ; int 2 ~ -4 ~ 1 ~ 0
            integer.div_floor ~ u64 18446744073709551615 ; u64 2 ~ 9223372036854775807 ~ 1 ~ 0
            integer.div_floor ~ int 7 ; int 0 ~ XINI3002: division by zero ~ 1 ~ 0
            integer.div_floor ~ i8 -128 ; i8 -1 ~ XINI3001: `i8` overflow in `div_floor` ~ 1 ~ 0
            integer.rem_floor ~ int -7 ; int 2 ~ 1 ~ 1 ~ 0
            integer.rem_floor ~ int 7 ; int -2 ~ -1 ~ 1 ~ 0
            integer.rem_floor ~ i8 -128 ; i8 -1 ~ 0 ~ 1 ~ 0
            integer.rem_floor ~ u8 7 ; u8 0 ~ XINI3002: division by zero ~ 1 ~ 0
            integer.checked_add ~ i8 100 ; i8 27 ~ Some(127) ~ 1 ~ 2
            integer.checked_add ~ i8 100 ; i8 28 ~ None ~ 1 ~ 0
            integer.checked_sub ~ u8 3 ; u8 3 ~ Some(0) ~ 1 ~ 2
            integer.checked_sub ~ u8 3 ; u8 4 ~ None ~ 1 ~ 0
            integer.checked_mul ~ u64 4294967296 ; u64 4294967295 ~ Some(-4294967296) ~ 1 ~ 2
            integer.checked_mul ~ u64 4294967296 ; u64 4294967296 ~ None ~ 1 ~ 0
            integer.checked_div ~ int -7 ; int 2 ~ Some(-3) ~ 1 ~ 2
            integer.checked_div ~ int 7 ; int 0 ~ None ~ 1 ~ 0
            integer.checked_div ~ i8 -128 ; i8 -1 ~ None ~ 1 ~ 0
            integer.checked_rem ~ int -7 ; int 2 ~ Some(-1) ~ 1 ~ 2
            integer.checked_rem ~ int 7 ; int 0 ~ None ~ 1 ~ 0
            integer.checked_rem ~ i8 -128 ; i8 -1 ~ Some(0) ~ 1 ~ 2
            integer.checked_neg ~ i8 127 ~ Some(-127) ~ 1 ~ 2
            integer.checked_neg ~ i8 -128 ~ None ~ 1 ~ 0
            integer.checked_neg ~ u8 0 ~ Some(0) ~ 1 ~ 2
            integer.checked_neg ~ u8 1 ~ None ~ 1 ~ 0
            integer.checked_shl ~ u8 129 ; u32 1 ~ Some(2) ~ 1 ~ 2
            integer.checked_shl ~ u8 1 ; u32 8 ~ None ~ 1 ~ 0
            integer.checked_shr ~ i8 -128 ; u32 7 ~ Some(-1) ~ 1 ~ 2
            integer.checked_shr ~ u8 128 ; u32 7 ~ Some(1) ~ 1 ~ 2
            integer.checked_shr ~ u8 128 ; u32 4294967295 ~ None ~ 1 ~ 0
            integer.checked_pow ~ int 2 ; u32 30 ~ Some(1073741824) ~ 6 ~ 2
            integer.checked_pow ~ int 2 ; u32 31 ~ None ~ 6 ~ 0
            integer.count_ones ~ i8 -1 ~ 8 ~ 1 ~ 0
            integer.count_zeros ~ u16 1 ~ 15 ~ 1 ~ 0
            integer.leading_zeros ~ i8 1 ~ 7 ~ 1 ~ 0
            integer.leading_zeros ~ i8 -1 ~ 0 ~ 1 ~ 0
            integer.leading_zeros ~ u64 0 ~ 64 ~ 1 ~ 0
            integer.trailing_zeros ~ i8 0 ~ 8 ~ 1 ~ 0
            integer.trailing_zeros ~ i8 -128 ~ 7 ~ 1 ~ 0
            integer.rotate_left ~ u8 129 ; u32 1 ~ 3 ~ 1 ~ 0
            integer.rotate_left ~ i8 -127 ; u32 9 ~ 3 ~ 1 ~ 0
            integer.rotate_left ~ i8 64 ; u32 4294967289 ~ -128 ~ 1 ~ 0
            integer.rotate_right ~ u8 1 ; u32 1 ~ 128 ~ 1 ~ 0
            integer.rotate_right ~ i8 1 ; u32 8 ~ 1 ~ 1 ~ 0
            integer.to_string_radix ~ int -255 ; int 16 ~ -ff ~ 1 ~ 3
            integer.to_string_radix ~ u64 18446744073709551615 ; int 36 ~ 3w5e11264sgsf ~ 1 ~ 13
            integer.to_string_radix ~ i64 -9223372036854775808 ; int 2 \
            ~ -1000000000000000000000000000000000000000000000000000000000000000 ~ 1 ~ 65
            integer.to_string_radix ~ int 5 ; int 1 ~ XINI3009: the radix 1 is not in 2 ..= 36 ~ 1 ~ 0
            integer.to_string_radix ~ int 5 ; int 37 ~ XINI3009: the radix 37 is not in 2 ..= 36 ~ 1 ~ 0
            integer.wrapping_to<u8> ~ int -1 ~ 255 ~ 1 ~ 0
            integer.wrapping_to<i8> ~ int 200 ~ -56 ~ 1 ~ 0
            float.abs ~ double -1.5 ~ 1.5 ~ 1 ~ 0
            float.abs ~ double -0.0 ~ 0.0 ~ 1 ~ 0
            float.signum ~ double -2.5 ~ -1.0 ~ 1 ~ 0
            float.floor ~ double -1.5 ~ -2.0 ~ 1 ~ 0
            float.ceil ~ double -1.5 ~ -1.0 ~ 1 ~ 0
            float.round ~ double 2.5 ~ 3.0 ~ 1 ~ 0
            float.round ~ double -2.5 ~ -3.0 ~ 1 ~ 0
            float.round ~ double 0.49999999999999994 ~ 0.0 ~ 1 ~ 0
            float.round_even ~ double 2.5 ~ 2.0 ~ 1 ~ 0
            float.trunc ~ double -1.7 ~ -1.0 ~ 1 ~ 0
            float.sqrt ~ double 2.0 ~ 1.4142135623730951 ~ 1 ~ 0
            float.sqrt ~ float 2.0 ~ 1.4142135381698608 ~ 1 ~ 0
            float.exp ~ double 0.0 ~ 1.0 ~ 1 ~ 0
            float.ln ~ double 10.0 ~ 2.302585092994046 ~ 1 ~ 0
            float.ln ~ float 2.0 ~ 0.6931471824645996 ~ 1 ~ 0
            float.log2 ~ double 8.0 ~ 3.0 ~ 1 ~ 0
            float.log10 ~ double 1000.0 ~ 3.0 ~ 1 ~ 0
            float.sin ~ double 1.0 ~ 0.8414709848078965 ~ 1 ~ 0
            float.cos ~ double 1.0 ~ 0.5403023058681398 ~ 1 ~ 0
            float.tan ~ double 1.0 ~ 1.5574077246549023 ~ 1 ~ 0
            float.asin ~ double 1.0 ~ 1.5707963267948966 ~ 1 ~ 0
            float.acos ~ double -1.0 ~ 3.141592653589793 ~ 1 ~ 0
            float.atan ~ double 1.0 ~ 0.7853981633974483 ~ 1 ~ 0
            float.pow ~ double 2.0 ; double 0.5 ~ 1.4142135623730951 ~ 1 ~ 0
            float.pow ~ float 2.0 ; float 0.5 ~ 1.4142135381698608 ~ 1 ~ 0
            float.atan2 ~ double 1.0 ; double -1.0 ~ 2.356194490192345 ~ 1 ~ 0
            float.is_nan ~ double NaN ~ true ~ 1 ~ 0
            float.is_nan ~ double 1.0 ~ false ~ 1 ~ 0
            float.is_finite ~ double -Infinity ~ false ~ 1 ~ 0
            float.is_finite ~ double NaN ~ false ~ 1 ~ 0
            float.is_infinite ~ double -Infinity ~ true ~ 1 ~ 0
            float.is_infinite ~ double NaN ~ false ~ 1 ~ 0
            numeric.to<i8> ~ int 127 ~ 127 ~ 1 ~ 0
            numeric.to<i8> ~ int 128 ~ XINI3006: `128` cannot be converted to `i8` ~ 1 ~ 0
            numeric.to<int> ~ double 2.5 ~ XINI3006: `2.5` cannot be converted to `int` ~ 1 ~ 0
            numeric.to<char> ~ u32 97 ~ 97 ~ 1 ~ 0
            numeric.to<char> ~ u32 55296 ~ XINI3006: `55296` cannot be converted to `char` ~ 1 ~ 0
            numeric.to<double> ~ int 3 ~ 3.0 ~ 1 ~ 0
            numeric.to<float> ~ double 0.5 ~ 0.5 ~ 1 ~ 0
            numeric.try_to<i8> ~ int 127 ~ Some(127) ~ 1 ~ 2
            numeric.try_to<i8> ~ int 128 ~ None ~ 1 ~ 0
            numeric.try_to<int> ~ double 2.5 ~ None ~ 1 ~ 0
            numeric.try_to<int> ~ double 2.0 ~ Some(2) ~ 1 ~ 2
            numeric.try_to<float> ~ int 16777217 ~ None ~ 1 ~ 0
            numeric.try_to<float> ~ double 0.1 ~ None ~ 1 ~ 0
            numeric.try_to<char> ~ u32 1114111 ~ Some(1114111) ~ 1 ~ 2
            numeric.try_to<char> ~ u32 1114112 ~ None ~ 1 ~ 0
            numeric.saturating_to<u8> ~ int -1 ~ 0 ~ 1 ~ 0
            numeric.saturating_to<int> ~ double 1.0E10 ~ 2147483647 ~ 1 ~ 0
            numeric.rounding_to<float> ~ int 16777217 ~ 1.6777216E7 ~ 1 ~ 0
            numeric.rounding_to<float> ~ double 0.1 ~ 0.10000000149011612 ~ 1 ~ 0
            char.is_alphabetic ~ char U+00E4 ~ true ~ 1 ~ 0
            char.is_alphabetic ~ char U+0031 ~ false ~ 1 ~ 0
            char.is_digit ~ char U+0663 ~ true ~ 1 ~ 0
            char.is_digit ~ char U+0061 ~ false ~ 1 ~ 0
            char.is_alphanumeric ~ char U+0031 ~ true ~ 1 ~ 0
            char.is_alphanumeric ~ char U+0061 ~ true ~ 1 ~ 0
            char.is_alphanumeric ~ char U+005F ~ false ~ 1 ~ 0
            char.is_whitespace ~ char U+0009 ~ true ~ 1 ~ 0
            char.is_whitespace ~ char U+000D ~ true ~ 1 ~ 0
            char.is_whitespace ~ char U+0085 ~ true ~ 1 ~ 0
            char.is_whitespace ~ char U+00A0 ~ true ~ 1 ~ 0
            char.is_whitespace ~ char U+3000 ~ true ~ 1 ~ 0
            char.is_whitespace ~ char U+001C ~ false ~ 1 ~ 0
            char.is_whitespace ~ char U+200B ~ false ~ 1 ~ 0
            char.is_ascii ~ char U+007F ~ true ~ 1 ~ 0
            char.is_ascii ~ char U+0080 ~ false ~ 1 ~ 0
            char.to_upper ~ char U+0069 ~ 73 ~ 1 ~ 0
            char.to_upper ~ char U+00DF ~ 223 ~ 1 ~ 0
            char.to_lower ~ char U+0049 ~ 105 ~ 1 ~ 0
            char.to_lower ~ char U+10400 ~ 66600 ~ 1 ~ 0
            char.to<u32> ~ char U+1F600 ~ 128512 ~ 1 ~ 0
            char.try_to<u32> ~ char U+1F600 ~ Some(128512) ~ 1 ~ 2
            duration.as_nanos ~ duration -5 ~ -5 ~ 1 ~ 0
            duration.as_millis ~ duration -1999999 ~ -1 ~ 1 ~ 0
            duration.as_seconds ~ duration 1999999999 ~ 1 ~ 1 ~ 0
            size.as_bytes ~ size 1024 ~ 1024 ~ 1 ~ 0
            date.year ~ date 2026-03-02 ~ 2026 ~ 1 ~ 0
            date.month ~ date 2026-03-02 ~ 3 ~ 1 ~ 0
            date.day ~ date 2026-03-02 ~ 2 ~ 1 ~ 0
            time.hour ~ time 13:14:15.000000016 ~ 13 ~ 1 ~ 0
            time.minute ~ time 13:14:15.000000016 ~ 14 ~ 1 ~ 0
            time.second ~ time 13:14:15.000000016 ~ 15 ~ 1 ~ 0
            time.nanosecond ~ time 13:14:15.000000016 ~ 16 ~ 1 ~ 0
            datetime.year ~ datetime 2026-03-02T13:14:15.000000016 ~ 2026 ~ 1 ~ 0
            datetime.month ~ datetime 2026-03-02T13:14:15.000000016 ~ 3 ~ 1 ~ 0
            datetime.day ~ datetime 2026-03-02T13:14:15.000000016 ~ 2 ~ 1 ~ 0
            datetime.hour ~ datetime 2026-03-02T13:14:15.000000016 ~ 13 ~ 1 ~ 0
            datetime.minute ~ datetime 2026-03-02T13:14:15.000000016 ~ 14 ~ 1 ~ 0
            datetime.second ~ datetime 2026-03-02T13:14:15.000000016 ~ 15 ~ 1 ~ 0
            datetime.nanosecond ~ datetime 2026-03-02T13:14:15.000000016 ~ 16 ~ 1 ~ 0
            offsetdatetime.year ~ offsetdatetime 2025-12-31T23:14:15.000000016-05:30 ~ 2025 ~ 1 ~ 0
            offsetdatetime.month ~ offsetdatetime 2025-12-31T23:14:15.000000016-05:30 ~ 12 ~ 1 ~ 0
            offsetdatetime.day ~ offsetdatetime 2025-12-31T23:14:15.000000016-05:30 ~ 31 ~ 1 ~ 0
            offsetdatetime.hour ~ offsetdatetime 2025-12-31T23:14:15.000000016-05:30 ~ 23 ~ 1 ~ 0
            offsetdatetime.minute ~ offsetdatetime 2025-12-31T23:14:15.000000016-05:30 ~ 14 ~ 1 ~ 0
            offsetdatetime.second ~ offsetdatetime 2025-12-31T23:14:15.000000016-05:30 ~ 15 ~ 1 ~ 0
            offsetdatetime.nanosecond ~ offsetdatetime 2025-12-31T23:14:15.000000016-05:30 ~ 16 ~ 1 ~ 0
            offsetdatetime.offset_seconds ~ offsetdatetime 2025-12-31T23:14:15.000000016-05:30 ~ -19800 ~ 1 ~ 0
            period.years ~ period P1Y14M3D ~ 1 ~ 1 ~ 0
            period.years ~ period P-1Y-14M-3D ~ -1 ~ 1 ~ 0
            period.months ~ period P1Y14M3D ~ 14 ~ 1 ~ 0
            period.days ~ period P-1Y-14M-3D ~ -3 ~ 1 ~ 0
            string.len ~ string ~ 0 ~ 1 ~ 0
            string.len ~ string abc ~ 3 ~ 4 ~ 0
            string.len ~ string é😀 ~ 3 ~ 5 ~ 0
            string.is_empty ~ string ~ true ~ 1 ~ 0
            string.is_empty ~ string abc ~ false ~ 1 ~ 0
            string.chars ~ string ~ [] ~ 1 ~ 1
            string.chars ~ string a😀 ~ [97|128512] ~ 4 ~ 3
            string.char_at ~ string a😀b ; int 1 ~ Some(128512) ~ 5 ~ 2
            string.char_at ~ string a😀b ; int 2 ~ Some(98) ~ 5 ~ 2
            string.char_at ~ string a😀b ; int 3 ~ None ~ 5 ~ 0
            string.char_at ~ string abc ; int -1 ~ None ~ 4 ~ 0
            string.char_at ~ string abc ; int -2147483648 ~ None ~ 4 ~ 0
            string.char_at ~ string ; int 0 ~ None ~ 1 ~ 0
            string.substring ~ string a😀b ; int 1 ; int 2 ~ 😀 ~ 5 ~ 2
            string.substring ~ string abc ; int 0 ; int 3 ~ abc ~ 4 ~ 3
            string.substring ~ string abc ; int 3 ; int 3 ~ ~ 4 ~ 0
            string.substring ~ string abc ; int 1 ; int 4 ~ XINI3004: index 4 out of range for length 3 ~ 4 ~ 0
            string.substring ~ string abc ; int 1 ; int -1 ~ XINI3004: index -1 out of range for length 3 ~ 4 ~ 0
            string.substring ~ string abc ; int 2 ; int 1 ~ XINI3004: index 2 out of range for length 1 ~ 4 ~ 0
            string.substring ~ string abc ; int -1 ; int 2 ~ XINI3004: index -1 out of range for length 2 ~ 4 ~ 0
            string.substring ~ string abc ; int 9 ; int 8 ~ XINI3004: index 8 out of range for length 3 ~ 4 ~ 0
            string.contains ~ string abcab ; string cab ~ true ~ 9 ~ 0
            string.contains ~ string abcab ; string ba ~ false ~ 8 ~ 0
            string.contains ~ string abc ; string ~ true ~ 4 ~ 0
            string.contains ~ string ; string a ~ false ~ 2 ~ 0
            string.starts_with ~ string abcab ; string ab ~ true ~ 3 ~ 0
            string.starts_with ~ string abcab ; string bc ~ false ~ 3 ~ 0
            string.starts_with ~ string a ; string ab ~ false ~ 3 ~ 0
            string.starts_with ~ string abc ; string ~ true ~ 1 ~ 0
            string.ends_with ~ string abcab ; string cab ~ true ~ 4 ~ 0
            string.ends_with ~ string abcab ; string ca ~ false ~ 3 ~ 0
            string.ends_with ~ string b ; string ab ~ false ~ 3 ~ 0
            string.ends_with ~ string ; string ~ true ~ 1 ~ 0
            string.find ~ string 😀abab ; string ab ~ Some(1) ~ 9 ~ 2
            string.find ~ string ab😀 ; string 😀 ~ Some(2) ~ 7 ~ 2
            string.find ~ string abc ; string ~ Some(0) ~ 4 ~ 2
            string.find ~ string ; string ~ Some(0) ~ 1 ~ 2
            string.find ~ string abc ; string ac ~ None ~ 6 ~ 0
            string.find ~ string é ; string é ~ None ~ 4 ~ 0
            string.matches_glob ~ string main.xini ; string *.xini ~ true ~ 70 ~ 0
            string.matches_glob ~ string main.xini ; string main ~ false ~ 50 ~ 0
            string.matches_glob ~ string 😀 ; string ? ~ true ~ 6 ~ 0
            string.matches_glob ~ string a* ; string a[*] ~ true ~ 15 ~ 0
            string.matches_glob ~ string ; string ~ true ~ 1 ~ 0
            string.matches_glob ~ string ab ; string a[ ~ XINI3009: the pattern is not valid at position 1 ~ 9 ~ 0
            string.matches_glob ~ string ab ; string [] ~ XINI3009: the pattern is not valid at position 1 ~ 9 ~ 0
            string.matches_glob ~ string ; string [z-a] ~ XINI3009: the pattern is not valid at position 1 ~ 6 ~ 0
            string.matches_glob ~ string ab ; string [!a] ~ XINI3009: the pattern is not valid at position 1 ~ 15 ~ 0
            string.matches_glob ~ string ab ; string [^a] ~ XINI3009: the pattern is not valid at position 1 ~ 15 ~ 0
            string.replace ~ string aXbX ; string X ; string -- ~ a--b-- ~ 6 ~ 6
            string.replace ~ string aaa ; string aa ; string b ~ ba ~ 6 ~ 2
            string.replace ~ string abc ; string x ; string yy ~ abc ~ 5 ~ 3
            string.replace ~ string abc ; string abc ; string ~ ~ 7 ~ 0
            string.replace ~ string a😀 ; string 😀 ; string 😁 ~ a😁 ~ 6 ~ 3
            string.replace ~ string abc ; string ; string y ~ XINI3009: the text to search for is empty ~ 4 ~ 0
            string.replace ~ string ; string ; string ~ XINI3009: the text to search for is empty ~ 1 ~ 0
            string.trim ~ string \\s\\t a b 　  ~ a b ~ 10 ~ 3
            string.trim ~ string \\s\\n ~ ~ 3 ~ 0
            string.trim ~ string ​x​ ~ ​x​ ~ 4 ~ 3
            string.trim ~ string ~ ~ 1 ~ 0
            string.trim_start ~ string \\sa\\s ~ a\\s ~ 4 ~ 2
            string.trim_start ~ string \u0085 😀 ~ 😀 ~ 5 ~ 2
            string.trim_end ~ string \\sa\\s ~ \\sa ~ 4 ~ 2
            string.trim_end ~ string 😀\u0085\\r\\n ~ 😀 ~ 6 ~ 2
            string.to_upper ~ string aßi ~ ASSI ~ 4 ~ 4
            string.to_upper ~ string ﬃ ~ FFI ~ 2 ~ 3
            string.to_upper ~ string 𐐨 ~ 𐐀 ~ 3 ~ 2
            string.to_lower ~ string AIİ ~ aii̇ ~ 4 ~ 4
            string.to_lower ~ string ΟΣ ~ ος ~ 3 ~ 2
            string.to_lower ~ string ΣΣA Σ ~ σσa σ ~ 6 ~ 5
            string.repeat ~ string ab ; int 3 ~ ababab ~ 7 ~ 6
            string.repeat ~ string 😀 ; int 2 ~ 😀😀 ~ 5 ~ 4
            string.repeat ~ string ab ; int 0 ~ ~ 1 ~ 0
            string.repeat ~ string ; int 2147483647 ~ ~ 1 ~ 0
            string.repeat ~ string ab ; int -3 ~ XINI3009: the count -3 is negative ~ 1 ~ 0
            string.pad_start ~ string ab ; int 5 ; char U+002E ~ ...ab ~ 6 ~ 5
            string.pad_start ~ string 😀 ; int 3 ; char U+1F601 ~ 😁😁😀 ~ 7 ~ 6
            string.pad_start ~ string abc ; int 3 ; char U+002E ~ abc ~ 4 ~ 3
            string.pad_start ~ string abc ; int -9 ; char U+002E ~ abc ~ 4 ~ 3
            string.pad_end ~ string ab ; int 5 ; char U+002E ~ ab... ~ 6 ~ 5
            string.pad_end ~ string ; int 2 ; char U+0020 ~ \\s\\s ~ 3 ~ 2
            string.pad_end ~ string ; int 0 ; char U+0020 ~ ~ 1 ~ 0
            string.split ~ string a,b,,c ; string , ~ [a|b||c] ~ 8 ~ 8
            string.split ~ string , ; string , ~ [|] ~ 3 ~ 3
            string.split ~ string ; string , ~ [] ~ 2 ~ 2
            string.split ~ string aaa ; string aa ~ [|a] ~ 6 ~ 4
            string.split ~ string a😀b ; string 😀 ~ [a|b] ~ 7 ~ 5
            string.split ~ string abc ; string ~ XINI3009: the text to search for is empty ~ 4 ~ 0
            string.lines ~ string ~ [] ~ 1 ~ 1
            string.lines ~ string a\\r\\nb\\n\\nc ~ [a|b||c] ~ 8 ~ 8
            string.lines ~ string a\\rb\\n ~ [a\\rb] ~ 5 ~ 5
            string.lines ~ string \\n ~ [] ~ 2 ~ 2
            string.parse<int> ~ string 8080 ~ Ok(8080) ~ 5 ~ 2
            string.parse<int> ~ string 08080 ~ Err(leading zero in '08080') ~ 6 ~ 25
            string.parse<u8> ~ string 300 ~ Err('300' does not fit u8) ~ 4 ~ 23
            string.parse<double> ~ string 2.5 ~ Ok(2.5) ~ 4 ~ 2
            string.parse<boolean> ~ string true ~ Ok(true) ~ 5 ~ 2
            string.parse<char> ~ string 😀 ~ Ok(128512) ~ 3 ~ 2
            string.parse<duration> ~ string 1800 ~ Err('1800' has no unit of duration) ~ 5 ~ 32
            string.parse<size> ~ string 2KB ~ Ok(2000) ~ 4 ~ 2
            string.parse<voltage> ~ string 5mV ~ Ok(5) ~ 4 ~ 2
            string.parse<voltage> ~ string -5mV ~ Ok(-5) ~ 5 ~ 2
            string.parse<voltage> ~ string 7 ~ Err('7' has no unit of Voltage) ~ 2 ~ 28
            string.parse<voltage> ~ string -7mV ~ Ok(-7) ~ 5 ~ 2
            displayable.to_string ~ int -42 ~ -42 ~ 1 ~ 3
            displayable.to_string ~ i8 -128 ~ -128 ~ 1 ~ 4
            displayable.to_string ~ u64 18446744073709551615 ~ 18446744073709551615 ~ 1 ~ 20
            displayable.to_string ~ bigint 99999999999999999999 ~ 99999999999999999999 ~ 1 ~ 20
            displayable.to_string ~ decimal 1.50 ~ 1.50 ~ 1 ~ 4
            displayable.to_string ~ decimal 1E+2000000000 ~ 1E+2000000000 ~ 1 ~ 13
            displayable.to_string ~ float 0.10000000149011612 ~ 0.1 ~ 1 ~ 3
            displayable.to_string ~ double -0.0 ~ -0.0 ~ 1 ~ 4
            displayable.to_string ~ double NaN ~ NaN ~ 1 ~ 3
            displayable.to_string ~ boolean true ~ true ~ 1 ~ 4
            displayable.to_string ~ char U+1F600 ~ 😀 ~ 1 ~ 2
            displayable.to_string ~ string a\\nb ~ a\\nb ~ 1 ~ 3
            displayable.to_string ~ string ~  ~ 1 ~ 0
            displayable.to_string ~ duration 90000000000 ~ 90s ~ 1 ~ 3
            displayable.to_string ~ duration -1 ~ -1ns ~ 1 ~ 4
            displayable.to_string ~ size 1048576 ~ 1MiB ~ 1 ~ 4
            displayable.to_string ~ voltage -7 ~ -7mV ~ 1 ~ 4
            displayable.to_string ~ date 2026-03-02 ~ 2026-03-02 ~ 1 ~ 10
            displayable.to_string ~ time 10:30 ~ 10:30 ~ 1 ~ 5
            displayable.to_string ~ datetime 2026-01-01T00:00 ~ 2026-01-01T00:00 ~ 1 ~ 16
            displayable.to_string ~ offsetdatetime 2026-01-01T00:00Z ~ 2026-01-01T00:00Z ~ 1 ~ 17
            displayable.to_string ~ period P1Y3D ~ P1Y3D ~ 1 ~ 5
            displayable.to_string ~ path logs/a ~ logs/a ~ 1 ~ 6
            displayable.to_string ~ uri https://a.example/b ~ https://a.example/b ~ 1 ~ 19
            Any.to_string ~ list<int> 80|443 ~ [80, 443] ~ 4 ~ 9
            Any.to_string ~ list<int> ~ [] ~ 2 ~ 2
            Any.to_string ~ list<string> a|b ~ ["a", "b"] ~ 4 ~ 10
            Any.type_name ~ list<int> 80|443 ~ List<int> ~ 1 ~ 9
            List.len ~ list<int> ~ 0 ~ 1 ~ 0
            List.len ~ list<int> 1|2|3 ~ 3 ~ 1 ~ 0
            List.is_empty ~ list<string> ~ true ~ 1 ~ 0
            List.is_empty ~ list<string> a ~ false ~ 1 ~ 0
            List.get ~ list<int> 1|2|3 ; int 2 ~ Some(3) ~ 1 ~ 2
            List.get ~ list<int> 1|2|3 ; int 3 ~ None ~ 1 ~ 0
            List.get ~ list<int> 1|2|3 ; int -1 ~ None ~ 1 ~ 0
            List.get ~ list<int> ; int 0 ~ None ~ 1 ~ 0
            List.first ~ list<int> 4|5 ~ Some(4) ~ 1 ~ 2
            List.first ~ list<int> ~ None ~ 1 ~ 0
            List.last ~ list<int> 4|5 ~ Some(5) ~ 1 ~ 2
            List.last ~ list<int> ~ None ~ 1 ~ 0
            List.contains ~ list<int> 1|2|3 ; int 2 ~ true ~ 3 ~ 0
            List.contains ~ list<int> 1|2|3 ; int 4 ~ false ~ 4 ~ 0
            List.contains ~ list<int> ; int 4 ~ false ~ 1 ~ 0
            List.contains ~ list<string> abc|abd|x ; string abd ~ true ~ 9 ~ 0
            List.contains ~ list<double> 1.0|NaN ; double NaN ~ false ~ 3 ~ 0
            List.contains ~ list<double> 1.0|-0.0 ; double 0.0 ~ true ~ 3 ~ 0
            List.contains ~ list<decimal> 1.0 ; decimal 1.00 ~ true ~ 2 ~ 0
            List.index_of ~ list<int> 1|2|2 ; int 2 ~ Some(1) ~ 3 ~ 2
            List.index_of ~ list<int> 1|2|2 ; int 3 ~ None ~ 4 ~ 0
            List.index_of ~ list<double> NaN ; double NaN ~ None ~ 2 ~ 0
            List.index_of ~ list<double> 1.0|-0.0 ; double 0.0 ~ Some(1) ~ 3 ~ 2
            List.index_of ~ list<decimal> 2.0|1.00 ; decimal 1.0 ~ Some(1) ~ 3 ~ 2
            List.index_of ~ list<boolean> true|false ; boolean false ~ Some(1) ~ 3 ~ 2
            List.index_of ~ list<char> U+0061|U+0062 ; char U+0062 ~ Some(1) ~ 3 ~ 2
            List.index_of ~ list<duration> 5|7 ; duration 7 ~ Some(1) ~ 3 ~ 2
            List.index_of ~ list<size> 5|7 ; size 7 ~ Some(1) ~ 3 ~ 2
            List.index_of ~ list<voltage> 5|7 ; voltage 7 ~ Some(1) ~ 3 ~ 2
            List.index_of ~ list<date> 2026-03-02|2026-03-03 ; date 2026-03-03 ~ Some(1) ~ 3 ~ 2
            List.max ~ list<voltage> 5|7|6 ~ Some(7) ~ 4 ~ 2
            List.max ~ list<i8> -128|127 ~ Some(127) ~ 3 ~ 2
            List.sorted ~ list<voltage> 7|-5 ~ [-5|7] ~ 3 ~ 3
            List.sorted ~ list<float> 1.5|0.5 ~ [0.5|1.5] ~ 3 ~ 3
            List.sorted ~ list<bigint> 10|9 ~ [9|10] ~ 3 ~ 3
            List.concat ~ list<int> 1|2 ; list<int> 3 ~ [1|2|3] ~ 4 ~ 4
            List.concat ~ list<int> ; list<int> 3 ~ [3] ~ 2 ~ 2
            List.concat ~ list<int> ; list<int> ~ [] ~ 1 ~ 1
            List.slice ~ list<int> 1|2|3 ; int 1 ; int 3 ~ [2|3] ~ 3 ~ 3
            List.slice ~ list<int> 1|2|3 ; int 3 ; int 3 ~ [] ~ 1 ~ 1
            List.slice ~ list<int> 1|2|3 ; int 0 ; int 4 ~ XINI3004: index 4 out of range for length 3 ~ 1 ~ 0
            List.slice ~ list<int> 1|2|3 ; int 2 ; int 1 ~ XINI3004: index 2 out of range for length 1 ~ 1 ~ 0
            List.slice ~ list<int> 1|2|3 ; int -1 ; int 2 ~ XINI3004: index -1 out of range for length 2 ~ 1 ~ 0
            List.slice ~ list<int> 1|2|3 ; int 9 ; int -2 ~ XINI3004: index -2 out of range for length 3 ~ 1 ~ 0
            List.take ~ list<int> 1|2|3 ; int 2 ~ [1|2] ~ 3 ~ 3
            List.take ~ list<int> 1|2|3 ; int 2147483647 ~ [1|2|3] ~ 4 ~ 4
            List.take ~ list<int> 1|2|3 ; int 0 ~ [] ~ 1 ~ 1
            List.take ~ list<int> 1|2|3 ; int -1 ~ XINI3009: the count -1 is negative ~ 1 ~ 0
            List.skip ~ list<int> 1|2|3 ; int 2 ~ [3] ~ 2 ~ 2
            List.skip ~ list<int> 1|2|3 ; int 2147483647 ~ [] ~ 1 ~ 1
            List.skip ~ list<int> 1|2|3 ; int 0 ~ [1|2|3] ~ 4 ~ 4
            List.skip ~ list<int> 1|2|3 ; int -4 ~ XINI3009: the count -4 is negative ~ 1 ~ 0
            List.reverse ~ list<int> 1|2|3 ~ [3|2|1] ~ 4 ~ 4
            List.reverse ~ list<int> ~ [] ~ 1 ~ 1
            List.zip ~ list<int> 1|2 ; list<string> a ~ [(1,a)] ~ 2 ~ 5
            List.zip ~ list<int> 1 ; list<string> a|b ~ [(1,a)] ~ 2 ~ 5
            List.zip ~ list<int> ; list<string> a|b ~ [] ~ 1 ~ 1
            List.enumerate ~ list<string> a|b ~ [(0,a)|(1,b)] ~ 3 ~ 9
            List.enumerate ~ list<string> ~ [] ~ 1 ~ 1
            List.sum ~ list<int> 1|2|3 ~ 6 ~ 4 ~ 0
            List.sum ~ list<int> ~ 0 ~ 1 ~ 0
            List.sum ~ list<u8> 200|55 ~ 255 ~ 3 ~ 0
            List.sum ~ list<u8> 200|56 ~ XINI3001: `u8` overflow in `sum` ~ 3 ~ 0
            List.sum ~ list<u64> -2|1 ~ -1 ~ 3 ~ 0
            List.sum ~ list<u64> -1|1 ~ XINI3001: `u64` overflow in `sum` ~ 3 ~ 0
            List.sum ~ list<i64> 9223372036854775807|1|-1 ~ XINI3001: `long` overflow in `sum` ~ 4 ~ 0
            List.sum ~ list<double> 0.1|0.2|0.3 ~ 0.6000000000000001 ~ 4 ~ 0
            List.sum ~ list<float> 16777216.0|1.0|1.0 ~ 1.6777216E7 ~ 4 ~ 0
            List.sum ~ list<double> -0.0 ~ 0.0 ~ 2 ~ 0
            List.product ~ list<int> 2|3|4 ~ 24 ~ 4 ~ 0
            List.product ~ list<int> ~ 1 ~ 1 ~ 0
            List.product ~ list<i8> 16|8 ~ XINI3001: `i8` overflow in `product` ~ 3 ~ 0
            List.product ~ list<double> 0.5|-4.0 ~ -2.0 ~ 3 ~ 0
            List.product ~ list<double> ~ 1.0 ~ 1 ~ 0
            List.min ~ list<int> 3|1|2 ~ Some(1) ~ 4 ~ 2
            List.min ~ list<int> ~ None ~ 1 ~ 0
            List.min ~ list<u64> -1|1 ~ Some(1) ~ 3 ~ 2
            List.min ~ list<string> ab|aa ~ Some(aa) ~ 5 ~ 2
            List.min ~ list<double> 1.0|NaN|0.5 ~ Some(NaN) ~ 4 ~ 2
            List.min ~ list<double> 0.0|-0.0 ~ Some(-0.0) ~ 3 ~ 2
            List.min ~ list<decimal> 1.00|1.0 ~ Some(1.00) ~ 3 ~ 2
            List.max ~ list<int> 3|1|4 ~ Some(4) ~ 4 ~ 2
            List.max ~ list<int> ~ None ~ 1 ~ 0
            List.max ~ list<u64> 1|-1 ~ Some(-1) ~ 3 ~ 2
            List.max ~ list<string> ab|ab ~ Some(ab) ~ 6 ~ 2
            List.max ~ list<double> 1.0|NaN|2.0 ~ Some(NaN) ~ 4 ~ 2
            List.max ~ list<decimal> 1.0|1.00 ~ Some(1.0) ~ 3 ~ 2
            List.sorted ~ list<int> 3|1|2 ~ [1|2|3] ~ 7 ~ 4
            List.sorted ~ list<int> 7 ~ [7] ~ 1 ~ 2
            List.sorted ~ list<int> ~ [] ~ 1 ~ 1
            List.sorted ~ list<u64> -1|1 ~ [1|-1] ~ 3 ~ 3
            List.sorted ~ list<string> b|a|ab ~ [a|ab|b] ~ 15 ~ 4
            List.sorted ~ list<double> NaN|0.0|-0.0|-1.0 ~ [-1.0|-0.0|0.0|NaN] ~ 9 ~ 5
            List.sorted ~ list<decimal> 1.00|1.0|0.5 ~ [0.5|1.00|1.0] ~ 7 ~ 4
            List.sorted ~ list<date> 2026-03-02|2025-03-02 ~ [2025-03-02|2026-03-02] ~ 3 ~ 3
            List.join ~ list<string> a|bc|d ; string - ~ a-bc-d ~ 4 ~ 6
            List.join ~ list<string> a ; string - ~ a ~ 2 ~ 1
            List.join ~ list<string> ; string - ~ ~ 1 ~ 0
            Option.is_some ~ option<int> Some 1 ~ true ~ 1 ~ 0
            Option.is_some ~ option<int> None ~ false ~ 1 ~ 0
            Option.is_none ~ option<int> Some 1 ~ false ~ 1 ~ 0
            Option.is_none ~ option<int> None ~ true ~ 1 ~ 0
            Option.unwrap_or ~ option<int> Some 1 ; int 2 ~ 1 ~ 1 ~ 0
            Option.unwrap_or ~ option<int> None ; int 2 ~ 2 ~ 1 ~ 0
            Option.unwrap_or ~ option<double> None ; double 2.5 ~ 2.5 ~ 1 ~ 0
            Option.unwrap_or ~ option<boolean> None ; boolean true ~ true ~ 1 ~ 0
            Option.unwrap_or ~ option<string> Some a ; string b ~ a ~ 1 ~ 0
            Option.ok_or ~ option<int> Some 1 ; string e ~ Ok(1) ~ 1 ~ 2
            Option.ok_or ~ option<int> None ; string e ~ Err(e) ~ 1 ~ 2
            Option.unwrap ~ option<int> Some 1 ~ 1 ~ 1 ~ 0
            Option.unwrap ~ option<int> None ~ XINI3007: unwrap on an absent value ~ 1 ~ 0
            Option.expect ~ option<string> Some a ; string no a ~ a ~ 1 ~ 0
            Option.expect ~ option<string> None ; string no a ~ XINI3007: expect on an absent value: no a ~ 1 ~ 0
            Result.is_ok ~ result<int,string> Ok 1 ~ true ~ 1 ~ 0
            Result.is_ok ~ result<int,string> Err e ~ false ~ 1 ~ 0
            Result.is_err ~ result<int,string> Ok 1 ~ false ~ 1 ~ 0
            Result.is_err ~ result<int,string> Err e ~ true ~ 1 ~ 0
            Result.unwrap_or ~ result<int,string> Ok 1 ; int 2 ~ 1 ~ 1 ~ 0
            Result.unwrap_or ~ result<int,string> Err e ; int 2 ~ 2 ~ 1 ~ 0
            Result.ok ~ result<int,string> Ok 1 ~ Some(1) ~ 1 ~ 2
            Result.ok ~ result<int,string> Err e ~ None ~ 1 ~ 0
            Result.unwrap ~ result<int,string> Ok 1 ~ 1 ~ 1 ~ 0
            Result.unwrap ~ result<int,string> Err e ~ XINI3007: unwrap on an absent value ~ 1 ~ 0
            Result.expect ~ result<int,string> Ok 1 ; string no ~ 1 ~ 1 ~ 0
            Result.expect ~ result<int,string> Err e ; string no ~ XINI3007: expect on an absent value: no ~ 1 ~ 0
            Map.len ~ map<string,int> a=1|b=2 ~ 2 ~ 1 ~ 0
            Map.len ~ map<string,int> ~ 0 ~ 1 ~ 0
            Map.is_empty ~ map<string,int> ~ true ~ 1 ~ 0
            Map.is_empty ~ map<string,int> a=1 ~ false ~ 1 ~ 0
            Map.get ~ map<string,int> ab=1|c=2 ; string ab ~ Some(1) ~ 3 ~ 2
            Map.get ~ map<string,int> ab=1 ; string xyz ~ None ~ 4 ~ 0
            Map.get ~ map<int,string> 1=a ; int 1 ~ Some(a) ~ 1 ~ 2
            Map.get ~ map<boolean,int> true=1 ; boolean false ~ None ~ 1 ~ 0
            Map.contains_key ~ map<string,int> ab=1 ; string ab ~ true ~ 3 ~ 0
            Map.contains_key ~ map<string,int> ab=1 ; string b ~ false ~ 2 ~ 0
            Map.contains_key ~ map<int,int> ; int 1 ~ false ~ 1 ~ 0
            Map.keys ~ map<string,int> b=1|a=2 ~ [b|a] ~ 3 ~ 3
            Map.keys ~ map<string,int> ~ [] ~ 1 ~ 1
            Map.values ~ map<string,int> b=1|a=2 ~ [1|2] ~ 3 ~ 3
            Map.values ~ map<string,int> ~ [] ~ 1 ~ 1
            Map.entries ~ map<string,int> b=1|a=2 ~ [(b,1)|(a,2)] ~ 3 ~ 9
            Map.entries ~ map<string,int> ~ [] ~ 1 ~ 1
            Map.merge ~ map<string,int> a=1|b=2 ; map<string,int> c=3|a=4 ~ {a=4|b=2|c=3} ~ 9 ~ 7
            Map.merge ~ map<string,int> ; map<string,int> ~ {} ~ 1 ~ 1
            Map.merge ~ map<int,int> 1=1 ; map<int,int> ~ {1=1} ~ 2 ~ 3
            Map.merge ~ map<int,int> ; map<int,int> 2=2|1=1 ~ {2=2|1=1} ~ 3 ~ 5
            List.push ~ list<int> 1|2 ; int 3 ~ [1|2|3] ~ 1 ~ 3
            List.push ~ list<int> ; int 3 ~ [3] ~ 1 ~ 1
            List.push ~ list<double> -0.0 ; double NaN ~ [-0.0|NaN] ~ 1 ~ 2
            List.insert ~ list<int> 1|2|3 ; int 1 ; int 9 ~ [1|9|2|3] ~ 3 ~ 6
            List.insert ~ list<int> 1|2 ; int 2 ; int 9 ~ [1|2|9] ~ 1 ~ 3
            List.insert ~ list<int> 1|2 ; int 0 ; int 9 ~ [9|1|2] ~ 3 ~ 5
            List.insert ~ list<int> ; int 0 ; int 9 ~ [9] ~ 1 ~ 1
            List.insert ~ list<int> 1|2 ; int 3 ; int 9 ~ XINI3004: index 3 out of range for length 2 ~ 1 ~ 0
            List.insert ~ list<int> 1|2 ; int -1 ; int 9 ~ XINI3004: index -1 out of range for length 2 ~ 1 ~ 0
            List.remove ~ list<int> 1|2|3 ; int 0 ~ [2|3] ~ 3 ~ 6
            List.remove ~ list<int> 1|2|3 ; int 2 ~ [1|2] ~ 1 ~ 4
            List.remove ~ list<int> 1|2|3 ; int 3 ~ XINI3004: index 3 out of range for length 3 ~ 1 ~ 0
            List.remove ~ list<int> ; int 0 ~ XINI3004: index 0 out of range for length 0 ~ 1 ~ 0
            Map.insert ~ map<string,int> a=1|b=2 ; string a ; int 9 ~ {a=9|b=2} ~ 2 ~ 3
            Map.insert ~ map<string,int> a=1 ; string cd ; int 9 ~ {a=1|cd=9} ~ 3 ~ 2
            Map.insert ~ map<int,int> ; int 5 ; int 9 ~ {5=9} ~ 1 ~ 1
            Map.remove ~ map<string,int> a=1|b=2|c=3 ; string b ~ {a=1|c=3} ~ 5 ~ 5
            Map.remove ~ map<string,int> a=1 ; string zz ~ {a=1} ~ 3 ~ 0
            Map.remove ~ map<int,int> 1=1 ; int 1 ~ {} ~ 2 ~ 1
            List.map ~ list<int> 1|2|3 ; fn.double ~ [2|4|6] ~ 7 ~ 4
            List.map ~ list<int> 5 ; fn.double ~ [10] ~ 3 ~ 2
            List.map ~ list<int> ; fn.double ~ [] ~ 1 ~ 1
            List.map ~ list<int> 1|2|3 ; fn.boom ~ XINI3009: boom ~ 3 ~ 4
            List.map ~ list<int> 1|2|3 ; fn.text ~ [1|2|3] ~ 7 ~ 4
            List.flat_map ~ list<int> 1|2 ; fn.pair ~ [1|1|2|2] ~ 9 ~ 5
            List.flat_map ~ list<int> 7 ; fn.pair ~ [7|7] ~ 5 ~ 3
            List.flat_map ~ list<int> ; fn.pair ~ [] ~ 1 ~ 1
            List.filter ~ list<int> 1|2|3|4 ; fn.even ~ [2|4] ~ 9 ~ 3
            List.filter ~ list<int> 1|3 ; fn.even ~ [] ~ 5 ~ 1
            List.filter ~ list<int> ; fn.even ~ [] ~ 1 ~ 1
            List.fold ~ list<int> 1|2|3 ; int 10 ; fn.add ~ 16 ~ 7 ~ 0
            List.fold ~ list<int> 4 ; int 10 ; fn.add ~ 14 ~ 3 ~ 0
            List.fold ~ list<int> ; int 10 ; fn.add ~ 10 ~ 1 ~ 0
            List.any ~ list<int> 1|2|3 ; fn.even ~ true ~ 5 ~ 0
            List.any ~ list<int> 1|3 ; fn.even ~ false ~ 5 ~ 0
            List.any ~ list<int> ; fn.even ~ false ~ 1 ~ 0
            List.all ~ list<int> 2|3|4 ; fn.even ~ false ~ 5 ~ 0
            List.all ~ list<int> 2|4 ; fn.even ~ true ~ 5 ~ 0
            List.all ~ list<int> ; fn.even ~ true ~ 1 ~ 0
            List.find ~ list<int> 1|4|6 ; fn.even ~ Some(4) ~ 5 ~ 2
            List.find ~ list<int> 1|3 ; fn.even ~ None ~ 5 ~ 0
            List.find ~ list<int> ; fn.even ~ None ~ 1 ~ 0
            List.sorted_by_key ~ list<int> 1|3|2 ; fn.neg ~ [3|2|1] ~ 13 ~ 4
            List.sorted_by_key ~ list<int> 12|3|100 ; fn.text ~ [100|12|3] ~ 25 ~ 4
            List.sorted_by_key ~ list<int> 4|1|2|3 ; fn.parity ~ [4|2|1|3] ~ 17 ~ 5
            List.sorted_by_key ~ list<double> NaN|1.0|-0.0|0.0 ; fn.same ~ [-0.0|0.0|1.0|NaN] ~ 17 ~ 5
            List.sorted_by_key ~ list<int> 5 ; fn.neg ~ [5] ~ 3 ~ 2
            List.sorted_by_key ~ list<int> ; fn.neg ~ [] ~ 1 ~ 1
            List.sorted_by_key ~ list<int> 1|2 ; fn.boom ~ XINI3009: boom ~ 3 ~ 3
            Map.map_values ~ map<string,int> a=1|b=2 ; fn.double ~ {a=2|b=4} ~ 5 ~ 5
            Map.map_values ~ map<string,int> ; fn.double ~ {} ~ 1 ~ 1
            Map.filter ~ map<string,int> a=1|b=2|c=4 ; fn.tag ~ {b=2|c=4} ~ 7 ~ 5
            Map.filter ~ map<string,int> a=1 ; fn.tag ~ {} ~ 3 ~ 1
            Map.filter ~ map<string,int> ; fn.tag ~ {} ~ 1 ~ 1
            Option.map ~ option<int> Some 4 ; fn.double ~ Some(8) ~ 2 ~ 2
            Option.map ~ option<int> None ; fn.double ~ None ~ 1 ~ 0
            Option.map ~ option<int> Some 4 ; fn.boom ~ XINI3009: boom ~ 2 ~ 0
            Option.and_then ~ option<int> Some 4 ; fn.half ~ Some(2) ~ 2 ~ 0
            Option.and_then ~ option<int> Some 3 ; fn.half ~ None ~ 2 ~ 0
            Option.and_then ~ option<int> None ; fn.half ~ None ~ 1 ~ 0
            Result.map ~ result<int,string> Ok 4 ; fn.double ~ Ok(8) ~ 2 ~ 2
            Result.map ~ result<int,string> Err e ; fn.double ~ Err(e) ~ 1 ~ 0
            Result.map_err ~ result<int,string> Err abc ; fn.len ~ Err(3) ~ 2 ~ 2
            Result.map_err ~ result<int,string> Ok 4 ; fn.len ~ Ok(4) ~ 1 ~ 0
            Result.and_then ~ result<int,string> Ok 4 ; fn.okhalf ~ Ok(2) ~ 2 ~ 0
            Result.and_then ~ result<int,string> Ok 3 ; fn.okhalf ~ Err(odd) ~ 2 ~ 0
            Result.and_then ~ result<int,string> Err e ; fn.okhalf ~ Err(e) ~ 1 ~ 0
            Section.has ~ section s ; string a ~ true ~ 2 ~ 0
            Section.has ~ section s ; string b ~ false ~ 2 ~ 0
            Section.get ~ section s ; string a ~ Some(Int(5)) ~ 2 ~ 4
            Section.get ~ section s ; string b ~ None ~ 2 ~ 0
            Section.keys ~ section s ~ [a] ~ 2 ~ 2
            Section.sections ~ section s ~ [t] ~ 2 ~ 2
            """;

    /**
     * Location of the trap of the function {@code fn.boom}, which a built-in function must not replace.
     */
    @NotNull
    private static final Span HOST_SPAN = Span.of(SourceId.of(1), 30, 40);

    /**
     * Lookup an argument {@code section} asks: the section {@code s} holds the key {@code a} with the value 5 and the
     * section {@code t}.
     */
    @NotNull
    private static final SectionLookup SECTIONS = new SectionLookup() {
        @NotNull
        @Override
        public List<String> keys(@NotNull final ExecutionContext context, @NotNull final XiniPath section) {
            return List.of("a");
        }

        @NotNull
        @Override
        public List<String> sections(@NotNull final ExecutionContext context, @NotNull final XiniPath section) {
            return List.of("t");
        }

        @Override
        public boolean has(@NotNull final ExecutionContext context, @NotNull final XiniPath path) {
            return path.toString().equals("s.a");
        }

        @Nullable
        @Override
        public XiniValue get(@NotNull final ExecutionContext context, @NotNull final XiniPath path) {
            return this.has(context, path) ? XiniValue.of(5) : null;
        }
    };

    /**
     * Functions an argument can name as {@code fn.name}. Each call charges one step, as a call of a script does.
     */
    @NotNull
    private static final Map<String, Host> HOSTS = Map.ofEntries(
            host("double", List.of(CheckType.INT), CheckType.INT, arguments -> (Long) arguments[0] * 2L),
            host("neg", List.of(CheckType.INT), CheckType.INT, arguments -> -(Long) arguments[0]),
            host("parity", List.of(CheckType.INT), CheckType.INT, arguments -> (Long) arguments[0] % 2L),
            host("even", List.of(CheckType.INT), CheckType.BOOLEAN, arguments -> (Long) arguments[0] % 2L == 0L),
            host("text", List.of(CheckType.INT), CheckType.STRING, arguments -> Long.toString((Long) arguments[0])),
            host("same", List.of(CheckType.DOUBLE), CheckType.DOUBLE, arguments -> arguments[0]),
            host("len", List.of(CheckType.STRING), CheckType.INT, arguments -> (long) ((String) arguments[0]).length()),
            host("add", List.of(CheckType.INT, CheckType.INT), CheckType.INT,
                    arguments -> (Long) arguments[0] + (Long) arguments[1]),
            host("tag", List.of(CheckType.STRING, CheckType.INT), CheckType.BOOLEAN,
                    arguments -> (Long) arguments[1] % 2L == 0L),
            host("pair", List.of(CheckType.INT), CheckType.listOf(CheckType.INT),
                    arguments -> XiniList.of(ExecutionContext.builder().build(), TestCall.MAX_LENGTH,
                            List.of(arguments[0], arguments[0]))),
            host("half", List.of(CheckType.INT), CheckType.optionalOf(CheckType.INT),
                    arguments -> (Long) arguments[0] % 2L == 0L
                            ? XiniVariant.some(ExecutionContext.builder().build(), (Long) arguments[0] / 2L)
                            : XiniVariant.none()),
            host("okhalf", List.of(CheckType.INT), CheckType.resultOf(CheckType.INT, CheckType.STRING),
                    arguments -> (Long) arguments[0] % 2L == 0L
                            ? XiniVariant.ok(ExecutionContext.builder().build(), (Long) arguments[0] / 2L)
                            : XiniVariant.err(ExecutionContext.builder().build(), "odd")),
            host("boom", List.of(CheckType.INT), CheckType.INT, arguments -> {
                throw Shapes.failure(ExecutionContext.builder().build(), "boom").at(HOST_SPAN);
            }));

    /**
     * Calls no type checker lets through, which a row refuses while it is linked.
     */
    private static final String REFUSED = """
            integer.abs ~ double 1.0
            integer.abs ~ int 1 ; int 1
            integer.wrapping_to ~ int 1
            integer.wrapping_to<double> ~ int 1
            float.abs ~ int 1
            float.is_nan ~ int 1
            numeric.to<char> ~ int 97
            numeric.try_to<char> ~ u8 97
            numeric.to<string> ~ int 97
            numeric.saturating_to<float> ~ int 97
            numeric.rounding_to<int> ~ int 97
            char.is_ascii ~ u32 97
            char.to_upper ~ u32 97
            char.to<int> ~ char U+0061
            char.try_to<u64> ~ char U+0061
            duration.as_nanos ~ size 1
            size.as_bytes ~ duration 1
            date.year ~ datetime 2026-03-02T13:14:15
            period.days ~ date 2026-03-02
            string.len ~ char U+0061
            string.len ~ string a ; string b
            string.contains ~ string a ; char U+0061
            string.char_at ~ string a ; long 0
            string.substring ~ string a ; int 0 ; u32 1
            string.repeat ~ string a ; u32 1
            string.pad_end ~ string a ; int 1 ; string b
            string.replace ~ string a ; string b
            string.trim ~ int 1
            string.parse ~ string a
            string.parse<string> ~ string a
            string.parse<bigint> ~ string 1
            string.parse<int> ~ char U+0061
            displayable.to_string ~ unit
            displayable.to_string ~ list
            displayable.to_string ~ int 1 ; int 1
            Any.to_string ~ list<int> 1 ; int 1
            Any.type_name ~ list<int> 1 ; int 1
            List.len ~ string a
            List.len ~ list<int> 1 ; int 1
            List.get ~ list<int> 1 ; u32 1
            List.contains ~ list<int> 1 ; string a
            List.contains ~ list<int> 1 ; u8 1
            List.concat ~ list<int> 1 ; int 1
            List.slice ~ list<int> 1 ; int 0
            List.slice ~ list<int> 1 ; int 0 ; u32 1
            List.sum ~ list<decimal> 1.0
            List.sum ~ list<duration> 1
            List.product ~ list<string> a
            List.min ~ list<boolean> true
            List.max ~ list<list<int>>
            List.sorted ~ list<boolean> true
            List.sorted ~ list<uri> a
            List.join ~ list<int> 1 ; string a
            List.join ~ list<string> a ; int 1
            Option.is_some ~ result<int,string> Ok 1
            Option.unwrap_or ~ option<int> None ; string a
            Option.expect ~ option<int> None ; int 1
            Result.is_ok ~ option<int> None
            Result.unwrap ~ result<int,string> Ok 1 ; int 1
            Result.unwrap_or ~ result<int,string> Ok 1 ; string a
            Map.len ~ list<int> 1
            Map.get ~ map<string,int> a=1 ; int 1
            Map.contains_key ~ map<string,int> a=1
            Map.merge ~ map<string,int> a=1 ; map<int,int> 1=1
            Map.merge ~ map<string,int> a=1 ; map<string,string> a=b
            Map.keys ~ list<int> 1
            List.push ~ list<int> 1
            List.push ~ list<int> 1 ; string a
            List.insert ~ list<int> 1 ; u32 0 ; int 1
            List.remove ~ list<int> 1 ; string a
            List.remove ~ map<int,int> 1=1 ; int 1
            Map.insert ~ map<string,int> a=1 ; int 1 ; int 1
            Map.insert ~ map<string,int> a=1 ; string a ; string b
            Map.remove ~ map<string,int> a=1 ; int 1
            List.map ~ list<int> 1 ; int 1
            List.map ~ list<int> 1 ; fn.add
            List.map ~ list<int> 1 ; fn.len
            List.map ~ option<int> None ; fn.double
            List.flat_map ~ list<int> 1 ; fn.double
            List.filter ~ list<int> 1 ; fn.double
            List.fold ~ list<int> 1 ; int 1 ; fn.double
            List.fold ~ list<int> 1 ; fn.add
            List.any ~ list<int> 1 ; fn.text
            List.find ~ list<string> a ; fn.even
            List.sorted_by_key ~ list<int> 1 ; fn.pair
            Map.map_values ~ map<string,int> a=1 ; fn.len
            Map.filter ~ map<string,int> a=1 ; fn.even
            Map.filter ~ list<int> 1 ; fn.tag
            Option.map ~ list<int> 1 ; fn.double
            Option.and_then ~ option<int> None ; fn.double
            Result.map ~ result<string,int> Ok a ; fn.double
            Result.map_err ~ result<int,string> Ok 1 ; fn.double
            Result.and_then ~ result<int,string> Ok 1 ; fn.half
            """;

    @Test
    @DisplayName("every row gives its literal result with exactly its steps and units, every time it runs")
    void matchesLiteralRows() {
        for (final Row row : rows()) {
            check(row);
        }
    }

    @Test
    @DisplayName("every row of the standard table has a case, and every case has a row")
    void coversStandardTable() {
        final Set<String> registered = BuiltinTable.standard().functions().stream().map(BuiltinFunction::name)
                .collect(Collectors.toCollection(TreeSet::new));
        final Set<String> covered = rows().stream().map(Row::name).collect(Collectors.toCollection(TreeSet::new));
        assertThat(covered).isEqualTo(registered);
    }

    @Test
    @DisplayName("the language and the time zone of the machine change no result")
    void ignoresMachineSettings() {
        final Locale locale = Locale.getDefault();
        final TimeZone zone = TimeZone.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            TimeZone.setDefault(TimeZone.getTimeZone("Asia/Kolkata"));
            for (final Row row : rows()) {
                check(row);
            }
        } finally {
            Locale.setDefault(locale);
            TimeZone.setDefault(zone);
        }
    }

    @Test
    @DisplayName("a call that does not fit its row is refused while it is linked")
    void refusesOtherTypes() {
        REFUSED.lines().forEach(line -> {
            final String[] parts = line.split("~", -1);
            final Row row = new Row(parts[0].strip(), parts[1].strip(), "", 0L, 0L);
            assertThatIllegalArgumentException().as(line).isThrownBy(() -> row.function().link(row.call()));
        });
    }

    @Test
    @DisplayName("the walk over two long strings observes a cancelled context")
    void observesCancellation() {
        final TestCall call = TestCall.of(CheckType.STRING, "x".repeat(10_000), "x".repeat(10_000));
        final BuiltinCode code = Objects.requireNonNull(BuiltinTable.standard().find("prelude.min")).link(call);
        final ExecutionContext context = context(100_000L, 0L);
        context.cancel();
        assertThatExceptionOfType(EvaluationCancelled.class).isThrownBy(() -> TestCall.run(code, context));
    }

    @Test
    @DisplayName("a long failure text is cut")
    void cutsFailureText() {
        final TestCall call = TestCall.of(CheckType.STRING, "x".repeat(5_000));
        assertThatExceptionOfType(XiniTrap.class).isThrownBy(() -> TestCall.run("prelude.fail", call))
                .satisfies(trap -> assertThat(trap.trapMessage().toPlainString().length()).isBetween(1_000, 1_024));
    }

    @Test
    @DisplayName("a long text of expect is cut without half a character")
    void cutsExpectedText() {
        final TestCall call = new TestCall(List.of(CheckType.optionalOf(CheckType.INT), CheckType.STRING),
                List.of(XiniVariant.none(), "x".repeat(1_023) + "\uD83D\uDE00" + "y".repeat(4_000)), null,
                TestCall.MAX_LENGTH);
        assertThatExceptionOfType(XiniTrap.class).isThrownBy(() -> TestCall.run("Option.expect", call))
                .satisfies(trap -> assertThat(trap.trapMessage().toPlainString())
                        .startsWith("expect on an absent value: x").doesNotContain("\uD83D").doesNotContain("y"));
    }

    @Test
    @DisplayName("both arguments of an assertion run although it holds")
    void evaluatesAssertionText() {
        final TestCall call = new TestCall(List.of(CheckType.BOOLEAN, CheckType.STRING), List.of(true, "text"), null,
                TestCall.MAX_LENGTH);
        TestCall.run("prelude.assert", call);
        assertThat(call.ran()).containsExactly(0, 1);
    }

    /**
     * Checks the result and the cost of one case.
     *
     * @param row case to check
     */
    private static void check(@NotNull final Row row) {
        final TestCall call = row.call();
        final BuiltinCode code = row.function().link(call);
        final String label = row.toString();
        for (int run = 0; run < 2; run++) {
            final ExecutionContext exact = context(row.steps(), row.units());
            String result;
            try {
                result = text(call.execute(code, exact));
            } catch (final XiniTrap trap) {
                assertThat(trap.location()).as(label).isEqualTo(
                        "boom".equals(trap.trapMessage().toPlainString()) ? HOST_SPAN : TestCall.SPAN);
                result = trap.code().id() + ": " + trap.trapMessage().toPlainString();
            }
            assertThat(result).as(label).isEqualTo(row.result().translateEscapes());
            assertThat(exact.stepsUsed()).as(label).isEqualTo(row.steps());
            assertThat(exact.allocationUnitsUsed()).as(label).isEqualTo(row.units());
        }
        assertThatExceptionOfType(StepLimitExceeded.class).as(label)
                .isThrownBy(() -> call.execute(code, context(row.steps() - 1L, row.units())));
        if (row.units() > 0L) {
            assertThatExceptionOfType(AllocationLimitExceeded.class).as(label)
                    .isThrownBy(() -> call.execute(code, context(row.steps(), row.units() - 1L)));
        }
    }

    /**
     * Reads the cases.
     *
     * @return the cases in their order
     */
    @NotNull
    private static List<Row> rows() {
        return CASES.lines().map(line -> {
            final String[] parts = line.split("~", -1);
            assertThat(parts).as(line).hasSize(5);
            return new Row(parts[0].strip(), parts[1].strip(), parts[2].strip(), Long.parseLong(parts[3].strip()),
                    Long.parseLong(parts[4].strip()));
        }).toList();
    }

    /**
     * Creates a context with limits for steps and units.
     *
     * @param steps step limit
     * @param units allocation limit
     * @return fresh context
     */
    @NotNull
    private static ExecutionContext context(final long steps, final long units) {
        return ExecutionContext.builder().limits(ExecutionLimits.DEFAULTS.withMaxSteps(steps)
                .withMaxAllocationUnits(units)).build();
    }

    /**
     * Reads a type.
     *
     * @param name name of the type; {@code voltage} is a quantity over {@code int}
     * @return the type
     */
    @NotNull
    private static CheckType type(@NotNull final String name) {
        final int bracket = name.indexOf('<');
        if (bracket > 0) {
            final String inner = name.substring(bracket + 1, name.length() - 1);
            return switch (name.substring(0, bracket)) {
                case "list" -> CheckType.listOf(type(inner));
                case "option" -> CheckType.optionalOf(type(inner));
                case "map" -> CheckType.mapOf(type(inner.substring(0, inner.indexOf(','))),
                        type(inner.substring(inner.indexOf(',') + 1)));
                default -> CheckType.resultOf(type(inner.substring(0, inner.indexOf(','))),
                        type(inner.substring(inner.indexOf(',') + 1)));
            };
        }
        if (name.startsWith("fn.")) {
            return Objects.requireNonNull(HOSTS.get(name.substring(3)), name).type();
        }
        return switch (name) {
            case "unit" -> CheckType.UNIT;
            case "section" -> CheckType.SECTION;
            case "list" -> CheckType.listOf(CheckType.INT);
            case "voltage" -> CheckType.of(
                    XiniType.quantity("Voltage", XiniType.INT, List.of(XiniUnit.of("mV", 1L))));
            case "i8", "i16", "i32", "i64", "u8", "u16", "u32", "u64" -> CheckType.of(XiniType.sized(
                    Integer.parseInt(name.substring(1)), name.charAt(0) == 'i'));
            default -> CheckType.of(Objects.requireNonNull(XiniType.builtIn(name), name));
        };
    }

    /**
     * Reads a value of a type as a composite holds it.
     *
     * @param name name of the type
     * @param text text of the value
     * @return the value
     */
    @NotNull
    private static Object value(@NotNull final String name, @NotNull final String text) {
        final int bracket = name.indexOf('<');
        if (bracket > 0) {
            return composite(name.substring(0, bracket), name.substring(bracket + 1, name.length() - 1), text);
        }
        if (name.startsWith("fn.")) {
            return Objects.requireNonNull(HOSTS.get(name.substring(3)), name).function();
        }
        return switch (name) {
            case "unit" -> XiniVariant.unit();
            case "section" -> new SectionRef(Objects.requireNonNull(XiniPath.tryParse(text), text), SECTIONS);
            case "list" -> XiniList.empty();
            case "string" -> text.translateEscapes();
            case "char" -> Long.parseLong(text.substring(2), 16);
            case "boolean" -> Boolean.valueOf(text);
            case "float", "double" -> Double.valueOf(text);
            case "bigint" -> new XiniValue.Int(new BigInteger(text), XiniType.BIGINT, false, null);
            case "decimal" -> new XiniValue.Decimal(new BigDecimal(text), null);
            case "date" -> temporal(LocalDate.parse(text), XiniType.DATE);
            case "time" -> temporal(LocalTime.parse(text), XiniType.TIME);
            case "datetime" -> temporal(LocalDateTime.parse(text), XiniType.DATETIME);
            case "offsetdatetime" -> temporal(OffsetDateTime.parse(text), XiniType.OFFSET_DATETIME);
            case "path", "uri" -> new XiniValue.Typed(Objects.requireNonNull(XiniType.builtIn(name), name), text, null);
            case "period" -> new XiniValue.PeriodValue(Period.parse(text), null);
            default -> new BigInteger(text).longValue();
        };
    }

    /**
     * Reads a list, an optional value or a result.
     *
     * @param name name of the type without its arguments
     * @param inner the type arguments
     * @param text elements between {@code |}, or a constructor and its value
     * @return the value
     */
    @NotNull
    private static Object composite(@NotNull final String name, @NotNull final String inner,
                                    @NotNull final String text) {
        final ExecutionContext context = ExecutionContext.builder().build();
        if ("map".equals(name)) {
            final String key = inner.substring(0, inner.indexOf(','));
            final String entry = inner.substring(inner.indexOf(',') + 1);
            final List<Object> keys = new ArrayList<>();
            final List<Object> values = new ArrayList<>();
            if (!text.isEmpty()) {
                for (final String pair : text.split("\\|")) {
                    keys.add(value(key, pair.substring(0, pair.indexOf('='))));
                    values.add(value(entry, pair.substring(pair.indexOf('=') + 1)));
                }
            }
            return XiniMap.of(context, TestCall.MAX_LENGTH, keys, values);
        }
        if ("list".equals(name)) {
            return text.isEmpty() ? XiniList.empty() : XiniList.of(context, TestCall.MAX_LENGTH,
                    Arrays.stream(text.split("\\|")).map(element -> value(inner, element)).toList());
        }
        final int space = text.indexOf(' ');
        final String first = inner.contains(",") ? inner.substring(0, inner.indexOf(',')) : inner;
        return switch (space < 0 ? text : text.substring(0, space)) {
            case "None" -> XiniVariant.none();
            case "Some" -> XiniVariant.some(context, value(first, text.substring(space + 1)));
            case "Ok" -> XiniVariant.ok(context, value(first, text.substring(space + 1)));
            default -> XiniVariant.err(context, value(inner.substring(inner.indexOf(',') + 1),
                    text.substring(space + 1)));
        };
    }

    /**
     * Creates a date or a time.
     *
     * @param value the value
     * @param type its type
     * @return the value as scripts hold it
     */
    @NotNull
    private static XiniValue temporal(@NotNull final TemporalAccessor value, @NotNull final XiniType type) {
        return new XiniValue.Temporal(value, type, null);
    }

    /**
     * Writes a result.
     *
     * @param value result as a composite holds it
     * @return its text
     */
    @NotNull
    private static String text(@NotNull final Object value) {
        return switch (value) {
            case final XiniVariant variant when variant.isNone() -> "None";
            case final XiniVariant variant when variant.isSome() -> "Some(" + text(variant.field(0)) + ")";
            case final XiniVariant variant when variant.isOk() -> "Ok(" + text(variant.field(0)) + ")";
            case final XiniVariant variant when variant.isErr() -> "Err(" + text(variant.field(0)) + ")";
            case final XiniList list -> list.asList().stream().map(BuiltinRowsTest::text)
                    .collect(Collectors.joining("|", "[", "]"));
            case final XiniMap map -> IntStream.range(0, map.size())
                    .mapToObj(index -> text(map.keyAt(index)) + "=" + text(map.valueAt(index)))
                    .collect(Collectors.joining("|", "{", "}"));
            case final XiniVariant variant when variant != XiniVariant.unit()
                    && variant.family() == XiniVariant.Family.TUPLE ->
                    "(" + text(variant.field(0)) + "," + text(variant.field(1)) + ")";
            case final XiniVariant variant when variant.family() == XiniVariant.Family.DYNAMIC ->
                    variant.name() + "(" + text(variant.field(0)) + ")";
            case final XiniVariant variant -> {
                assertThat(variant).isSameAs(XiniVariant.unit());
                yield "()";
            }
            case final XiniValue.Int integer -> integer.value().toString();
            case final XiniValue.Decimal decimal -> decimal.value().toString();
            case final XiniValue.Temporal temporal -> temporal.value().toString();
            default -> value.toString();
        };
    }

    /**
     * Creates a function an argument can name.
     *
     * @param name name after {@code fn.}
     * @param parameters types of the parameters
     * @param result type of the result
     * @param body computes the result of the boxed arguments
     * @return the entry of {@link #HOSTS}
     */
    @NotNull
    private static Map.Entry<String, Host> host(@NotNull final String name, @NotNull final List<CheckType> parameters,
                                                @NotNull final CheckType result,
                                                @NotNull final Function<Object[], Object> body) {
        final GuestFunction function = (context, arguments) -> {
            assertThat(arguments).hasSize(parameters.size());
            context.step(1L);
            return body.apply(arguments);
        };
        return Map.entry(name, new Host(CheckType.functionOf(parameters, result), function));
    }

    /**
     * Holds a function an argument can name.
     *
     * @param type its type
     * @param function the function
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Host(@NotNull CheckType type, @NotNull GuestFunction function) {
    }

    /**
     * Holds one case.
     *
     * @param target name of the function and its type argument
     * @param arguments arguments of the call
     * @param result text of the result or the trap
     * @param steps exact steps
     * @param units exact allocation units
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Row(@NotNull String target, @NotNull String arguments, @NotNull String result, long steps,
                       long units) {

        /**
         * Returns the name of the function.
         *
         * @return name without the type argument
         */
        @NotNull
        private String name() {
            final int bracket = this.target.indexOf('<');
            return bracket < 0 ? this.target : this.target.substring(0, bracket);
        }

        /**
         * Returns the row of the standard table.
         *
         * @return registered function
         */
        @NotNull
        private BuiltinFunction function() {
            return Objects.requireNonNull(BuiltinTable.standard().find(this.name()), this.name());
        }

        /**
         * Creates the call.
         *
         * @return call with constant arguments
         */
        @NotNull
        private TestCall call() {
            final int bracket = this.target.indexOf('<');
            final List<CheckType> types = new ArrayList<>();
            final List<Object> values = new ArrayList<>();
            if (!this.arguments.isEmpty()) {
                Arrays.stream(this.arguments.split(";", -1)).map(String::strip).forEach(argument -> {
                    final int space = argument.indexOf(' ');
                    final String name = space < 0 ? argument : argument.substring(0, space);
                    types.add(type(name));
                    values.add(value(name, space < 0 ? "" : argument.substring(space + 1)));
                });
            }
            return new TestCall(types, values,
                    bracket < 0 ? null : type(this.target.substring(bracket + 1, this.target.length() - 1)),
                    TestCall.MAX_LENGTH);
        }
    }
}
