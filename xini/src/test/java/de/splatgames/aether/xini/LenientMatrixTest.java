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

package de.splatgames.aether.xini;

import de.splatgames.aether.xini.exception.XiniTypeException;
import de.splatgames.aether.xini.load.XiniSource;
import de.splatgames.aether.xini.read.XiniLenient;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * Pins the narrow explicit lenient conversion matrix.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LenientMatrixTest {

    /**
     * Enum used by exact and folded name checks.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Mode {
        /**
         * Fast mode.
         */
        FAST,
        /**
         * Lowercase fast mode.
         */
        fast,
        /**
         * Read-only mode.
         */
        READ_ONLY
    }

    @Test
    void acceptsOnlyDocumentedLenientSpellings() {
        final XiniLenient values = Xini.load(XiniSource.text("matrix.ini", """
                zip = 01234
                port = "8080"
                flag = On
                one = 1
                timeout = 30S
                bytes = 2KIB
                mode = read-only
                empty =
                """)).lenient();
        assertAll(
                () -> assertThat(values.getInt("zip")).isEqualTo(1234),
                () -> assertThat(values.getInt("port")).isEqualTo(8080),
                () -> assertThat(values.getLong("port")).isEqualTo(8080L),
                () -> assertThat(values.getBigInt("port")).isEqualTo(new BigInteger("8080")),
                () -> assertThat(values.getDecimal("port")).isEqualTo(new BigDecimal("8080")),
                () -> assertThat(values.getBoolean("flag")).isTrue(),
                () -> assertThat(values.getBoolean("one")).isTrue(),
                () -> assertThat(values.getDuration("timeout")).isEqualTo(Duration.ofSeconds(30)),
                () -> assertThat(values.getSize("bytes")).isEqualTo(2048L),
                () -> assertThat(values.getEnum("mode", Mode.class)).isEqualTo(Mode.READ_ONLY),
                () -> assertCode("XINI5003", () -> values.getInt("empty")),
                () -> assertCode("XINI5003", () -> values.getBoolean("empty")));
    }

    @Test
    void appliesExactEnumMatchingBeforeTrimming() {
        final XiniLenient values = Xini.parse("mode = \" fast \"\n").lenient();
        final XiniTypeException exception = assertThrows(
                XiniTypeException.class, () -> values.getEnum("mode", Mode.class));
        assertAll(
                () -> assertThat(exception.code()).isEqualTo("XINI5007"),
                () -> assertThat(exception.getMessage()).contains("`FAST` and `fast` both match"));
    }

    @Test
    void strictSuccessIsAlsoAnEqualLenientSuccess() {
        final XiniConfig config = Xini.load(XiniSource.text("matrix.xini", """
                #xini 1
                flag = true
                count = 12
                ratio = 1.5
                amount = 10.25
                timeout = 3s
                items = [1, 2]
                """));
        final XiniLenient lenient = config.lenient();
        assertAll(
                () -> assertThat(lenient.getString("count")).isEqualTo(config.getString("count")),
                () -> assertThat(lenient.getBoolean("flag")).isEqualTo(config.getBoolean("flag")),
                () -> assertThat(lenient.getInt("count")).isEqualTo(config.getInt("count")),
                () -> assertThat(lenient.getLong("count")).isEqualTo(config.getLong("count")),
                () -> assertThat(lenient.getDouble("ratio")).isEqualTo(config.getDouble("ratio")),
                () -> assertThat(lenient.getDecimal("amount")).isEqualTo(config.getDecimal("amount")),
                () -> assertThat(lenient.getDuration("timeout")).isEqualTo(config.getDuration("timeout")),
                () -> assertThat(lenient.getList("items", Long.class))
                        .isEqualTo(config.getList("items", Long.class)));
    }

    /**
     * Asserts a lenient access code.
     * @param code expected code
     * @param action getter invocation
     */
    private static void assertCode(@NotNull final String code, @NotNull final Runnable action) {
        final XiniTypeException exception = assertThrows(XiniTypeException.class, action::run);
        assertThat(exception.code()).isEqualTo(code);
    }
}
