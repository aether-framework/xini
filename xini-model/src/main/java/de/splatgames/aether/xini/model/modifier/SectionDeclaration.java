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

package de.splatgames.aether.xini.model.modifier;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Describes one written declaration of a section in one file.
 *
 * <p>The path is absolute and never the root. Spans and one-based line and code-point column locate the header without
 * retaining source text. Two headers that reopen one path remain separate declarations in document order. Instances
 * are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class SectionDeclaration {

    /**
     * Normalized absolute section path.
     */
    @NotNull
    private final XiniPath path;
    /**
     * Canonical file identity.
     */
    @NotNull
    private final ResourceId resource;
    /**
     * Document-order index among section declarations.
     */
    private final int ordinal;
    /**
     * Complete section-header span.
     */
    @NotNull
    private final Span span;
    /**
     * Section-path or opaque-name span.
     */
    @NotNull
    private final Span pathSpan;
    /**
     * One-based path line.
     */
    private final int line;
    /**
     * One-based path column in code points.
     */
    private final int column;
    /**
     * Modifiers written on this header.
     */
    @NotNull
    private final ModifierSet modifiers;

    /**
     * Stores one validated declaration.
     *
     * @param path normalized absolute path
     * @param resource canonical file identity
     * @param ordinal document-order index
     * @param span complete header span
     * @param pathSpan path source span
     * @param line one-based line
     * @param column one-based code-point column
     * @param modifiers modifiers written on the header
     */
    private SectionDeclaration(@NotNull final XiniPath path, @NotNull final ResourceId resource, final int ordinal,
                               @NotNull final Span span, @NotNull final Span pathSpan, final int line,
                               final int column, @NotNull final ModifierSet modifiers) {
        this.path = path;
        this.resource = resource;
        this.ordinal = ordinal;
        this.span = span;
        this.pathSpan = pathSpan;
        this.line = line;
        this.column = column;
        this.modifiers = modifiers;
    }

    /**
     * Creates one section declaration after validating its path and positions.
     *
     * @param path normalized absolute non-root path
     * @param resource canonical file identity
     * @param ordinal zero-based document-order index among section declarations
     * @param span complete section-header span
     * @param pathSpan section-path or opaque-name span
     * @param line one-based path line
     * @param column one-based code-point column
     * @return a new immutable declaration
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is root, {@code ordinal} is negative, or a position is below one
     */
    @NotNull
    @Contract(value = "_, _, _, _, _, _, _ -> new", pure = true)
    public static SectionDeclaration of(@NotNull final XiniPath path, @NotNull final ResourceId resource,
                                        @Range(from = 0, to = Integer.MAX_VALUE) final int ordinal,
                                        @NotNull final Span span, @NotNull final Span pathSpan,
                                        @Range(from = 1, to = Integer.MAX_VALUE) final int line,
                                        @Range(from = 1, to = Integer.MAX_VALUE) final int column) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(pathSpan, "pathSpan");
        if (path.isRoot()) {
            throw new IllegalArgumentException("a section declaration requires a non-root path");
        }
        if (ordinal < 0) {
            throw new IllegalArgumentException("ordinal must be nonnegative: " + ordinal);
        }
        if (line < 1) {
            throw new IllegalArgumentException("line must be at least 1: " + line);
        }
        if (column < 1) {
            throw new IllegalArgumentException("column must be at least 1: " + column);
        }
        return new SectionDeclaration(path, resource, ordinal, span, pathSpan, line, column, ModifierSet.empty());
    }

    /**
     * Returns the normalized absolute non-root path.
     *
     * @return the section path
     */
    @NotNull
    public XiniPath path() {
        return this.path;
    }

    /**
     * Returns the canonical defining file identity.
     *
     * @return the resource identity
     */
    @NotNull
    public ResourceId resource() {
        return this.resource;
    }

    /**
     * Returns the zero-based document index among section declarations.
     *
     * @return the declaration ordinal
     */
    public @Range(from = 0, to = Integer.MAX_VALUE) int ordinal() {
        return this.ordinal;
    }

    /**
     * Returns the complete section-header span.
     *
     * @return the header span
     */
    @NotNull
    public Span span() {
        return this.span;
    }

    /**
     * Returns the source span that supplied the path.
     *
     * @return the section-path or opaque-name span
     */
    @NotNull
    public Span pathSpan() {
        return this.pathSpan;
    }

    /**
     * Returns the one-based line of the path's first character.
     *
     * @return the line number
     */
    public @Range(from = 1, to = Integer.MAX_VALUE) int line() {
        return this.line;
    }

    /**
     * Returns the one-based code-point column of the path's first character.
     *
     * @return the column number
     */
    public @Range(from = 1, to = Integer.MAX_VALUE) int column() {
        return this.column;
    }

    /**
     * Returns modifiers written directly on this header.
     *
     * @return immutable written modifier facts
     */
    @NotNull
    @Contract(pure = true)
    public ModifierSet modifiers() {
        return this.modifiers;
    }

    /**
     * Returns a section declaration with another written modifier set.
     *
     * @param modifiers replacement written modifier facts
     * @return the receiver when equal, otherwise a new declaration
     * @throws NullPointerException if {@code modifiers} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    public SectionDeclaration withModifiers(@NotNull final ModifierSet modifiers) {
        Objects.requireNonNull(modifiers, "modifiers");
        if (this.modifiers.equals(modifiers)) {
            return this;
        }
        return new SectionDeclaration(this.path, this.resource, this.ordinal, this.span, this.pathSpan,
                this.line, this.column, modifiers);
    }

    /**
     * Compares every declaration fact structurally.
     *
     * @param other value to compare
     * @return whether all facts are equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final SectionDeclaration that
                && this.ordinal == that.ordinal && this.line == that.line && this.column == that.column
                && this.path.equals(that.path) && this.resource.equals(that.resource) && this.span.equals(that.span)
                && this.pathSpan.equals(that.pathSpan) && this.modifiers.equals(that.modifiers));
    }

    /**
     * Hashes path, resource and ordinal to separate reopened sections.
     *
     * @return a deterministic structural hash
     */
    @Override
    public int hashCode() {
        return 31 * (31 * (31 * this.resource.hashCode() + this.path.hashCode()) + this.ordinal)
                + this.modifiers.hashCode();
    }

    /**
     * Returns path, position and ordinal without source text.
     *
     * @return a bounded declaration summary
     */
    @NotNull
    @Override
    public String toString() {
        return "SectionDeclaration[" + bounded(this.path.toString()) + " @" + this.line + ':' + this.column + " #"
                + this.ordinal + ']';
    }

    /**
     * Bounds a path without splitting a surrogate pair.
     *
     * @param value path text
     * @return bounded text
     */
    @NotNull
    private static String bounded(@NotNull final String value) {
        if (value.length() <= 60) {
            return value;
        }
        int end = 60;
        if (Character.isHighSurrogate(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(0, end) + "...";
    }
}
