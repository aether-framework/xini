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

package de.splatgames.aether.xini.model.load.internal;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns the detail of a failed read into a reason that names neither the operating system's wording nor a Java class.
 *
 * <p>The loader reports a failed read as a fixed phrase, or as the simple name of the exception followed by the
 * message that the operating system supplied. The first is kept. For the second, a directory gets the reason
 * {@code is a directory}, and every other failure gets {@code I/O error}, so that a product message is the same on
 * every platform and in every language of the operating system.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ReadReasons {

    /**
     * Shape of a detail that starts with an exception name: the name, optionally followed by a colon and a message.
     */
    private static final Pattern EXCEPTION = Pattern.compile("([A-Z][A-Za-z0-9]*(?:Exception|Error))(?::.*)?",
            Pattern.DOTALL);

    /**
     * Prevents construction of the static helper.
     *
     * @throws AssertionError always
     */
    private ReadReasons() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the reason a diagnostic gives for a failed read.
     *
     * @param detail the detail of the load problem
     * @return {@code is a directory}, {@code I/O error}, or the detail itself when it is a fixed phrase
     * @throws NullPointerException if {@code detail} is {@code null}
     */
    @NotNull
    public static String of(@NotNull final String detail) {
        Objects.requireNonNull(detail, "detail");
        final Matcher matcher = EXCEPTION.matcher(detail);
        if (!matcher.matches()) {
            return detail;
        }
        return detail.toLowerCase(Locale.ROOT).contains("is a directory") ? "is a directory" : "I/O error";
    }
}
