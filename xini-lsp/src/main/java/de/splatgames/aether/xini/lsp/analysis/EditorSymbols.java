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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.ide.IdeSettings;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.Objects;

/**
 * Turns editor settings into the host symbols that conditional directives of an editor load see.
 *
 * <p>A client configures symbols as settings below {@value #PREFIX}: the setting {@code xini.symbols.DEBUG} defines
 * the symbol {@code DEBUG}. A value is typed by its spelling: {@code true} and {@code false} give a boolean, an
 * optional minus sign followed by decimal digits that fit a {@code long} gives a number, an empty value defines the
 * boolean {@code true}, and anything else, including a number outside the range of {@code long}, gives a string. A
 * string that spells a number or a boolean therefore cannot be configured.
 *
 * <p>A name that is no valid symbol name or lies in a namespace reserved for built-ins ({@code xini}, {@code os},
 * {@code java}, {@code file}, {@code env}) is skipped, and so is a value with an unpaired surrogate, which no symbol
 * can hold. Every configured symbol may be defined or removed by the file
 * itself, so a file's {@code #define} of a configured name is no error: the editor settings stand in for a host the
 * editor does not know, and the file's own choice wins. Names that are not configured stay undefined, exactly as in a
 * library load without host symbols.
 *
 * <h2>Thread safety</h2>
 * Stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class EditorSymbols {

    /**
     * Prefix of the settings that define symbols; the rest of the setting key is the symbol name.
     */
    @NotNull
    public static final String PREFIX = "xini.symbols.";

    /**
     * Prevents construction of a static utility class.
     */
    private EditorSymbols() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the platform built-ins plus every symbol configured below {@value #PREFIX}.
     *
     * <p>The settings are flattened and bounded by the language server before they arrive, so the walk over them is
     * linear in their size and needs no cancellation point.
     *
     * @param settings workspace settings of the current revision
     * @return the host symbols of an editor load
     * @throws NullPointerException if {@code settings} is {@code null}
     */
    @NotNull
    static XiniSymbols from(@NotNull final IdeSettings settings) {
        Objects.requireNonNull(settings, "settings");
        final XiniSymbols.Builder builder = XiniSymbols.builder();
        for (final Map.Entry<String, String> entry : settings.values().tailMap(PREFIX).entrySet()) {
            final String key = entry.getKey();
            if (!key.startsWith(PREFIX)) {
                break;
            }
            final String name = key.substring(PREFIX.length());
            final String value = entry.getValue();
            if (!XiniSymbols.isValidName(name) || XiniSymbols.isReservedForFiles(name) || !wellFormed(value)) {
                continue;
            }
            final Long number = decimal(value);
            if (value.isEmpty()) {
                Objects.requireNonNull(builder.define(name), "builder");
            } else if (value.equals("true") || value.equals("false")) {
                Objects.requireNonNull(builder.define(name, Boolean.parseBoolean(value)), "builder");
            } else if (number != null) {
                Objects.requireNonNull(builder.define(name, number.longValue()), "builder");
            } else {
                Objects.requireNonNull(builder.define(name, value), "builder");
            }
            Objects.requireNonNull(builder.overridable(name), "builder");
        }
        return builder.build();
    }

    /**
     * Returns whether text contains no unpaired surrogate.
     *
     * <p>A client may send any JSON string, and a symbol rejects ill-formed UTF-16 with an exception; checking first
     * keeps a bad setting from failing the whole check.
     *
     * @param value setting value
     * @return {@code true} when every surrogate is paired
     */
    private static boolean wellFormed(@NotNull final String value) {
        for (int index = 0; index < value.length(); index++) {
            final char current = value.charAt(index);
            if (Character.isHighSurrogate(current)
                    && index + 1 < value.length() && Character.isLowSurrogate(value.charAt(index + 1))) {
                index++;
            } else if (Character.isSurrogate(current)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Parses an optional minus sign followed by decimal digits.
     *
     * <p>A plus sign, blanks, a leading or trailing dot and digits outside ASCII are no number; nor is a value outside
     * the range of {@code long}, which stays a string so the setting is not silently changed.
     *
     * @param value setting value
     * @return the number, or {@code null} when the value does not spell one that fits a {@code long}
     */
    @Nullable
    private static Long decimal(@NotNull final String value) {
        final int first = value.startsWith("-") ? 1 : 0;
        if (value.length() == first) {
            return null;
        }
        for (int index = first; index < value.length(); index++) {
            final char current = value.charAt(index);
            if (current < '0' || current > '9') {
                return null;
            }
        }
        try {
            return Long.parseLong(value);
        } catch (final NumberFormatException outOfRange) {
            return null;
        }
    }
}
