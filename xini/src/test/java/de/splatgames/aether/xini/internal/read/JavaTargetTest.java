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

package de.splatgames.aether.xini.internal.read;

import de.splatgames.aether.xini.model.value.XiniValue;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.net.URI;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests the closed supported Java class table.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class JavaTargetTest {

    /**
     * Supported enum class.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Sample {
        /**
         * Sole constant.
         */
        VALUE
    }

    /**
     * Unsupported record class.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Unsupported(String value) {
    }

    @Test
    void acceptsEveryDocumentedWrapperAndScalarClass() {
        final List<Class<?>> supported = List.of(String.class, Boolean.class, Integer.class, Long.class, Float.class,
                Double.class, BigInteger.class, BigDecimal.class, Duration.class, Period.class, LocalDate.class,
                LocalTime.class, LocalDateTime.class, OffsetDateTime.class, Byte.class, Short.class, Character.class,
                Instant.class, Path.class, URI.class, UUID.class, Sample.class);
        assertThat(supported).allSatisfy(type -> assertThat(JavaTarget.of(type)).as(type.getName()).isNotNull());
    }

    @Test
    void boxesEverySupportedPrimitiveAndRejectsOtherClasses() {
        assertAll(
                () -> assertThat(JavaTarget.of(boolean.class)).isSameAs(JavaTarget.BOOLEAN),
                () -> assertThat(JavaTarget.of(int.class)).isSameAs(JavaTarget.INT),
                () -> assertThat(JavaTarget.of(long.class)).isSameAs(JavaTarget.LONG),
                () -> assertThat(JavaTarget.of(float.class)).isSameAs(JavaTarget.FLOAT),
                () -> assertThat(JavaTarget.of(double.class)).isSameAs(JavaTarget.DOUBLE),
                () -> assertThat(JavaTarget.of(byte.class).expected()).isEqualTo("i8"),
                () -> assertThat(JavaTarget.of(short.class).expected()).isEqualTo("i16"),
                () -> assertThat(JavaTarget.of(char.class).expected()).isEqualTo("char"),
                () -> assertThat(JavaTarget.of(Object.class)).isNull(),
                () -> assertThat(JavaTarget.of(List.class)).isNull(),
                () -> assertThat(JavaTarget.of(Unsupported.class)).isNull(),
                () -> assertThat(JavaTarget.of(XiniValue.class)).isNull(),
                () -> assertThat(JavaTarget.of(void.class)).isNull());
    }
}
