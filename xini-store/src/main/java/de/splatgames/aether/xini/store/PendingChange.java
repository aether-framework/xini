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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.internal.Bounded;
import de.splatgames.aether.xini.store.plan.CommentPolicy;
import de.splatgames.aether.xini.store.plan.WriteTarget;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Records one validated change that can later be applied to loaded source text.
 *
 * <p>The spelling may contain plain secret text and must never be logged; {@link #toString()} omits both spelling and
 * value. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class PendingChange {

    /**
     * Planned operation.
     */
    @NotNull
    private final XiniWriteRequest.Kind kind;
    /**
     * Changed path.
     */
    @NotNull
    private final XiniPath path;
    /**
     * New value, secret-wrapped when required.
     */
    @Nullable
    private final XiniValue value;
    /**
     * Active source targets.
     */
    @NotNull
    private final List<WriteTarget> targets;
    /**
     * Literal or complete entry spelling.
     */
    @Nullable
    private final String spelling;
    /**
     * Removal comment policy.
     */
    @Nullable
    private final CommentPolicy comments;
    /**
     * Non-error diagnostics.
     */
    @NotNull
    private final List<Diagnostic> notes;
    /**
     * Whether the changed key is secret.
     */
    private final boolean secret;

    /**
     * Stores one planner-validated change.
     *
     * @param kind planned operation
     * @param path changed key path
     * @param value new value, or {@code null} for removal
     * @param targets non-empty active target list
     * @param spelling value or entry spelling, or {@code null} for removal
     * @param comments removal comment policy, otherwise {@code null}
     * @param notes non-error diagnostics
     * @param secret whether the path is secret
     * @throws NullPointerException if a required argument or collection element is {@code null}
     * @throws IllegalArgumentException if operation-specific fields are inconsistent
     */
    PendingChange(@NotNull final XiniWriteRequest.Kind kind, @NotNull final XiniPath path,
                  @Nullable final XiniValue value, @NotNull final List<WriteTarget> targets,
                  @Nullable final String spelling, @Nullable final CommentPolicy comments,
                  @NotNull final List<Diagnostic> notes, final boolean secret) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.path = Objects.requireNonNull(path, "path");
        this.value = value;
        this.targets = List.copyOf(Objects.requireNonNull(targets, "targets"));
        this.spelling = spelling;
        this.comments = comments;
        this.notes = List.copyOf(Objects.requireNonNull(notes, "notes"));
        this.secret = secret;
        if (this.path.isRoot()) {
            throw new IllegalArgumentException("path must not be root");
        }
        if (this.targets.isEmpty()) {
            throw new IllegalArgumentException("a pending change must have at least one target");
        }
        final boolean removal = kind == XiniWriteRequest.Kind.REMOVE;
        if (removal != (value == null) || removal != (spelling == null) || removal != (comments != null)) {
            throw new IllegalArgumentException("remove fields are inconsistent with the operation kind");
        }
        for (final Diagnostic note : this.notes) {
            if (note.severity().isError()) {
                throw new IllegalArgumentException("pending change notes must not contain an error");
            }
        }
    }

    /**
     * Returns the planned operation.
     *
     * @return operation kind
     */
    @NotNull
    @Contract(pure = true)
    public XiniWriteRequest.Kind kind() {
        return this.kind;
    }

    /**
     * Returns the changed path.
     *
     * @return non-root absolute path
     */
    @NotNull
    @Contract(pure = true)
    public XiniPath path() {
        return this.path;
    }

    /**
     * Returns the new value.
     *
     * @return secret-wrapped value, or {@code null} for removal
     */
    @Nullable
    @Contract(pure = true)
    public XiniValue value() {
        return this.value;
    }

    /**
     * Returns active source targets.
     *
     * @return immutable non-empty target list
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<WriteTarget> targets() {
        return this.targets;
    }

    /**
     * Returns the source spelling prepared by the planner.
     *
     * <p>The returned text holds the plain text of a secret and must never be logged.
     *
     * @return literal or complete entry line, or {@code null} for removal
     */
    @Nullable
    @Contract(pure = true)
    public String spelling() {
        return this.spelling;
    }

    /**
     * Returns the removal comment policy.
     *
     * @return policy for removal, otherwise {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public CommentPolicy comments() {
        return this.comments;
    }

    /**
     * Returns non-error diagnostics emitted with this change.
     *
     * @return immutable note list
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<Diagnostic> notes() {
        return this.notes;
    }

    /**
     * Reports whether the changed path is secret.
     *
     * @return secret classification
     */
    @Contract(pure = true)
    public boolean isSecret() {
        return this.secret;
    }

    /**
     * Returns this change with other targets.
     *
     * @param remaining non-empty targets of the returned change
     * @return new change that differs in its targets only
     * @throws NullPointerException if {@code remaining} or an element is {@code null}
     * @throws IllegalArgumentException if {@code remaining} is empty
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    PendingChange withTargets(@NotNull final List<WriteTarget> remaining) {
        return new PendingChange(this.kind, this.path, this.value, remaining, this.spelling, this.comments,
                this.notes, this.secret);
    }

    /**
     * Returns this removal with another comment policy.
     *
     * @param policy policy of the returned removal
     * @return new change that differs in its comment policy only
     * @throws NullPointerException if {@code policy} is {@code null}
     * @throws IllegalArgumentException if this change is no removal
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    PendingChange withComments(@NotNull final CommentPolicy policy) {
        return new PendingChange(this.kind, this.path, this.value, this.targets, this.spelling,
                Objects.requireNonNull(policy, "policy"), this.notes, this.secret);
    }

    /**
     * Compares persisted change fields and excludes notes.
     *
     * @param other candidate value
     * @return structural equality
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final PendingChange that && this.kind == that.kind
                && this.path.equals(that.path) && Objects.equals(this.value, that.value)
                && this.targets.equals(that.targets) && Objects.equals(this.spelling, that.spelling)
                && Objects.equals(this.comments, that.comments));
    }

    /**
     * Hashes persisted change fields and excludes notes without deriving a hash from secret spelling.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() {
        final String hashedSpelling = this.value instanceof XiniValue.Secret ? null : this.spelling;
        final String commentsName = this.comments == null ? null : this.comments.name();
        return Objects.hash(this.kind.name(), this.path, this.value, this.targets, hashedSpelling, commentsName);
    }

    /**
     * Returns a bounded value-free summary.
     *
     * @return operation, path and first target file
     */
    @NotNull
    @Override
    public String toString() {
        return "PendingChange[" + this.kind + ' ' + Bounded.path(this.path.toString()) + " -> "
                + Bounded.path(this.targets.getFirst().file().toString()) + ']';
    }
}
