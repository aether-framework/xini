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
import de.splatgames.aether.xini.model.type.TypeRef;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Describes one written definition of a key in one file.
 *
 * <p>The optional value distinguishes a key without a delimiter from an empty value. A declaration produced by the
 * file-entry query holds context-free inference; a declaration in a chain holds the value after conformance to the
 * path's declared type. An annotation has three states: absent, usable, or present but malformed. Spans and one-based
 * line and code-point column locate the declaration without retaining source text. Instances are immutable and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class Declaration {

    /**
     * Normalized non-root key path.
     */
    @NotNull
    private final XiniPath path;
    /**
     * Canonical file identity.
     */
    @NotNull
    private final ResourceId resource;
    /**
     * Document-order index in the file.
     */
    private final int ordinal;
    /**
     * Complete entry span.
     */
    @NotNull
    private final Span span;
    /**
     * Key token span.
     */
    @NotNull
    private final Span keySpan;
    /**
     * Value token span, absent for no token.
     */
    @Nullable
    private final Span valueSpan;
    /**
     * One-based key line.
     */
    private final int line;
    /**
     * One-based key column in code points.
     */
    private final int column;
    /**
     * Parsed value, absent for no delimiter.
     */
    @Nullable
    private final XiniValue value;
    /**
     * Written type-reference span, including malformed annotations.
     */
    @Nullable
    private final Span typeSpan;
    /**
     * Usable written type reference.
     */
    @Nullable
    private final TypeRef typeRef;
    /**
     * Modifiers written directly on the definition.
     */
    @NotNull
    private final ModifierSet modifiers;
    /**
     * Effective modifiers within the defining file.
     */
    @NotNull
    private final ModifierSet effectiveModifiers;

    /**
     * Stores one validated declaration.
     *
     * @param path normalized key path
     * @param resource canonical file identity
     * @param ordinal document-order index
     * @param span entry span
     * @param keySpan key token span
     * @param valueSpan optional value token span
     * @param line one-based line
     * @param column one-based code-point column
     * @param value optional parsed value
     * @param typeSpan written type-reference span
     * @param typeRef usable type reference
     * @param modifiers modifiers written on the definition
     * @param effectiveModifiers effective modifiers in the defining file
     */
    private Declaration(@NotNull final XiniPath path, @NotNull final ResourceId resource, final int ordinal,
                        @NotNull final Span span, @NotNull final Span keySpan, @Nullable final Span valueSpan,
                        final int line, final int column, @Nullable final XiniValue value,
                        @Nullable final Span typeSpan, @Nullable final TypeRef typeRef,
                        @NotNull final ModifierSet modifiers, @NotNull final ModifierSet effectiveModifiers) {
        this.path = path;
        this.resource = resource;
        this.ordinal = ordinal;
        this.span = span;
        this.keySpan = keySpan;
        this.valueSpan = valueSpan;
        this.line = line;
        this.column = column;
        this.value = value;
        this.typeSpan = typeSpan;
        this.typeRef = typeRef;
        this.modifiers = modifiers;
        this.effectiveModifiers = effectiveModifiers;
    }

    /**
     * Creates one declaration after validating path and positions.
     *
     * @param path normalized non-root path
     * @param resource canonical file identity
     * @param ordinal zero-based document-order index
     * @param span complete entry span
     * @param keySpan key token span
     * @param valueSpan value token span, or {@code null}
     * @param line one-based key line
     * @param column one-based key column in code points
     * @param value parsed value, or {@code null} for no delimiter
     * @return a new immutable declaration
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is root, the ordinal is negative, or a position is below one
     */
    @NotNull
    @Contract(value = "_, _, _, _, _, _, _, _, _ -> new", pure = true)
    public static Declaration of(@NotNull final XiniPath path, @NotNull final ResourceId resource,
                                 @Range(from = 0, to = Integer.MAX_VALUE) final int ordinal,
                                 @NotNull final Span span, @NotNull final Span keySpan,
                                 @Nullable final Span valueSpan,
                                 @Range(from = 1, to = Integer.MAX_VALUE) final int line,
                                 @Range(from = 1, to = Integer.MAX_VALUE) final int column,
                                 @Nullable final XiniValue value) {
        return of(path, resource, ordinal, span, keySpan, valueSpan, line, column, value, null, null);
    }

    /**
     * Creates one declaration with its optional written type annotation.
     *
     * @param path normalized non-root path
     * @param resource canonical file identity
     * @param ordinal zero-based document-order index
     * @param span complete entry span
     * @param keySpan key token span
     * @param valueSpan value token span, or {@code null}
     * @param line one-based key line
     * @param column one-based key column in code points
     * @param value parsed value, or {@code null} for no delimiter
     * @param typeSpan type-reference span, or {@code null} without an annotation
     * @param typeRef usable type reference, or {@code null} without one or for a malformed annotation
     * @return a new immutable declaration
     * @throws NullPointerException if a required argument is {@code null}
     * @throws IllegalArgumentException if the path is root, the ordinal is negative, a position is below one, or a
     *                                  type reference has no corresponding span
     */
    @NotNull
    @Contract(value = "_, _, _, _, _, _, _, _, _, _, _ -> new", pure = true)
    public static Declaration of(@NotNull final XiniPath path, @NotNull final ResourceId resource,
                                 @Range(from = 0, to = Integer.MAX_VALUE) final int ordinal,
                                 @NotNull final Span span, @NotNull final Span keySpan,
                                 @Nullable final Span valueSpan,
                                 @Range(from = 1, to = Integer.MAX_VALUE) final int line,
                                 @Range(from = 1, to = Integer.MAX_VALUE) final int column,
                                 @Nullable final XiniValue value, @Nullable final Span typeSpan,
                                 @Nullable final TypeRef typeRef) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(resource, "resource");
        Objects.requireNonNull(span, "span");
        Objects.requireNonNull(keySpan, "keySpan");
        if (path.isRoot()) {
            throw new IllegalArgumentException("a declaration requires a non-root path");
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
        if (typeRef != null && typeSpan == null) {
            throw new IllegalArgumentException("a type reference requires its source span");
        }
        return new Declaration(path, resource, ordinal, span, keySpan, valueSpan, line, column, value,
                typeSpan, typeRef, ModifierSet.empty(), ModifierSet.empty());
    }

    /**
     * Returns the normalized non-root key path.
     *
     * @return the path
     */
    @NotNull
    public XiniPath path() { return this.path; }
    /**
     * Returns the canonical defining file identity.
     *
     * @return the resource
     */
    @NotNull
    public ResourceId resource() { return this.resource; }
    /**
     * Returns the declaration's zero-based document index.
     *
     * @return the ordinal
     */
    public @Range(from = 0, to = Integer.MAX_VALUE) int ordinal() { return this.ordinal; }
    /**
     * Returns the complete entry span.
     *
     * @return the entry span
     */
    @NotNull
    public Span span() { return this.span; }
    /**
     * Returns the key token span.
     *
     * @return the key span
     */
    @NotNull
    public Span keySpan() { return this.keySpan; }
    /**
     * Returns the value token span.
     *
     * @return the span, or {@code null} when no value token exists
     */
    @Nullable
    public Span valueSpan() { return this.valueSpan; }
    /**
     * Returns the one-based key line.
     *
     * @return the line
     */
    public @Range(from = 1, to = Integer.MAX_VALUE) int line() { return this.line; }
    /**
     * Returns the one-based key column in code points.
     *
     * @return the column
     */
    public @Range(from = 1, to = Integer.MAX_VALUE) int column() { return this.column; }
    /**
     * Returns the parsed value.
     *
     * @return the value, or {@code null} for a key without a delimiter
     */
    @Nullable
    public XiniValue value() { return this.value; }
    /**
     * Reports whether the declaration has a value.
     *
     * @return {@code true} when {@link #value()} is non-null
     */
    public boolean hasValue() { return this.value != null; }
    /**
     * Returns the written type-reference span.
     *
     * @return reference span, or {@code null} without an annotation
     */
    @Nullable
    public Span typeSpan() { return this.typeSpan; }
    /**
     * Returns the usable written type reference.
     *
     * @return reference, or {@code null} without an annotation and for a malformed annotation
     */
    @Nullable
    public TypeRef typeRef() { return this.typeRef; }
    /**
     * Reports whether the entry contains a type annotation, including a malformed one.
     *
     * @return whether {@link #typeSpan()} is non-null
     */
    public boolean hasTypeAnnotation() { return this.typeSpan != null; }

    /**
     * Returns modifiers written directly before the definition.
     *
     * @return immutable written modifier facts
     */
    @NotNull
    @Contract(pure = true)
    public ModifierSet modifiers() {
        return this.modifiers;
    }

    /**
     * Returns effective modifiers after section inheritance and same-file protective union.
     *
     * @return immutable effective modifier facts containing every written modifier
     */
    @NotNull
    @Contract(pure = true)
    public ModifierSet effectiveModifiers() {
        return this.effectiveModifiers;
    }

    /**
     * Reports whether untyped views of the declaration's value must be masked.
     *
     * @return whether the effective set contains {@link XiniModifier#SECRET}
     */
    @Contract(pure = true)
    public boolean isSecret() {
        return this.effectiveModifiers.contains(XiniModifier.SECRET);
    }

    /**
     * Returns a declaration with written and effective modifier facts.
     *
     * @param written modifiers written directly on the definition
     * @param effective effective modifiers within the defining file
     * @return the receiver when both sets are equal, otherwise a new declaration
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code effective} omits a written modifier
     */
    @NotNull
    @CheckReturnValue
    public Declaration withModifiers(@NotNull final ModifierSet written, @NotNull final ModifierSet effective) {
        Objects.requireNonNull(written, "written");
        Objects.requireNonNull(effective, "effective");
        if (!effective.asSet().containsAll(written.asSet())) {
            throw new IllegalArgumentException("effective modifiers must contain the written ones");
        }
        if (this.modifiers.equals(written) && this.effectiveModifiers.equals(effective)) {
            return this;
        }
        return new Declaration(this.path, this.resource, this.ordinal, this.span, this.keySpan, this.valueSpan,
                this.line, this.column, this.value, this.typeSpan, this.typeRef, written, effective);
    }

    /**
     * Returns a declaration with another non-null value and all source facts unchanged.
     *
     * @param value replacement value
     * @return this instance when the value is equal, otherwise a new declaration
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public Declaration withValue(@NotNull final XiniValue value) {
        Objects.requireNonNull(value, "value");
        if (value.equals(this.value)) {
            return this;
        }
        return new Declaration(this.path, this.resource, this.ordinal, this.span, this.keySpan, this.valueSpan,
                this.line, this.column, value, this.typeSpan, this.typeRef, this.modifiers, this.effectiveModifiers);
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
        return this == other || (other instanceof final Declaration that
                && this.ordinal == that.ordinal && this.line == that.line && this.column == that.column
                && this.path.equals(that.path) && this.resource.equals(that.resource) && this.span.equals(that.span)
                && this.keySpan.equals(that.keySpan) && Objects.equals(this.valueSpan, that.valueSpan)
                && Objects.equals(this.value, that.value) && Objects.equals(this.typeSpan, that.typeSpan)
                && Objects.equals(this.typeRef, that.typeRef) && this.modifiers.equals(that.modifiers)
                && this.effectiveModifiers.equals(that.effectiveModifiers));
    }

    /**
     * Hashes path, resource and ordinal to separate repeated occurrences.
     *
     * @return a deterministic structural hash
     */
    @Override
    public int hashCode() {
        int result = 31 * (31 * this.resource.hashCode() + this.path.hashCode()) + this.ordinal;
        result = 31 * result + this.modifiers.hashCode();
        return 31 * result + this.effectiveModifiers.hashCode();
    }

    /**
     * Returns position and ordinal without printing the value.
     *
     * @return a bounded declaration summary
     */
    @NotNull
    @Override
    public String toString() {
        return "Declaration[" + bounded(this.path.toString()) + " @" + this.line + ':' + this.column + " #"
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
