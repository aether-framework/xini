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

package de.splatgames.aether.xini.runtime.value;

import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;

import java.math.BigInteger;

/**
 * Supplies the deterministic multiply-xorshift hash used by runtime composite carriers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Hashes {

    /**
     * Odd avalanche multiplier derived from the 32-bit golden ratio.
     */
    private static final int MULTIPLIER = 0x9E37_79B1;

    /**
     * Prevents construction of the hash helper.
     *
     * @throws AssertionError always
     */
    private Hashes() {
        throw new AssertionError("no instances");
    }

    /**
     * Mixes one structural component into an accumulated hash.
     *
     * @param accumulated current hash
     * @param component next component hash
     * @return mixed intermediate hash
     */
    static int mix(final int accumulated, final int component) {
        final int multiplied = (accumulated ^ component) * MULTIPLIER;
        return multiplied ^ multiplied >>> 15;
    }

    /**
     * Finishes an accumulated structural hash.
     *
     * @param accumulated current hash
     * @param count structural component count
     * @return avalanched final hash
     */
    static int finish(final int accumulated, final int count) {
        int result = mix(accumulated, count);
        result ^= result >>> 16;
        result *= 0x85EB_CA6B;
        result ^= result >>> 13;
        return result;
    }

    /**
     * Returns the Java-equality-compatible hash of a carrier in constant time.
     *
     * <p>A changed node of a storage hashes all its slots again, so no slot may cost more than its share. Strings and
     * composites cache their hash. Unbounded numbers do not, and contribute their size and their low 64 bits instead of
     * all digits.
     *
     * @param value non-null carrier
     * @return carrier hash
     */
    static int value(@NotNull final Object value) {
        return switch (value) {
            case final XiniValue.Decimal decimal ->
                    mix(digits(decimal.value().unscaledValue()), decimal.value().scale());
            case final XiniValue.Int integer -> digits(integer.value());
            default -> value.hashCode();
        };
    }

    /**
     * Returns the bounded hash of an unbounded integer.
     *
     * @param value integer
     * @return hash of the length and the low 64 bits
     */
    private static int digits(@NotNull final BigInteger value) {
        return mix(value.bitLength(), Long.hashCode(value.longValue()));
    }

    /**
     * Adds two non-negative weights with saturation.
     *
     * @param left first weight
     * @param right second weight
     * @return saturated sum
     */
    static long addWeight(final long left, final long right) {
        return Long.MAX_VALUE - left < right ? Long.MAX_VALUE : left + right;
    }
}
