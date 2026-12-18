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

package de.splatgames.aether.xini.store.internal;

import de.splatgames.aether.xini.model.value.XiniQuantity;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.Period;
import java.util.Objects;

/**
 * Converts the deliberately small set of Java scalar carriers accepted by document edits.
 *
 * <p>Composite Java collections are not converted implicitly because their element type and ordering policy are
 * ambiguous. Callers construct those values through {@link XiniValue#of(java.util.List)} or
 * {@link XiniValue#of(java.util.Map)}. Failure messages contain only the unsupported carrier class and never invoke
 * the value's rendering methods. The type has no state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class JavaValues {

    /**
     * Prevents construction of the stateless namespace.
     */
    private JavaValues() {
        throw new AssertionError("no instances");
    }

    /**
     * Converts one supported Java carrier to an immutable XINI value.
     *
     * @param value XINI value or supported Java scalar carrier
     * @return {@code value} itself when already a XINI value, otherwise a new model value
     * @throws NullPointerException if {@code value} is {@code null}
     * @throws IllegalArgumentException if the carrier class is not supported or its content violates a value contract
     */
    @NotNull
    @Contract(pure = true)
    public static XiniValue toValue(@NotNull final Object value) {
        Objects.requireNonNull(value, "value");
        return switch (value) {
            case XiniValue xini -> xini;
            case String text -> XiniValue.of(text);
            case Boolean bool -> XiniValue.of(bool);
            case Byte integer -> XiniValue.of(integer.intValue());
            case Short integer -> XiniValue.of(integer.intValue());
            case Integer integer -> XiniValue.of(integer.intValue());
            case Long integer -> XiniValue.of(integer.longValue());
            case Float real -> XiniValue.of(real.floatValue());
            case Double real -> XiniValue.of(real.doubleValue());
            case BigInteger integer -> XiniValue.of(integer);
            case BigDecimal decimal -> XiniValue.of(decimal);
            case Duration duration -> XiniValue.of(duration);
            case Period period -> XiniValue.of(period);
            case XiniQuantity quantity -> XiniValue.of(quantity);
            case LocalDate date -> XiniValue.of(date);
            case LocalTime time -> XiniValue.of(time);
            case LocalDateTime dateTime -> XiniValue.of(dateTime);
            case OffsetDateTime dateTime -> XiniValue.of(dateTime);
            default -> throw new IllegalArgumentException("unsupported value class " + value.getClass().getName());
        };
    }
}
