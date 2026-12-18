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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.XiniResolvedSnapshot;
import de.splatgames.aether.xini.model.modifier.ModifierSet;
import de.splatgames.aether.xini.model.modifier.OpenTarget;
import de.splatgames.aether.xini.model.diagnostic.XiniIncludeCodes;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.plan.WriteTarget;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Verifies that prospective file images resolve to exactly the intended model.
 *
 * <p>The comparison covers values, declared types, modifiers, winning resources, entry presence and unaffected
 * ordering. New load errors are compared as a multiset of diagnostic code ids, so an existing repeated error may not
 * multiply. The implementation walks flat snapshot and change-log lists iteratively and polls cancellation every
 * 1,024 entries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModelAgreement {

    /**
     * Number of compared entries between cancellation checks.
     */
    private static final int CANCELLATION_INTERVAL = 1_024;

    /**
     * Codes of findings that stop a load at one of its limits.
     */
    @NotNull
    private static final Set<String> LIMIT_CODES = Set.of(
            XiniIncludeCodes.TOO_MANY_FILES.spec().id(), XiniIncludeCodes.FILE_TOO_LARGE.spec().id(),
            XiniIncludeCodes.LOAD_TOO_LARGE.spec().id(), XiniIncludeCodes.TOO_MANY_INCLUDE_REQUESTS.spec().id(),
            XiniSyntaxCodes.LIMIT_EXCEEDED.spec().id());

    /**
     * Prevents construction of the stateless namespace.
     */
    private ModelAgreement() {
        throw new AssertionError("no instances");
    }

    /**
     * Compares snapshots when neither load has baseline diagnostics.
     *
     * @param old loaded model before editing
     * @param fresh freshly resolved prospective model
     * @param log intended pending changes
     * @param levels language levels by resource
     * @param cancellation cooperative cancellation token
     * @return first mismatch, or {@code null} for agreement
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a winning resource has no language level
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    static Mismatch check(@NotNull final XiniResolvedSnapshot old, @NotNull final XiniResolvedSnapshot fresh,
                          @NotNull final ChangeLog log, @NotNull final Map<ResourceId, XiniLevel> levels,
                          @NotNull final Cancellation cancellation) {
        return check(old, fresh, log, levels, List.of(), List.of(), cancellation);
    }

    /**
     * Compares complete snapshots and model-check diagnostic baselines.
     *
     * @param old loaded model before editing
     * @param fresh freshly resolved prospective model
     * @param log intended pending changes
     * @param levels language levels by resource
     * @param oldDiagnostics original model-check diagnostics
     * @param freshDiagnostics prospective model-check diagnostics
     * @param cancellation cooperative cancellation token
     * @return first mismatch, or {@code null} for agreement
     * @throws NullPointerException if an argument or collection element is {@code null}
     * @throws IllegalArgumentException if a winning resource has no language level
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @Nullable
    static Mismatch check(@NotNull final XiniResolvedSnapshot old, @NotNull final XiniResolvedSnapshot fresh,
                          @NotNull final ChangeLog log, @NotNull final Map<ResourceId, XiniLevel> levels,
                          @NotNull final List<Diagnostic> oldDiagnostics,
                          @NotNull final List<Diagnostic> freshDiagnostics,
                          @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(old, "old");
        Objects.requireNonNull(fresh, "fresh");
        Objects.requireNonNull(log, "log");
        Objects.requireNonNull(levels, "levels");
        Objects.requireNonNull(oldDiagnostics, "oldDiagnostics");
        Objects.requireNonNull(freshDiagnostics, "freshDiagnostics");
        Objects.requireNonNull(cancellation, "cancellation").checkCancelled();
        final ResourceId root = rootResource(old);
        if (!fresh.isLoaded() || fresh.isTruncated()
                || !errorsContained(oldDiagnostics, freshDiagnostics, cancellation)) {
            return new Mismatch(XiniPath.root(), root);
        }

        final Map<XiniPath, PendingChange> changes = new HashMap<>();
        final Set<XiniPath> inserted = new HashSet<>();
        final Set<XiniPath> removed = new HashSet<>();
        // An override inserted into another file takes the place of that file's entries in the order of the model.
        final Set<XiniPath> moved = new HashSet<>();
        int compared = 0;
        for (final PendingChange change : log.changes()) {
            compared = poll(cancellation, compared);
            changes.put(change.path(), change);
            final ResourceId target = targetFile(change, root);
            final ResolvedEntry actual = fresh.find(change.path());
            if (change.kind() == XiniWriteRequest.Kind.REMOVE) {
                removed.add(change.path());
                if (actual != null) {
                    return new Mismatch(change.path(), target);
                }
                continue;
            }
            // A list or map that could not be read has no old entry, although the change replaces it in place.
            if (change.kind() == XiniWriteRequest.Kind.INSERT || old.find(change.path()) == null) {
                inserted.add(change.path());
            } else if (!change.targets().isEmpty()
                    && change.targets().getFirst().kind() == WriteTarget.Kind.INSERTION) {
                moved.add(change.path());
            }
            if (actual == null || actual.value() == null || change.value() == null) {
                return new Mismatch(change.path(), target);
            }
            final ResourceId actualFile = fresh.resource(actual.origin().file());
            if (!target.equals(actualFile)) {
                return new Mismatch(change.path(), target);
            }
            final XiniLevel level = requireLevel(levels, target);
            if (!ValueAgreement.same(change.value(), actual.value(), actual.declaredType(), level)) {
                return new Mismatch(change.path(), target);
            }
        }

        for (final ResolvedEntry expected : old.entries()) {
            compared = poll(cancellation, compared);
            if (changes.containsKey(expected.path())) {
                continue;
            }
            final ResourceId expectedFile = old.resource(expected.origin().file());
            final ResolvedEntry actual = fresh.find(expected.path());
            if (actual == null || !expectedFile.equals(fresh.resource(actual.origin().file()))
                    || !Objects.equals(expected.declaredType(), actual.declaredType())
                    || !sameModifiers(expected.modifiers(), actual.modifiers())
                    || !sameOptionalValue(expected.value(), actual.value(), expected.declaredType(),
                    requireLevel(levels, expectedFile))) {
                return new Mismatch(expected.path(), expectedFile);
            }
        }

        for (final ResolvedEntry actual : fresh.entries()) {
            compared = poll(cancellation, compared);
            if (old.find(actual.path()) == null && !inserted.contains(actual.path())) {
                return new Mismatch(actual.path(), fresh.resource(actual.origin().file()));
            }
        }

        removed.addAll(moved);
        inserted.addAll(moved);
        final List<XiniPath> expectedOrder = without(old.paths(), removed, cancellation);
        final List<XiniPath> actualOrder = without(fresh.paths(), inserted, cancellation);
        if (!expectedOrder.equals(actualOrder)) {
            final int common = Math.min(expectedOrder.size(), actualOrder.size());
            for (int index = 0; index < common; index++) {
                if (!expectedOrder.get(index).equals(actualOrder.get(index))) {
                    final XiniPath path = expectedOrder.get(index);
                    final ResolvedEntry entry = old.find(path);
                    return new Mismatch(path, entry == null ? root : old.resource(entry.origin().file()));
                }
            }
            if (expectedOrder.size() > common) {
                final XiniPath path = expectedOrder.get(common);
                final ResolvedEntry entry = old.find(path);
                return new Mismatch(path, entry == null ? root : old.resource(entry.origin().file()));
            }
            final XiniPath path = actualOrder.get(common);
            final ResolvedEntry entry = fresh.find(path);
            return new Mismatch(path, entry == null ? root : fresh.resource(entry.origin().file()));
        }
        return null;
    }

    /**
     * Compares what two modifier sets mean, not where their modifiers are written.
     *
     * <p>An edit above a key moves the key, and with it the source sites that the sets record.
     *
     * @param expected modifiers before the edit
     * @param actual modifiers after the edit
     * @return whether flags, deprecation text and open targets agree
     */
    private static boolean sameModifiers(@NotNull final ModifierSet expected, @NotNull final ModifierSet actual) {
        final List<OpenTarget> expectedTargets = expected.openTargets();
        final List<OpenTarget> actualTargets = actual.openTargets();
        if (!expected.asSet().equals(actual.asSet()) || !Objects.equals(expected.deprecation(), actual.deprecation())
                || expectedTargets.size() != actualTargets.size()) {
            return false;
        }
        for (int index = 0; index < expectedTargets.size(); index++) {
            final OpenTarget before = expectedTargets.get(index);
            final OpenTarget after = actualTargets.get(index);
            if (before.isModule() != after.isModule() || !before.text().equals(after.text())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Compares optional values through the shared semantic rule.
     *
     * @param expected old value, or {@code null}
     * @param actual fresh value, or {@code null}
     * @param type declared type, or {@code null}
     * @param level winning file level
     * @return whether both optional values agree
     */
    private static boolean sameOptionalValue(@Nullable final XiniValue expected, @Nullable final XiniValue actual,
                                             @Nullable final de.splatgames.aether.xini.model.type.XiniType type,
                                             @NotNull final XiniLevel level) {
        if (expected == null || actual == null) {
            return Objects.equals(expected, actual);
        }
        return ValueAgreement.same(expected, actual, type, level);
    }

    /**
     * Reports whether the fresh error-code multiset is contained in the old multiset.
     *
     * @param oldDiagnostics original diagnostics
     * @param freshDiagnostics prospective diagnostics
     * @param cancellation cooperative cancellation token
     * @return whether no new error-code occurrence was added
     */
    private static boolean errorsContained(@NotNull final List<Diagnostic> oldDiagnostics,
                                           @NotNull final List<Diagnostic> freshDiagnostics,
                                           @NotNull final Cancellation cancellation) {
        final Map<String, Integer> remaining = new HashMap<>();
        int visited = 0;
        for (int index = 0; index < oldDiagnostics.size(); index++) {
            visited = poll(cancellation, visited);
            final Diagnostic diagnostic = Objects.requireNonNull(oldDiagnostics.get(index),
                    "oldDiagnostics contains null at index " + index);
            if (diagnostic.severity().isError()) {
                final String id = diagnostic.code() == null ? "<uncoded>" : diagnostic.code().id();
                remaining.put(id, remaining.getOrDefault(id, 0) + 1);
            }
        }
        for (int index = 0; index < freshDiagnostics.size(); index++) {
            visited = poll(cancellation, visited);
            final Diagnostic diagnostic = Objects.requireNonNull(freshDiagnostics.get(index),
                    "freshDiagnostics contains null at index " + index);
            if (!diagnostic.severity().isError()) {
                continue;
            }
            final String id = diagnostic.code() == null ? "<uncoded>" : diagnostic.code().id();
            final int count = remaining.getOrDefault(id, 0);
            if (count == 0) {
                return false;
            }
            remaining.put(id, count - 1);
        }
        return true;
    }

    /**
     * Filters paths while preserving their iteration order.
     *
     * @param paths source path order
     * @param excluded paths to omit
     * @param cancellation cooperative cancellation token
     * @return mutable filtered path list
     */
    @NotNull
    private static List<XiniPath> without(@NotNull final List<XiniPath> paths,
                                          @NotNull final Set<XiniPath> excluded,
                                          @NotNull final Cancellation cancellation) {
        final List<XiniPath> filtered = new ArrayList<>(paths.size());
        for (int index = 0; index < paths.size(); index++) {
            if ((index + 1) % CANCELLATION_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            final XiniPath path = paths.get(index);
            if (!excluded.contains(path)) {
                filtered.add(path);
            }
        }
        return filtered;
    }

    /**
     * Returns the first target file of a changed path.
     *
     * @param change pending change
     * @param fallback root fallback for a malformed empty target list
     * @return target resource
     */
    @NotNull
    private static ResourceId targetFile(@NotNull final PendingChange change, @NotNull final ResourceId fallback) {
        return change.targets().isEmpty() ? fallback : change.targets().getFirst().file();
    }

    /**
     * Returns the resource identity of the old root snapshot.
     *
     * @param snapshot loaded old snapshot
     * @return root resource
     * @throws IllegalArgumentException if no root is available
     */
    @NotNull
    private static ResourceId rootResource(@NotNull final XiniResolvedSnapshot snapshot) {
        if (snapshot.root() == null) {
            throw new IllegalArgumentException("old snapshot has no root file");
        }
        return snapshot.resource(snapshot.root());
    }

    /**
     * Returns a resource's required language level.
     *
     * @param levels language levels by resource
     * @param resource resource to query
     * @return language level
     * @throws IllegalArgumentException if the resource has no level
     */
    @NotNull
    private static XiniLevel requireLevel(@NotNull final Map<ResourceId, XiniLevel> levels,
                                          @NotNull final ResourceId resource) {
        final XiniLevel level = levels.get(resource);
        if (level == null) {
            throw new IllegalArgumentException("a winning file has no language level");
        }
        return level;
    }

    /**
     * Polls cancellation after one more compared item.
     *
     * @param cancellation cooperative token
     * @param compared prior item count
     * @return incremented item count
     */
    private static int poll(@NotNull final Cancellation cancellation, final int compared) {
        final int next = compared + 1;
        if (next % CANCELLATION_INTERVAL == 0) {
            cancellation.checkCancelled();
        }
        return next;
    }

    /**
     * Finds a limit that the planned files exceed and the loaded files did not.
     *
     * <p>A model beyond a limit is incomplete and disagrees with the loaded one, but the planner made no mistake then.
     *
     * @param oldDiagnostics original model-check diagnostics
     * @param freshDiagnostics prospective model-check diagnostics
     * @return first new limit finding, or {@code null} when no limit is the reason
     */
    @Nullable
    static Diagnostic newLimit(@NotNull final List<Diagnostic> oldDiagnostics,
                               @NotNull final List<Diagnostic> freshDiagnostics) {
        final Set<String> known = new HashSet<>();
        for (final Diagnostic diagnostic : oldDiagnostics) {
            if (diagnostic.code() != null) {
                known.add(diagnostic.code().id());
            }
        }
        for (final Diagnostic diagnostic : freshDiagnostics) {
            if (diagnostic.code() != null && LIMIT_CODES.contains(diagnostic.code().id())
                    && !known.contains(diagnostic.code().id())) {
                return diagnostic;
            }
        }
        return null;
    }

    /**
     * Identifies the first path and expected file that disagree.
     *
     * @param path mismatching model path, or root for load-wide disagreement
     * @param file resource expected to carry the path
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Mismatch(@NotNull XiniPath path, @NotNull ResourceId file) {

        /**
         * Validates required components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Mismatch {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(file, "file");
        }
    }
}
