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

import de.splatgames.aether.xini.model.path.internal.PathScan;
import de.splatgames.aether.xini.model.path.internal.PathScanner;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Represents the stable, normalized path of a XINI key or section.
 *
 * <p>A path carries names only, never a configuration value. It is therefore safe to use in messages and
 * {@link #toString()} cannot disclose a secret value.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=pathBasics :
 * final XiniPath port = XiniPath.parse("server.http.port");
 * final XiniPath file = XiniPath.of("logging", "file.name");
 * final XiniPath parent = port.parent();
 * final XiniPath tls = parent.child("tls");
 * return List.of(port.toString(), file.toString(), parent.toString(), tls.toString());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Path strings</h2>
 * A path string is a dot-separated sequence of bare, double-quoted escaped or single-quoted raw segments. U+0020 and
 * U+0009 may surround dots and the whole path. The empty or all-blank string is the root. A literal factory argument
 * is always one segment, so a dot inside {@link #of(String...)} has no structural meaning.
 *
 * <!-- @formatter:off -->
 * {@snippet lang=java id=pathStrings :
 * final XiniPath malformed = XiniPath.tryParse("a..b");
 * final boolean same = XiniPath.parse("logging.\"file.name\"")
 *         .equals(XiniPath.of("logging", "file.name"));
 * return List.of(malformed == null, same);
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Identity</h2>
 * Every name is normalized to NFC on entry. Identity is exact and case-sensitive after normalization. Natural order
 * compares names in sequence by Unicode code point and puts a prefix before its extension. Instances are suitable as
 * map and query keys.
 *
 * <h2>Limits</h2>
 * A path contains at most {@link #MAX_LENGTH} segments. Factories reject a larger result before allocating its segment
 * array. Operations are linear in the number and text length of names already held by the caller.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. {@link #root()} is a shared value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see #parse(String)
 * @see #of(String...)
 */
public final class XiniPath implements Comparable<XiniPath> {

    /**
     * Maximum number of segments in one path, equal to
     * {@link de.splatgames.aether.xini.syntax.SyntaxLimits#MAX_PATH_DEPTH_CEILING}.
     */
    public static final int MAX_LENGTH = 1_024;

    /**
     * Shared empty path.
     */
    @NotNull
    private static final XiniPath ROOT = new XiniPath(new String[0]);

    /**
     * Unmodifiable NFC names in path order.
     */
    @NotNull
    private final List<String> segments;

    /**
     * Precomputed deterministic path hash.
     */
    private final int hash;

    /**
     * Stores names that have already been checked and normalized.
     *
     * @param segments checked NFC names owned by the new path
     */
    XiniPath(@NotNull final String[] segments) {
        this.segments = List.of(segments);
        this.hash = hash(segments);
    }

    /**
     * Returns the shared root path.
     *
     * @return the empty path
     */
    @NotNull
    @Contract(pure = true)
    public static XiniPath root() {
        return ROOT;
    }

    /**
     * Creates a path from literal segment names.
     *
     * <p>Dots, blanks, quotes and brackets in an argument are content. Every argument is normalized to NFC. The
     * operation is linear in the total argument text.
     *
     * @param segments the literal non-empty Unicode scalar names
     * @return the normalized path, or the shared root for no arguments
     * @throws NullPointerException if {@code segments} or one element is {@code null}
     * @throws IllegalArgumentException if a segment is empty, contains an unpaired surrogate, or the path is too long
     */
    @NotNull
    @Contract(pure = true)
    public static XiniPath of(@NotNull final String... segments) {
        Objects.requireNonNull(segments, "segments");
        checkLength(segments.length);
        if (segments.length == 0) {
            return ROOT;
        }
        final String[] normalized = new String[segments.length];
        for (int index = 0; index < segments.length; index++) {
            final String segment = Objects.requireNonNull(segments[index], "segments[" + index + "]");
            normalized[index] = PathSegment.normalizedName(segment, index);
        }
        return new XiniPath(normalized);
    }

    /**
     * Parses a dotted path string.
     *
     * @param dotted the complete path string
     * @return the normalized path, or the shared root for an empty path
     * @throws NullPointerException if {@code dotted} is {@code null}
     * @throws IllegalArgumentException if the text is malformed; the message identifies its UTF-16 offset
     * @see #tryParse(String)
     */
    @NotNull
    @Contract(pure = true)
    public static XiniPath parse(@NotNull final String dotted) {
        Objects.requireNonNull(dotted, "dotted");
        final PathScan scan = PathScanner.scanPath(dotted, MAX_LENGTH);
        if (!scan.ok()) {
            throw malformed(scan);
        }
        return fromDecoded(scan.names());
    }

    /**
     * Tries to parse a dotted path without using an exception for malformed text.
     *
     * @param dotted the complete possible path string
     * @return the normalized path, or {@code null} when the text is malformed
     * @throws NullPointerException if {@code dotted} is {@code null}
     * @see #parse(String)
     */
    @Nullable
    @Contract(pure = true)
    public static XiniPath tryParse(@NotNull final String dotted) {
        Objects.requireNonNull(dotted, "dotted");
        final PathScan scan = PathScanner.scanPath(dotted, MAX_LENGTH);
        return scan.ok() ? fromDecoded(scan.names()) : null;
    }

    /**
     * Returns the normalized segment names in order.
     *
     * @return the same unmodifiable list for every call
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<String> segments() {
        return this.segments;
    }

    /**
     * Returns the number of segments.
     *
     * @return a value from zero through {@link #MAX_LENGTH}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = MAX_LENGTH) int length() {
        return this.segments.size();
    }

    /**
     * Returns the final segment name.
     *
     * @return the final NFC name, or the empty string for the root
     */
    @NotNull
    @Contract(pure = true)
    public String last() {
        return this.isRoot() ? "" : this.segments.getLast();
    }

    /**
     * Returns the proper path prefix one segment shorter.
     *
     * @return the parent, the shared root for a one-segment path, or {@code null} for the root
     */
    @Nullable
    @Contract(pure = true)
    public XiniPath parent() {
        if (this.isRoot()) {
            return null;
        }
        if (this.length() == 1) {
            return ROOT;
        }
        return new XiniPath(this.segments.subList(0, this.length() - 1).toArray(String[]::new));
    }

    /**
     * Appends one literal name.
     *
     * @param segment the literal non-empty Unicode scalar name
     * @return a new normalized child path
     * @throws NullPointerException if {@code segment} is {@code null}
     * @throws IllegalArgumentException if the name is invalid or the result exceeds {@link #MAX_LENGTH}
     */
    @NotNull
    @Contract(pure = true)
    public XiniPath child(@NotNull final String segment) {
        Objects.requireNonNull(segment, "segment");
        checkCombinedLength(this.length(), 1);
        final String normalized = PathSegment.normalizedName(segment, this.length());
        final String[] result = Arrays.copyOf(this.segments.toArray(String[]::new), this.length() + 1);
        result[this.length()] = normalized;
        return new XiniPath(result);
    }

    /**
     * Parses and appends a relative dotted path.
     *
     * @param dotted the relative path string
     * @return the resolved path; {@code this} when the relative path is root
     * @throws NullPointerException if {@code dotted} is {@code null}
     * @throws IllegalArgumentException if the text is malformed or the result exceeds {@link #MAX_LENGTH}
     */
    @NotNull
    @Contract(pure = true)
    public XiniPath resolve(@NotNull final String dotted) {
        Objects.requireNonNull(dotted, "dotted");
        return this.resolve(parse(dotted));
    }

    /**
     * Appends another path as a relative suffix.
     *
     * @param relative the path to append
     * @return the resolved path; {@code this} for the root suffix and {@code relative} for a root receiver
     * @throws NullPointerException if {@code relative} is {@code null}
     * @throws IllegalArgumentException if the result exceeds {@link #MAX_LENGTH}
     */
    @NotNull
    @Contract(pure = true)
    public XiniPath resolve(@NotNull final XiniPath relative) {
        Objects.requireNonNull(relative, "relative");
        checkCombinedLength(this.length(), relative.length());
        if (relative.isRoot()) {
            return this;
        }
        if (this.isRoot()) {
            return relative;
        }
        final String[] result = new String[this.length() + relative.length()];
        for (int index = 0; index < this.length(); index++) {
            result[index] = this.segments.get(index);
        }
        for (int index = 0; index < relative.length(); index++) {
            result[this.length() + index] = relative.segments.get(index);
        }
        return new XiniPath(result);
    }

    /**
     * Removes a prefix when present.
     *
     * @param prefix the prefix to remove
     * @return the remaining suffix, the shared root when equal, or {@code null} when the prefix is absent
     * @throws NullPointerException if {@code prefix} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public XiniPath relativeTo(@NotNull final XiniPath prefix) {
        Objects.requireNonNull(prefix, "prefix");
        if (!this.startsWith(prefix)) {
            return null;
        }
        if (this.length() == prefix.length()) {
            return ROOT;
        }
        return new XiniPath(this.segments.subList(prefix.length(), this.length()).toArray(String[]::new));
    }

    /**
     * Reports whether another path is a segment-wise prefix.
     *
     * @param prefix the possible prefix
     * @return {@code true} when every prefix segment equals the corresponding segment
     * @throws NullPointerException if {@code prefix} is {@code null}
     */
    @Contract(pure = true)
    public boolean startsWith(@NotNull final XiniPath prefix) {
        Objects.requireNonNull(prefix, "prefix");
        if (prefix.length() > this.length()) {
            return false;
        }
        for (int index = 0; index < prefix.length(); index++) {
            if (!this.segments.get(index).equals(prefix.segments.get(index))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether the path is the empty root.
     *
     * @return {@code true} when the path has no segments
     */
    @Contract(pure = true)
    public boolean isRoot() {
        return this.segments.isEmpty();
    }

    /**
     * Compares paths segment-wise by Unicode code point, with shorter prefixes first.
     *
     * @param other the path to compare with
     * @return a negative value, zero or a positive value according to natural path order
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    public int compareTo(@NotNull final XiniPath other) {
        Objects.requireNonNull(other, "other");
        final int common = Math.min(this.length(), other.length());
        for (int index = 0; index < common; index++) {
            final int comparison = PathSegment.compareNames(this.segments.get(index), other.segments.get(index));
            if (comparison != 0) {
                return comparison;
            }
        }
        return Integer.compare(this.length(), other.length());
    }

    /**
     * Reports exact identity of all normalized segment names.
     *
     * @param other the value to compare
     * @return {@code true} only for a path with the same names
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof XiniPath path) || this.hash != path.hash || this.length() != path.length()) {
            return false;
        }
        for (int index = this.length() - 1; index >= 0; index--) {
            if (!this.segments.get(index).equals(path.segments.get(index))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns the deterministic precomputed hash of the segment sequence.
     *
     * @return the path hash
     */
    @Override
    public int hashCode() {
        return this.hash;
    }

    /**
     * Returns the canonical dotted source form.
     *
     * <p>The root is the empty string. Parsing the result always recreates an equal path. The operation is linear in
     * the emitted text and is not truncated because it is a round-trip representation.
     *
     * @return the canonical parseable path string
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder result = new StringBuilder();
        for (int index = 0; index < this.length(); index++) {
            if (index > 0) {
                result.append('.');
            }
            PathSegment.appendSource(result, this.segments.get(index));
        }
        return result.toString();
    }

    /**
     * Constructs a normalized path from decoded scanner names.
     *
     * @param names decoded, checked names
     * @return the path or shared root
     */
    @NotNull
    private static XiniPath fromDecoded(@NotNull final List<String> names) {
        if (names.isEmpty()) {
            return ROOT;
        }
        final String[] normalized = new String[names.size()];
        for (int index = 0; index < names.size(); index++) {
            normalized[index] = PathSegment.normalizedName(names.get(index), index);
        }
        return new XiniPath(normalized);
    }

    /**
     * Creates a public malformed-path exception without echoing the input.
     *
     * @param scan the failed scanner result
     * @return the programming-error exception
     */
    @NotNull
    private static IllegalArgumentException malformed(@NotNull final PathScan scan) {
        return new IllegalArgumentException("malformed path at offset " + scan.errorOffset() + ": "
                + scan.errorReason());
    }

    /**
     * Rejects a direct factory count beyond the global path limit.
     *
     * @param length the requested number of segments
     */
    private static void checkLength(final int length) {
        if (length > MAX_LENGTH) {
            throw tooLong(length);
        }
    }

    /**
     * Rejects a combined path count before an output array is allocated.
     *
     * @param left first path length
     * @param right second path length
     */
    private static void checkCombinedLength(final int left, final int right) {
        final long length = (long) left + right;
        if (length > MAX_LENGTH) {
            throw tooLong(length);
        }
    }

    /**
     * Creates the stable exception for a path beyond the segment limit.
     *
     * @param length the rejected count
     * @return the limit exception
     */
    @NotNull
    private static IllegalArgumentException tooLong(final long length) {
        return new IllegalArgumentException("a path has at most " + MAX_LENGTH + " segments, got " + length);
    }

    /**
     * Computes the deterministic mixed hash of checked names.
     *
     * @param names checked names in path order
     * @return the mixed path hash
     */
    private static int hash(@NotNull final String[] names) {
        int hash = names.length;
        for (final String name : names) {
            hash = (hash ^ name.hashCode()) * 0x9E3779B1;
        }
        return hash ^ hash >>> 15;
    }
}
