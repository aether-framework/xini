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

package de.splatgames.aether.xini.internal.live;

import de.splatgames.aether.xini.event.XiniChange;
import de.splatgames.aether.xini.internal.view.SnapshotView;
import de.splatgames.aether.xini.live.XiniSnapshot;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

import java.util.List;
import java.util.Objects;

/**
 * Holds one delivered change.
 *
 * <p>The snapshots are the very views the live configuration handed out while they were current, so a listener can
 * recognise them by identity.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LiveChange implements XiniChange {

    /**
     * View published directly before the change.
     */
    @NotNull
    private final SnapshotView previous;

    /**
     * View the change published.
     */
    @NotNull
    private final SnapshotView current;

    /**
     * Operation that published the change.
     */
    @NotNull
    private final Cause cause;

    /**
     * Changed keys in file order.
     */
    @NotNull
    private final @Unmodifiable List<XiniPath> paths;

    /**
     * Stores one change.
     *
     * @param previous view published before
     * @param current view published by the change
     * @param cause publishing operation
     * @param paths changed keys in file order
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code paths} is empty
     */
    public LiveChange(@NotNull final SnapshotView previous, @NotNull final SnapshotView current,
            @NotNull final Cause cause, @NotNull final List<XiniPath> paths) {
        this.previous = Objects.requireNonNull(previous, "previous");
        this.current = Objects.requireNonNull(current, "current");
        this.cause = Objects.requireNonNull(cause, "cause");
        this.paths = List.copyOf(paths);
        if (this.paths.isEmpty()) {
            throw new IllegalArgumentException("a change needs at least one changed path");
        }
    }

    /**
     * Returns the view published before the change.
     *
     * @return earlier snapshot
     */
    @NotNull
    @Override
    public XiniSnapshot previous() {
        return this.previous;
    }

    /**
     * Returns the view the change published.
     *
     * @return later snapshot
     */
    @NotNull
    @Override
    public XiniSnapshot current() {
        return this.current;
    }

    /**
     * Returns the publishing operation.
     *
     * @return change cause
     */
    @NotNull
    @Override
    public Cause cause() {
        return this.cause;
    }

    /**
     * Returns the changed keys.
     *
     * @return immutable non-empty path list in file order
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<XiniPath> changedPaths() {
        return this.paths;
    }

    /**
     * Parses a prefix and matches it by segment.
     *
     * @param pathPrefix absolute dotted path
     * @return whether a changed path starts with the prefix
     * @throws NullPointerException if {@code pathPrefix} is {@code null}
     * @throws IllegalArgumentException if {@code pathPrefix} is malformed
     */
    @Override
    public boolean affects(@NotNull final String pathPrefix) {
        return this.affects(XiniPath.parse(Objects.requireNonNull(pathPrefix, "pathPrefix")));
    }

    /**
     * Matches an already parsed prefix by segment.
     *
     * @param prefix absolute path
     * @return whether a changed path starts with the prefix
     */
    boolean affects(@NotNull final XiniPath prefix) {
        for (final XiniPath path : this.paths) {
            if (path.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns cause, count and revisions without a path or value.
     *
     * @return bounded summary
     */
    @NotNull
    @Override
    public String toString() {
        return "XiniChange[" + this.cause.name() + ", " + this.paths.size()
                + (this.paths.size() == 1 ? " key" : " keys") + ", revision " + this.previous.revision() + " -> "
                + this.current.revision() + ']';
    }
}
