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

package de.splatgames.aether.xini.store;

import de.splatgames.aether.xini.store.io.AtomicFileWriter;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Selects conflict handling, comment removal and atomic-write policy for a save.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=saveOptions :
 * final XiniSaveOptions options = XiniSaveOptions.defaults()
 *         .withConflict(XiniSaveOptions.Conflict.OVERWRITE)
 *         .withCommentRemoval(XiniSaveOptions.CommentRemoval.SAME_LINE)
 *         .withRetries(8);
 * return options.conflict() + " " + options.retries();
 * }
 * <!-- @formatter:on -->
 *
 * <h2>Contract</h2>
 * Conflict detection compares the loaded byte count and SHA-256 digest with the current file. The default refuses an
 * external modification. Allowing in-place fallback applies only when atomic replacement is unsupported and makes that
 * outcome visible in the save result. A removal policy affects only removals that are planned after the option is
 * selected; a store receives already planned removals and does not reinterpret them.
 *
 * <h2>Thread safety</h2>
 * Instances are immutable and thread-safe. Copy methods return the same instance when the requested value is already
 * selected.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see XiniStore
 */
public final class XiniSaveOptions {

    /**
     * Number of atomic replacement retries used by default.
     */
    public static final int DEFAULT_RETRIES = AtomicFileWriter.DEFAULT_RETRIES;

    /**
     * Greatest accepted atomic replacement retry count.
     */
    public static final int MAX_RETRIES = AtomicFileWriter.MAX_RETRIES;

    /**
     * Shared default value.
     */
    @NotNull
    private static final XiniSaveOptions DEFAULTS = new XiniSaveOptions(
            Conflict.FAIL, CommentRemoval.ATTACHED, false, DEFAULT_RETRIES);

    /**
     * Reaction to an external file modification.
     */
    @NotNull
    private final Conflict conflict;

    /**
     * Comment policy exposed by the stable API.
     */
    @NotNull
    private final CommentRemoval commentRemoval;

    /**
     * Whether a proven non-atomic target may be rewritten in place.
     */
    private final boolean inPlaceFallback;

    /**
     * Number of retries after the first atomic replacement attempt.
     */
    private final int retries;

    /**
     * Stores one validated immutable option set.
     *
     * @param conflict external-change reaction
     * @param commentRemoval removal comment policy
     * @param inPlaceFallback whether explicit in-place fallback is allowed
     * @param retries retries after the first replacement attempt
     */
    private XiniSaveOptions(@NotNull final Conflict conflict, @NotNull final CommentRemoval commentRemoval,
                            final boolean inPlaceFallback, final int retries) {
        this.conflict = conflict;
        this.commentRemoval = commentRemoval;
        this.inPlaceFallback = inPlaceFallback;
        this.retries = retries;
    }

    /**
     * Returns the shared default option set.
     *
     * <p>The defaults are {@link Conflict#FAIL}, {@link CommentRemoval#ATTACHED}, no in-place fallback and four
     * retries.
     *
     * @return shared immutable defaults
     */
    @NotNull
    @Contract(pure = true)
    public static XiniSaveOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Returns a copy with the requested external-change reaction.
     *
     * @param conflict reaction to a changed or missing loaded file
     * @return this instance when unchanged, otherwise a new option set
     * @throws NullPointerException if {@code conflict} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public XiniSaveOptions withConflict(@NotNull final Conflict conflict) {
        final Conflict checked = Objects.requireNonNull(conflict, "conflict");
        return this.conflict == checked ? this
                : new XiniSaveOptions(checked, this.commentRemoval, this.inPlaceFallback, this.retries);
    }

    /**
     * Returns a copy with the comment policy for a later planned removal.
     *
     * @param removal comments removed together with an entry
     * @return this instance when unchanged, otherwise a new option set
     * @throws NullPointerException if {@code removal} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public XiniSaveOptions withCommentRemoval(@NotNull final CommentRemoval removal) {
        final CommentRemoval checked = Objects.requireNonNull(removal, "removal");
        return this.commentRemoval == checked ? this
                : new XiniSaveOptions(this.conflict, checked, this.inPlaceFallback, this.retries);
    }

    /**
     * Returns a copy that permits or forbids an explicit in-place fallback.
     *
     * <p>The fallback is attempted only when atomic replacement is unsupported. A successful fallback is reported as
     * {@link SaveResult.Status#WRITTEN_IN_PLACE} and with {@code XINI4039}. It does not cover a directory in which no
     * temporary file can be created: there the write is refused, also when the file itself is writable.
     *
     * @param allowed whether in-place rewriting is allowed
     * @return this instance when unchanged, otherwise a new option set
     */
    @NotNull
    @Contract(pure = true)
    public XiniSaveOptions withInPlaceFallback(final boolean allowed) {
        return this.inPlaceFallback == allowed ? this
                : new XiniSaveOptions(this.conflict, this.commentRemoval, allowed, this.retries);
    }

    /**
     * Returns a copy with the number of retries after the first atomic replacement attempt.
     *
     * @param retries retry count from zero through sixteen
     * @return this instance when unchanged, otherwise a new option set
     * @throws IllegalArgumentException if {@code retries} is outside zero through sixteen
     */
    @NotNull
    @Contract(pure = true)
    public XiniSaveOptions withRetries(@Range(from = 0, to = MAX_RETRIES) final int retries) {
        if (retries < 0 || retries > MAX_RETRIES) {
            throw new IllegalArgumentException("retries must be from 0 through " + MAX_RETRIES + ": " + retries);
        }
        return this.retries == retries ? this
                : new XiniSaveOptions(this.conflict, this.commentRemoval, this.inPlaceFallback, retries);
    }

    /**
     * Returns the reaction to an external modification.
     *
     * @return configured conflict reaction
     */
    @NotNull
    @Contract(pure = true)
    public Conflict conflict() {
        return this.conflict;
    }

    /**
     * Returns the comment policy used when a caller plans a removal.
     *
     * @return configured removal policy
     */
    @NotNull
    @Contract(pure = true)
    public CommentRemoval commentRemoval() {
        return this.commentRemoval;
    }

    /**
     * Reports whether non-atomic in-place fallback is allowed.
     *
     * @return configured fallback flag
     */
    @Contract(pure = true)
    public boolean inPlaceFallback() {
        return this.inPlaceFallback;
    }

    /**
     * Returns the retry count after the first atomic replacement attempt.
     *
     * @return retry count from zero through sixteen
     */
    @Contract(pure = true)
    public @Range(from = 0, to = MAX_RETRIES) int retries() {
        return this.retries;
    }

    /**
     * Compares all selected options.
     *
     * @param other candidate value
     * @return structural equality
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final XiniSaveOptions that
                && this.inPlaceFallback == that.inPlaceFallback && this.retries == that.retries
                && this.conflict == that.conflict && this.commentRemoval == that.commentRemoval);
    }

    /**
     * Hashes stable enum ordinals, the fallback flag and retry count.
     *
     * @return deterministic structural hash
     */
    @Override
    @SuppressWarnings("EnumOrdinal")
    public int hashCode() {
        int result = this.conflict.ordinal();
        result = 31 * result + this.commentRemoval.ordinal();
        result = 31 * result + Boolean.hashCode(this.inPlaceFallback);
        return 31 * result + this.retries;
    }

    /**
     * Returns every option without file paths or configuration values.
     *
     * @return bounded deterministic option summary
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniSaveOptions[conflict=" + this.conflict + ", comments=" + this.commentRemoval
                + ", inPlaceFallback=" + this.inPlaceFallback + ", retries=" + this.retries + ']';
    }

    /**
     * Selects the reaction when current file bytes differ from the loaded image.
     *
     * <p>Constants are immutable and thread-safe.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Conflict {
        /**
         * Refuses the complete save before any file is written and reports {@code XINI4031} or {@code XINI4032}.
         */
        FAIL,

        /**
         * Reports the conflict without writing; a configuration reloads changed files, plans pending changes again and
         * writes that new plan.
         */
        MERGE,

        /**
         * Writes the planned bytes over a changed or missing file and records {@code XINI4042} in the result.
         *
         * <p>A configuration refuses with {@code XINI4031} if a symbolic link leads to another file than the loaded
         * one.
         */
        OVERWRITE
    }

    /**
     * Selects which comments a later planned entry removal takes with it.
     *
     * <p>The constants have the same names and order as
     * {@link de.splatgames.aether.xini.store.plan.CommentPolicy}; callers map them by name without exposing that
     * experimental type from stable API. At INI level a semicolon or hash after a value belongs to the value, so
     * {@link #NONE} has the same effect as {@link #SAME_LINE}. Constants are immutable and thread-safe.
     *
     * <p>Documentation lines above the entry, written {@code ///}, always leave with it: above the next entry they
     * would document that one.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum CommentRemoval {
        /**
         * Removes the entry line, its same-line comment and the directly attached comment block above it.
         */
        ATTACHED,

        /**
         * Removes the entry line and its same-line comment while retaining attached comment lines above it.
         */
        SAME_LINE,

        /**
         * Removes only the entry and retains a XINI same-line comment as a comment-only line.
         */
        NONE
    }
}
