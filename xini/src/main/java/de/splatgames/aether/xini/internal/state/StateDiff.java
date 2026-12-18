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

import de.splatgames.aether.xini.internal.read.EntryRead;
import de.splatgames.aether.xini.internal.read.SnapshotReads;
import de.splatgames.aether.xini.internal.read.TypedReads;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.OpenTarget;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.SecretPayloads;
import de.splatgames.aether.xini.model.value.XiniConversion;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Finds the keys whose observable state differs between two published states.
 *
 * <p>The model types are not compared with their own {@code equals}: modifier sets and script texts include source
 * positions, so one blank line above a key would report it, and values include their source spelling only when they
 * were read from a file. Each property is compared by what a reader can see instead.
 *
 * <p>Neither results nor failures of this type carry a configuration value.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class StateDiff {

    /**
     * Prevents construction of the static comparison.
     *
     * @throws AssertionError always
     */
    private StateDiff() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the changed keys in file order.
     *
     * <p>Keys present in the later state follow its listing. A removed key stands behind the nearest key before it that
     * still exists, or first when there is none. The cost is linear in the number of listed keys; two states of one
     * load with at most one changed key cost only their live changes.
     *
     * @param previous earlier state
     * @param current later state
     * @return immutable absolute paths, empty when no key changed
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<XiniPath> changedPaths(@NotNull final PublishedState previous,
                                              @NotNull final PublishedState current) {
        Objects.requireNonNull(previous, "previous");
        Objects.requireNonNull(current, "current");
        final Set<XiniPath> changed = new LinkedHashSet<>();
        for (final XiniPath path : candidates(previous, current)) {
            if (isChanged(previous.read(path), current.read(path))) {
                changed.add(path);
            }
        }
        return changed.size() < 2 ? List.copyOf(changed) : inFileOrder(changed, previous, current);
    }

    /**
     * Returns every path that can differ.
     *
     * <p>States of one load can differ only where their live layers do. Two loads are compared completely.
     *
     * @param previous earlier state
     * @param current later state
     * @return distinct candidate paths
     */
    @NotNull
    @SuppressWarnings("ReferenceEquality")
    private static Set<XiniPath> candidates(@NotNull final PublishedState previous,
                                            @NotNull final PublishedState current) {
        final Set<XiniPath> result = new LinkedHashSet<>();
        if (previous.snapshot() != current.snapshot()) {
            result.addAll(listing(previous));
            result.addAll(listing(current));
            return result;
        }
        for (final XiniPath path : previous.live().paths()) {
            if (!previous.live().sameAt(current.live(), path)) {
                result.add(path);
            }
        }
        for (final XiniPath path : current.live().paths()) {
            if (!previous.live().sameAt(current.live(), path)) {
                result.add(path);
            }
        }
        return result;
    }

    /**
     * Returns every listed key of one state.
     *
     * @param state state to list
     * @return distinct paths in listing order
     */
    @NotNull
    private static Set<XiniPath> listing(@NotNull final PublishedState state) {
        final Set<XiniPath> result = new LinkedHashSet<>();
        for (final EntryRead read : state.entriesBelow(XiniPath.root())) {
            result.add(read.path());
        }
        return result;
    }

    /**
     * Orders changed keys by the later listing and inserts removed keys at their former neighbours.
     *
     * @param changed changed paths
     * @param previous earlier state
     * @param current later state
     * @return immutable ordered paths
     */
    @NotNull
    @Unmodifiable
    private static List<XiniPath> inFileOrder(@NotNull final Set<XiniPath> changed,
                                              @NotNull final PublishedState previous,
                                              @NotNull final PublishedState current) {
        final Set<XiniPath> present = listing(current);
        final List<XiniPath> result = new ArrayList<>(changed.size());
        final Map<XiniPath, List<XiniPath>> removedBehind = new HashMap<>();
        List<XiniPath> behind = result;
        for (final XiniPath path : listing(previous)) {
            if (present.contains(path)) {
                behind = removedBehind.computeIfAbsent(path, ignored -> new ArrayList<>());
            } else if (changed.contains(path)) {
                behind.add(path);
            }
        }
        for (final XiniPath path : present) {
            if (changed.contains(path)) {
                result.add(path);
            }
            result.addAll(removedBehind.getOrDefault(path, List.of()));
        }
        return List.copyOf(result);
    }

    /**
     * Compares the two reads of one path.
     *
     * <p>A key declared without a value is absent, whatever its declaration says. Text of an INI-level file is
     * classified when it is read, so the same text can be a number on one level and a string on the other; reads of
     * different levels are therefore also compared by the value an access delivers.
     *
     * @param previous earlier read
     * @param current later read
     * @return whether a reader can observe a difference
     */
    private static boolean isChanged(@NotNull final EntryRead previous, @NotNull final EntryRead current) {
        if (previous.kind() != current.kind()) {
            return true;
        }
        if (previous.kind() == EntryRead.Kind.ABSENT) {
            return false;
        }
        final ResolvedEntry before = previous.entry();
        final ResolvedEntry after = current.entry();
        if (before != null && after != null && isRedeclared(before, after)) {
            return true;
        }
        return isRevalued(previous.value(), current.value())
                || previous.isIniLevel() != current.isIniLevel()
                && isRevalued(TypedReads.value(previous), TypedReads.value(current));
    }

    /**
     * Compares declared type and modifiers without their source positions.
     *
     * @param previous earlier loaded entry
     * @param current later loaded entry
     * @return whether the declaration differs
     */
    private static boolean isRedeclared(@NotNull final ResolvedEntry previous, @NotNull final ResolvedEntry current) {
        final ModifierSet before = previous.modifiers();
        final ModifierSet after = current.modifiers();
        return !Objects.equals(previous.declaredType(), current.declaredType())
                || !before.asSet().equals(after.asSet())
                || !Objects.equals(before.deprecation(), after.deprecation())
                || !sameTargets(before.openTargets(), after.openTargets());
    }

    /**
     * Compares {@code open} targets by kind and text.
     *
     * @param previous earlier targets
     * @param current later targets
     * @return whether both lists name the same targets in the same order
     */
    private static boolean sameTargets(@NotNull final List<OpenTarget> previous,
                                       @NotNull final List<OpenTarget> current) {
        if (previous.size() != current.size()) {
            return false;
        }
        for (int index = 0; index < previous.size(); index++) {
            final OpenTarget before = previous.get(index);
            final OpenTarget after = current.get(index);
            if (before.isModule() != after.isModule() || !before.text().equals(after.text())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Compares two values without their positions and spellings.
     *
     * @param first one value, or {@code null} for an absent one
     * @param second other value, or {@code null} for an absent one
     * @return whether no reader can observe a difference
     */
    public static boolean sameValue(@Nullable final XiniValue first, @Nullable final XiniValue second) {
        if (first == null || second == null) {
            return first == null && second == null;
        }
        return !isRevalued(first, second);
    }

    /**
     * Compares secrecy, type, script source, string view and Java carrier of two values.
     *
     * @param previous earlier value
     * @param current later value
     * @return whether a reader can observe a difference
     */
    @SuppressWarnings("ReferenceEquality")
    private static boolean isRevalued(@NotNull final XiniValue previous, @NotNull final XiniValue current) {
        if (previous == current) {
            return false;
        }
        if (previous instanceof XiniValue.Secret != current instanceof XiniValue.Secret) {
            return true;
        }
        final XiniValue before = reveal(previous);
        final XiniValue after = reveal(current);
        if (before instanceof final XiniValue.Script first && after instanceof final XiniValue.Script second) {
            return !first.script().source().equals(second.script().source());
        }
        if (before instanceof XiniValue.Script || after instanceof XiniValue.Script) {
            return true;
        }
        return !before.type().equals(after.type())
                || !SnapshotReads.stringOf(before, false).text().equals(SnapshotReads.stringOf(after, false).text())
                || !Objects.equals(carrier(before), carrier(after));
    }

    /**
     * Returns the Java value a typed getter delivers.
     *
     * @param value revealed data value
     * @return carrier without source spelling, or {@code null} when the value does not fit its own type
     */
    @Nullable
    private static Object carrier(@NotNull final XiniValue value) {
        return SecretPayloads.convert(value, value.type()) instanceof final XiniConversion.Converted converted
                ? converted.value() : null;
    }

    /**
     * Removes the secret wrapper for the comparison.
     *
     * @param value value that may be secret
     * @return revealed value
     */
    @NotNull
    private static XiniValue reveal(@NotNull final XiniValue value) {
        return SecretPayloads.unmask(value);
    }
}
