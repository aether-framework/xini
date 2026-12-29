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
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.store.internal.Bounded;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Describes where a planned entry line is inserted in one loaded file.
 *
 * <p>Equality identifies the logical location and intentionally ignores rendering style, allowing changes at one new
 * section to share a header. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class InsertionPoint {

    /**
     * Owning file.
     */
    @NotNull
    private final ResourceId file;
    /**
     * Absolute parent section.
     */
    @NotNull
    private final XiniPath section;
    /**
     * Point category.
     */
    @NotNull
    private final Kind kind;
    /**
     * Preceding entry, or the section that owns a preceding header.
     */
    @Nullable
    private final AnchorId after;
    /**
     * Original-tree insertion offset.
     */
    private final int offset;
    /**
     * Whether the point lies in a conditional branch.
     */
    private final boolean conditional;
    /**
     * New bracketed header line.
     */
    @Nullable
    private final String header;
    /**
     * Blank lines before a new header.
     */
    private final int blankLinesBefore;
    /**
     * File line ending.
     */
    @NotNull
    private final String lineEnding;

    /**
     * Stores validated insertion-point fields.
     *
     * @param file owning file
     * @param section absolute parent section
     * @param kind point category
     * @param after preceding entry or its containing section-header anchor, or {@code null}
     * @param offset original-tree offset
     * @param conditional whether the point is conditional
     * @param header bracketed header or {@code null}
     * @param blankLinesBefore new-section blank-line count
     * @param lineEnding file line ending
     * @throws NullPointerException if a required reference is {@code null}
     */
    private InsertionPoint(@NotNull final ResourceId file, @NotNull final XiniPath section,
                           @NotNull final Kind kind, @Nullable final AnchorId after, final int offset,
                           final boolean conditional, @Nullable final String header,
                           final int blankLinesBefore, @NotNull final String lineEnding) {
        this.file = Objects.requireNonNull(file, "file");
        this.section = Objects.requireNonNull(section, "section");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.after = after;
        this.offset = offset;
        this.conditional = conditional;
        this.header = header;
        this.blankLinesBefore = blankLinesBefore;
        this.lineEnding = Objects.requireNonNull(lineEnding, "lineEnding");
    }

    /**
     * Creates one validated insertion point.
     *
     * @param file owning file
     * @param section absolute parent section
     * @param kind point category
     * @param after preceding entry or containing section-header anchor, required exactly for {@link Kind#AFTER_ITEM}
     * @param offset nonnegative offset in the loaded tree
     * @param conditional whether the location is in an active conditional branch
     * @param header bracketed header line, required exactly for {@link Kind#NEW_SECTION}
     * @param blankLinesBefore zero to two blank lines, nonzero only for a new section
     * @param lineEnding LF, CRLF, or lone CR
     * @return a new insertion point
     * @throws NullPointerException if a required reference is {@code null}
     * @throws IllegalArgumentException if fields do not match the selected kind or bounds
     */
    @NotNull
    @Contract(value = "_, _, _, _, _, _, _, _, _ -> new", pure = true)
    public static InsertionPoint of(@NotNull final ResourceId file, @NotNull final XiniPath section,
                                    @NotNull final Kind kind, @Nullable final AnchorId after,
                                    @Range(from = 0, to = Integer.MAX_VALUE) final int offset,
                                    final boolean conditional, @Nullable final String header,
                                    @Range(from = 0, to = 2) final int blankLinesBefore,
                                    @NotNull final String lineEnding) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(section, "section");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(lineEnding, "lineEnding");
        if ((kind == Kind.AFTER_ITEM) != (after != null)) {
            throw new IllegalArgumentException("after must be present exactly for AFTER_ITEM");
        }
        if ((kind == Kind.NEW_SECTION) != (header != null)) {
            throw new IllegalArgumentException("header must be present exactly for NEW_SECTION");
        }
        if (offset < 0) {
            throw new IllegalArgumentException("offset must be nonnegative");
        }
        if (blankLinesBefore < 0 || blankLinesBefore > 2
                || (kind != Kind.NEW_SECTION && blankLinesBefore != 0)) {
            throw new IllegalArgumentException("blankLinesBefore must be 0 to 2 and nonzero only for NEW_SECTION");
        }
        if (!"\n".equals(lineEnding) && !"\r\n".equals(lineEnding) && !"\r".equals(lineEnding)) {
            throw new IllegalArgumentException("lineEnding must be LF, CRLF, or CR");
        }
        if (header != null && (header.indexOf('\r') >= 0 || header.indexOf('\n') >= 0)) {
            throw new IllegalArgumentException("header must be one line");
        }
        if (header != null && (header.length() < 3 || header.charAt(0) != '['
                || header.charAt(header.length() - 1) != ']')) {
            throw new IllegalArgumentException("header must be a non-empty bracketed header");
        }
        return new InsertionPoint(file, section, kind, after, offset, conditional, header,
                blankLinesBefore, lineEnding);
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
     * Returns the parent section.
     *
     * @return absolute section path, possibly root
     */
    @NotNull
    @Contract(pure = true)
    public XiniPath section() {
        return this.section;
    }

    /**
     * Returns the point category.
     *
     * @return insertion-point category
     */
    @NotNull
    @Contract(pure = true)
    public Kind kind() {
        return this.kind;
    }

    /**
     * Returns the preceding entry or section-header anchor.
     *
     * <p>When placement follows a section header with no direct entry, this is the anchor of that header's containing
     * section and {@link #offset()} is the header line end. A consumer resolves that section anchor as an instruction
     * to insert after its header; otherwise it resolves the preceding entry.
     *
     * @return anchor for {@link Kind#AFTER_ITEM}, otherwise {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public AnchorId after() {
        return this.after;
    }

    /**
     * Returns the original-tree offset.
     *
     * @return nonnegative UTF-16 offset
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int offset() {
        return this.offset;
    }

    /**
     * Reports whether the insertion lies in a conditional branch.
     *
     * @return conditional-location flag
     */
    @Contract(pure = true)
    public boolean isConditional() {
        return this.conditional;
    }

    /**
     * Returns the section header line.
     *
     * @return bracketed header for a new section, otherwise {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public String header() {
        return this.header;
    }

    /**
     * Returns the blank-line count before a new header.
     *
     * @return zero to two
     */
    @Contract(pure = true)
    public @Range(from = 0, to = 2) int blankLinesBefore() {
        return this.blankLinesBefore;
    }

    /**
     * Returns the target file's line ending.
     *
     * @return LF, CRLF, or lone CR
     */
    @NotNull
    @Contract(pure = true)
    public String lineEnding() {
        return this.lineEnding;
    }

    /**
     * Compares logical location fields and ignores style fields.
     *
     * @param other candidate value
     * @return location equality
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final InsertionPoint that && this.offset == that.offset
                && this.kind == that.kind && this.file.equals(that.file) && this.section.equals(that.section)
                && Objects.equals(this.after, that.after));
    }

    /**
     * Hashes logical location fields and ignores style fields.
     *
     * @return deterministic location hash
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.file, this.section, this.kind.name(), this.after, this.offset);
    }

    /**
     * Returns a bounded value-free point summary.
     *
     * @return kind, section and file
     */
    @NotNull
    @Override
    public String toString() {
        return "InsertionPoint[" + this.kind + ' ' + Bounded.path(this.section.toString()) + " in "
                + Bounded.path(this.file.toString()) + ']';
    }

    /**
     * Enumerates insertion-point shapes.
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
         * Insert after an anchored entry or after the header of an anchored section.
         */
        AFTER_ITEM,
        /**
         * Insert at the start of the root body.
         */
        START_OF_BODY,
        /**
         * Append a new section header and its first entry.
         */
        NEW_SECTION
    }
}
