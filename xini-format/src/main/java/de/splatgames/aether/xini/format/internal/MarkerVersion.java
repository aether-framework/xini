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

package de.splatgames.aether.xini.format.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;

/**
 * Defines the canonical spelling shared by marker layout and output verification.
 *
 * <p>Only a non-zero major version of one through four ASCII digits followed by {@code .0} is shortened. Other marker
 * text stays byte-for-byte unchanged so the marker guard can compare its original detection state. Operations are
 * stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class MarkerVersion {

    /**
     * Prevents construction of the stateless spelling helper.
     *
     * @throws AssertionError always
     */
    private MarkerVersion() {
        throw new AssertionError("no instances");
    }

    /**
     * Drops the optional {@code .0} from a supported canonical marker version.
     *
     * @param argument exact directive argument token text
     * @return canonical major-only spelling when eligible, otherwise the original text
     * @throws NullPointerException if {@code argument} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String canonicalArgument(@NotNull final String argument) {
        Objects.requireNonNull(argument, "argument");
        if (!argument.endsWith(".0")) {
            return argument;
        }
        final int digits = argument.length() - 2;
        if (digits < 1 || digits > 4 || argument.charAt(0) < '1' || argument.charAt(0) > '9') {
            return argument;
        }
        for (int index = 1; index < digits; index++) {
            final char character = argument.charAt(index);
            if (character < '0' || character > '9') {
                return argument;
            }
        }
        return argument.substring(0, digits);
    }
}
