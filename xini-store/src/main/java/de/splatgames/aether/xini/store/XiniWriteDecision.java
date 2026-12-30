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

import de.splatgames.aether.xini.model.source.XiniFileImage;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/**
 * Represents one immutable answer from a {@link XiniWritePolicy}.
 *
 * <p>A decision proceeds at the default target, redirects to a graph file, or refuses with bounded host-supplied text.
 * The reason is never included in {@link #toString()}. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class XiniWriteDecision {

    /**
     * Maximum UTF-16 length of a refusal reason.
     */
    private static final int MAX_REASON_LENGTH = 1_024;

    /**
     * Shared proceed decision.
     */
    @NotNull
    private static final XiniWriteDecision PROCEED = new XiniWriteDecision(Kind.PROCEED, null, null);

    /**
     * Decision category.
     */
    @NotNull
    private final Kind kind;
    /**
     * Redirect target, when present.
     */
    @Nullable
    private final XiniFileImage target;
    /**
     * Refusal reason, when present.
     */
    @Nullable
    private final String reason;

    /**
     * Stores validated decision components.
     *
     * @param kind decision category
     * @param target redirect target or {@code null}
     * @param reason refusal reason or {@code null}
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    private XiniWriteDecision(@NotNull final Kind kind, @Nullable final XiniFileImage target,
                              @Nullable final String reason) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.target = target;
        this.reason = reason;
    }

    /**
     * Returns the shared decision to use the default target.
     *
     * @return the shared proceed decision
     */
    @NotNull
    @Contract(pure = true)
    public static XiniWriteDecision proceed() {
        return PROCEED;
    }

    /**
     * Creates a decision that redirects the change to one loaded file.
     *
     * @param file requested target file
     * @return a new redirect decision
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static XiniWriteDecision writeTo(@NotNull final XiniFileImage file) {
        return new XiniWriteDecision(Kind.WRITE_TO, Objects.requireNonNull(file, "file"), null);
    }

    /**
     * Creates a refusal with bounded host-supplied explanatory text.
     *
     * @param reason non-blank reason of at most 1,024 UTF-16 units
     * @return a new refusal decision
     * @throws NullPointerException if {@code reason} is {@code null}
     * @throws IllegalArgumentException if the stripped reason is empty or too long
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static XiniWriteDecision refuse(@NotNull final String reason) {
        final String checked = Objects.requireNonNull(reason, "reason").strip();
        if (checked.isEmpty() || checked.length() > MAX_REASON_LENGTH) {
            throw new IllegalArgumentException("reason must have 1 to 1024 UTF-16 units after stripping");
        }
        return new XiniWriteDecision(Kind.REFUSE, null, checked);
    }

    /**
     * Returns the decision category.
     *
     * @return the category
     */
    @NotNull
    @Contract(pure = true)
    public Kind kind() {
        return this.kind;
    }

    /**
     * Returns the redirect target.
     *
     * @return target for {@link Kind#WRITE_TO}, otherwise {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public XiniFileImage target() {
        return this.target;
    }

    /**
     * Returns the refusal reason.
     *
     * @return reason for {@link Kind#REFUSE}, otherwise {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public String reason() {
        return this.reason;
    }

    /**
     * Compares category, target resource and reason.
     *
     * @param other candidate value
     * @return structural equality
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof final XiniWriteDecision that) || this.kind != that.kind
                || !Objects.equals(this.reason, that.reason)) {
            return false;
        }
        return Objects.equals(this.target == null ? null : this.target.resource(),
                that.target == null ? null : that.target.resource());
    }

    /**
     * Hashes category, target resource and reason.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.kind.name(), this.target == null ? null : this.target.resource(), this.reason);
    }

    /**
     * Returns a bounded value-free summary.
     *
     * @return decision category without reason text
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniWriteDecision[" + this.kind + ']';
    }

    /**
     * Enumerates write-policy answers.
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
         * Use the planner's default target.
         */
        PROCEED,
        /**
         * Redirect the change to another loaded file.
         */
        WRITE_TO,
        /**
         * Refuse the requested change.
         */
        REFUSE
    }
}
