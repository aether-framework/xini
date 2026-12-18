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

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.store.plan.CommentPolicy;
import de.splatgames.aether.xini.store.plan.WriteTarget;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Holds at most one pending change per path in first-change order.
 *
 * <p>Replacing a path retains its original position. Immutable instances are thread-safe; {@link Builder} is confined
 * to one thread and supports efficient batches.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Experimental
public final class ChangeLog {

    /**
     * Maximum number of simultaneously pending paths.
     */
    public static final int MAX_SIZE = 65_536;

    /**
     * Shared empty log.
     */
    @NotNull
    private static final ChangeLog EMPTY = new ChangeLog(new LinkedHashMap<>());

    /**
     * Path-indexed changes in first-change order.
     */
    @NotNull
    private final Map<XiniPath, PendingChange> byPath;

    /**
     * Stores an owned insertion-ordered map.
     *
     * @param byPath owned changes in first-change order
     * @throws NullPointerException if {@code byPath} is {@code null}
     */
    private ChangeLog(@NotNull final Map<XiniPath, PendingChange> byPath) {
        this.byPath = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(byPath, "byPath")));
    }

    /**
     * Returns the shared empty change log.
     *
     * @return immutable empty log
     */
    @NotNull
    @Contract(pure = true)
    public static ChangeLog empty() {
        return EMPTY;
    }

    /**
     * Returns a log containing a new or replacement change.
     *
     * @param change change to record
     * @return a new log, preserving an existing path's position
     * @throws NullPointerException if {@code change} is {@code null}
     * @throws IllegalStateException if a new path would exceed {@link #MAX_SIZE}
     */
    @NotNull
    @Contract(pure = true)
    public ChangeLog with(@NotNull final PendingChange change) {
        Objects.requireNonNull(change, "change");
        if (!this.byPath.containsKey(change.path()) && this.byPath.size() == MAX_SIZE) {
            throw new IllegalStateException("a change log cannot exceed " + MAX_SIZE + " paths");
        }
        final Map<XiniPath, PendingChange> copied = mutableCopy();
        copied.put(change.path(), change);
        return new ChangeLog(copied);
    }

    /**
     * Returns a log without one path.
     *
     * @param path path to remove
     * @return this log when absent, otherwise a new log
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public ChangeLog without(@NotNull final XiniPath path) {
        Objects.requireNonNull(path, "path");
        if (!this.byPath.containsKey(path)) {
            return this;
        }
        final Map<XiniPath, PendingChange> copied = mutableCopy();
        copied.remove(path);
        return copied.isEmpty() ? EMPTY : new ChangeLog(copied);
    }

    /**
     * Returns the part of this log that is still open after some files were written.
     *
     * <p>A target in a written file is done. A change without another target leaves the log; a change that also
     * targets other files keeps those targets, its value and its position. The text of the other files did not change,
     * so their targets stay valid.
     *
     * @param written files that hold their changes now; files this log does not target have no effect
     * @return this log when no target is done, otherwise a new log
     * @throws NullPointerException if {@code written} or an element is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public ChangeLog withoutTargetsIn(@NotNull final Collection<ResourceId> written) {
        final Set<ResourceId> done = Set.copyOf(Objects.requireNonNull(written, "written"));
        final Map<XiniPath, PendingChange> open = new LinkedHashMap<>();
        boolean changed = false;
        for (final PendingChange change : this.byPath.values()) {
            final List<WriteTarget> remaining = new ArrayList<>(change.targets().size());
            for (final WriteTarget target : change.targets()) {
                if (!done.contains(target.file())) {
                    remaining.add(target);
                }
            }
            if (remaining.size() == change.targets().size()) {
                open.put(change.path(), change);
                continue;
            }
            changed = true;
            if (!remaining.isEmpty()) {
                open.put(change.path(), change.withTargets(remaining));
            }
        }
        if (!changed) {
            return this;
        }
        return open.isEmpty() ? EMPTY : new ChangeLog(open);
    }

    /**
     * Returns a log whose removals follow one comment policy.
     *
     * @param policy policy of every pending removal in the returned log
     * @return this log when every removal has that policy already, otherwise a new log
     * @throws NullPointerException if {@code policy} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public ChangeLog withCommentPolicy(@NotNull final CommentPolicy policy) {
        Objects.requireNonNull(policy, "policy");
        Map<XiniPath, PendingChange> copied = null;
        for (final PendingChange change : this.byPath.values()) {
            if (change.kind() == XiniWriteRequest.Kind.REMOVE && change.comments() != policy) {
                if (copied == null) {
                    copied = mutableCopy();
                }
                copied.put(change.path(), change.withComments(policy));
            }
        }
        return copied == null ? this : new ChangeLog(copied);
    }

    /**
     * Finds the pending change for one path.
     *
     * @param path path to find
     * @return pending change, or {@code null}
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public PendingChange find(@NotNull final XiniPath path) {
        return this.byPath.get(Objects.requireNonNull(path, "path"));
    }

    /**
     * Reports whether one path is pending.
     *
     * @param path path to inspect
     * @return whether a change is present
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Contract(pure = true)
    public boolean contains(@NotNull final XiniPath path) {
        return this.byPath.containsKey(Objects.requireNonNull(path, "path"));
    }

    /**
     * Returns changes in first-change order.
     *
     * @return immutable ordered changes
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<PendingChange> changes() {
        return List.copyOf(this.byPath.values());
    }

    /**
     * Returns paths in first-change order.
     *
     * @return immutable ordered paths
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<XiniPath> paths() {
        return List.copyOf(this.byPath.keySet());
    }

    /**
     * Returns every change that has at least one target in a file.
     *
     * @param file target file identity
     * @return immutable changes in log order
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<PendingChange> changesFor(@NotNull final ResourceId file) {
        Objects.requireNonNull(file, "file");
        final List<PendingChange> result = new ArrayList<>();
        for (final PendingChange change : this.byPath.values()) {
            for (final WriteTarget target : change.targets()) {
                if (target.file().equals(file)) {
                    result.add(change);
                    break;
                }
            }
        }
        return List.copyOf(result);
    }

    /**
     * Returns dirty files in order of first target appearance.
     *
     * @return immutable ordered resource identities
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<ResourceId> files() {
        final Set<ResourceId> result = new LinkedHashSet<>();
        for (final PendingChange change : this.byPath.values()) {
            for (final WriteTarget target : change.targets()) {
                result.add(target.file());
            }
        }
        return List.copyOf(result);
    }

    /**
     * Returns the number of pending paths.
     *
     * @return size from zero through {@link #MAX_SIZE}
     */
    @Contract(pure = true)
    public @Range(from = 0, to = MAX_SIZE) int size() {
        return this.byPath.size();
    }

    /**
     * Reports whether no path is pending.
     *
     * @return whether this log is empty
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.byPath.isEmpty();
    }

    /**
     * Creates a mutable builder initialized from this log.
     *
     * @return a new thread-confined builder
     */
    @NotNull
    @Contract(value = "-> new", pure = true)
    public Builder toBuilder() {
        return new Builder(mutableCopy());
    }

    /**
     * Copies entries into an insertion-ordered mutable map.
     *
     * @return mutable copy in first-change order
     */
    @NotNull
    private Map<XiniPath, PendingChange> mutableCopy() {
        final Map<XiniPath, PendingChange> result = new LinkedHashMap<>();
        for (final Map.Entry<XiniPath, PendingChange> entry : this.byPath.entrySet()) {
            result.put(entry.getKey(), entry.getValue());
        }
        return result;
    }

    /**
     * Compares changes in order.
     *
     * @param other candidate value
     * @return ordered structural equality
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ChangeLog that && this.changes().equals(that.changes()));
    }

    /**
     * Hashes changes in order.
     *
     * @return deterministic ordered hash
     */
    @Override
    public int hashCode() {
        return this.changes().hashCode();
    }

    /**
     * Returns a value-free size summary.
     *
     * @return change and dirty-file counts
     */
    @NotNull
    @Override
    public String toString() {
        return "ChangeLog[" + this.size() + " changes, " + this.files().size() + " files]";
    }

    /**
     * Accumulates a bounded batch of changes before one immutable copy.
     *
     * <p>A builder is mutable, not thread-safe, and confined to one thread by contract. Built logs are independent of
     * later mutations.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public static final class Builder {

        /**
         * Mutable changes in first-change order.
         */
        @NotNull
        private final Map<XiniPath, PendingChange> byPath;

        /**
         * Stores one owned mutable map.
         *
         * @param byPath initial changes in first-change order
         * @throws NullPointerException if {@code byPath} is {@code null}
         */
        private Builder(@NotNull final Map<XiniPath, PendingChange> byPath) {
            this.byPath = Objects.requireNonNull(byPath, "byPath");
        }

        /**
         * Records a new or replacement change.
         *
         * @param change change to record
         * @return this builder
         * @throws NullPointerException if {@code change} is {@code null}
         * @throws IllegalStateException if a new path would exceed {@link #MAX_SIZE}
         */
        @NotNull
        public Builder record(@NotNull final PendingChange change) {
            Objects.requireNonNull(change, "change");
            if (!this.byPath.containsKey(change.path()) && this.byPath.size() == MAX_SIZE) {
                throw new IllegalStateException("a change log cannot exceed " + MAX_SIZE + " paths");
            }
            this.byPath.put(change.path(), change);
            return this;
        }

        /**
         * Removes one path when present.
         *
         * @param path path to remove
         * @return this builder
         * @throws NullPointerException if {@code path} is {@code null}
         */
        @NotNull
        public Builder remove(@NotNull final XiniPath path) {
            this.byPath.remove(Objects.requireNonNull(path, "path"));
            return this;
        }

        /**
         * Finds one pending path.
         *
         * @param path path to find
         * @return pending change, or {@code null}
         * @throws NullPointerException if {@code path} is {@code null}
         */
        @Nullable
        public PendingChange find(@NotNull final XiniPath path) {
            return this.byPath.get(Objects.requireNonNull(path, "path"));
        }

        /**
         * Returns the number of pending paths.
         *
         * @return size from zero through {@link #MAX_SIZE}
         */
        public @Range(from = 0, to = MAX_SIZE) int size() {
            return this.byPath.size();
        }

        /**
         * Builds an independent immutable snapshot.
         *
         * @return immutable change log
         */
        @NotNull
        public ChangeLog build() {
            if (this.byPath.isEmpty()) {
                return EMPTY;
            }
            return new ChangeLog(new LinkedHashMap<>(this.byPath));
        }
    }
}
