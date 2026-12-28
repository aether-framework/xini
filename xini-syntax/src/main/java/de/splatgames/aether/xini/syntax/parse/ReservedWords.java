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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Label;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.suggest.TextEdit;
import de.splatgames.aether.nodes.lex.TokenInput;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.syntax.diagnostic.TextFixes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.internal.ReservedSpellings;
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
    static final List<String> SPELLINGS_LATER = ReservedSpellings.LATER;

    /**
     * Canonical guiding spellings in language-reference order.
     */
    @NotNull
    static final List<String> SPELLINGS_GUIDING = ReservedSpellings.GUIDING;

    /**
     * Later-version spellings that language version 1.1 reports as guiding words, in specified order.
     *
     * @since 0.2.0
     */
    @NotNull
    static final List<String> SPELLINGS_GUIDING_FROM_1_1 = List.of("priv", "crate", "static");

    /**
     * Words of other languages that begin a function. They stay ordinary names everywhere else.
     *
     * @since 0.2.0
     */
    @NotNull
    static final List<String> BORROWED_FUNCTION = List.of("function", "def", "func");

    /**
     * Words of other languages that continue an {@code if}. They stay ordinary names everywhere else.
     *
     * @since 0.2.0
     */
    @NotNull
    static final List<String> BORROWED_ELSE_IF = List.of("elif", "elseif");

    /**
     * Words of other languages that choose between cases. They stay ordinary names everywhere else.
     *
     * @since 0.2.0
     */
    @NotNull
    static final List<String> BORROWED_MATCH = List.of("switch");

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
                final boolean later = tokens.textEquals(index, "dyn") || tokens.textEquals(index, "mod");
                final boolean guiding = tokens.textEquals(index, "nil") || tokens.textEquals(index, "var")
                        || tokens.textEquals(index, "val") || tokens.textEquals(index, "new")
                        || tokens.textEquals(index, "ref") || tokens.textEquals(index, "try");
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
                        || tokens.textEquals(index, "macro") || tokens.textEquals(index, "crate");
                final boolean guiding = tokens.textEquals(index, "class") || tokens.textEquals(index, "short")
                        || tokens.textEquals(index, "async") || tokens.textEquals(index, "await")
                        || tokens.textEquals(index, "yield") || tokens.textEquals(index, "catch")
                        || tokens.textEquals(index, "throw");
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
     * Classifies the spelling of one raw token for the language version of the source.
     *
     * <p>From version 1.1 on, {@code priv}, {@code crate} and {@code static} are no longer kept for a later version:
     * XINI has settled that it will not have them, and they are reported with guidance like the other guiding words.
     *
     * @param tokens token input that owns the indexed range
     * @param index raw token index
     * @param versionOneOne whether the source declares language version 1.1 or newer
     * @return {@link #LATER}, {@link #GUIDING}, or {@link #NONE}
     * @throws NullPointerException if {@code tokens} is {@code null}
     * @throws IndexOutOfBoundsException if {@code index} is outside the input
     * @since 0.2.0
     */
    static int classify(@NotNull final TokenInput tokens, final int index, final boolean versionOneOne) {
        final int classification = classify(tokens, index);
        if (classification != LATER || !versionOneOne) {
            return classification;
        }
        for (final String spelling : SPELLINGS_GUIDING_FROM_1_1) {
            if (tokens.textEquals(index, spelling)) {
                return GUIDING;
            }
        }
        return LATER;
    }

    /**
     * Tells whether a word at the start of a script item is one that language version 1.0 kept for an item.
     *
     * <p>Such a word is reported as a reserved or guiding word and takes its whole declaration with it. A later version
     * may move it to the guiding words, as {@link #classify(TokenInput, int, boolean)} does, without changing that:
     * the answer is the same for every version.
     *
     * @param tokens token input that owns the indexed range
     * @param index raw token index
     * @return whether version 1.0 reserves the word for a later version
     * @throws NullPointerException if {@code tokens} is {@code null}
     * @throws IndexOutOfBoundsException if {@code index} is outside the input
     * @since 0.2.0
     */
    static boolean startsReservedItem(@NotNull final TokenInput tokens, final int index) {
        return classify(tokens, index) == LATER;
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
     * Creates the report of a word or sign that another language has and XINI does not.
     *
     * @param spelling canonical guiding spelling, a word of the {@code BORROWED} lists, {@code &}, or {@code *}
     * @param span place of the word
     * @return the report with its guidance
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the spelling is not guiding syntax
     * @since 0.2.0
     */
    @NotNull
    static Diagnostic report(@NotNull final String spelling, @NotNull final Span span) {
        return Diagnostic.builder(XiniScriptSyntaxCodes.NOT_PART_OF_XINI,
                        XiniScriptSyntaxCodes.NOT_PART_OF_XINI.message(Arg.code("word", spelling)))
                .label(Label.primary(Objects.requireNonNull(span, "span")))
                .help(help(spelling))
                .build();
    }

    /**
     * Creates the report of {@code ::} in front of the type arguments of a method, with the change that removes it.
     *
     * @param method name of the method
     * @param span place of the {@code ::}
     * @return the report with its guidance and the change
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @NotNull
    static Diagnostic turbofish(@NotNull final String method, @NotNull final Span span) {
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(span, "span");
        return Diagnostic.builder(XiniScriptSyntaxCodes.NOT_PART_OF_XINI,
                        XiniScriptSyntaxCodes.NOT_PART_OF_XINI.message(Arg.code("word", "::<")))
                .label(Label.primary(span))
                .help("write `." + method + "<...>(...)`, without `::`")
                .suggest(TextFixes.likely("Remove `::`", TextEdit.replace(span, "")))
                .build();
    }

    /**
     * Creates the report of a word that other languages have for the empty value, with the change to {@code None}.
     *
     * <p>The change is a likely one: {@code None} is only right where an optional value is expected, which the parser
     * does not know.
     *
     * @param spelling {@code null} or {@code nil}
     * @param span place of the word, where a value is expected
     * @return the report with its guidance and the change
     * @throws NullPointerException if an argument is {@code null}
     * @since 0.2.0
     */
    @NotNull
    static Diagnostic emptyValue(@NotNull final String spelling, @NotNull final Span span) {
        return report(spelling, span).toBuilder()
                .suggest(TextFixes.likely("Change to `None`", TextEdit.replace(span, "None")))
                .build();
    }

    /**
     * Returns the repair guidance for one guiding spelling.
     *
     * @param spelling canonical guiding spelling, a word of the {@code BORROWED} lists, {@code &}, or {@code *}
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
            case "ref", "move", "&", "*" -> "XINI has value semantics; no reference is needed here";
            case "unsafe" -> "scripts have no unsafe code; remove `unsafe`";
            case "byte", "short" -> "write `i8` / `i16` (or `u8` for raw bytes)";
            case "async", "await" -> "scripts run synchronously inside a read; there is nothing to wait for";
            case "try" -> "errors are values: `?` passes an `Err` on, `match` handles it";
            case "catch" -> "a trap cannot be caught; return `Err(e)` and match on the `Result`";
            case "throw" -> "return `Err(e)`; a check fails by returning `false`";
            case "yield" -> "build a `List` and return it";
            case "function", "def", "func" -> "write `fn`";
            case "elif", "elseif" -> "write `else if`";
            case "switch" -> "write `match`, with arms like `1 => 2`";
            case "priv" -> "items are private unless marked `pub`; remove `priv`";
            case "crate" -> "XINI has no crates; a named file is the unit: write `app.base::Name`";
            case "static" -> "write `const` for a constant; XINI has no mutable global state";
            default -> throw new IllegalArgumentException("not a guiding spelling: " + spelling);
        };
    }

}
