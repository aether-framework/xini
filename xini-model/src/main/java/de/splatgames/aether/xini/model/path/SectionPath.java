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

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Represents a path in its role as the prefix established by a section header.
 *
 * <p>A section contains proper descendant key paths, not a value stored exactly at the section's path. Containment is
 * deep: section {@code [a]} contains {@code a.b.c}. The root section has no header form in a file.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=sectionKeys :
 * final SectionPath section = SectionPath.of(XiniPath.parse("server"));
 * final XiniPath relative = XiniPath.parse("http.port");
 * final boolean admitted = section.admits(relative, 32);
 * final XiniPath absolute = section.key(relative);
 * return List.of(admitted, section.contains(absolute), section.ancestors());
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Navigation and containment are linear in the bounded path depth.
 * {@link #ancestors()} materializes every prefix and is proportional to the segment references in its result.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniPath
 */
@ApiStatus.Experimental
public final class SectionPath implements Comparable<SectionPath> {

    /**
     * Shared root section.
     */
    @NotNull
    private static final SectionPath ROOT = new SectionPath(XiniPath.root());

    /**
     * Prefix represented by the section.
     */
    @NotNull
    private final XiniPath path;

    /**
     * Stores one checked section prefix.
     *
     * @param path the section prefix
     */
    private SectionPath(@NotNull final XiniPath path) {
        this.path = path;
    }

    /**
     * Returns the shared root section.
     *
     * @return the section whose prefix is the root path
     */
    @NotNull
    @Contract(pure = true)
    public static SectionPath root() {
        return ROOT;
    }

    /**
     * Creates a section role for a path.
     *
     * @param path the section prefix
     * @return the shared root for the root path, otherwise a new section value
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    @Contract(value = "null -> fail", pure = true)
    public static SectionPath of(@NotNull final XiniPath path) {
        Objects.requireNonNull(path, "path");
        return path.isRoot() ? ROOT : new SectionPath(path);
    }

    /**
     * Returns the section prefix.
     *
     * @return the immutable path
     */
    @NotNull
    @Contract(pure = true)
    public XiniPath path() {
        return this.path;
    }

    /**
     * Reports whether the section is the root.
     *
     * @return {@code true} when the prefix is empty
     */
    @Contract(pure = true)
    public boolean isRoot() {
        return this.path.isRoot();
    }

    /**
     * Returns the number of segments in the section prefix.
     *
     * @return a value from zero through {@link XiniPath#MAX_LENGTH}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = XiniPath.MAX_LENGTH) int depth() {
        return this.path.length();
    }

    /**
     * Returns the section one prefix segment shorter.
     *
     * @return the parent, the root for a one-segment section, or {@code null} for the root
     */
    @Nullable
    @Contract(pure = true)
    public SectionPath parent() {
        final XiniPath parent = this.path.parent();
        return parent == null ? null : of(parent);
    }

    /**
     * Returns every proper non-empty prefix, shortest first.
     *
     * @return an unmodifiable list of implicit parent sections
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<SectionPath> ancestors() {
        if (this.depth() <= 1) {
            return List.of();
        }
        final List<String> names = this.path.segments();
        final List<SectionPath> result = new ArrayList<>(this.depth() - 1);
        for (int length = 1; length < this.depth(); length++) {
            result.add(new SectionPath(new XiniPath(names.subList(0, length).toArray(String[]::new))));
        }
        return List.copyOf(result);
    }

    /**
     * Reports whether an absolute key is a proper descendant of the section prefix.
     *
     * @param key the absolute key path
     * @return {@code true} for a descendant, excluding the section's own path
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @Contract(pure = true)
    public boolean contains(@NotNull final XiniPath key) {
        Objects.requireNonNull(key, "key");
        return key.length() > this.depth() && key.startsWith(this.path);
    }

    /**
     * Returns a contained key relative to this section.
     *
     * @param key the absolute key path
     * @return the non-root relative key, or {@code null} when the key is not contained
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public XiniPath relativize(@NotNull final XiniPath key) {
        Objects.requireNonNull(key, "key");
        return this.contains(key) ? key.relativeTo(this.path) : null;
    }

    /**
     * Reports whether a non-root relative key fits a configured absolute path-depth limit.
     *
     * <p>The check allocates no combined path. A successful check guarantees that {@link #key(XiniPath)} cannot fail
     * for path length.
     *
     * @param key the relative key path
     * @param maxDepth the configured maximum absolute depth, from 1 through {@link XiniPath#MAX_LENGTH}
     * @return {@code true} when the key is non-root and its resolved depth fits
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalArgumentException if {@code maxDepth} is outside the documented range
     */
    @Contract(pure = true)
    public boolean admits(@NotNull final XiniPath key,
                          @Range(from = 1, to = XiniPath.MAX_LENGTH) final int maxDepth) {
        Objects.requireNonNull(key, "key");
        if (maxDepth < 1 || maxDepth > XiniPath.MAX_LENGTH) {
            throw new IllegalArgumentException("maxDepth must be between 1 and " + XiniPath.MAX_LENGTH + ", got "
                    + maxDepth);
        }
        return !key.isRoot() && this.depth() + key.length() <= maxDepth;
    }

    /**
     * Resolves a non-root relative key beneath the section prefix.
     *
     * @param key the relative key path
     * @return the absolute key path
     * @throws NullPointerException if {@code key} is {@code null}
     * @throws IllegalArgumentException if {@code key} is root or the resolved path is too long
     */
    @NotNull
    @Contract(pure = true)
    public XiniPath key(@NotNull final XiniPath key) {
        Objects.requireNonNull(key, "key");
        if (key.isRoot()) {
            throw new IllegalArgumentException("a key path has at least one segment");
        }
        return this.path.resolve(key);
    }

    /**
     * Compares section prefixes by natural path order.
     *
     * @param other the section to compare with
     * @return a negative value, zero or a positive value according to path order
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    public int compareTo(@NotNull final SectionPath other) {
        Objects.requireNonNull(other, "other");
        return this.path.compareTo(other.path);
    }

    /**
     * Reports identity of the section prefix and never equals a bare {@link XiniPath}.
     *
     * @param other the value to compare
     * @return {@code true} only for a section with the same prefix
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof SectionPath section && this.path.equals(section.path));
    }

    /**
     * Returns the hash of the represented prefix.
     *
     * @return the path hash
     */
    @Override
    public int hashCode() {
        return this.path.hashCode();
    }

    /**
     * Returns a bracketed form for messages.
     *
     * <p>The root is {@code []}, although a root header does not exist in a file. Only names, never values, are shown.
     *
     * @return the bracketed canonical path
     */
    @NotNull
    @Override
    public String toString() {
        return "[" + this.path + "]";
    }
}
