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

import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Preserves one module or file target written in an {@code open(...)} modifier.
 *
 * <p>A module target retains its dotted name. A file target retains decoded quoted text. The value performs no module
 * graph or path validation; override resolution decides whether the target matches a defining file. Equality includes
 * the source span, allowing repeated equal spellings at different sites to remain distinct.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=openTargetKinds :
 * final OpenTarget module = OpenTarget.module("app.prod", Span.of(SourceId.of(0), 0, 1));
 * final OpenTarget file = OpenTarget.file("base.xini", Span.of(SourceId.of(0), 9, 10));
 * return module.isModule() && file.isFile();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModifierSet#openTargets()
 */
@ApiStatus.Experimental
public final class OpenTarget {

    /**
     * Target category.
     */
    @NotNull
    private final Kind kind;
    /**
     * Dotted module name or decoded file path.
     */
    @NotNull
    private final String text;
    /**
     * Complete argument span.
     */
    @NotNull
    private final Span span;

    /**
     * Stores one validated target.
     *
     * @param kind target category
     * @param text non-empty target text
     * @param span complete source span
     */
    private OpenTarget(@NotNull final Kind kind, @NotNull final String text, @NotNull final Span span) {
        this.kind = kind;
        this.text = text;
        this.span = span;
    }

    /**
     * Creates a dotted module-name target.
     *
     * @param name dotted module name as written, without surrounding blanks
     * @param span complete argument span
     * @return a new module target
     * @throws NullPointerException if {@code name} or {@code span} is {@code null}
     * @throws IllegalArgumentException if {@code name} is empty
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static OpenTarget module(@NotNull final String name, @NotNull final Span span) {
        return create(Kind.MODULE, name, span);
    }

    /**
     * Creates a decoded file-path target.
     *
     * @param path decoded path text without quotes
     * @param span complete argument span
     * @return a new file target
     * @throws NullPointerException if {@code path} or {@code span} is {@code null}
     * @throws IllegalArgumentException if {@code path} is empty
     */
    @NotNull
    @Contract(value = "_, _ -> new", pure = true)
    public static OpenTarget file(@NotNull final String path, @NotNull final Span span) {
        return create(Kind.FILE, path, span);
    }

    /**
     * Validates and creates one target.
     *
     * @param kind target category
     * @param text target text
     * @param span argument span
     * @return a new target
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code text} is empty
     */
    @NotNull
    private static OpenTarget create(@NotNull final Kind kind, @NotNull final String text,
                                     @NotNull final Span span) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(span, "span");
        if (text.isEmpty()) {
            throw new IllegalArgumentException("target text must not be empty");
        }
        return new OpenTarget(kind, text, span);
    }

    /**
     * Reports whether the text names a module.
     *
     * @return {@code true} exactly for a module target
     */
    @Contract(pure = true)
    public boolean isModule() {
        return this.kind == Kind.MODULE;
    }

    /**
     * Reports whether the text names a file.
     *
     * @return {@code true} exactly for a file target
     */
    @Contract(pure = true)
    public boolean isFile() {
        return this.kind == Kind.FILE;
    }

    /**
     * Returns the dotted module name or decoded file path.
     *
     * @return non-empty target text
     */
    @NotNull
    @Contract(pure = true)
    public String text() {
        return this.text;
    }

    /**
     * Returns the complete argument span.
     *
     * @return source span of the target
     */
    @NotNull
    @Contract(pure = true)
    public Span span() {
        return this.span;
    }

    /**
     * Compares category, text, and source span.
     *
     * @param other value to compare
     * @return whether every target fact is equal
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final OpenTarget that && this.kind == that.kind
                && this.text.equals(that.text) && this.span.equals(that.span));
    }

    /**
     * Hashes category, text, and source span.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() {
        return 31 * (31 * this.kind.ordinal() + this.text.hashCode()) + this.span.hashCode();
    }

    /**
     * Returns a bounded target summary without surrounding source text.
     *
     * @return {@code module name} or a single-quoted file path
     */
    @NotNull
    @Override
    public String toString() {
        return this.kind == Kind.MODULE ? "module " + bounded(this.text) : "file '" + bounded(this.text) + "'";
    }

    /**
     * Bounds target text without splitting a surrogate pair.
     *
     * <p>The same bound is used by {@link Declaration}; the private copies keep both public values independent.
     *
     * @param value target text
     * @return text of at most 63 UTF-16 units including an ellipsis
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

    /**
     * Distinguishes module and file targets.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Kind {
        /**
         * A dotted module-name target.
         */
        MODULE,
        /**
         * A decoded file-path target.
         */
        FILE
    }
}
