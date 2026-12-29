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

package de.splatgames.aether.xini.syntax.diagnostic;

import de.splatgames.aether.nodes.diagnostic.code.CodeDeclaration;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.diagnostic.message.Message;
import de.splatgames.aether.nodes.diagnostic.message.MessageTemplate;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Words the errors about a token that the grammar does not allow at its place.
 *
 * <p>Where only a punctuation mark could stand, that mark is what the author forgot, so the message says that it
 * is missing. That holds only before a name, a keyword or a value, or at an end: when another mark stands there,
 * that one is wrong, and adding the expected one would repair nothing. A closing bracket is not called missing,
 * because it can stand further on, behind the token that is wrong. Everywhere else the message names what is
 * expected and what stands there. The names of the token kinds are written as a sentence needs them, with an
 * article.
 *
 * <h2>Thread safety</h2>
 * The helper is stateless and thread-safe.
 *
 * <p>Experimental: the modules of XINI share this type, which is why it is public. It is not meant for applications
 * and may change in a minor release.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
@ApiStatus.Experimental
public final class ExpectedTexts {

    /**
     * Something that is missing, and where.
     */
    @NotNull
    private static final MessageTemplate MISSING = MessageTemplate.of("missing {expected} {place}");

    /**
     * Something that cannot stand at its place when nothing tells what could.
     */
    @NotNull
    private static final MessageTemplate UNEXPECTED = MessageTemplate.of("unexpected {found}");

    /**
     * One or more punctuation marks in code marks, joined as a list, without a closing bracket.
     */
    @NotNull
    private static final Pattern PUNCTUATION =
            Pattern.compile("`(?!>`)[^`\\p{Alnum})\\]}]++`(?:(?:, | or |, or )`(?!>`)[^`\\p{Alnum})\\]}]++`)*+");

    /**
     * A mark in code marks, in contrast to a keyword.
     */
    @NotNull
    private static final Pattern MARK = Pattern.compile("`[^`\\p{Alnum}]++`");

    /**
     * Marks before which another one can be missing: they begin a value or an attribute, or close what is unfinished.
     */
    @NotNull
    private static final Set<String> AFTER_MISSING =
            Set.of("`(`", "`[`", "`{`", "`-`", "`!`", "`|`", "`||`", "`@`", "`)`", "`]`", "`}`");

    /**
     * Opening brackets: one in the place of another is wrong.
     */
    @NotNull
    private static final Set<String> OPENERS = Set.of("`(`", "`[`", "`{`");

    /**
     * Start of the phrases for the end of a line, a script or an input.
     */
    private static final String END = "the end of ";

    /**
     * Definite article with the blank behind it.
     */
    private static final String ARTICLE = "the ";

    /**
     * Prevents construction of the static helper.
     */
    private ExpectedTexts() {
        throw new AssertionError("no instances");
    }

    /**
     * Says that something else is expected at a place, or that a punctuation mark is missing there.
     *
     * @param code code whose template takes the arguments {@code expected} and {@code found}
     * @param expected fixed grammar phrase, with literal tokens in code marks
     * @param found display name of the token kind that stands there, or a phrase that starts with {@code the end of}
     * @return message of the diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static Message expected(@NotNull final CodeDeclaration code,
                                   @NotNull final String expected,
                                   @NotNull final String found) {
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(expected, "expected");
        Objects.requireNonNull(found, "found");
        if (PUNCTUATION.matcher(expected).matches() && !wrongMark(expected, found)) {
            return missing(expected, found.startsWith(END) ? "at " + found : "before " + definite(found));
        }
        return code.message(Arg.text("expected", expected), Arg.text("found", phrase(found)));
    }

    /**
     * Reports whether a wrong mark stands in place of an expected one, so that adding the expected one repairs nothing.
     *
     * @param expected fixed grammar phrase, with literal tokens in code marks
     * @param found display name of the token kind that stands there
     * @return whether the expected phrase begins with a mark and the token is another mark that belongs in its place
     * @throws NullPointerException if an argument is {@code null}
     */
    @Contract(pure = true)
    public static boolean wrongMark(@NotNull final String expected, @NotNull final String found) {
        Objects.requireNonNull(expected, "expected");
        return MARK.matcher(Objects.requireNonNull(found, "found")).matches() && MARK.matcher(expected).lookingAt()
                && (!AFTER_MISSING.contains(found) || OPENERS.contains(expected) && OPENERS.contains(found));
    }

    /**
     * Says that something is missing.
     *
     * @param expected what is missing, with literal tokens in code marks
     * @param place where it is missing
     * @return message of the diagnostic
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static Message missing(@NotNull final String expected, @NotNull final String place) {
        return MISSING.bind(Arg.text("expected", expected), Arg.text("place", place));
    }

    /**
     * Says that a token cannot stand at its place.
     *
     * @param found display name of the token kind that stands there, or a phrase that starts with {@code the end of}
     * @return message of the diagnostic
     * @throws NullPointerException if {@code found} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static Message unexpected(@NotNull final String found) {
        Objects.requireNonNull(found, "found");
        final String name = plain(found);
        return UNEXPECTED.bind(Arg.text("found", name.startsWith(ARTICLE) ? name.substring(ARTICLE.length()) : name));
    }

    /**
     * Returns the name of a token kind with the article that introduces it.
     *
     * @param found display name of a token kind, or a phrase that starts with {@code the end of}
     * @return the name as it stands behind "found"
     * @throws NullPointerException if {@code found} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static String phrase(@NotNull final String found) {
        Objects.requireNonNull(found, "found");
        final String name = plain(found);
        if (standsAlone(name) || "text".equals(name)) {
            return name;
        }
        return ("aeiou".indexOf(name.charAt(0)) >= 0 ? "an " : "a ") + name;
    }

    /**
     * Returns the name of a token kind as it stands behind "before".
     *
     * @param found display name of a token kind
     * @return the name with the definite article, or a literal token as it is
     */
    @NotNull
    private static String definite(@NotNull final String found) {
        final String name = plain(found);
        return standsAlone(name) ? name : ARTICLE + name;
    }

    /**
     * Reports whether a name takes no article.
     *
     * @param name name of a token kind
     * @return whether it is a literal token in code marks, a phrase with its own article or empty
     */
    private static boolean standsAlone(@NotNull final String name) {
        return name.isEmpty() || name.startsWith("`") || name.startsWith(ARTICLE);
    }

    /**
     * Replaces the names that only a parser uses.
     *
     * @param found display name of a token kind
     * @return name as an author of a file knows it
     */
    @NotNull
    private static String plain(@NotNull final String found) {
        return switch (found) {
            case "identifier" -> "name";
            case "error token" -> "text";
            case "end of input" -> "the end of the input";
            case "end of string" -> "the end of the string";
            default -> found;
        };
    }
}
