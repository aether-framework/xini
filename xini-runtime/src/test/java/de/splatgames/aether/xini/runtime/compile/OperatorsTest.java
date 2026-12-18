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

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.time.temporal.TemporalAccessor;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

/**
 * Verifies the value or trap of every operator on every operand type.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OperatorsTest {

    @ParameterizedTest(name = "{0}: {1}")
    @DisplayName("an integer operator yields its exact value or trap")
    @CsvSource(delimiter = '~', textBlock = """
            i8 ~ 127 + 0 ~ 127
            i8 ~ 127 + 1 ~ XINI3001
            i8 ~ 127 +% 1 ~ -128
            i8 ~ 127 +| 1 ~ 127
            i8 ~ 3 + 4 ~ 7
            i8 ~ 3 +% 4 ~ 7
            i8 ~ 3 +| 4 ~ 7
            i8 ~ -128 - 0 ~ -128
            i8 ~ -128 - 1 ~ XINI3001
            i8 ~ -128 -% 1 ~ 127
            i8 ~ -128 -| 1 ~ -128
            i8 ~ 9 - 4 ~ 5
            i8 ~ 9 -% 4 ~ 5
            i8 ~ 9 -| 4 ~ 5
            i8 ~ 127 * 1 ~ 127
            i8 ~ 127 * 2 ~ XINI3001
            i8 ~ 127 *% 2 ~ -2
            i8 ~ 127 *| 2 ~ 127
            i8 ~ 6 * 7 ~ 42
            i8 ~ 6 *% 7 ~ 42
            i8 ~ 6 *| 7 ~ 42
            i8 ~ 7 / 2 ~ 3
            i8 ~ 7 % 2 ~ 1
            i8 ~ 127 / 1 ~ 127
            i8 ~ 127 / 127 ~ 1
            i8 ~ 127 % 127 ~ 0
            i8 ~ 1 / 0 ~ XINI3002
            i8 ~ 1 % 0 ~ XINI3002
            i8 ~ 6 & 3 ~ 2
            i8 ~ 6 | 3 ~ 7
            i8 ~ 6 ^ 3 ~ 5
            i8 ~ 127 & -128 ~ 0
            i8 ~ 127 ^ 127 ~ 0
            i8 ~ 1 << 0 ~ 1
            i8 ~ 1 << 7 ~ -128
            i8 ~ 1 << 8 ~ XINI3003
            i8 ~ 1 << -1 ~ XINI3003
            i8 ~ 127 >> 0 ~ 127
            i8 ~ 127 >> 7 ~ 0
            i8 ~ 1 >> 8 ~ XINI3003
            i8 ~ 1 >> -1 ~ XINI3003
            i8 ~ -128 < 127 ~ true
            i8 ~ -128 > 127 ~ false
            i8 ~ 127 <= 127 ~ true
            i8 ~ -128 >= 127 ~ false
            i8 ~ 127 == 127 ~ true
            i8 ~ 127 != 127 ~ false
            i8 ~ -128 == 127 ~ false
            i8 ~ 1 != 2 ~ true
            i8 ~ 2 >= 2 ~ true
            i8 ~ 2 < 2 ~ false
            i8 ~ -128 * -1 ~ XINI3001
            i8 ~ -128 *| -1 ~ 127
            i8 ~ -128 *% -1 ~ -128
            i8 ~ -128 * 2 ~ XINI3001
            i8 ~ -128 / -1 ~ XINI3001
            i8 ~ -128 % -1 ~ 0
            i8 ~ -7 / 2 ~ -3
            i8 ~ -7 % 2 ~ -1
            i8 ~ 7 % -2 ~ 1
            i8 ~ -1 >> 7 ~ -1
            i8 ~ -8 >> 1 ~ -4
            i8 ~ 127 | -128 ~ -1
            i16 ~ 32767 + 0 ~ 32767
            i16 ~ 32767 + 1 ~ XINI3001
            i16 ~ 32767 +% 1 ~ -32768
            i16 ~ 32767 +| 1 ~ 32767
            i16 ~ 3 + 4 ~ 7
            i16 ~ 3 +% 4 ~ 7
            i16 ~ 3 +| 4 ~ 7
            i16 ~ -32768 - 0 ~ -32768
            i16 ~ -32768 - 1 ~ XINI3001
            i16 ~ -32768 -% 1 ~ 32767
            i16 ~ -32768 -| 1 ~ -32768
            i16 ~ 9 - 4 ~ 5
            i16 ~ 9 -% 4 ~ 5
            i16 ~ 9 -| 4 ~ 5
            i16 ~ 32767 * 1 ~ 32767
            i16 ~ 32767 * 2 ~ XINI3001
            i16 ~ 32767 *% 2 ~ -2
            i16 ~ 32767 *| 2 ~ 32767
            i16 ~ 6 * 7 ~ 42
            i16 ~ 6 *% 7 ~ 42
            i16 ~ 6 *| 7 ~ 42
            i16 ~ 7 / 2 ~ 3
            i16 ~ 7 % 2 ~ 1
            i16 ~ 32767 / 1 ~ 32767
            i16 ~ 32767 / 32767 ~ 1
            i16 ~ 32767 % 32767 ~ 0
            i16 ~ 1 / 0 ~ XINI3002
            i16 ~ 1 % 0 ~ XINI3002
            i16 ~ 6 & 3 ~ 2
            i16 ~ 6 | 3 ~ 7
            i16 ~ 6 ^ 3 ~ 5
            i16 ~ 32767 & -32768 ~ 0
            i16 ~ 32767 ^ 32767 ~ 0
            i16 ~ 1 << 0 ~ 1
            i16 ~ 1 << 15 ~ -32768
            i16 ~ 1 << 16 ~ XINI3003
            i16 ~ 1 << -1 ~ XINI3003
            i16 ~ 32767 >> 0 ~ 32767
            i16 ~ 32767 >> 15 ~ 0
            i16 ~ 1 >> 16 ~ XINI3003
            i16 ~ 1 >> -1 ~ XINI3003
            i16 ~ -32768 < 32767 ~ true
            i16 ~ -32768 > 32767 ~ false
            i16 ~ 32767 <= 32767 ~ true
            i16 ~ -32768 >= 32767 ~ false
            i16 ~ 32767 == 32767 ~ true
            i16 ~ 32767 != 32767 ~ false
            i16 ~ -32768 == 32767 ~ false
            i16 ~ 1 != 2 ~ true
            i16 ~ 2 >= 2 ~ true
            i16 ~ 2 < 2 ~ false
            i16 ~ -32768 * -1 ~ XINI3001
            i16 ~ -32768 *| -1 ~ 32767
            i16 ~ -32768 *% -1 ~ -32768
            i16 ~ -32768 * 2 ~ XINI3001
            i16 ~ -32768 / -1 ~ XINI3001
            i16 ~ -32768 % -1 ~ 0
            i16 ~ -7 / 2 ~ -3
            i16 ~ -7 % 2 ~ -1
            i16 ~ 7 % -2 ~ 1
            i16 ~ -1 >> 15 ~ -1
            i16 ~ -8 >> 1 ~ -4
            i16 ~ 32767 | -32768 ~ -1
            int ~ 2147483647 + 0 ~ 2147483647
            int ~ 2147483647 + 1 ~ XINI3001
            int ~ 2147483647 +% 1 ~ -2147483648
            int ~ 2147483647 +| 1 ~ 2147483647
            int ~ 3 + 4 ~ 7
            int ~ 3 +% 4 ~ 7
            int ~ 3 +| 4 ~ 7
            int ~ -2147483648 - 0 ~ -2147483648
            int ~ -2147483648 - 1 ~ XINI3001
            int ~ -2147483648 -% 1 ~ 2147483647
            int ~ -2147483648 -| 1 ~ -2147483648
            int ~ 9 - 4 ~ 5
            int ~ 9 -% 4 ~ 5
            int ~ 9 -| 4 ~ 5
            int ~ 2147483647 * 1 ~ 2147483647
            int ~ 2147483647 * 2 ~ XINI3001
            int ~ 2147483647 *% 2 ~ -2
            int ~ 2147483647 *| 2 ~ 2147483647
            int ~ 6 * 7 ~ 42
            int ~ 6 *% 7 ~ 42
            int ~ 6 *| 7 ~ 42
            int ~ 7 / 2 ~ 3
            int ~ 7 % 2 ~ 1
            int ~ 2147483647 / 1 ~ 2147483647
            int ~ 2147483647 / 2147483647 ~ 1
            int ~ 2147483647 % 2147483647 ~ 0
            int ~ 1 / 0 ~ XINI3002
            int ~ 1 % 0 ~ XINI3002
            int ~ 6 & 3 ~ 2
            int ~ 6 | 3 ~ 7
            int ~ 6 ^ 3 ~ 5
            int ~ 2147483647 & -2147483648 ~ 0
            int ~ 2147483647 ^ 2147483647 ~ 0
            int ~ 1 << 0 ~ 1
            int ~ 1 << 31 ~ -2147483648
            int ~ 1 << 32 ~ XINI3003
            int ~ 1 << -1 ~ XINI3003
            int ~ 2147483647 >> 0 ~ 2147483647
            int ~ 2147483647 >> 31 ~ 0
            int ~ 1 >> 32 ~ XINI3003
            int ~ 1 >> -1 ~ XINI3003
            int ~ -2147483648 < 2147483647 ~ true
            int ~ -2147483648 > 2147483647 ~ false
            int ~ 2147483647 <= 2147483647 ~ true
            int ~ -2147483648 >= 2147483647 ~ false
            int ~ 2147483647 == 2147483647 ~ true
            int ~ 2147483647 != 2147483647 ~ false
            int ~ -2147483648 == 2147483647 ~ false
            int ~ 1 != 2 ~ true
            int ~ 2 >= 2 ~ true
            int ~ 2 < 2 ~ false
            int ~ -2147483648 * -1 ~ XINI3001
            int ~ -2147483648 *| -1 ~ 2147483647
            int ~ -2147483648 *% -1 ~ -2147483648
            int ~ -2147483648 * 2 ~ XINI3001
            int ~ -2147483648 / -1 ~ XINI3001
            int ~ -2147483648 % -1 ~ 0
            int ~ -7 / 2 ~ -3
            int ~ -7 % 2 ~ -1
            int ~ 7 % -2 ~ 1
            int ~ -1 >> 31 ~ -1
            int ~ -8 >> 1 ~ -4
            int ~ 2147483647 | -2147483648 ~ -1
            long ~ 9223372036854775807 + 0 ~ 9223372036854775807
            long ~ 9223372036854775807 + 1 ~ XINI3001
            long ~ 9223372036854775807 +% 1 ~ -9223372036854775808
            long ~ 9223372036854775807 +| 1 ~ 9223372036854775807
            long ~ 3 + 4 ~ 7
            long ~ 3 +% 4 ~ 7
            long ~ 3 +| 4 ~ 7
            long ~ -9223372036854775808 - 0 ~ -9223372036854775808
            long ~ -9223372036854775808 - 1 ~ XINI3001
            long ~ -9223372036854775808 -% 1 ~ 9223372036854775807
            long ~ -9223372036854775808 -| 1 ~ -9223372036854775808
            long ~ 9 - 4 ~ 5
            long ~ 9 -% 4 ~ 5
            long ~ 9 -| 4 ~ 5
            long ~ 9223372036854775807 * 1 ~ 9223372036854775807
            long ~ 9223372036854775807 * 2 ~ XINI3001
            long ~ 9223372036854775807 *% 2 ~ -2
            long ~ 9223372036854775807 *| 2 ~ 9223372036854775807
            long ~ 6 * 7 ~ 42
            long ~ 6 *% 7 ~ 42
            long ~ 6 *| 7 ~ 42
            long ~ 7 / 2 ~ 3
            long ~ 7 % 2 ~ 1
            long ~ 9223372036854775807 / 1 ~ 9223372036854775807
            long ~ 9223372036854775807 / 9223372036854775807 ~ 1
            long ~ 9223372036854775807 % 9223372036854775807 ~ 0
            long ~ 1 / 0 ~ XINI3002
            long ~ 1 % 0 ~ XINI3002
            long ~ 6 & 3 ~ 2
            long ~ 6 | 3 ~ 7
            long ~ 6 ^ 3 ~ 5
            long ~ 9223372036854775807 & -9223372036854775808 ~ 0
            long ~ 9223372036854775807 ^ 9223372036854775807 ~ 0
            long ~ 1 << 0 ~ 1
            long ~ 1 << 63 ~ -9223372036854775808
            long ~ 1 << 64 ~ XINI3003
            long ~ 1 << -1 ~ XINI3003
            long ~ 9223372036854775807 >> 0 ~ 9223372036854775807
            long ~ 9223372036854775807 >> 63 ~ 0
            long ~ 1 >> 64 ~ XINI3003
            long ~ 1 >> -1 ~ XINI3003
            long ~ -9223372036854775808 < 9223372036854775807 ~ true
            long ~ -9223372036854775808 > 9223372036854775807 ~ false
            long ~ 9223372036854775807 <= 9223372036854775807 ~ true
            long ~ -9223372036854775808 >= 9223372036854775807 ~ false
            long ~ 9223372036854775807 == 9223372036854775807 ~ true
            long ~ 9223372036854775807 != 9223372036854775807 ~ false
            long ~ -9223372036854775808 == 9223372036854775807 ~ false
            long ~ 1 != 2 ~ true
            long ~ 2 >= 2 ~ true
            long ~ 2 < 2 ~ false
            long ~ -9223372036854775808 * -1 ~ XINI3001
            long ~ -9223372036854775808 *| -1 ~ 9223372036854775807
            long ~ -9223372036854775808 *% -1 ~ -9223372036854775808
            long ~ -9223372036854775808 * 2 ~ XINI3001
            long ~ -9223372036854775808 / -1 ~ XINI3001
            long ~ -9223372036854775808 % -1 ~ 0
            long ~ -7 / 2 ~ -3
            long ~ -7 % 2 ~ -1
            long ~ 7 % -2 ~ 1
            long ~ -1 >> 63 ~ -1
            long ~ -8 >> 1 ~ -4
            long ~ 9223372036854775807 | -9223372036854775808 ~ -1
            u8 ~ 255 + 0 ~ 255
            u8 ~ 255 + 1 ~ XINI3001
            u8 ~ 255 +% 1 ~ 0
            u8 ~ 255 +| 1 ~ 255
            u8 ~ 3 + 4 ~ 7
            u8 ~ 3 +% 4 ~ 7
            u8 ~ 3 +| 4 ~ 7
            u8 ~ 0 - 0 ~ 0
            u8 ~ 0 - 1 ~ XINI3001
            u8 ~ 0 -% 1 ~ 255
            u8 ~ 0 -| 1 ~ 0
            u8 ~ 9 - 4 ~ 5
            u8 ~ 9 -% 4 ~ 5
            u8 ~ 9 -| 4 ~ 5
            u8 ~ 255 * 1 ~ 255
            u8 ~ 255 * 2 ~ XINI3001
            u8 ~ 255 *% 2 ~ 254
            u8 ~ 255 *| 2 ~ 255
            u8 ~ 6 * 7 ~ 42
            u8 ~ 6 *% 7 ~ 42
            u8 ~ 6 *| 7 ~ 42
            u8 ~ 7 / 2 ~ 3
            u8 ~ 7 % 2 ~ 1
            u8 ~ 255 / 1 ~ 255
            u8 ~ 255 / 255 ~ 1
            u8 ~ 255 % 255 ~ 0
            u8 ~ 1 / 0 ~ XINI3002
            u8 ~ 1 % 0 ~ XINI3002
            u8 ~ 6 & 3 ~ 2
            u8 ~ 6 | 3 ~ 7
            u8 ~ 6 ^ 3 ~ 5
            u8 ~ 255 & 0 ~ 0
            u8 ~ 255 ^ 255 ~ 0
            u8 ~ 1 << 0 ~ 1
            u8 ~ 1 << 7 ~ 128
            u8 ~ 1 << 8 ~ XINI3003
            u8 ~ 1 << -1 ~ XINI3003
            u8 ~ 255 >> 0 ~ 255
            u8 ~ 255 >> 7 ~ 1
            u8 ~ 1 >> 8 ~ XINI3003
            u8 ~ 1 >> -1 ~ XINI3003
            u8 ~ 0 < 255 ~ true
            u8 ~ 0 > 255 ~ false
            u8 ~ 255 <= 255 ~ true
            u8 ~ 0 >= 255 ~ false
            u8 ~ 255 == 255 ~ true
            u8 ~ 255 != 255 ~ false
            u8 ~ 0 == 255 ~ false
            u8 ~ 1 != 2 ~ true
            u8 ~ 2 >= 2 ~ true
            u8 ~ 2 < 2 ~ false
            u16 ~ 65535 + 0 ~ 65535
            u16 ~ 65535 + 1 ~ XINI3001
            u16 ~ 65535 +% 1 ~ 0
            u16 ~ 65535 +| 1 ~ 65535
            u16 ~ 3 + 4 ~ 7
            u16 ~ 3 +% 4 ~ 7
            u16 ~ 3 +| 4 ~ 7
            u16 ~ 0 - 0 ~ 0
            u16 ~ 0 - 1 ~ XINI3001
            u16 ~ 0 -% 1 ~ 65535
            u16 ~ 0 -| 1 ~ 0
            u16 ~ 9 - 4 ~ 5
            u16 ~ 9 -% 4 ~ 5
            u16 ~ 9 -| 4 ~ 5
            u16 ~ 65535 * 1 ~ 65535
            u16 ~ 65535 * 2 ~ XINI3001
            u16 ~ 65535 *% 2 ~ 65534
            u16 ~ 65535 *| 2 ~ 65535
            u16 ~ 6 * 7 ~ 42
            u16 ~ 6 *% 7 ~ 42
            u16 ~ 6 *| 7 ~ 42
            u16 ~ 7 / 2 ~ 3
            u16 ~ 7 % 2 ~ 1
            u16 ~ 65535 / 1 ~ 65535
            u16 ~ 65535 / 65535 ~ 1
            u16 ~ 65535 % 65535 ~ 0
            u16 ~ 1 / 0 ~ XINI3002
            u16 ~ 1 % 0 ~ XINI3002
            u16 ~ 6 & 3 ~ 2
            u16 ~ 6 | 3 ~ 7
            u16 ~ 6 ^ 3 ~ 5
            u16 ~ 65535 & 0 ~ 0
            u16 ~ 65535 ^ 65535 ~ 0
            u16 ~ 1 << 0 ~ 1
            u16 ~ 1 << 15 ~ 32768
            u16 ~ 1 << 16 ~ XINI3003
            u16 ~ 1 << -1 ~ XINI3003
            u16 ~ 65535 >> 0 ~ 65535
            u16 ~ 65535 >> 15 ~ 1
            u16 ~ 1 >> 16 ~ XINI3003
            u16 ~ 1 >> -1 ~ XINI3003
            u16 ~ 0 < 65535 ~ true
            u16 ~ 0 > 65535 ~ false
            u16 ~ 65535 <= 65535 ~ true
            u16 ~ 0 >= 65535 ~ false
            u16 ~ 65535 == 65535 ~ true
            u16 ~ 65535 != 65535 ~ false
            u16 ~ 0 == 65535 ~ false
            u16 ~ 1 != 2 ~ true
            u16 ~ 2 >= 2 ~ true
            u16 ~ 2 < 2 ~ false
            u32 ~ 4294967295 + 0 ~ 4294967295
            u32 ~ 4294967295 + 1 ~ XINI3001
            u32 ~ 4294967295 +% 1 ~ 0
            u32 ~ 4294967295 +| 1 ~ 4294967295
            u32 ~ 3 + 4 ~ 7
            u32 ~ 3 +% 4 ~ 7
            u32 ~ 3 +| 4 ~ 7
            u32 ~ 0 - 0 ~ 0
            u32 ~ 0 - 1 ~ XINI3001
            u32 ~ 0 -% 1 ~ 4294967295
            u32 ~ 0 -| 1 ~ 0
            u32 ~ 9 - 4 ~ 5
            u32 ~ 9 -% 4 ~ 5
            u32 ~ 9 -| 4 ~ 5
            u32 ~ 4294967295 * 1 ~ 4294967295
            u32 ~ 4294967295 * 2 ~ XINI3001
            u32 ~ 4294967295 *% 2 ~ 4294967294
            u32 ~ 4294967295 *| 2 ~ 4294967295
            u32 ~ 6 * 7 ~ 42
            u32 ~ 6 *% 7 ~ 42
            u32 ~ 6 *| 7 ~ 42
            u32 ~ 7 / 2 ~ 3
            u32 ~ 7 % 2 ~ 1
            u32 ~ 4294967295 / 1 ~ 4294967295
            u32 ~ 4294967295 / 4294967295 ~ 1
            u32 ~ 4294967295 % 4294967295 ~ 0
            u32 ~ 1 / 0 ~ XINI3002
            u32 ~ 1 % 0 ~ XINI3002
            u32 ~ 6 & 3 ~ 2
            u32 ~ 6 | 3 ~ 7
            u32 ~ 6 ^ 3 ~ 5
            u32 ~ 4294967295 & 0 ~ 0
            u32 ~ 4294967295 ^ 4294967295 ~ 0
            u32 ~ 1 << 0 ~ 1
            u32 ~ 1 << 31 ~ 2147483648
            u32 ~ 1 << 32 ~ XINI3003
            u32 ~ 1 << -1 ~ XINI3003
            u32 ~ 4294967295 >> 0 ~ 4294967295
            u32 ~ 4294967295 >> 31 ~ 1
            u32 ~ 1 >> 32 ~ XINI3003
            u32 ~ 1 >> -1 ~ XINI3003
            u32 ~ 0 < 4294967295 ~ true
            u32 ~ 0 > 4294967295 ~ false
            u32 ~ 4294967295 <= 4294967295 ~ true
            u32 ~ 0 >= 4294967295 ~ false
            u32 ~ 4294967295 == 4294967295 ~ true
            u32 ~ 4294967295 != 4294967295 ~ false
            u32 ~ 0 == 4294967295 ~ false
            u32 ~ 1 != 2 ~ true
            u32 ~ 2 >= 2 ~ true
            u32 ~ 2 < 2 ~ false
            u64 ~ 18446744073709551615 + 0 ~ 18446744073709551615
            u64 ~ 18446744073709551615 + 1 ~ XINI3001
            u64 ~ 18446744073709551615 +% 1 ~ 0
            u64 ~ 18446744073709551615 +| 1 ~ 18446744073709551615
            u64 ~ 3 + 4 ~ 7
            u64 ~ 3 +% 4 ~ 7
            u64 ~ 3 +| 4 ~ 7
            u64 ~ 0 - 0 ~ 0
            u64 ~ 0 - 1 ~ XINI3001
            u64 ~ 0 -% 1 ~ 18446744073709551615
            u64 ~ 0 -| 1 ~ 0
            u64 ~ 9 - 4 ~ 5
            u64 ~ 9 -% 4 ~ 5
            u64 ~ 9 -| 4 ~ 5
            u64 ~ 18446744073709551615 * 1 ~ 18446744073709551615
            u64 ~ 18446744073709551615 * 2 ~ XINI3001
            u64 ~ 18446744073709551615 *% 2 ~ 18446744073709551614
            u64 ~ 18446744073709551615 *| 2 ~ 18446744073709551615
            u64 ~ 6 * 7 ~ 42
            u64 ~ 6 *% 7 ~ 42
            u64 ~ 6 *| 7 ~ 42
            u64 ~ 7 / 2 ~ 3
            u64 ~ 7 % 2 ~ 1
            u64 ~ 18446744073709551615 / 1 ~ 18446744073709551615
            u64 ~ 18446744073709551615 / 18446744073709551615 ~ 1
            u64 ~ 18446744073709551615 % 18446744073709551615 ~ 0
            u64 ~ 1 / 0 ~ XINI3002
            u64 ~ 1 % 0 ~ XINI3002
            u64 ~ 6 & 3 ~ 2
            u64 ~ 6 | 3 ~ 7
            u64 ~ 6 ^ 3 ~ 5
            u64 ~ 18446744073709551615 & 0 ~ 0
            u64 ~ 18446744073709551615 ^ 18446744073709551615 ~ 0
            u64 ~ 1 << 0 ~ 1
            u64 ~ 1 << 63 ~ 9223372036854775808
            u64 ~ 1 << 64 ~ XINI3003
            u64 ~ 1 << -1 ~ XINI3003
            u64 ~ 18446744073709551615 >> 0 ~ 18446744073709551615
            u64 ~ 18446744073709551615 >> 63 ~ 1
            u64 ~ 1 >> 64 ~ XINI3003
            u64 ~ 1 >> -1 ~ XINI3003
            u64 ~ 0 < 18446744073709551615 ~ true
            u64 ~ 0 > 18446744073709551615 ~ false
            u64 ~ 18446744073709551615 <= 18446744073709551615 ~ true
            u64 ~ 0 >= 18446744073709551615 ~ false
            u64 ~ 18446744073709551615 == 18446744073709551615 ~ true
            u64 ~ 18446744073709551615 != 18446744073709551615 ~ false
            u64 ~ 0 == 18446744073709551615 ~ false
            u64 ~ 1 != 2 ~ true
            u64 ~ 2 >= 2 ~ true
            u64 ~ 2 < 2 ~ false
            """)
    void computesIntegers(@NotNull final String type, @NotNull final String operation,
                          @NotNull final String expected) {
        final String[] parts = operation.split(" ");
        final boolean shift = parts[1].equals("<<") || parts[1].equals(">>");
        final boolean comparison = expected.equals("true") || expected.equals("false");

        assertThat(CompileSupport.run(comparison ? "boolean" : type, "let a: " + type + " = " + parts[0] + "; let b: "
                + (shift ? "int" : type) + " = " + parts[2] + "; a " + parts[1] + " b")).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}: {1}")
    @DisplayName("negation and complement follow the type of the operand")
    @CsvSource(delimiter = '~', textBlock = """
            i8 ~ -5 ~ let a: i8 = 5; -a
            i8 ~ XINI3001 ~ let a: i8 = -128; -a
            long ~ XINI3001 ~ let a: long = -9223372036854775808; -a
            i8 ~ -1 ~ let a: i8 = 0; !a
            int ~ -8 ~ let a = 7; !a
            u8 ~ 255 ~ let a: u8 = 0; !a
            u16 ~ 65528 ~ let a: u16 = 7; !a
            u64 ~ 18446744073709551615 ~ let a: u64 = 0; !a
            boolean ~ false ~ let a = true; !a
            boolean ~ true ~ let a = false; !a
            double ~ -0.0 ~ let a = 0.0; -a
            double ~ -2.5 ~ let a = 2.5; -a
            float ~ -2.5 ~ let a: float = 2.5; -a
            """)
    void computesUnaries(@NotNull final String type, @NotNull final String expected, @NotNull final String body) {
        assertThat(CompileSupport.run(type, body)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{1} << {2}: {0}")
    @DisplayName("a shift count keeps its own type")
    @CsvSource({"u8, 1, 3, 8", "u64, 1, 3, 8", "long, 1, 31, -2147483648", "long, 1, 32, XINI3003",
            "i8, 1, -1, XINI3003", "u64, 1, 18446744073709551615, XINI3003"})
    void shiftsByEveryCountType(@NotNull final String countType, @NotNull final String value,
                                @NotNull final String count, @NotNull final String expected) {
        assertThat(CompileSupport.run("int", "let a = " + value + "; let n: " + countType + " = " + count
                + "; a << n")).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0}: {1}")
    @DisplayName("floating-point arithmetic rounds to its own type after each operation and never traps")
    @CsvSource(delimiter = '~', textBlock = """
            double ~ 0.1 + 0.2 ~ 0.30000000000000004
            double ~ 1.5 - 4.0 ~ -2.5
            double ~ 1.5 * 4.0 ~ 6.0
            double ~ 1.0 / 4.0 ~ 0.25
            double ~ -7.5 % 2.0 ~ -1.5
            double ~ 16777216.0 + 1.0 ~ 1.6777217E7
            float ~ 16777216.0 + 1.0 ~ 1.6777216E7
            float ~ 1.5 - 4.0 ~ -2.5
            float ~ 1.5 * 4.0 ~ 6.0
            float ~ 1.0 / 4.0 ~ 0.25
            float ~ 7.5 % 2.0 ~ 1.5
            """)
    void computesFloats(@NotNull final String type, @NotNull final String operation, @NotNull final String expected) {
        final String[] parts = operation.split(" ");

        assertThat(CompileSupport.run(type, "let a: " + type + " = " + parts[0] + "; let b: " + type + " = "
                + parts[2] + "; a " + parts[1] + " b")).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("NaN, signed zero and infinities compare as IEEE 754 says")
    @CsvSource(delimiter = '~', textBlock = """
            false ~ n == n
            true ~ n != n
            false ~ n < 1.0
            false ~ n <= 1.0
            false ~ n > 1.0
            false ~ n >= 1.0
            false ~ 1.0 >= n
            true ~ z == -z
            false ~ -z < z
            true ~ -z >= z
            true ~ 1.0 / z == i
            true ~ 1.0 / -z == -i
            true ~ i > 1.0e308
            true ~ -i < i
            true ~ i <= i
            false ~ i - i == 0.0
            true ~ 1.0 % z != 1.0 % z
            true ~ (f + 1.0) + 1.0 == f
            """)
    void comparesSpecialFloats(@NotNull final String expected, @NotNull final String expression) {
        assertThat(CompileSupport.run("boolean", "let z = 0.0; let n = z / z; let i = 1.0 / z;"
                + " let f: float = 16777216.0; " + expression)).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("strings are joined and ordered by code point, booleans and unit are compared for equality")
    @CsvSource(delimiter = '~', quoteCharacter = '`', textBlock = """
            string ~ "ab" + "cd" ~ abcd
            string ~ "a" + "b" + "c" ~ abc
            boolean ~ "ab" == "a" + "b" ~ true
            boolean ~ "ab" != "ab" ~ false
            boolean ~ "a" < "b" ~ true
            boolean ~ "b" <= "a" ~ false
            boolean ~ "ab" > "a" ~ true
            boolean ~ "a" >= "a" ~ true
            boolean ~ "\\u{FFFD}" < "\\u{1F600}" ~ true
            boolean ~ true == true ~ true
            boolean ~ true == false ~ false
            boolean ~ true != false ~ true
            boolean ~ () == () ~ true
            boolean ~ () != () ~ false
            """)
    void computesTextBooleansAndUnit(@NotNull final String type, @NotNull final String expression,
                                     @NotNull final String expected) {
        assertThat(CompileSupport.run(type, expression)).isEqualTo(expected);
    }

    @Test
    @DisplayName("every ordered type has all six comparisons, and exactly one of <, == and > holds")
    void comparesValuesWithoutLiteral() {
        final Map<CheckType, XiniValue[]> pairs = Map.of(
                CheckType.CHAR, new XiniValue[] {XiniValue.ofChar('z'), XiniValue.ofChar(0x1F600)},
                CheckType.DURATION, new XiniValue[] {
                        XiniValue.of(Duration.ofNanos(-1)), XiniValue.of(Duration.ofSeconds(2))},
                CheckType.SIZE, new XiniValue[] {XiniValue.ofSize(0L), XiniValue.ofSize(Long.MAX_VALUE)},
                CheckType.of(XiniType.BIGINT), new XiniValue[] {
                        new XiniValue.Int(new BigInteger("-99999999999999999999"), XiniType.BIGINT, false, null),
                        new XiniValue.Int(new BigInteger("9"), XiniType.BIGINT, false, null)},
                CheckType.of(XiniType.DECIMAL), new XiniValue[] {
                        XiniValue.of(new BigDecimal("9.99")), XiniValue.of(new BigDecimal("10"))},
                CheckType.of(XiniType.DATE), new XiniValue[] {
                        temporal(LocalDate.of(2025, 12, 31), XiniType.DATE),
                        temporal(LocalDate.of(2026, 1, 1), XiniType.DATE)},
                CheckType.of(XiniType.TIME), new XiniValue[] {
                        temporal(LocalTime.of(9, 59), XiniType.TIME), temporal(LocalTime.of(10, 0), XiniType.TIME)},
                CheckType.of(XiniType.DATETIME), new XiniValue[] {
                        temporal(LocalDateTime.of(2025, 12, 31, 23, 59), XiniType.DATETIME),
                        temporal(LocalDateTime.of(2026, 1, 1, 0, 0), XiniType.DATETIME)},
                CheckType.of(XiniType.OFFSET_DATETIME), new XiniValue[] {
                        temporal(OffsetDateTime.parse("2026-01-01T01:30:00+02:00"), XiniType.OFFSET_DATETIME),
                        temporal(OffsetDateTime.parse("2026-01-01T00:00:00Z"), XiniType.OFFSET_DATETIME)});

        pairs.forEach((type, values) -> {
            final HirExpr low = new HirExpr.Literal(values[0], type, CompileSupport.SPAN);
            final HirExpr high = new HirExpr.Literal(values[1], type, CompileSupport.SPAN);
            assertThat(compare(low, high)).as(type.name()).isEqualTo("false true true true false false");
            assertThat(compare(high, low)).as(type.name()).isEqualTo("false true false false true true");
            assertThat(compare(low, low)).as(type.name()).isEqualTo("true false false true false true");
        });
    }

    @Test
    @DisplayName("decimals of different scales are equal, and one instant at two offsets is ordered by the local time")
    void comparesValuesWithSeveralForms() {
        assertThat(compare(
                new HirExpr.Literal(XiniValue.of(new BigDecimal("1.0")), CheckType.of(XiniType.DECIMAL),
                        CompileSupport.SPAN),
                new HirExpr.Literal(XiniValue.of(new BigDecimal("1.00")), CheckType.of(XiniType.DECIMAL),
                        CompileSupport.SPAN))).isEqualTo("true false false true false true");
        assertThat(compare(
                new HirExpr.Literal(temporal(OffsetDateTime.parse("2026-01-01T00:00:00Z"), XiniType.OFFSET_DATETIME),
                        CheckType.of(XiniType.OFFSET_DATETIME), CompileSupport.SPAN),
                new HirExpr.Literal(temporal(OffsetDateTime.parse("2026-01-01T01:00:00+01:00"),
                        XiniType.OFFSET_DATETIME), CheckType.of(XiniType.OFFSET_DATETIME), CompileSupport.SPAN)))
                .isEqualTo("false true true true false false");
    }

    @Test
    @DisplayName("a type without an order is refused by every comparison but the two of equality")
    void refusesOrderOfUnorderedTypes() {
        final HirExpr path = new HirExpr.Literal(new XiniValue.Typed(XiniType.PATH, "a", null),
                CheckType.of(XiniType.PATH), CompileSupport.SPAN);
        final HirExpr period = new HirExpr.Literal(new XiniValue.PeriodValue(Period.ofDays(1), null),
                CheckType.of(XiniType.PERIOD), CompileSupport.SPAN);
        for (final HirExpr operand : List.of(path, period, new HirExpr.Unit(CompileSupport.SPAN))) {
            for (final BinaryOperator operator : List.of(BinaryOperator.LESS, BinaryOperator.LESS_EQUAL,
                    BinaryOperator.GREATER, BinaryOperator.GREATER_EQUAL)) {
                assertThatIllegalArgumentException().isThrownBy(() -> CompileSupport.run(new HirExpr.Binary(operator,
                        operand, operand, CheckType.BOOLEAN, CompileSupport.SPAN)));
            }
            assertThat(CompileSupport.run(new HirExpr.Binary(BinaryOperator.EQUAL, operand, operand,
                    CheckType.BOOLEAN, CompileSupport.SPAN))).isEqualTo("true");
        }
    }

    @ParameterizedTest(name = "{1}")
    @DisplayName("a trap is reported at the operator that failed, not at the one around it")
    @CsvSource(delimiter = '~', textBlock = """
            a + 1 ~ (a + 1) * 2
            2 * (a + 1) ~ 1 + 2 * (a + 1)
            1 / z ~ a - 1 / z
            5 % z ~ (5 % z) + (a + 1)
            1 << s ~ 1 + (1 << s)
            1 >> s ~ (1 >> s) - 1
            -m ~ 1 * -m
            m - 1 ~ m - 1 + a
            a * a ~ 0 + a * a
            """)
    void locatesTraps(@NotNull final String failing, @NotNull final String expression) {
        final CompileSupport.Checked checked = CompileSupport.check("", "int", "let a = "
                + (failing.startsWith("2") ? "1073741823" : "2147483647")
                + "; let m = -2147483648; let z = 0; let s = 32; " + expression);

        assertThat(checked.at(CompileSupport.trap(checked.body()).location())).isEqualTo(failing);
    }

    @Test
    @DisplayName("a string that would exceed the length limit of the run traps at its operator")
    void limitsTheLengthOfText() {
        final String half = "x".repeat(CompileSupport.MAX_LENGTH / 2);
        final String fits = "let a = \"" + half + "\"; let b = a + a; ";

        assertThat(CompileSupport.run("boolean", fits + "b != a")).isEqualTo("true");
        final CompileSupport.Checked checked = CompileSupport.check("", "string", fits + "b + \"y\"");
        assertThat(CompileSupport.trap(checked.body()).code().id()).isEqualTo("XINI3013");
        assertThat(checked.at(CompileSupport.trap(checked.body()).location())).isEqualTo("b + \"y\"");
    }

    /**
     * Creates a date or a time.
     *
     * @param value the value
     * @param type its type
     * @return the value of a literal
     */
    @NotNull
    private static XiniValue temporal(@NotNull final TemporalAccessor value, @NotNull final XiniType type) {
        return new XiniValue.Temporal(value, type, null);
    }

    /**
     * Evaluates the six comparisons of two operands.
     *
     * @param left left operand
     * @param right right operand
     * @return results of {@code == != < <= > >=} separated by spaces
     */
    @NotNull
    private static String compare(@NotNull final HirExpr left, @NotNull final HirExpr right) {
        final StringBuilder results = new StringBuilder();
        for (final BinaryOperator operator : new BinaryOperator[] {BinaryOperator.EQUAL, BinaryOperator.NOT_EQUAL,
                BinaryOperator.LESS, BinaryOperator.LESS_EQUAL, BinaryOperator.GREATER,
                BinaryOperator.GREATER_EQUAL}) {
            results.append(CompileSupport.run(new HirExpr.Binary(operator, left, right, CheckType.BOOLEAN,
                    CompileSupport.SPAN))).append(' ');
        }
        return results.toString().trim();
    }
}
