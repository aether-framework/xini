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

package de.splatgames.aether.xini.model.path;

import de.splatgames.aether.nodes.lex.CharClass;
import de.splatgames.aether.xini.model.path.internal.PathScan;
import de.splatgames.aether.xini.model.path.internal.PathScanner;
import de.splatgames.aether.xini.model.path.internal.QuotedText;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.text.Normalizer;
import java.util.Objects;

/**
 * Represents one normalized path name and defines the identifier rules for path source text.
 *
 * <p>A name is non-empty Unicode scalar text. Construction normalizes it to NFC. Source parsing accepts one bare
 * identifier, one double-quoted escaped segment or one single-quoted raw segment, with no surrounding blanks.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=segmentSource :
 * final String source = PathSegment.of("file.name").toString();
 * final boolean bare = PathSegment.of("server").isBare();
 * final String comparisonKey = PathSegment.of("max-threads").confusableKey();
 * return List.of(source, bare, comparisonKey);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Identity and ordering</h2>
 * Identity is the exact NFC name. Ordering compares Unicode code points, not UTF-16 code units. Bare identifiers use
 * UAX #31 {@code ID_Start} and {@code ID_Continue} for the running JDK's Unicode version, with ASCII digits and
 * underscore added at the start and hyphen added after it.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Operations are linear in the text they inspect and require no cancellation
 * overload because they inspect only a string already held by the caller.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniPath
 */
@ApiStatus.Experimental
public final class PathSegment implements Comparable<PathSegment> {

    /**
     * The non-empty NFC name.
     */
    @NotNull
    private final String name;

    /**
     * Stores an already checked and normalized name.
     *
     * @param name the non-empty NFC name
     */
    private PathSegment(@NotNull final String name) {
        this.name = name;
    }

    /**
     * Creates a segment from a literal name rather than path syntax.
     *
     * @param name the non-empty Unicode scalar text
     * @return a segment holding the NFC form
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the name is empty or contains an unpaired surrogate
     */
    @NotNull
    @Contract(value = "null -> fail; _ -> new", pure = true)
    public static PathSegment of(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return new PathSegment(normalize(name, -1));
    }

    /**
     * Parses exactly one source-form segment.
     *
     * @param source a bare, double-quoted or single-quoted segment without surrounding blanks
     * @return the parsed segment in NFC
     * @throws NullPointerException if {@code source} is {@code null}
     * @throws IllegalArgumentException if the source is not exactly one well-formed segment
     * @see #tryParse(String)
     */
    @NotNull
    @Contract(value = "null -> fail; _ -> new", pure = true)
    public static PathSegment parse(@NotNull final String source) {
        Objects.requireNonNull(source, "source");
        final PathScan scan = PathScanner.scanSegment(source);
        if (!scan.ok()) {
            throw new IllegalArgumentException("malformed path segment at offset " + scan.errorOffset() + ": "
                    + scan.errorReason());
        }
        return of(scan.names().getFirst());
    }

    /**
     * Tries to parse exactly one source-form segment without using an exception for malformed text.
     *
     * @param source a possible bare, double-quoted or single-quoted segment
     * @return the parsed NFC segment, or {@code null} when the text is malformed
     * @throws NullPointerException if {@code source} is {@code null}
     * @see #parse(String)
     */
    @Nullable
    @Contract(pure = true)
    public static PathSegment tryParse(@NotNull final String source) {
        Objects.requireNonNull(source, "source");
        final String decoded = tryDecode(source);
        return decoded == null ? null : of(decoded);
    }

    /**
     * Decodes exactly one source-form segment while preserving the name's normalization state.
     *
     * @param source a possible bare, double-quoted or single-quoted segment
     * @return the decoded name as written, or {@code null} when the text is malformed
     * @throws NullPointerException if {@code source} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static String tryDecode(@NotNull final String source) {
        Objects.requireNonNull(source, "source");
        final PathScan scan = PathScanner.scanSegment(source);
        return scan.ok() ? scan.names().getFirst() : null;
    }

    /**
     * Reports whether a code point can begin a bare path segment.
     *
     * @param codePoint any integer value
     * @return {@code true} for UAX #31 {@code ID_Start}, underscore or an ASCII digit
     */
    @Contract(pure = true)
    public static boolean isIdentifierStart(final int codePoint) {
        return codePoint >= Character.MIN_CODE_POINT && codePoint <= Character.MAX_CODE_POINT
                && (CharClass.UNICODE_ID_START.contains(codePoint) || codePoint == '_'
                || (codePoint >= '0' && codePoint <= '9'));
    }

    /**
     * Reports whether a code point can continue a bare path segment.
     *
     * @param codePoint any integer value
     * @return {@code true} for UAX #31 {@code ID_Continue} or hyphen
     */
    @Contract(pure = true)
    public static boolean isIdentifierPart(final int codePoint) {
        return codePoint >= Character.MIN_CODE_POINT && codePoint <= Character.MAX_CODE_POINT
                && (CharClass.UNICODE_ID_CONTINUE.contains(codePoint) || codePoint == '-');
    }

    /**
     * Reports whether text is a complete bare path identifier.
     *
     * <p>The Unicode properties are those of the running JDK. An unpaired surrogate is never an identifier. The
     * operation is linear in the text length and has no separate length limit.
     *
     * @param text the text to classify
     * @return {@code true} when the complete non-empty text matches the bare identifier production
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isIdentifier(@NotNull final CharSequence text) {
        Objects.requireNonNull(text, "text");
        if (text.isEmpty()) {
            return false;
        }
        int index = 0;
        int codePoint = Character.codePointAt(text, index);
        if ((Character.isSurrogate(text.charAt(index)) && Character.charCount(codePoint) == 1)
                || !isIdentifierStart(codePoint)) {
            return false;
        }
        index += Character.charCount(codePoint);
        while (index < text.length()) {
            codePoint = Character.codePointAt(text, index);
            if ((Character.isSurrogate(text.charAt(index)) && Character.charCount(codePoint) == 1)
                    || !isIdentifierPart(codePoint)) {
                return false;
            }
            index += Character.charCount(codePoint);
        }
        return true;
    }

    /**
     * Reports whether text is in Unicode normalization form NFC.
     *
     * <p>ASCII text takes a constant-allocation fast path. The operation is linear in the text length.
     *
     * @param text the text to inspect
     * @return {@code true} when normalization would not change the text
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isNormalized(@NotNull final CharSequence text) {
        Objects.requireNonNull(text, "text");
        boolean ascii = true;
        for (int index = 0; index < text.length(); index++) {
            if (text.charAt(index) >= 0x80) {
                ascii = false;
                break;
            }
        }
        return ascii || Normalizer.isNormalized(text, Normalizer.Form.NFC);
    }

    /**
     * Returns the exact NFC name.
     *
     * @return the normalized name without source quotes
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.name;
    }

    /**
     * Reports whether the normalized name can be emitted without quotes.
     *
     * @return {@code true} when {@link #name()} is a bare identifier
     */
    @Contract(pure = true)
    public boolean isBare() {
        return isIdentifier(this.name);
    }

    /**
     * Returns the comparison key used by the confusable-name lint.
     *
     * <p>Underscores and hyphens are removed and each remaining code point receives the locale-independent, one-to-one
     * mapping of {@link Character#toLowerCase(int)}. The result can be empty. The operation is linear in the name.
     *
     * @return the simple lower-case name without underscore and hyphen
     */
    @NotNull
    @Contract(pure = true)
    public String confusableKey() {
        final StringBuilder result = new StringBuilder(this.name.length());
        int index = 0;
        while (index < this.name.length()) {
            final int codePoint = this.name.codePointAt(index);
            if (codePoint != '_' && codePoint != '-') {
                result.appendCodePoint(Character.toLowerCase(codePoint));
            }
            index += Character.charCount(codePoint);
        }
        return result.toString();
    }

    /**
     * Compares segments by Unicode code point order.
     *
     * @param other the segment to compare with
     * @return a negative value, zero or a positive value according to code point order
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    public int compareTo(@NotNull final PathSegment other) {
        Objects.requireNonNull(other, "other");
        return compareNames(this.name, other.name);
    }

    /**
     * Reports exact normalized-name identity.
     *
     * @param other the value to compare
     * @return {@code true} only for a segment with the same NFC name
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof PathSegment segment && this.name.equals(segment.name));
    }

    /**
     * Returns the JDK-specified hash of the normalized name.
     *
     * @return the name hash
     */
    @Override
    public int hashCode() {
        return this.name.hashCode();
    }

    /**
     * Returns a source form that parses back to the same segment.
     *
     * @return the bare name or its canonical double-quoted form
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder result = new StringBuilder(this.name.length() + 2);
        appendSource(result, this.name);
        return result.toString();
    }

    /**
     * Checks and NFC-normalizes a literal path name, including its result-path index in failures.
     *
     * @param name the literal name
     * @param index the zero-based position in the resulting path
     * @return the NFC name
     * @throws NullPointerException if {@code name} is {@code null}
     * @throws IllegalArgumentException if the name is empty or contains an unpaired surrogate
     */
    @NotNull
    static String normalizedName(@NotNull final String name, final int index) {
        Objects.requireNonNull(name, "name");
        return normalize(name, index);
    }

    /**
     * Compares two well-formed strings by Unicode code point.
     *
     * @param left the first well-formed text
     * @param right the second well-formed text
     * @return a negative value, zero or a positive value
     */
    static int compareNames(@NotNull final String left, @NotNull final String right) {
        int leftIndex = 0;
        int rightIndex = 0;
        while (leftIndex < left.length() && rightIndex < right.length()) {
            final int leftCodePoint = left.codePointAt(leftIndex);
            final int rightCodePoint = right.codePointAt(rightIndex);
            if (leftCodePoint != rightCodePoint) {
                return Integer.compare(leftCodePoint, rightCodePoint);
            }
            leftIndex += Character.charCount(leftCodePoint);
            rightIndex += Character.charCount(rightCodePoint);
        }
        return Integer.compare(left.length() - leftIndex, right.length() - rightIndex);
    }

    /**
     * Appends one canonical source-form name.
     *
     * @param out the destination builder
     * @param name the checked NFC name
     */
    static void appendSource(@NotNull final StringBuilder out, @NotNull final String name) {
        if (isIdentifier(name)) {
            out.append(name);
        } else {
            QuotedText.appendQuoted(out, name);
        }
    }

    /**
     * Implements validation and normalization for indexed and standalone factories.
     *
     * @param name the literal name
     * @param index the result path index, or {@code -1} for a standalone segment
     * @return the original string when already normalized, otherwise its NFC form
     * @throws IllegalArgumentException if the name is empty or contains an unpaired surrogate
     */
    @NotNull
    private static String normalize(@NotNull final String name, final int index) {
        if (name.isEmpty()) {
            throw new IllegalArgumentException(index < 0 ? "segment is empty" : "segment " + index + " is empty");
        }
        int offset = 0;
        boolean ascii = true;
        while (offset < name.length()) {
            final char unit = name.charAt(offset);
            ascii &= unit < 0x80;
            if (Character.isHighSurrogate(unit)) {
                if (offset + 1 >= name.length() || !Character.isLowSurrogate(name.charAt(offset + 1))) {
                    throw unpaired(index, offset);
                }
                offset += 2;
            } else if (Character.isLowSurrogate(unit)) {
                throw unpaired(index, offset);
            } else {
                offset++;
            }
        }
        return ascii || Normalizer.isNormalized(name, Normalizer.Form.NFC)
                ? name : Normalizer.normalize(name, Normalizer.Form.NFC);
    }

    /**
     * Creates the precise validation exception for an unpaired surrogate.
     *
     * @param index the result path index, or {@code -1} for a standalone segment
     * @param offset the UTF-16 offset in the supplied name
     * @return the validation exception
     */
    @NotNull
    private static IllegalArgumentException unpaired(final int index, final int offset) {
        final String prefix = index < 0 ? "segment" : "segment " + index;
        return new IllegalArgumentException(prefix + " contains an unpaired surrogate at offset " + offset);
    }
}
