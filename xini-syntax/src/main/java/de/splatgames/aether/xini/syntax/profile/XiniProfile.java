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

package de.splatgames.aether.xini.syntax.profile;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Objects;

/**
 * Selects the interpretation of an INI-level file.
 *
 * <p>A profile applies only at INI level. The host chooses it; source text cannot select a profile. {@link #INI_1} is
 * the frozen reference profile, {@link #WINDOWS} follows the Win32 profile functions and {@link #CONFIGPARSER} follows
 * Python's {@code configparser} without interpolation.
 *
 * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
 * {@code default} branch.
 *
 * <h2>Names</h2>
 * The reference profile compares section and key names after NFC normalization. The {@code configparser} profile does
 * the same for sections and additionally lower-cases keys with the root locale. The Windows profile folds both kinds of
 * name after NFC normalization and normalizes the folded result. Its fold joins only an upper-case and a lower-case
 * letter that map to each other, so {@code \u00C4} equals {@code \u00E4} while {@code \u1E9E} differs from
 * {@code \u00DF} and {@code \u0130} from {@code i}.
 *
 * <p>Values are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("ImmutableEnumChecker")
public enum XiniProfile {

    /**
     * Selects the frozen reference profile used by the INI compatibility guarantee.
     */
    INI_1("ini-1", new LexicalRules("\t ", "#;", false, "=", true, false, false)),

    /**
     * Selects the profile of the Win32 profile functions.
     *
     * <p>Control characters around names and values are blanks, with the exception of U+0000 and the line
     * terminators. Only {@code ;} starts a comment. A section name ends at the first {@code ]} of its line, and text
     * behind the bracket is ignored. Only the first of several sections of one name counts, and entries above the first
     * section header define nothing.
     */
    WINDOWS("windows", new LexicalRules(
            "\u0001\u0002\u0003\u0004\u0005\u0006\u0007\b\t\u000B\f\u000E"
                    + "\u000F\u0010\u0011\u0012\u0013\u0014\u0015\u0016\u0017\u0018"
                    + "\u0019\u001A\u001B\u001C\u001D\u001E\u001F ",
            ";", false, "=", true, false, true)),

    /**
     * Selects Python {@code configparser} defaults without interpolation.
     */
    CONFIGPARSER("configparser", new LexicalRules(
            "\t\u000B\f\u001C\u001D\u001E\u001F \u0085\u00A0\u1680\u2000\u2001\u2002\u2003\u2004\u2005"
                    + "\u2006\u2007\u2008\u2009\u200A\u2028\u2029\u202F\u205F\u3000",
            "#;", false, ":=", false, true, false));

    /**
     * Command-line and diagnostic spelling of the profile.
     */
    @NotNull
    private final String id;

    /**
     * Lexical knobs applied by the profile.
     */
    @NotNull
    private final LexicalRules lexicalRules;

    /**
     * Stores one stable id and its immutable lexical rules.
     *
     * @param id command-line and diagnostic spelling
     * @param lexicalRules lexical rules for the profile
     */
    XiniProfile(@NotNull final String id, @NotNull final LexicalRules lexicalRules) {
        this.id = id;
        this.lexicalRules = lexicalRules;
    }

    /**
     * Returns the spelling used on the command line and in diagnostics.
     *
     * @return the stable lower-case profile id
     */
    @NotNull
    @Contract(pure = true)
    public String id() {
        return this.id;
    }

    /**
     * Returns the lexical knobs of the profile.
     *
     * <p>The shape of the returned value is experimental even though the profile identity is stable.
     *
     * @return the immutable rules applied at INI level
     */
    @NotNull
    @ApiStatus.Experimental
    @Contract(pure = true)
    public LexicalRules lexicalRules() {
        return this.lexicalRules;
    }

    /**
     * Returns the comparison identity of a section name under this profile.
     *
     * <p>Two section names in one file name the same section exactly when their returned identities are equal. The
     * operation is deterministic, locale-independent and total for every string, including strings with lone
     * surrogates. Its cost is linear in the name length, and the argument itself may be returned.
     *
     * @param name section name as read from the syntax tree
     * @return the normalized comparison identity
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @ApiStatus.Experimental
    @Contract(pure = true)
    public String sectionIdentity(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return switch (this) {
            case INI_1, CONFIGPARSER -> nfc(name);
            case WINDOWS -> nfc(foldSimpleCase(nfc(name)));
        };
    }

    /**
     * Returns the comparison identity of a key name under this profile.
     *
     * <p>Two key names in one file name the same key exactly when their returned identities are equal. The
     * {@link #CONFIGPARSER} identity normalizes before applying CPython-compatible lower-casing, so it is also the
     * spelling that {@code configparser} reports for a key. The operation is deterministic, locale-independent and
     * total for every string, including strings with lone surrogates. Its cost is linear in the name length, and the
     * argument itself may be returned.
     *
     * @param name key name as read from the syntax tree
     * @return the normalized comparison identity
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @ApiStatus.Experimental
    @Contract(pure = true)
    public String keyIdentity(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return switch (this) {
            case INI_1 -> nfc(name);
            case WINDOWS -> nfc(foldSimpleCase(nfc(name)));
            case CONFIGPARSER -> nfc(configparserLowerCase(nfc(name)));
        };
    }

    /**
     * Applies CPython-compatible root-locale lower-casing.
     *
     * <p>The JDK applies its final-sigma rule only at a string boundary. CPython also recognizes the end of a word at
     * punctuation, so the conditional mapping of Greek capital sigma is selected from the original code points.
     *
     * @param text normalized text to lower-case
     * @return lower-cased text with CPython's final-sigma mapping
     */
    @NotNull
    @Contract(pure = true)
    private static String configparserLowerCase(@NotNull final String text) {
        final StringBuilder lowerCased = new StringBuilder(text.length());
        for (int offset = 0; offset < text.length();) {
            final int codePoint = text.codePointAt(offset);
            if (codePoint == 0x03A3 && isFinalSigma(text, offset)) {
                lowerCased.appendCodePoint(0x03C2);
            } else {
                lowerCased.append(new String(Character.toChars(codePoint)).toLowerCase(Locale.ROOT));
            }
            offset += Character.charCount(codePoint);
        }
        return lowerCased.toString();
    }

    /**
     * Reports whether a Greek capital sigma has cased text before it but not after it.
     *
     * <p>The surrounding scan ignores Unicode case-ignorable code points, matching the condition used by CPython's
     * final-sigma mapping.
     *
     * @param text text containing the sigma
     * @param sigmaOffset UTF-16 offset of the Greek capital sigma
     * @return {@code true} when the sigma lower-cases to final sigma
     */
    @Contract(pure = true)
    private static boolean isFinalSigma(@NotNull final String text, final int sigmaOffset) {
        return hasCasedBefore(text, sigmaOffset) && !hasCasedAfter(text, sigmaOffset + Character.charCount(0x03A3));
    }

    /**
     * Reports whether cased text precedes an offset without a non-ignorable boundary.
     *
     * @param text text to examine
     * @param offset exclusive UTF-16 offset at which to start looking backwards
     * @return {@code true} when a preceding cased code point is found
     */
    @Contract(pure = true)
    private static boolean hasCasedBefore(@NotNull final String text, final int offset) {
        for (int index = offset; index > 0;) {
            final int codePoint = text.codePointBefore(index);
            if (isCased(codePoint)) {
                return true;
            }
            if (!isCaseIgnorable(codePoint)) {
                return false;
            }
            index -= Character.charCount(codePoint);
        }
        return false;
    }

    /**
     * Reports whether cased text follows an offset without a non-ignorable boundary.
     *
     * @param text text to examine
     * @param offset UTF-16 offset at which to start looking forwards
     * @return {@code true} when a following cased code point is found
     */
    @Contract(pure = true)
    private static boolean hasCasedAfter(@NotNull final String text, final int offset) {
        for (int index = offset; index < text.length();) {
            final int codePoint = text.codePointAt(index);
            if (isCased(codePoint)) {
                return true;
            }
            if (!isCaseIgnorable(codePoint)) {
                return false;
            }
            index += Character.charCount(codePoint);
        }
        return false;
    }

    /**
     * Reports whether a code point belongs to Unicode's cased-letter set.
     *
     * @param codePoint code point to classify
     * @return {@code true} for upper-case, lower-case, or title-case letters
     */
    @Contract(pure = true)
    private static boolean isCased(final int codePoint) {
        return Character.isLowerCase(codePoint) || Character.isUpperCase(codePoint) || Character.isTitleCase(codePoint);
    }

    /**
     * Reports whether a code point does not interrupt Unicode final-sigma context.
     *
     * @param codePoint code point to classify
     * @return {@code true} for Unicode case-ignorable general categories
     */
    @Contract(pure = true)
    private static boolean isCaseIgnorable(final int codePoint) {
        final int type = Character.getType(codePoint);
        return type == Character.NON_SPACING_MARK || type == Character.ENCLOSING_MARK || type == Character.FORMAT
                || type == Character.MODIFIER_LETTER || type == Character.MODIFIER_SYMBOL;
    }

    /**
     * Returns NFC while preserving an already normalized string object.
     *
     * <p>The JDK normalizer passes lone surrogates through unchanged.
     *
     * @param text arbitrary text
     * @return NFC text, possibly {@code text} itself
     */
    @NotNull
    @Contract(pure = true)
    private static String nfc(@NotNull final String text) {
        return Normalizer.isNormalized(text, Normalizer.Form.NFC)
                ? text : Normalizer.normalize(text, Normalizer.Form.NFC);
    }

    /**
     * Applies the Windows comparison fold to every UTF-16 unit.
     *
     * <p>A unit is lower-cased only when its lower-case form maps back to it. Letters without such a partner stay
     * themselves, for example the sharp s, the capital letter i with a dot above, the final sigma, the long s and
     * the title-case digraphs. So does every surrogate, which keeps supplementary letters apart.
     *
     * @param text normalized text to fold
     * @return folded text
     */
    @NotNull
    @Contract(pure = true)
    private static String foldSimpleCase(@NotNull final String text) {
        final StringBuilder folded = new StringBuilder(text.length());
        for (int index = 0; index < text.length(); index++) {
            final char unit = text.charAt(index);
            final char lower = Character.toLowerCase(unit);
            folded.append(lower != unit && Character.toUpperCase(lower) == unit ? lower : unit);
        }
        return folded.toString();
    }
}
