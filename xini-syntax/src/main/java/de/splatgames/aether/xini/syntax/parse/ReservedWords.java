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

package de.splatgames.aether.xini.syntax.parse;

import de.splatgames.aether.nodes.lex.TokenInput;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/**
 * Classifies identifier spellings that are reserved or deliberately absent from XINI scripts.
 *
 * <p>Classification compares token ranges directly and allocates no source substring. The canonical spelling is
 * returned only when a diagnostic needs it. The stateless namespace is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReservedWords {

    /**
     * Marks an ordinary identifier.
     */
    static final int NONE = 0;

    /**
     * Marks syntax reserved for a later language version.
     */
    static final int LATER = 1;

    /**
     * Marks a guiding spelling borrowed from another language.
     */
    static final int GUIDING = 2;

    /**
     * Canonical later-version spellings in language-reference order.
     */
    @NotNull
    static final List<String> SPELLINGS_LATER = List.of(
            "trait", "where", "dyn", "mod", "static", "async", "await", "yield", "macro",
            "try", "catch", "throw", "hook", "on", "action", "priv", "crate");

    /**
     * Canonical guiding spellings in language-reference order.
     */
    @NotNull
    static final List<String> SPELLINGS_GUIDING = List.of(
            "null", "nil", "var", "val", "new", "class", "interface", "void", "ref", "move",
            "unsafe", "byte", "short");

    /**
     * Prevents construction of the stateless namespace.
     */
    private ReservedWords() {
        throw new AssertionError("no instances");
    }

    /**
     * Classifies the spelling of one raw token without constructing its text.
     *
     * @param tokens token input that owns the indexed range
     * @param index raw token index
     * @return {@link #LATER}, {@link #GUIDING}, or {@link #NONE}
     * @throws NullPointerException if {@code tokens} is {@code null}
     * @throws IndexOutOfBoundsException if {@code index} is outside the input
     */
    static int classify(@NotNull final TokenInput tokens, final int index) {
        Objects.requireNonNull(tokens, "tokens");
        final int length = tokens.end(index) - tokens.start(index);
        return switch (length) {
            case 2 -> tokens.textEquals(index, "on") ? LATER : NONE;
            case 3 -> {
                final boolean later = tokens.textEquals(index, "dyn") || tokens.textEquals(index, "mod")
                        || tokens.textEquals(index, "try");
                final boolean guiding = tokens.textEquals(index, "nil") || tokens.textEquals(index, "var")
                        || tokens.textEquals(index, "val") || tokens.textEquals(index, "new")
                        || tokens.textEquals(index, "ref");
                yield later ? LATER : guiding ? GUIDING : NONE;
            }
            case 4 -> {
                final boolean later = tokens.textEquals(index, "hook") || tokens.textEquals(index, "priv");
                final boolean guiding = tokens.textEquals(index, "null") || tokens.textEquals(index, "void")
                        || tokens.textEquals(index, "move") || tokens.textEquals(index, "byte");
                yield later ? LATER : guiding ? GUIDING : NONE;
            }
            case 5 -> {
                final boolean later = tokens.textEquals(index, "trait") || tokens.textEquals(index, "where")
                        || tokens.textEquals(index, "async") || tokens.textEquals(index, "await")
                        || tokens.textEquals(index, "yield") || tokens.textEquals(index, "macro")
                        || tokens.textEquals(index, "catch") || tokens.textEquals(index, "throw")
                        || tokens.textEquals(index, "crate");
                final boolean guiding = tokens.textEquals(index, "class") || tokens.textEquals(index, "short");
                yield later ? LATER : guiding ? GUIDING : NONE;
            }
            case 6 -> {
                final boolean later = tokens.textEquals(index, "static") || tokens.textEquals(index, "action");
                yield later ? LATER : tokens.textEquals(index, "unsafe") ? GUIDING : NONE;
            }
            case 9 -> tokens.textEquals(index, "interface") ? GUIDING : NONE;
            default -> NONE;
        };
    }

    /**
     * Returns the canonical spelling that matches one token.
     *
     * @param tokens token input that owns the indexed range
     * @param index raw token index
     * @return canonical reserved spelling, or an empty string when the token is ordinary
     * @throws NullPointerException if {@code tokens} is {@code null}
     * @throws IndexOutOfBoundsException if {@code index} is outside the input
     */
    @NotNull
    static String spelling(@NotNull final TokenInput tokens, final int index) {
        Objects.requireNonNull(tokens, "tokens");
        for (final String spelling : SPELLINGS_LATER) {
            if (tokens.textEquals(index, spelling)) {
                return spelling;
            }
        }
        for (final String spelling : SPELLINGS_GUIDING) {
            if (tokens.textEquals(index, spelling)) {
                return spelling;
            }
        }
        return "";
    }

    /**
     * Returns the repair guidance for one guiding spelling.
     *
     * @param spelling canonical guiding spelling, {@code &}, or {@code *}
     * @return fixed source-text-free repair guidance
     * @throws NullPointerException if {@code spelling} is {@code null}
     * @throws IllegalArgumentException if the spelling is not guiding syntax
     */
    @NotNull
    static String help(@NotNull final String spelling) {
        Objects.requireNonNull(spelling, "spelling");
        return switch (spelling) {
            case "null", "nil" -> "there is no null; use `T?` with `None`";
            case "var", "val" -> "write `let` or `let mut`";
            case "new" -> "construct with `Type { field: value }` or `Type::name(...)`";
            case "class", "interface" -> "use `struct`, `enum` and `impl`";
            case "void" -> "omit `-> T`; the unit type is `()`";
            case "ref", "move", "unsafe", "&", "*" ->
                    "XINI has value semantics; no reference is needed here";
            case "byte", "short" -> "write `i8` / `i16` (or `u8` for raw bytes)";
            default -> throw new IllegalArgumentException("not a guiding spelling: " + spelling);
        };
    }

}
