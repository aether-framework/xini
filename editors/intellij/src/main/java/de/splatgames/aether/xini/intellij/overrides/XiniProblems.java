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

package de.splatgames.aether.xini.intellij.overrides;

import com.intellij.codeInspection.ProblemHighlightType;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;
import java.util.Set;

/**
 * Decides how the editor marks a problem that the language server found.
 *
 * <p>It follows Java: a name that leads nowhere gets the look of an unknown symbol, which is another one than that of a
 * mistake in the code. The colours of both are the user's and come from the colour scheme. A name that nothing uses is
 * grey and a deprecated one is struck through; the server marks these itself.
 *
 * <p>The methods keep no state, so any thread may call them.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
final class XiniProblems {

    /**
     * Code of the errors about the fields of a struct. Only some of them are about a name that leads nowhere.
     */
    @NotNull
    private static final String FIELDS = "XINI2310";

    /**
     * Codes of the errors about a name that leads nowhere, may not be seen from there or leads to several places.
     */
    @NotNull
    private static final Set<String> UNKNOWN_NAMES = Set.of(
            // words of the language: a script mode, a modifier, an attribute
            "XINI0240", "XINI1300", "XINI2116",
            // types, units and variants in the data
            "XINI1100", "XINI1112", "XINI1129", "XINI1132",
            // included files and symbols of the preprocessor
            "XINI1403", "XINI1721",
            // names in scripts: anything, types, private items, members, variants, units, units of several types
            "XINI2201", "XINI2202", "XINI2204", "XINI2209", "XINI2210", "XINI2211", "XINI2212",
            // keys and modules that scripts read
            "XINI2501", "XINI2513",
            // host functions, environment variables and capabilities
            "XINI2611", "XINI2614", "XINI2616", "XINI2619");

    /**
     * Prevents instances of a class with static members only.
     */
    private XiniProblems() {
    }

    /**
     * Returns the look of a problem that differs from the usual one of its severity.
     *
     * @param code code of the problem, or {@code null} when it has none
     * @param message message of the problem
     * @return the look of an unknown symbol, or {@code null} for the usual one
     * @throws NullPointerException if {@code message} is {@code null}
     */
    @Nullable
    static ProblemHighlightType look(@Nullable final String code, @NotNull final String message) {
        Objects.requireNonNull(message, "message");
        final boolean unknown = code != null
                && (UNKNOWN_NAMES.contains(code) || FIELDS.equals(code) && message.contains(" has no field "));
        return unknown ? ProblemHighlightType.LIKE_UNKNOWN_SYMBOL : null;
    }
}
