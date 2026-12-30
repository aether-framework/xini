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

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.XiniDiagnostic;
import de.splatgames.aether.xini.diagnostic.XiniReloadCodes;
import de.splatgames.aether.xini.exception.XiniException;
import de.splatgames.aether.xini.internal.access.ReloadResults;
import de.splatgames.aether.xini.internal.failure.Bounded;
import de.splatgames.aether.xini.internal.read.EntryRead;
import de.splatgames.aether.xini.internal.state.LiveLayer;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.internal.read.SnapshotReads;
import de.splatgames.aether.xini.internal.state.StateDiff;
import de.splatgames.aether.xini.live.ReloadOptions;
import de.splatgames.aether.xini.model.entry.ResolvedEntry;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.source.XiniFileImage;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.store.PendingChange;
import de.splatgames.aether.xini.store.XiniWriteRequest;
import de.splatgames.aether.xini.store.plan.WriteTarget;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Applies the changes of the application again to files that were loaded a second time.
 *
 * <p>Every change runs through the same rules as the call that made it, in the order of the first changes. It ends in
 * one of three ways: it is part of the new layer, nothing is left of it to do, or it is dropped with a reason. A change
 * never moves between the two kinds. A pending change whose key became volatile would otherwise be lost silently by the
 * next save, and a volatile change whose key lost the modifier would be written to a file. A value set for a secret key
 * is dropped when the key is not secret any more, because every view would show it from then on.
 *
 * <p>The checks of the files run once on the result, not after each change, so changes that are valid together are
 * kept together. When a check fails, changes are dropped until the checks pass, as {@link ReplaySearch} describes:
 * first every change in what the failed checks read, directly or through a computed key, and when there is none, those
 * found by trying. The latter is the usual case behind a computed key under an executor that
 * {@linkplain de.splatgames.aether.xini.runtime.ScriptExecutor#reportsReads() does not report its reads}. The result
 * is a state whose checks passed, or the files alone.
 *
 * <p>The search drops a change only if that helps a check, while the reads name every change a failed check depends on.
 * So after the same reload an executor that does not report its reads may keep changes that one in process drops, for
 * example one of two keys that only together break a check. It also may drop two changes that are valid only together
 * when both have to be put in again.
 *
 * <h2>Thread safety</h2>
 * Confined to the writer lock of the configuration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LiveReplay {

    /**
     * Reason for a change of a key that the new files do not have.
     */
    private static final String GONE = "the file no longer has this key";

    /**
     * Reason for an unsaved change that could only continue as a volatile one.
     */
    private static final String NOW_VOLATILE = "the key is volatile now";

    /**
     * Reason for a volatile change that could only continue as an unsaved one.
     */
    private static final String NOT_VOLATILE = "the key is no longer volatile";

    /**
     * Reason for a secret value that every view of the new files would show.
     */
    private static final String NOT_SECRET = "the key is no longer secret";

    /**
     * Reason for an inserted key whose file does not belong to the configuration any more.
     */
    private static final String FILE_GONE = "the file of this change is no longer loaded";

    /**
     * Changes to leave out, which were dropped before or are taken back for this attempt.
     */
    @NotNull
    private final Map<ReplaySearch.Change, Drop> excluded;

    /**
     * Configuration whose write rules apply.
     */
    @NotNull
    private final LiveConfig config;

    /**
     * State that holds the changes.
     */
    @NotNull
    private final PublishedState old;

    /**
     * Newly loaded state without changes.
     */
    @NotNull
    private final PublishedState onto;

    /**
     * Changes applied so far.
     */
    @NotNull
    private LiveLayer layer = LiveLayer.empty();

    /**
     * Changes that the write rules refused.
     */
    @NotNull
    private final Map<ReplaySearch.Change, Drop> refused = new LinkedHashMap<>();

    /**
     * Prepares one replay.
     *
     * @param config configuration whose write rules apply
     * @param old state that holds the changes
     * @param onto newly loaded state without changes
     * @param excluded changes to leave out
     */
    private LiveReplay(@NotNull final LiveConfig config, @NotNull final PublishedState old,
                       @NotNull final PublishedState onto,
                       @NotNull final Map<ReplaySearch.Change, Drop> excluded) {
        this.config = config;
        this.old = old;
        this.onto = onto;
        this.excluded = excluded;
    }

    /**
     * Applies the selected changes of one state to another and runs the checks they affect on the result.
     *
     * @param config configuration whose write rules apply
     * @param old state that holds the changes
     * @param onto newly loaded state without changes
     * @param options kinds of change to apply
     * @param settled paths whose unsaved changes are left out without a report
     * @return new layer, the state the checks accepted, and the changes that do not apply
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static Result replay(@NotNull final LiveConfig config, @NotNull final PublishedState old,
                         @NotNull final PublishedState onto, @NotNull final ReloadOptions options,
                         @NotNull final Set<XiniPath> settled) {
        Objects.requireNonNull(config, "config");
        Objects.requireNonNull(old, "old");
        Objects.requireNonNull(onto, "onto");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(settled, "settled");
        final List<ReplaySearch.Change> changes = selected(old.live(), options, settled);
        return new ReplaySearch(without -> {
            final LiveReplay replay = new LiveReplay(config, old, onto, without);
            replay.applyAll(changes);
            return new ReplaySearch.Attempt(replay.layer, replay.refused,
                    config.runChecks(onto, onto.withLive(replay.layer)));
        }, changes, onto).run();
    }

    /**
     * Lists the changes to apply, the unsaved change of a key before its volatile one.
     *
     * @param live changes of the old state
     * @param options kinds of change to apply
     * @param settled paths whose unsaved changes are left out without a report
     * @return changes in first-change order
     */
    @NotNull
    private static List<ReplaySearch.Change> selected(@NotNull final LiveLayer live,
                                                      @NotNull final ReloadOptions options,
                                                      @NotNull final Set<XiniPath> settled) {
        final List<ReplaySearch.Change> changes = new ArrayList<>();
        for (final XiniPath path : live.paths()) {
            if (ReloadResults.keepsPending(options) && live.pending().contains(path) && !settled.contains(path)) {
                changes.add(new ReplaySearch.Change(path, true));
            }
            if (ReloadResults.keepsVolatile(options) && live.overlay(path) != null) {
                changes.add(new ReplaySearch.Change(path, false));
            }
        }
        return changes;
    }

    /**
     * Applies every change in its order, without the excluded ones.
     *
     * @param changes changes to apply
     */
    private void applyAll(@NotNull final List<ReplaySearch.Change> changes) {
        for (final ReplaySearch.Change change : changes) {
            if (this.excluded.containsKey(change)) {
                continue;
            }
            final XiniPath path = change.path();
            if (change.persistent()) {
                this.persistent(Objects.requireNonNull(this.old.live().pending().find(path), "unsaved change"));
            } else {
                this.overlay(path, Objects.requireNonNull(this.old.live().overlay(path), "volatile change"));
            }
        }
    }

    /**
     * Reports whether a check that read some paths read a changed path, the section that holds it, or a computed key
     * that reads it.
     *
     * @param onto newly loaded state without changes
     * @param path changed path
     * @param reads what the failed checks read
     * @return whether the change is in the read set
     */
    static boolean reaches(@NotNull final PublishedState onto, @NotNull final XiniPath path,
                           @NotNull final Set<XiniPath> reads) {
        XiniPath at = path;
        while (!at.isRoot()) {
            if (reads.contains(at)) {
                return true;
            }
            at = at.parent();
        }
        if (!onto.scripts().reportsReads()) {
            // The few reads that are known here depend on what was read before.
            return false;
        }
        for (final XiniPath reader : onto.scripts().readersOf(Set.of(path))) {
            if (reads.contains(reader)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Describes the checks that refused the changes.
     *
     * @param failed paths of the failed checks, in the order of the files
     * @return reason without a configuration value
     */
    @NotNull
    static String refusedBy(@NotNull final List<XiniPath> failed) {
        if (failed.isEmpty()) {
            return "a check of the files fails with this change";
        }
        final String first = Bounded.head(failed.getFirst().toString());
        return failed.size() == 1 ? "the check `" + first + "` fails with this change"
                : "the check `" + first + "` and " + (failed.size() - 1) + " more fail with this change";
    }

    /**
     * Compares two layers by what they mean.
     *
     * <p>Changes that were planned against two loads of the same files are never equal as objects.
     *
     * @param first one layer
     * @param second other layer
     * @return whether both hold the same changes in the same order
     */
    static boolean sameLayers(@NotNull final LiveLayer first, @NotNull final LiveLayer second) {
        if (!first.paths().equals(second.paths())) {
            return false;
        }
        for (final XiniPath path : first.paths()) {
            if (!sameChange(first.pending().find(path), second.pending().find(path))
                    || !sameOverlay(first.overlay(path), second.overlay(path))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Compares two unsaved changes of one path.
     *
     * @param first one change, or null
     * @param second other change, or null
     * @return whether both write the same value to the same files
     */
    private static boolean sameChange(@Nullable final PendingChange first, @Nullable final PendingChange second) {
        if (first == null || second == null) {
            return first == null && second == null;
        }
        return first.kind() == second.kind() && first.isSecret() == second.isSecret()
                && files(first).equals(files(second)) && StateDiff.sameValue(first.value(), second.value());
    }

    /**
     * Compares two volatile changes of one path.
     *
     * @param first one change, or null
     * @param second other change, or null
     * @return whether both show the same value
     */
    private static boolean sameOverlay(@Nullable final LiveLayer.Overlay first,
                                       @Nullable final LiveLayer.Overlay second) {
        if (first == null || second == null) {
            return first == null && second == null;
        }
        return first.inserted() == second.inserted() && StateDiff.sameValue(first.value(), second.value());
    }

    /**
     * Lists the files one change writes.
     *
     * @param change unsaved change
     * @return resources in target order
     */
    @NotNull
    private static List<ResourceId> files(@NotNull final PendingChange change) {
        final List<ResourceId> files = new ArrayList<>(change.targets().size());
        for (final WriteTarget target : change.targets()) {
            files.add(target.file());
        }
        return files;
    }

    /**
     * Applies one unsaved change.
     *
     * @param change change of the old state
     */
    private void persistent(@NotNull final PendingChange change) {
        final XiniPath path = change.path();
        final ResolvedEntry entry = this.onto.snapshot().find(path);
        final XiniValue value = change.value();
        if (value == null) {
            if (this.onto.hasKey(path)) {
                this.apply(path, null, true, () -> this.config.applyRemove(this.onto, this.layer, path));
            }
            return;
        }
        final XiniFileImage into;
        if (entry == null) {
            if (change.kind() != XiniWriteRequest.Kind.INSERT) {
                this.drop(path, true, GONE);
                return;
            }
            into = this.image(files(change).getFirst());
            if (into == null) {
                this.drop(path, true, FILE_GONE);
                return;
            }
        } else {
            into = null;
        }
        this.write(path, value, true, into);
    }

    /**
     * Applies one volatile change.
     *
     * @param path changed path
     * @param overlay change of the old state
     */
    private void overlay(@NotNull final XiniPath path, @NotNull final LiveLayer.Overlay overlay) {
        final XiniValue value = overlay.value();
        if (value == null) {
            if (this.onto.hasKey(path)) {
                this.apply(path, null, false, () -> this.config.applyRemove(this.onto, this.layer, path));
            }
            return;
        }
        if (!overlay.inserted() && this.onto.snapshot().find(path) == null) {
            this.drop(path, false, GONE);
            return;
        }
        this.write(path, value, false, null);
    }

    /**
     * Applies a value the way it was applied first.
     *
     * @param path changed path
     * @param value value of the application
     * @param persistent whether the change was an unsaved one
     * @param into file of a new key, or null for the default
     */
    private void write(@NotNull final XiniPath path, @NotNull final XiniValue value, final boolean persistent,
                       @Nullable final XiniFileImage into) {
        if (this.config.exceedsKeyBudget(this.onto, this.layer, path)) {
            this.drop(path, persistent, "the configuration is limited to " + this.config.maxKeys() + " keys");
            return;
        }
        final ResolvedEntry before = this.old.snapshot().find(path);
        final boolean replacesScript = before != null && isComputed(before);
        this.apply(path, value, persistent, () -> replacesScript
                ? this.config.applyReplaceScript(this.onto, this.layer, path, value)
                : this.config.applySet(this.onto, this.layer, path, value, into));
    }

    /**
     * Runs one change and keeps its result when it is still of the same kind.
     *
     * @param path changed path
     * @param value value of the application, or null for a removal
     * @param persistent whether the change was an unsaved one
     * @param operation change to run
     */
    private void apply(@NotNull final XiniPath path, @Nullable final XiniValue value, final boolean persistent,
                       @NotNull final Operation operation) {
        final LiveLayer next;
        try {
            next = operation.run().next();
        } catch (final XiniException refused) {
            final ResolvedEntry entry = this.onto.snapshot().find(path);
            final XiniValue stored = this.onto.fileValue(path);
            if (value == null || entry == null || isComputed(entry) || stored == null
                    || !LiveConfig.sameRevealed(stored, value)) {
                this.drop(path, persistent, reason(refused));
            }
            return;
        }
        if (persistent && next.overlay(path) != null) {
            this.drop(path, persistent, NOW_VOLATILE);
        } else if (!persistent && !next.pending().equals(this.layer.pending())) {
            this.drop(path, persistent, NOT_VOLATILE);
        } else if (value != null && this.exposes(path, persistent, next)) {
            this.drop(path, persistent, NOT_SECRET);
        } else {
            this.layer = next;
        }
    }

    /**
     * Reports whether a change would show a value that was secret when the application set it.
     *
     * <p>The application relied on the modifier in the file. Without it the value would appear in exports, events and
     * reports, and a save would write it next to a key that nobody treats as a secret. A value the new file holds
     * itself is not a change any more and exposes nothing that is not in that file already.
     *
     * @param path changed path
     * @param persistent whether the change was an unsaved one
     * @param next layer with the change applied
     * @return whether the key was secret, is not any more, and the change is part of the new layer
     */
    private boolean exposes(@NotNull final XiniPath path, final boolean persistent, @NotNull final LiveLayer next) {
        final PendingChange pending = this.old.live().pending().find(path);
        final LiveLayer.Overlay overlay = this.old.live().overlay(path);
        final boolean wasSecret = persistent ? pending != null && pending.isSecret()
                : overlay != null && overlay.value() instanceof XiniValue.Secret;
        final boolean remains = persistent ? next.pending().contains(path) : next.overlay(path) != null;
        return wasSecret && remains && !this.config.isSecret(this.onto, path) && this.config.isSecret(this.old, path);
    }

    /**
     * Finds the new image of a file of the old state.
     *
     * <p>The root stays the root, also when it is reached under another name.
     *
     * @param resource file of the old state
     * @return image of the same file, or null when the configuration does not contain it any more
     */
    @Nullable
    private XiniFileImage image(@NotNull final ResourceId resource) {
        final boolean root = resource.equals(this.old.snapshot().load().root());
        final ResourceId wanted = root ? this.onto.snapshot().load().root() : resource;
        for (final XiniFileImage image : this.config.images(this.onto)) {
            if (image.resource().equals(wanted)) {
                return image;
            }
        }
        return null;
    }

    /**
     * Records one change that does not apply.
     *
     * @param path changed path
     * @param persistent whether it is the unsaved change of the key
     * @param reason reason without a configuration value
     */
    private void drop(@NotNull final XiniPath path, final boolean persistent, @NotNull final String reason) {
        this.refused.put(new ReplaySearch.Change(path, persistent), new Drop(path, reason, false));
    }

    /**
     * Describes a refusal by its first error.
     *
     * @param refused refusal of the write rules
     * @return code and message
     */
    @NotNull
    private static String reason(@NotNull final XiniException refused) {
        for (final XiniDiagnostic diagnostic : refused.diagnostics()) {
            if (diagnostic.code().equals(refused.code())) {
                return Bounded.head(diagnostic.code() + ": " + diagnostic.message());
            }
        }
        return Bounded.head(refused.summary());
    }

    /**
     * Reports whether the value of an entry is computed.
     *
     * @param entry loaded entry
     * @return computed flag
     */
    private static boolean isComputed(@NotNull final ResolvedEntry entry) {
        return SnapshotReads.classify(entry).kind() == EntryRead.Kind.COMPUTED;
    }

    /**
     * Runs one write rule against the current layer.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    private interface Operation {

        /**
         * Applies the change.
         *
         * @return next layer
         */
        @NotNull
        LiveConfig.Mutation run();
    }

    /**
     * Names one change that does not apply.
     *
     * @param path changed path
     * @param reason reason without a configuration value
     * @param byCheck whether a failed check of the files, and nothing else, made the change drop
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Drop(@NotNull XiniPath path, @NotNull String reason, boolean byCheck) {

        /**
         * Builds the report of this change.
         *
         * @param severity severity of the report
         * @return diagnostic without a position
         */
        @NotNull
        Diagnostic report(@NotNull final Severity severity) {
            return Diagnostic.builder(XiniReloadCodes.CHANGE_DROPPED, XiniReloadCodes.CHANGE_DROPPED.message(
                    Arg.path("path", Bounded.head(this.path.toString())))).note(this.reason).build()
                    .withSeverity(severity);
        }
    }

    /**
     * Holds the outcome of one replay.
     *
     * @param layer changes that apply
     * @param drops changes that do not apply, in first-change order
     * @param checked the loaded state with {@code layer}, with the records of the checks that ran on it, or
     *                {@code null} for an outcome that only reports drops
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Result(@NotNull LiveLayer layer, @NotNull List<Drop> drops, @Nullable PublishedState checked) {

        /**
         * Builds an outcome that only reports changes that do not apply.
         *
         * @param layer changes that apply
         * @param drops changes that do not apply, in first-change order
         */
        Result(@NotNull final LiveLayer layer, @NotNull final List<Drop> drops) {
            this(layer, drops, null);
        }

        /**
         * Returns the checked state as the state that follows a given revision.
         *
         * @param revision revision of the result
         * @return the loaded state with the kept changes and the records of the checks that ran on them
         * @throws IllegalStateException if this outcome only reports drops
         */
        @NotNull
        PublishedState continuing(final long revision) {
            if (this.checked == null) {
                throw new IllegalStateException("an outcome that only reports drops has no state");
            }
            return this.checked.continuing(revision, this.layer);
        }

        /**
         * Returns the paths of the changes that do not apply.
         *
         * @return absolute paths in first-change order
         */
        @NotNull
        List<XiniPath> dropped() {
            final List<XiniPath> paths = new ArrayList<>(this.drops.size());
            for (final Drop drop : this.drops) {
                paths.add(drop.path());
            }
            return List.copyOf(paths);
        }

        /**
         * Reports whether every change that does not apply was dropped by a failed check and for no other reason.
         *
         * @return {@code true} if there is no drop or each drop is a check drop
         */
        boolean onlyChecksDropped() {
            for (final Drop drop : this.drops) {
                if (!drop.byCheck()) {
                    return false;
                }
            }
            return true;
        }

        /**
         * Builds one report for every change that does not apply.
         *
         * @param severity severity of the reports
         * @return diagnostics in first-change order
         */
        @NotNull
        List<Diagnostic> reports(@NotNull final Severity severity) {
            final List<Diagnostic> reports = new ArrayList<>(this.drops.size());
            for (final Drop drop : this.drops) {
                reports.add(drop.report(severity));
            }
            return reports;
        }
    }
}
