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

package de.splatgames.aether.xini.internal.state;

import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.ChangeLog;
import de.splatgames.aether.xini.store.PendingChange;
import de.splatgames.aether.xini.store.XiniWriteRequest;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Holds the immutable persistent-change log and volatile in-memory overlay of one published state.
 *
 * <p>Paths keep first-change order across both layers. A later replacement retains its position; removing a path from
 * both layers removes it from the order, so a later new change appends. Overlay values remain masked when secret.
 * Hidden
 * overlays use a {@code null} value. Each layer is independently bounded by {@link ChangeLog#MAX_SIZE}. Instances are
 * immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class LiveLayer {

    /**
     * Shared empty live layer.
     */
    @NotNull
    private static final LiveLayer EMPTY = new LiveLayer(ChangeLog.empty(), Map.of(), List.of());

    /**
     * Persistent changes awaiting a save.
     */
    @NotNull
    private final ChangeLog pending;

    /**
     * Volatile values and hidden paths in first-overlay order.
     */
    @NotNull
    private final Map<XiniPath, Overlay> overlay;

    /**
     * First-change order across pending and overlay paths.
     */
    @NotNull
    private final @Unmodifiable List<XiniPath> order;

    /**
     * Constant-time positions for deciding whether one path's observable order changed.
     */
    @NotNull
    private final Map<XiniPath, Integer> positions;

    /**
     * Lazily computed ancestor sets; benign to compute twice because the layer is immutable.
     */
    @Nullable
    private volatile Ancestors ancestors;

    /**
     * Stores already validated and copied layer state.
     *
     * @param pending persistent changes
     * @param overlay volatile overlays
     * @param order first-change order
     */
    private LiveLayer(@NotNull final ChangeLog pending, @NotNull final Map<XiniPath, Overlay> overlay,
                      @NotNull final List<XiniPath> order) {
        this.pending = pending;
        this.overlay = Collections.unmodifiableMap(new LinkedHashMap<>(overlay));
        this.order = List.copyOf(order);
        final Map<XiniPath, Integer> indexed = new LinkedHashMap<>();
        for (int index = 0; index < this.order.size(); index++) {
            indexed.put(this.order.get(index), index);
        }
        this.positions = Collections.unmodifiableMap(indexed);
    }

    /**
     * Returns the shared empty live layer.
     *
     * @return immutable empty layer
     */
    @NotNull
    @Contract(pure = true)
    public static LiveLayer empty() {
        return EMPTY;
    }

    /**
     * Returns persistent changes awaiting a save.
     *
     * @return immutable change log
     */
    @NotNull
    @Contract(pure = true)
    public ChangeLog pending() {
        return this.pending;
    }

    /**
     * Finds the volatile overlay at one path.
     *
     * @param path absolute path
     * @return overlay entry or {@code null}
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public Overlay overlay(@NotNull final XiniPath path) {
        return this.overlay.get(Objects.requireNonNull(path, "path"));
    }

    /**
     * Returns a layer carrying another persistent log.
     *
     * @param log replacement log
     * @return this layer when equal, otherwise an immutable copy
     * @throws NullPointerException if {@code log} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public LiveLayer withPending(@NotNull final ChangeLog log) {
        Objects.requireNonNull(log, "log");
        if (this.pending.equals(log)) {
            return this;
        }
        return create(log, this.overlay, this.order);
    }

    /**
     * Returns the layer that holds the live changes of another configuration as volatile changes.
     *
     * <p>That configuration holds pending and volatile changes side by side, so the bound of one layer does not apply
     * to them; their sender bounds them.
     *
     * @param values changed values by absolute path, in the order the layer keeps
     * @param removed distinct removed keys
     * @param snapshot snapshot of the load the layer lies over
     * @return the shared empty layer for no change, otherwise a new layer without pending changes
     * @throws NullPointerException if an argument, a path or a value is {@code null}
     * @throws IllegalArgumentException if a change names the root, holds a script or names a removed key
     */
    @NotNull
    @Contract(pure = true)
    static LiveLayer of(@NotNull final Map<XiniPath, XiniValue> values, @NotNull final Collection<XiniPath> removed,
                        @NotNull final XiniResolvedSnapshot snapshot) {
        final Map<XiniPath, Overlay> changes = new LinkedHashMap<>();
        for (final Map.Entry<XiniPath, XiniValue> change : Objects.requireNonNull(values, "values").entrySet()) {
            final XiniPath path = Objects.requireNonNull(change.getKey(), "changed key");
            final XiniValue value = Objects.requireNonNull(change.getValue(), "changed value");
            if (path.isRoot() || SecretPayloads.unmask(value) instanceof XiniValue.Script) {
                throw new IllegalArgumentException("a live change names a key and holds data");
            }
            changes.put(path, new Overlay(value, snapshot.find(path) == null));
        }
        for (final XiniPath path : Objects.requireNonNull(removed, "removed")) {
            if (changes.put(Objects.requireNonNull(path, "removed key"), new Overlay(null, false)) != null) {
                throw new IllegalArgumentException("a key is changed and removed at once");
            }
        }
        return create(ChangeLog.empty(), changes, List.of());
    }

    /**
     * Returns a layer carrying one new or replacement volatile overlay.
     *
     * @param path absolute non-root path
     * @param value overlay value or hidden marker
     * @return an immutable updated layer
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code path} is root
     * @throws IllegalStateException if a new overlay would exceed {@link ChangeLog#MAX_SIZE}
     */
    @NotNull
    @Contract(pure = true)
    public LiveLayer withOverlay(@NotNull final XiniPath path, @NotNull final Overlay value) {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(value, "value");
        if (path.isRoot()) {
            throw new IllegalArgumentException("an overlay path must not be root");
        }
        final Overlay existing = this.overlay.get(path);
        if (value.equals(existing)) {
            return this;
        }
        if (existing == null && this.overlay.size() == ChangeLog.MAX_SIZE) {
            throw new IllegalStateException("the volatile overlay cannot exceed " + ChangeLog.MAX_SIZE
                    + " paths; reset or discard changes before adding another path");
        }
        final Map<XiniPath, Overlay> copied = new LinkedHashMap<>(this.overlay);
        copied.put(path, value);
        return create(this.pending, copied, this.order);
    }

    /**
     * Returns a layer without one volatile overlay while retaining a pending source change.
     *
     * @param path path to clear
     * @return this layer when absent, otherwise an immutable copy
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public LiveLayer withoutOverlay(@NotNull final XiniPath path) {
        Objects.requireNonNull(path, "path");
        if (!this.overlay.containsKey(path)) {
            return this;
        }
        final Map<XiniPath, Overlay> copied = new LinkedHashMap<>(this.overlay);
        copied.remove(path);
        return create(this.pending, copied, this.order);
    }

    /**
     * Returns a layer without either live representation of one path.
     *
     * @param path path to clear
     * @return this layer when absent, otherwise an immutable copy
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public LiveLayer without(@NotNull final XiniPath path) {
        Objects.requireNonNull(path, "path");
        if (!this.overlay.containsKey(path) && !this.pending.contains(path)) {
            return this;
        }
        final Map<XiniPath, Overlay> copied = new LinkedHashMap<>(this.overlay);
        copied.remove(path);
        return create(this.pending.without(path), copied, this.order);
    }

    /**
     * Reports whether neither live layer carries a change.
     *
     * @return whether the layer is empty
     */
    @Contract(pure = true)
    public boolean isEmpty() {
        return this.pending.isEmpty() && this.overlay.isEmpty();
    }

    /**
     * Returns all live paths in first-change order.
     *
     * @return immutable absolute paths
     */
    @NotNull
    @Unmodifiable
    @Contract(pure = true)
    public List<XiniPath> paths() {
        return this.order;
    }

    /**
     * Returns the number of volatile overlay paths.
     *
     * @return overlay path count
     */
    @Contract(pure = true)
    public int overlaySize() {
        return this.overlay.size();
    }

    /**
     * Reports whether a path has either a pending or volatile modification.
     *
     * @param path path to inspect
     * @return whether the path is modified
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Contract(pure = true)
    public boolean contains(@NotNull final XiniPath path) {
        Objects.requireNonNull(path, "path");
        return this.overlay.containsKey(path) || this.pending.contains(path);
    }

    /**
     * Reports whether a visible in-memory insertion lies strictly below a section path.
     *
     * @param base possible ancestor path
     * @return whether a pending or volatile insertion is below it
     * @throws NullPointerException if {@code base} is {@code null}
     */
    public boolean insertedBelow(@NotNull final XiniPath base) {
        Objects.requireNonNull(base, "base");
        return this.ancestors().inserted().contains(base);
    }

    /**
     * Reports whether a hidden or removed loaded path lies strictly below a section path.
     *
     * @param base possible ancestor path
     * @return whether a removal or hidden overlay is below it
     * @throws NullPointerException if {@code base} is {@code null}
     */
    public boolean hidesBelow(@NotNull final XiniPath base) {
        Objects.requireNonNull(base, "base");
        return this.ancestors().hidden().contains(base);
    }

    /**
     * Returns the cached strict-ancestor sets of visible insertions and of hidden or removed paths.
     *
     * @return ancestor sets of this immutable layer
     */
    @NotNull
    private Ancestors ancestors() {
        final Ancestors known = this.ancestors;
        if (known != null) {
            return known;
        }
        final Set<XiniPath> inserted = new HashSet<>();
        final Set<XiniPath> hidden = new HashSet<>();
        for (final XiniPath path : this.order) {
            if (isVisibleInsertion(path)) {
                addAncestors(inserted, path);
            }
        }
        for (final Map.Entry<XiniPath, Overlay> entry : this.overlay.entrySet()) {
            if (entry.getValue().value() == null) {
                addAncestors(hidden, entry.getKey());
            }
        }
        for (final PendingChange change : this.pending.changes()) {
            if (change.kind() == XiniWriteRequest.Kind.REMOVE) {
                addAncestors(hidden, change.path());
            }
        }
        final Ancestors computed = new Ancestors(inserted, hidden);
        this.ancestors = computed;
        return computed;
    }

    /**
     * Adds every strict ancestor of a path, up to and including the root.
     *
     * @param target set to extend
     * @param path path whose ancestors are added
     */
    private static void addAncestors(@NotNull final Set<XiniPath> target, @NotNull final XiniPath path) {
        XiniPath parent = path.parent();
        while (parent != null && target.add(parent)) {
            parent = parent.parent();
        }
    }

    /**
     * Returns the number of distinct visible insertions in both layers.
     *
     * @return insertion count bounded by twice the per-layer path limit
     */
    public int insertedCount() {
        final Set<XiniPath> inserted = new LinkedHashSet<>();
        for (final PendingChange change : this.pending.changes()) {
            if (change.kind() == XiniWriteRequest.Kind.INSERT) {
                inserted.add(change.path());
            }
        }
        for (final Map.Entry<XiniPath, Overlay> entry : this.overlay.entrySet()) {
            if (entry.getValue().inserted() && entry.getValue().value() != null) {
                inserted.add(entry.getKey());
            }
        }
        return inserted.size();
    }

    /**
     * Reports whether two layers carry equal state at one path.
     *
     * @param other layer to compare
     * @param path path to compare
     * @return whether pending and overlay entries and their first-change positions are equal
     * @throws NullPointerException if an argument is {@code null}
     */
    public boolean sameAt(@NotNull final LiveLayer other, @NotNull final XiniPath path) {
        Objects.requireNonNull(other, "other");
        Objects.requireNonNull(path, "path");
        return Objects.equals(this.pending.find(path), other.pending.find(path))
                && Objects.equals(this.overlay.get(path), other.overlay.get(path))
                && Objects.equals(this.positions.get(path), other.positions.get(path));
    }

    /**
     * Reports whether one path is a currently visible insertion.
     *
     * @param path path to inspect
     * @return visible insertion flag
     */
    private boolean isVisibleInsertion(@NotNull final XiniPath path) {
        final Overlay volatileValue = this.overlay.get(path);
        if (volatileValue != null) {
            return volatileValue.inserted() && volatileValue.value() != null;
        }
        final PendingChange change = this.pending.find(path);
        return change != null && change.kind() == XiniWriteRequest.Kind.INSERT;
    }

    /**
     * Rebuilds order from a replacement pair of layers.
     *
     * @param pending replacement log
     * @param overlay replacement overlay
     * @param prior prior first-change order
     * @return the shared empty layer or a new immutable layer
     */
    @NotNull
    private static LiveLayer create(@NotNull final ChangeLog pending,
                                    @NotNull final Map<XiniPath, Overlay> overlay,
                                    @NotNull final List<XiniPath> prior) {
        if (pending.isEmpty() && overlay.isEmpty()) {
            return EMPTY;
        }
        final Set<XiniPath> order = new LinkedHashSet<>();
        for (final XiniPath path : prior) {
            if (pending.contains(path) || overlay.containsKey(path)) {
                order.add(path);
            }
        }
        order.addAll(pending.paths());
        order.addAll(overlay.keySet());
        return new LiveLayer(pending, overlay, List.copyOf(order));
    }

    /**
     * Compares the two layers and first-change order by value.
     *
     * @param other candidate value
     * @return structural equality
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final LiveLayer that && this.pending.equals(that.pending)
                && this.overlay.equals(that.overlay) && this.order.equals(that.order));
    }

    /**
     * Hashes both layers and their order without rendering secret values.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.pending, this.overlay, this.order);
    }

    /**
     * Returns pending and volatile path counts without values.
     *
     * @return a value-free layer summary
     */
    @NotNull
    @Override
    public String toString() {
        return "LiveLayer[" + this.pending.size() + " pending, " + this.overlay.size() + " volatile]";
    }

    /**
     * Strict ancestors of insertions and of hidden paths.
     *
     * @param inserted ancestors of visible insertions
     * @param hidden ancestors of hidden or removed paths
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Ancestors(@NotNull Set<XiniPath> inserted, @NotNull Set<XiniPath> hidden) {
    }

    /**
     * Holds one volatile value or hidden marker.
     *
     * @param value masked value, or {@code null} when the path is hidden
     * @param inserted whether the loaded snapshot has no entry at the path
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Internal
    public record Overlay(@Nullable XiniValue value, boolean inserted) {
    }
}
