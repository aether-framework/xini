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

import de.splatgames.aether.xini.internal.state.CommitChecks;
import de.splatgames.aether.xini.internal.state.LiveLayer;
import de.splatgames.aether.xini.internal.state.PublishedState;
import de.splatgames.aether.xini.model.path.XiniPath;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * Finds the changes a replay keeps so that every check of the new files passes.
 *
 * <p>The result is always a {@link Passed}: the state of one attempt whose checks passed, or the files alone. An
 * attempt the checks refused has no such state, so it cannot be returned. A change that is dropped, by a write rule or
 * by a check, stays dropped until the replay ends, also when another drop would make room for it.
 *
 * <h2>Algorithm</h2>
 * <ol>
 * <li>Every change is applied and the checks run. While a check fails, every change in what the failed checks read is
 * dropped, and the rest is tried again. Each round drops at least one change. When a check ended without a verdict,
 * because it ran out of time or its worker ended, the attempt is repeated once first.</li>
 * <li>When no change is in what the failed checks read, the cause is searched. The changes are taken back from the
 * latest one on, in halves, until the shortest run of latest changes is found without which fewer checks fail and no
 * other one. Its first change is dropped if that alone helps, or else the latest other change that helps alone. This
 * goes on until all checks pass or no single change helps.</li>
 * <li>If checks still fail, every change is taken back, and they are put in again from the first one on, in blocks that
 * are halved when the checks refuse them, over and over until no further change is accepted. What is not accepted is
 * dropped.</li>
 * </ol>
 *
 * <p>After the first refusal at most {@value #MAX_ATTEMPTS} attempts follow, each of which runs the checks, and an
 * executor that bounds its requests itself ends them after the time of one request. The second step begins nothing new
 * after half of either, so that the third one has a share. An attempt that began is finished. The changes that are not
 * accepted when the attempts end are dropped.
 *
 * <h2>Thread safety</h2>
 * Confined to the writer lock of the configuration, which is held until the search ends.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ReplaySearch {

    /**
     * Greatest number of attempts after the first one is refused.
     */
    static final int MAX_ATTEMPTS = 64;

    /**
     * Applies every change but the given ones and runs the checks.
     */
    @NotNull
    private final Function<Map<Change, LiveReplay.Drop>, Attempt> attempts;

    /**
     * Selected changes, in first-change order.
     */
    @NotNull
    private final List<Change> changes;

    /**
     * Newly loaded state without changes.
     */
    @NotNull
    private final PublishedState onto;

    /**
     * Changes that are dropped for good.
     */
    @NotNull
    private final Map<Change, LiveReplay.Drop> dropped = new HashMap<>();

    /**
     * Number of attempts the checks refused in the first step, and of all attempts after it.
     */
    private int made;

    /**
     * {@link System#nanoTime()} at which the checks refused the first attempt.
     */
    private long begun;

    /**
     * Prepares one search.
     *
     * @param attempts applies every change but the given ones to the new files and runs the checks
     * @param changes selected changes, in first-change order
     * @param onto newly loaded state without changes
     * @throws NullPointerException if an argument is {@code null}
     */
    ReplaySearch(@NotNull final Function<Map<Change, LiveReplay.Drop>, Attempt> attempts,
                 @NotNull final List<Change> changes, @NotNull final PublishedState onto) {
        this.attempts = Objects.requireNonNull(attempts, "attempts");
        this.changes = List.copyOf(changes);
        this.onto = Objects.requireNonNull(onto, "onto");
    }

    /**
     * Applies the changes and drops those the write rules or the checks refuse.
     *
     * @return the kept changes with the state the checks accepted, and the dropped changes
     */
    @NotNull
    LiveReplay.Result run() {
        boolean repeated = false;
        while (true) {
            Attempt attempt = this.attempts.apply(this.dropped);
            if (!repeated && attempt.verdict().undecided()) {
                repeated = true;
                attempt = this.attempts.apply(this.dropped);
            }
            this.dropped.putAll(attempt.refused());
            final Passed passed = attempt.passed();
            if (passed != null) {
                return this.result(passed);
            }
            if (this.made == 0) {
                this.begun = System.nanoTime();
            }
            this.made++;
            final int known = this.dropped.size();
            for (final XiniPath path : attempt.layer().paths()) {
                if (LiveReplay.reaches(this.onto, path, attempt.verdict().failedReads())) {
                    this.leaveOut(this.dropped, refused(path, attempt.verdict().failed()));
                }
            }
            if (this.dropped.size() == known || !this.mayTry(1)) {
                return this.result(this.search(attempt));
            }
        }
    }

    /**
     * Searches the changes that break a check when its reads name none.
     *
     * @param refused the attempt whose checks failed
     * @return the state to publish
     */
    @NotNull
    private Passed search(@NotNull final Attempt refused) {
        Attempt attempt = refused;
        Passed passed = null;
        while (passed == null) {
            final Attempt better = this.takeBack(attempt);
            if (better == null) {
                return this.putIn(attempt);
            }
            attempt = better;
            passed = attempt.passed();
        }
        return passed;
    }

    /**
     * Drops one change without which fewer checks fail.
     *
     * @param attempt the attempt whose checks failed
     * @return the attempt without the change, or {@code null} if no single change helps or the share of the search
     *         is used up
     */
    @Nullable
    private Attempt takeBack(@NotNull final Attempt attempt) {
        final List<XiniPath> paths = attempt.layer().paths();
        final int size = paths.size();
        int kept = 0;
        int helping = size;
        while (helping - kept > 1 && this.mayTry(2)) {
            final int middle = (kept + helping) >>> 1;
            if (this.without(paths.subList(size - middle, size), attempt).helps(attempt)) {
                helping = middle;
            } else {
                kept = middle;
            }
        }
        final List<XiniPath> candidates = new ArrayList<>(paths.reversed());
        final XiniPath first = paths.get(size - helping);
        candidates.remove(first);
        candidates.addFirst(first);
        for (final XiniPath path : candidates) {
            if (!this.mayTry(2)) {
                return null;
            }
            final Attempt without = this.without(List.of(path), attempt);
            if (without.helps(attempt)) {
                final Set<XiniPath> solved = new LinkedHashSet<>(attempt.verdict().failed());
                without.verdict().failed().forEach(solved::remove);
                this.leaveOut(this.dropped, refused(path, List.copyOf(solved)));
                return without;
            }
        }
        return null;
    }

    /**
     * Takes every change back and puts in again those the checks accept.
     *
     * @param attempt the attempt whose checks failed
     * @return the last state the checks accepted, the files alone if they accepted no change
     */
    @NotNull
    private Passed putIn(@NotNull final Attempt attempt) {
        final Map<XiniPath, LiveReplay.Drop> out = new LinkedHashMap<>();
        for (final XiniPath path : attempt.layer().paths()) {
            out.put(path, refused(path, attempt.verdict().failed()));
        }
        Passed passed = new Passed(LiveLayer.empty(), this.onto);
        boolean entered = true;
        while (entered && !out.isEmpty() && this.mayTry(1)) {
            entered = false;
            final Deque<List<XiniPath>> blocks = new ArrayDeque<>();
            blocks.add(List.copyOf(out.keySet()));
            while (!blocks.isEmpty() && this.mayTry(1)) {
                final List<XiniPath> block = blocks.removeFirst();
                final Map<Change, LiveReplay.Drop> left = new HashMap<>(this.dropped);
                out.forEach((path, drop) -> {
                    if (!block.contains(path)) {
                        this.leaveOut(left, drop);
                    }
                });
                final Attempt again = this.attempt(left);
                final Passed next = again.refused().isEmpty() ? again.passed() : null;
                if (next != null) {
                    passed = next;
                    block.forEach(out::remove);
                    entered = true;
                } else if (block.size() > 1) {
                    final int middle = (block.size() + 1) / 2;
                    blocks.addFirst(block.subList(middle, block.size()));
                    blocks.addFirst(block.subList(0, middle));
                } else {
                    out.put(block.getFirst(), again.reason(block.getFirst()));
                }
            }
        }
        out.values().forEach(drop -> this.leaveOut(this.dropped, drop));
        return passed;
    }

    /**
     * Tries the changes of an attempt without some of them.
     *
     * @param paths paths of the changes to take back
     * @param attempt the attempt that has them
     * @return the new attempt
     */
    @NotNull
    private Attempt without(@NotNull final Collection<XiniPath> paths, @NotNull final Attempt attempt) {
        final Map<Change, LiveReplay.Drop> left = new HashMap<>(this.dropped);
        for (final XiniPath path : paths) {
            this.leaveOut(left, refused(path, attempt.verdict().failed()));
        }
        return this.attempt(left);
    }

    /**
     * Makes one attempt of the search.
     *
     * @param left changes to leave out
     * @return the attempt
     */
    @NotNull
    private Attempt attempt(@NotNull final Map<Change, LiveReplay.Drop> left) {
        this.made++;
        return this.attempts.apply(left);
    }

    /**
     * Reports whether the search may make another attempt.
     *
     * @param parts number of equal parts of the attempts and the time of which the search may have used one
     * @return whether attempts and time are left
     */
    private boolean mayTry(final int parts) {
        final Duration bound = this.onto.scripts().requestBoundOrNull();
        if (this.made >= MAX_ATTEMPTS / parts) {
            return false;
        }
        return bound == null
                || Duration.ofNanos(System.nanoTime() - this.begun).compareTo(bound.dividedBy(parts)) < 0;
    }

    /**
     * Leaves out every selected change of a path that is not left out yet.
     *
     * @param left changes to leave out, which receives them
     * @param drop the path and the reason
     */
    private void leaveOut(@NotNull final Map<Change, LiveReplay.Drop> left, @NotNull final LiveReplay.Drop drop) {
        for (final boolean persistent : new boolean[] {true, false}) {
            left.putIfAbsent(new Change(drop.path(), persistent), drop);
        }
    }

    /**
     * Ends the replay.
     *
     * @param passed the state to publish
     * @return the state with every dropped change, in first-change order and each once
     */
    @NotNull
    private LiveReplay.Result result(@NotNull final Passed passed) {
        final Set<LiveReplay.Drop> drops = new LinkedHashSet<>();
        for (final Change change : this.changes) {
            final LiveReplay.Drop drop = this.dropped.get(change);
            if (drop != null) {
                drops.add(drop);
            }
        }
        return new LiveReplay.Result(passed.layer(), List.copyOf(drops), passed.state());
    }

    /**
     * Describes a change the checks refuse.
     *
     * @param path path of the change
     * @param failed paths of the failed checks, in the order of the files
     * @return the drop, with a reason without a configuration value
     */
    @NotNull
    private static LiveReplay.Drop refused(@NotNull final XiniPath path, @NotNull final List<XiniPath> failed) {
        return new LiveReplay.Drop(path, LiveReplay.refusedBy(failed), true);
    }

    /**
     * Names one change. A key can have an unsaved and a volatile one.
     *
     * @param path path of the key
     * @param persistent whether it is the unsaved change
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Change(@NotNull XiniPath path, boolean persistent) {
    }

    /**
     * A state that may be published: its checks passed, or it holds the files alone.
     *
     * @param layer the kept changes
     * @param state the new files with them
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Passed(@NotNull LiveLayer layer, @NotNull PublishedState state) {

        /**
         * Stores the state.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Passed {
            Objects.requireNonNull(layer, "layer");
            Objects.requireNonNull(state, "state");
        }
    }

    /**
     * The changes one attempt applied, and what the checks said.
     *
     * @param layer changes that apply
     * @param refused changes the write rules refused in this attempt, without those that were left out
     * @param verdict the verdict of the checks
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Attempt(@NotNull LiveLayer layer, @NotNull Map<Change, LiveReplay.Drop> refused,
                   @NotNull CommitChecks.Verdict verdict) {

        /**
         * Returns the state of this attempt if its checks passed.
         *
         * @return the state, or {@code null} if a check failed
         */
        @Nullable
        Passed passed() {
            final PublishedState state = this.verdict.state();
            return state == null ? null : new Passed(this.layer, state);
        }

        /**
         * Reports whether fewer checks fail than in another attempt, no other one fails, and every change applies.
         *
         * @param other attempt with more changes
         * @return whether this attempt is better
         */
        boolean helps(@NotNull final Attempt other) {
            final List<XiniPath> still = this.verdict.failed();
            final List<XiniPath> failed = other.verdict.failed();
            return this.refused.isEmpty() && still.size() < failed.size() && failed.containsAll(still);
        }

        /**
         * Says why this attempt does not accept a change.
         *
         * @param path path of the change
         * @return the failed checks, or the write rule that refused a change if no check failed
         */
        @NotNull
        LiveReplay.Drop reason(@NotNull final XiniPath path) {
            return this.verdict.failed().isEmpty() && !this.refused.isEmpty()
                    ? new LiveReplay.Drop(path, this.refused.values().iterator().next().reason(), false)
                    : ReplaySearch.refused(path, this.verdict.failed());
        }
    }
}
