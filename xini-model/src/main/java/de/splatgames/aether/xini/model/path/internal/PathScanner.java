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

package de.splatgames.aether.xini.model.path.internal;

import de.splatgames.aether.xini.model.path.PathSegment;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Scans the iterative dotted path grammar and reports malformed text as a value.
 *
 * <p>Names are decoded but not normalised, allowing callers to inspect their source normalization. Scanning is one
 * forward pass over the text and never recurses. The type is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PathScan
 */
@ApiStatus.Internal
public final class PathScanner {

    /**
     * Prevents construction of the stateless scanner.
     */
    private PathScanner() {
    }

    /**
     * Scans a complete dotted path with optional ASCII horizontal space around punctuation.
     *
     * @param text the complete path text
     * @param maxSegments the maximum number of names accepted; at least zero
     * @return a successful scan or the first problem
     * @throws NullPointerException if {@code text} is {@code null}
     * @throws IllegalArgumentException if {@code maxSegments} is negative
     */
    @NotNull
    public static PathScan scanPath(@NotNull final String text, final int maxSegments) {
        Objects.requireNonNull(text, "text");
        if (maxSegments < 0) {
            throw new IllegalArgumentException("maxSegments must not be negative, got " + maxSegments);
        }
        final List<String> names = new ArrayList<>();
        int index = skipBlanks(text, 0);
        if (index == text.length()) {
            return success(names);
        }
        while (true) {
            if (index == text.length() || text.charAt(index) == '.') {
                return failure(index, "empty segment");
            }
            if (names.size() == maxSegments) {
                return failure(index, "path has more than " + maxSegments + " segments");
            }
            final SegmentResult segment = scanOne(text, index);
            if (!segment.ok()) {
                return failure(segment.errorOffset(), segment.errorReason());
            }
            names.add(segment.name());
            index = skipBlanks(text, segment.end());
            if (index == text.length()) {
                return success(names);
            }
            final char unit = text.charAt(index);
            if (Character.isSurrogate(unit) && !formsPair(text, index)) {
                return failure(index, "unpaired surrogate " + codePoint(unit));
            }
            final int codePoint = text.codePointAt(index);
            if (codePoint != '.') {
                return failure(index, "unexpected character " + codePoint(codePoint)
                        + "; expected '.' or the end of the path");
            }
            index = skipBlanks(text, index + 1);
            if (index == text.length()) {
                return failure(index, "empty segment");
            }
        }
    }

    /**
     * Scans exactly one source-form segment without surrounding blanks.
     *
     * <p>Text after a complete segment is rejected as an unexpected character because a segment has no dot separator.
     *
     * @param text the complete segment text
     * @return a successful scan or the first problem
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    public static PathScan scanSegment(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        if (text.isEmpty()) {
            return failure(0, "empty segment");
        }
        final SegmentResult segment = scanOne(text, 0);
        if (!segment.ok()) {
            return failure(segment.errorOffset(), segment.errorReason());
        }
        if (segment.end() != text.length()) {
            final char unit = text.charAt(segment.end());
            if (Character.isSurrogate(unit) && !formsPair(text, segment.end())) {
                return failure(segment.end(), "unpaired surrogate " + codePoint(unit));
            }
            final int codePoint = text.codePointAt(segment.end());
            return failure(segment.end(), "unexpected character " + codePoint(codePoint)
                    + "; expected the end of the segment");
        }
        return success(List.of(segment.name()));
    }

    /**
     * Scans one segment beginning at a position where a segment is required.
     *
     * @param text the complete source
     * @param start the segment start
     * @return the decoded segment result
     */
    @NotNull
    private static SegmentResult scanOne(@NotNull final String text, final int start) {
        final char first = text.charAt(start);
        if (Character.isSurrogate(first) && !formsPair(text, start)) {
            return segmentFailure(start, "unpaired surrogate " + codePoint(first));
        }
        if (first == '"' || first == '\'') {
            return scanQuoted(text, start, first);
        }
        final int firstCodePoint = text.codePointAt(start);
        if (!PathSegment.isIdentifierStart(firstCodePoint)) {
            return segmentFailure(start, "character " + codePoint(firstCodePoint)
                    + " cannot start a segment; quote the segment");
        }
        int index = start + Character.charCount(firstCodePoint);
        while (index < text.length()) {
            final char unit = text.charAt(index);
            if (Character.isSurrogate(unit) && !formsPair(text, index)) {
                return segmentFailure(index, "unpaired surrogate " + codePoint(unit));
            }
            final int codePoint = text.codePointAt(index);
            if (!PathSegment.isIdentifierPart(codePoint)) {
                break;
            }
            index += Character.charCount(codePoint);
        }
        return segmentSuccess(text.substring(start, index), index);
    }

    /**
     * Scans a single- or double-quoted segment body.
     *
     * @param text the complete source
     * @param start the opening quote offset
     * @param quote the opening quote
     * @return the decoded segment result
     */
    @NotNull
    private static SegmentResult scanQuoted(@NotNull final String text, final int start, final char quote) {
        int index = start + 1;
        while (index < text.length()) {
            final char unit = text.charAt(index);
            if (Character.isSurrogate(unit) && !formsPair(text, index)) {
                return segmentFailure(index, "unpaired surrogate " + codePoint(unit));
            }
            if (unit == quote) {
                final int bodyStart = start + 1;
                if (index == bodyStart) {
                    return segmentFailure(start, "empty segment");
                }
                final String name;
                if (quote == '"') {
                    final StringBuilder decoded = new StringBuilder(index - bodyStart);
                    final int problem = QuotedText.decode(text, bodyStart, index, decoded);
                    if (problem >= 0) {
                        return segmentFailure(problem, "invalid escape sequence");
                    }
                    name = decoded.toString();
                } else {
                    name = text.substring(bodyStart, index);
                }
                return segmentSuccess(name, index + 1);
            }
            final int codePoint = text.codePointAt(index);
            if (forbiddenRaw(codePoint)) {
                final String suffix = quote == '"'
                        ? " must be written as an escape in a quoted segment"
                        : " is not allowed in a raw segment";
                return segmentFailure(index, "character " + codePoint(codePoint) + suffix);
            }
            if (quote == '"' && unit == '\\') {
                if (index + 1 < text.length() && Character.isSurrogate(text.charAt(index + 1))
                        && !formsPair(text, index + 1)) {
                    return segmentFailure(index + 1, "unpaired surrogate " + codePoint(text.charAt(index + 1)));
                }
                index += Math.min(2, text.length() - index);
            } else {
                index += Character.charCount(codePoint);
            }
        }
        return segmentFailure(start, "unterminated quoted segment");
    }

    /**
     * Reports whether a UTF-16 surrogate participates in a well-formed pair at its position.
     *
     * @param text the complete text
     * @param index the surrogate offset
     * @return {@code true} for the high or low unit of a valid pair
     */
    private static boolean formsPair(@NotNull final String text, final int index) {
        final char unit = text.charAt(index);
        if (Character.isHighSurrogate(unit)) {
            return index + 1 < text.length() && Character.isLowSurrogate(text.charAt(index + 1));
        }
        return index > 0 && Character.isHighSurrogate(text.charAt(index - 1));
    }

    /**
     * Reports whether a raw quoted code point is forbidden by the one-line path grammar.
     *
     * @param codePoint the code point to classify
     * @return {@code true} when source must use an escape or reject the character
     */
    private static boolean forbiddenRaw(final int codePoint) {
        return codePoint <= 0x08 || (codePoint >= 0x0A && codePoint <= 0x1F) || codePoint == 0x7F
                || (codePoint >= 0x202A && codePoint <= 0x202E)
                || (codePoint >= 0x2066 && codePoint <= 0x2069);
    }

    /**
     * Skips U+0020 and U+0009 only.
     *
     * @param text the complete text
     * @param start the offset at which skipping starts
     * @return the first non-blank offset
     */
    private static int skipBlanks(@NotNull final String text, final int start) {
        int index = start;
        while (index < text.length() && (text.charAt(index) == ' ' || text.charAt(index) == '\t')) {
            index++;
        }
        return index;
    }

    /**
     * Formats a code point for a stable scanner reason.
     *
     * @param codePoint the value to format
     * @return {@code U+} followed by at least four upper-case hexadecimal digits
     */
    @NotNull
    private static String codePoint(final int codePoint) {
        final String hex = Integer.toHexString(codePoint).toUpperCase(java.util.Locale.ROOT);
        return "U+" + "0".repeat(Math.max(0, 4 - hex.length())) + hex;
    }

    /**
     * Creates a successful public scan result.
     *
     * @param names decoded names
     * @return the immutable result
     */
    @NotNull
    private static PathScan success(@NotNull final List<String> names) {
        return new PathScan(names, -1, "");
    }

    /**
     * Creates a failed public scan result.
     *
     * @param offset the absolute problem offset
     * @param reason the stable reason
     * @return the immutable result
     */
    @NotNull
    private static PathScan failure(final int offset, @NotNull final String reason) {
        return new PathScan(List.of(), offset, reason);
    }

    /**
     * Creates a successful internal segment result.
     *
     * @param name the decoded name
     * @param end the first offset after its source form
     * @return the segment result
     */
    @NotNull
    private static SegmentResult segmentSuccess(@NotNull final String name, final int end) {
        return new SegmentResult(name, end, -1, "");
    }

    /**
     * Creates a failed internal segment result.
     *
     * @param offset the absolute problem offset
     * @param reason the stable reason
     * @return the segment result
     */
    @NotNull
    private static SegmentResult segmentFailure(final int offset, @NotNull final String reason) {
        return new SegmentResult("", -1, offset, reason);
    }

    /**
     * Carries one scanner step without exposing partially collected names.
     *
     * @param name decoded name, empty on failure
     * @param end first source offset after the segment, or {@code -1}
     * @param errorOffset problem offset, or {@code -1}
     * @param errorReason problem reason, empty on success
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record SegmentResult(@NotNull String name, int end, int errorOffset, @NotNull String errorReason) {

        /**
         * Reports whether the scan step succeeded.
         *
         * @return {@code true} when no error offset is present
         */
        private boolean ok() {
            return this.errorOffset < 0;
        }
    }
}
