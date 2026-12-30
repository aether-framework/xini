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

package de.splatgames.aether.xini.store.plan;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.syntax.anchor.AnchorId;
import de.splatgames.aether.xini.store.internal.Bounded;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Identifies where one pending change writes in one loaded file.
 *
 * <p>A definition target names a stable entry anchor and its report line; an insertion target carries a complete
 * insertion point. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class WriteTarget {

    /**
     * Target category.
     */
    @NotNull
    private final Kind kind;
    /**
     * Owning file.
     */
    @NotNull
    private final ResourceId file;
    /**
     * Existing entry anchor.
     */
    @Nullable
    private final AnchorId anchor;
    /**
     * One-based report line, or zero.
     */
    private final int line;
    /**
     * Insertion location.
     */
    @Nullable
    private final InsertionPoint insertion;
    /**
     * Whether the target lies in an active conditional branch.
     */
    private final boolean conditional;

    /**
     * Stores one validated target.
     *
     * @param kind target category
     * @param file owning file
     * @param anchor definition anchor or {@code null}
     * @param line one-based definition line or zero
     * @param insertion insertion point or {@code null}
     * @param conditional whether a definition is conditional
     * @throws NullPointerException if {@code kind} or {@code file} is {@code null}
     */
    private WriteTarget(@NotNull final Kind kind, @NotNull final ResourceId file,
                        @Nullable final AnchorId anchor, final int line,
                        @Nullable final InsertionPoint insertion, final boolean conditional) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.file = Objects.requireNonNull(file, "file");
        this.anchor = anchor;
        this.line = line;
        this.insertion = insertion;
        this.conditional = conditional;
    }

    /**
     * Creates a target for one existing active definition.
     *
     * @param file owning file
     * @param anchor entry anchor in the loaded tree
     * @param line one-based source line
     * @param conditional whether the entry is in a conditional branch
     * @return a new definition target
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if {@code line} is less than one
     */
    @NotNull
    @Contract(value = "_, _, _, _ -> new", pure = true)
    public static WriteTarget definition(@NotNull final ResourceId file, @NotNull final AnchorId anchor,
                                         @Range(from = 1, to = Integer.MAX_VALUE) final int line,
                                         final boolean conditional) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(anchor, "anchor");
        if (line < 1) {
            throw new IllegalArgumentException("line must be positive");
        }
        return new WriteTarget(Kind.DEFINITION, file, anchor, line, null, conditional);
    }

    /**
     * Creates a target for one insertion point.
     *
     * @param point insertion location
     * @return a new insertion target
     * @throws NullPointerException if {@code point} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static WriteTarget insertion(@NotNull final InsertionPoint point) {
        final InsertionPoint checked = Objects.requireNonNull(point, "point");
        return new WriteTarget(Kind.INSERTION, checked.file(), null, 0, checked, checked.isConditional());
    }

    /**
     * Returns the target category.
     *
     * @return target category
     */
    @NotNull
    @Contract(pure = true)
    public Kind kind() {
        return this.kind;
    }

    /**
     * Returns the owning file.
     *
     * @return canonical resource identity
     */
    @NotNull
    @Contract(pure = true)
    public ResourceId file() {
        return this.file;
    }

    /**
     * Returns the existing entry anchor.
     *
     * @return definition anchor, or {@code null} for an insertion
     */
    @Nullable
    @Contract(pure = true)
    public AnchorId anchor() {
        return this.anchor;
    }

    /**
     * Returns the source report line.
     *
     * @return one-based definition line, or zero for an insertion
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int line() {
        return this.line;
    }

    /**
     * Returns the insertion point.
     *
     * @return insertion point, or {@code null} for a definition
     */
    @Nullable
    @Contract(pure = true)
    public InsertionPoint insertion() {
        return this.insertion;
    }

    /**
     * Reports whether the target lies in a conditional branch.
     *
     * @return conditional-target flag
     */
    @Contract(pure = true)
    public boolean isConditional() {
        return this.conditional;
    }

    /**
     * Compares every target field.
     *
     * @param other candidate value
     * @return structural equality
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final WriteTarget that && this.line == that.line
                && this.conditional == that.conditional && this.kind == that.kind && this.file.equals(that.file)
                && Objects.equals(this.anchor, that.anchor) && Objects.equals(this.insertion, that.insertion));
    }

    /**
     * Hashes every target field.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.kind.name(), this.file, this.anchor, this.line, this.insertion, this.conditional);
    }

    /**
     * Returns a bounded value-free target summary.
     *
     * @return target category, file and optional line
     */
    @NotNull
    @Override
    public String toString() {
        final String suffix = this.kind == Kind.DEFINITION ? ":" + this.line : "";
        return "WriteTarget[" + this.kind + ' ' + Bounded.path(this.file.toString()) + suffix + ']';
    }

    /**
     * Enumerates target shapes.
     *
     * <p>Constants are immutable and thread-safe.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Kind {
        /**
         * An existing active entry.
         */
        DEFINITION,
        /**
         * A location for a new entry line.
         */
        INSERTION
    }
}
