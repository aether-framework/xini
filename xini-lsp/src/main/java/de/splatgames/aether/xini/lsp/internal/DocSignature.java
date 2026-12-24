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

package de.splatgames.aether.xini.lsp.internal;

import de.splatgames.aether.nodes.ide.FileRange;
import de.splatgames.aether.nodes.ide.highlight.HighlightKind;
import de.splatgames.aether.nodes.ide.highlight.HighlightModifier;
import de.splatgames.aether.xini.model.modifier.XiniModifier;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * A declaration as a documentation shows it, with the colour of each of its words and the place of each type.
 *
 * <p>The colours have the names of the semantic tokens that the language server gives to an open file, so an editor
 * paints a declaration in a documentation like the one in the file. The text is one of a user: whatever it holds, some
 * tokens come out, and at worst a word has no colour.
 *
 * @param text the declaration
 * @param tokens the coloured words, ascending and disjoint
 * @author Erik Pförtner
 * @since 0.2.0
 * @see DocPage
 */
@ApiStatus.Internal
public record DocSignature(@NotNull String text, @NotNull @Unmodifiable List<Token> tokens) {

    /**
     * Finds no place for any type.
     */
    @NotNull
    public static final Function<String, FileRange> NO_PLACES = _ -> null;

    /**
     * Longest declaration of a function that stays on one line.
     */
    private static final int MAX_LINE = 72;

    /**
     * Longest declaration that is divided into words.
     */
    private static final int MAX_TEXT = 4_096;

    /**
     * A comment, a string, a word of a directive or an attribute, a number, a word or a mark.
     */
    @NotNull
    private static final Pattern PIECE = Pattern.compile("(?<comment>//[^\n]*+)"
            + "|(?<string>\"(?:[^\"\\\\\n]++|\\\\.)*+\"|'[^'\n]*+')"
            + "|(?<directive>[#@][\\p{L}-]++\\??+)"
            + "|(?<number>\\d[\\d_.]*+(?:[eE][+-]?\\d++)?)"
            + "|(?<word>[\\p{L}_][\\p{L}\\p{N}_]*+(?:-only\\b)?+)"
            + "|(?<mark>->|=>|::|[-+*/%=<>!?&|:.,;(){}\\[\\]])");

    /**
     * The word that introduces a declaration, and the declared name.
     */
    @NotNull
    private static final Pattern DECLARED = Pattern.compile("(?:^|\\s)(fn|const|struct|enum|type|unit|capability)\\s++"
            + "([\\p{L}_][\\p{L}\\p{N}_]*+)");

    /**
     * Words of the script language that a declaration may hold.
     */
    @NotNull
    private static final Set<String> KEYWORDS = Set.of("fn", "pub", "const", "struct", "enum", "type", "unit",
            "extern", "capability", "mut", "self", "impl", "where", "check", "true", "false", "null");

    /**
     * Words that modify a key or a section.
     */
    @NotNull
    private static final Set<String> MODIFIERS = Arrays.stream(XiniModifier.values()).map(XiniModifier::keyword)
            .collect(Collectors.toUnmodifiableSet());

    /**
     * Copies the tokens.
     *
     * @throws NullPointerException if an argument is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DocSignature {
        Objects.requireNonNull(text, "text");
        tokens = List.copyOf(Objects.requireNonNull(tokens, "tokens"));
    }

    /**
     * Reads a declaration that begins with a word such as {@code fn} or {@code const}, perhaps behind others.
     *
     * @param text the declaration as written, without its body
     * @param places finds the declaration of a type by its name
     * @return the declaration, with one parameter on each line when it is long
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static DocSignature of(@NotNull final String text, @NotNull final Function<String, FileRange> places) {
        final String laid = lines(Objects.requireNonNull(text, "text"));
        final Matcher name = DECLARED.matcher(laid.length() > MAX_TEXT ? "" : laid);
        if (!name.find()) {
            return new DocSignature(laid, words(laid, 0, 0, places));
        }
        final Token token = switch (name.group(1)) {
            case "fn" -> new Token(name.start(2), name.end(2), HighlightKind.FUNCTION.name(),
                    List.of(HighlightModifier.DECLARATION.name()), null);
            case "const" -> new Token(name.start(2), name.end(2), HighlightKind.VARIABLE.name(),
                    List.of(HighlightModifier.READONLY.name()), null);
            case "struct" -> new Token(name.start(2), name.end(2), HighlightKind.STRUCT.name(), List.of(), null);
            case "enum" -> new Token(name.start(2), name.end(2), HighlightKind.ENUM.name(), List.of(), null);
            default -> new Token(name.start(2), name.end(2), HighlightKind.TYPE.name(),
                    BuiltinSignatures.standard().typeDeclaration(name.group(2)) == null ? List.of()
                            : List.of(HighlightModifier.DEFAULT_LIBRARY.name()), null);
        };
        return named(laid, token, places);
    }

    /**
     * Reads a declaration whose name is known.
     *
     * @param before the text in front of the name
     * @param name the name
     * @param kind the colour of the name
     * @param after the text behind the name
     * @param places finds the declaration of a type by its name
     * @return the declaration
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static DocSignature of(@NotNull final String before, @NotNull final String name,
                                  @NotNull final HighlightKind kind, @NotNull final String after,
                                  @NotNull final Function<String, FileRange> places) {
        Objects.requireNonNull(after, "after");
        return named(before + name + after, new Token(before.length(), before.length() + name.length(), kind.name(),
                List.of(), null), places);
    }

    /**
     * Adds the words around a name to it.
     *
     * @param text the declaration
     * @param name the name
     * @param places finds the declaration of a type by its name
     * @return the declaration
     */
    @NotNull
    private static DocSignature named(@NotNull final String text, @NotNull final Token name,
                                      @NotNull final Function<String, FileRange> places) {
        final List<Token> tokens = new ArrayList<>(words(text, name.start(), name.end(), places));
        int index = 0;
        while (index < tokens.size() && tokens.get(index).start() < name.start()) {
            index++;
        }
        if (name.start() < name.end()) {
            tokens.add(index, name);
        }
        return new DocSignature(text, tokens);
    }

    /**
     * Colours the words of a declaration.
     *
     * @param text the declaration
     * @param from start of the name, which is left out
     * @param to end of the name
     * @param places finds the declaration of a type by its name
     * @return the tokens, none for a text that is too long
     */
    @NotNull
    private static List<Token> words(@NotNull final String text, final int from, final int to,
                                     @NotNull final Function<String, FileRange> places) {
        final List<Token> tokens = new ArrayList<>();
        final Matcher piece = PIECE.matcher(text.length() > MAX_TEXT ? "" : text);
        final Set<String> typeParameters = new HashSet<>();
        final StringBuilder open = new StringBuilder();
        boolean value = false;
        boolean header = false;
        String last = "";
        while (piece.find()) {
            final String found = piece.group();
            if (piece.start() < to && piece.end() > from) {
                last = "name";
                continue;
            }
            final String kind;
            List<String> modifiers = List.of();
            FileRange target = null;
            if (piece.group("comment") != null) {
                kind = HighlightKind.COMMENT.name();
            } else if (piece.group("string") != null) {
                kind = HighlightKind.STRING.name();
            } else if (piece.group("directive") != null) {
                kind = (found.startsWith("#") ? HighlightKind.MACRO : HighlightKind.DECORATOR).name();
                value = true;
            } else if (piece.group("number") != null) {
                kind = HighlightKind.NUMBER.name();
            } else if (piece.group("mark") != null) {
                kind = HighlightKind.OPERATOR.name();
                switch (found) {
                    case "(", "[", "{", "<" -> {
                        header = found.equals("<") && last.equals("name");
                        open.append(found);
                    }
                    case ")", "]", "}", ">" -> {
                        open.setLength(Math.max(0, open.length() - 1));
                        header = false;
                    }
                    case "=" -> value = value || open.isEmpty();
                    default -> {
                        // Other marks change nothing about the words behind them.
                    }
                }
            } else if (piece.start() < from && MODIFIERS.contains(found)) {
                kind = HighlightKind.MODIFIER.name();
            } else if (KEYWORDS.contains(found)) {
                kind = HighlightKind.KEYWORD.name();
            } else if (value) {
                last = found;
                continue;
            } else if (header && (last.equals("<") || last.equals(",")) || typeParameters.contains(found)) {
                typeParameters.add(found);
                kind = HighlightKind.TYPE_PARAMETER.name();
            } else if (isLabel(text, piece.end())) {
                kind = open.toString().endsWith("(") ? HighlightKind.PARAMETER.name() : "field";
            } else {
                kind = HighlightKind.TYPE.name();
                modifiers = BuiltinSignatures.standard().typeDeclaration(found) == null ? List.of()
                        : List.of(HighlightModifier.DEFAULT_LIBRARY.name());
                target = places.apply(found);
            }
            tokens.add(new Token(piece.start(), piece.end(), kind, modifiers, target));
            last = found;
        }
        return tokens;
    }

    /**
     * Reports whether a single colon follows a word.
     *
     * @param text the declaration
     * @param end offset behind the word
     * @return whether the word names a parameter or a field
     */
    private static boolean isLabel(@NotNull final String text, final int end) {
        int index = end;
        while (index < text.length() && text.charAt(index) == ' ') {
            index++;
        }
        return text.startsWith(":", index) && !text.startsWith("::", index);
    }

    /**
     * Puts each parameter of a long function on a line of its own.
     *
     * @param text the declaration
     * @return the declaration, unchanged when it is short or has several lines already
     */
    @NotNull
    private static String lines(@NotNull final String text) {
        final int start = text.indexOf('(');
        if (text.length() <= MAX_LINE || text.length() > MAX_TEXT || text.indexOf('\n') >= 0 || start < 0) {
            return text;
        }
        final StringBuilder result = new StringBuilder(text.substring(0, start + 1)).append("\n    ");
        int depth = 0;
        for (int index = start + 1; index < text.length(); index++) {
            final char symbol = text.charAt(index);
            if (symbol == ')' && depth == 0) {
                return index == start + 1 ? text : result.append('\n').append(text, index, text.length()).toString();
            }
            result.append(symbol);
            if (symbol == '(' || symbol == '<' || symbol == '[') {
                depth++;
            } else if (symbol == ')' || symbol == ']' || symbol == '>' && text.charAt(index - 1) != '-') {
                depth--;
            } else if (symbol == ',' && depth == 0) {
                result.append("\n    ");
                while (text.startsWith(" ", index + 1)) {
                    index++;
                }
            }
        }
        return text;
    }

    /**
     * One coloured word.
     *
     * @param start offset of its first character
     * @param end offset behind its last character
     * @param kind name of a semantic token type of the language server
     * @param modifiers names of its semantic token modifiers
     * @param target the declaration that the word names, or {@code null}
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Token(int start, int end, @NotNull String kind, @NotNull @Unmodifiable List<String> modifiers,
                        @Nullable FileRange target) {

        /**
         * Copies the modifiers.
         *
         * @throws NullPointerException if a required argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Token {
            Objects.requireNonNull(kind, "kind");
            modifiers = List.copyOf(Objects.requireNonNull(modifiers, "modifiers"));
        }
    }
}
