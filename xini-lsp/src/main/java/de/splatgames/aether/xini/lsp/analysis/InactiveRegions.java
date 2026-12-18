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

package de.splatgames.aether.xini.lsp.analysis;

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.text.TextRange;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.condition.ActiveItems;
import de.splatgames.aether.xini.model.condition.ConditionResult;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Computes the ranges of one file that the editor greys as inactive.
 *
 * <p>Only the body of a branch whose outcome is {@link ConditionResult.Outcome#NOT_TAKEN} is greyed: its condition was
 * evaluated and is false, or an earlier sibling was taken. A branch of a group with an error is inactive too, but its
 * outcome depends on a finding the user is about to fix, often an undefined symbol the editor cannot know, so greying
 * it would claim more than the editor knows. A branch inside a body that is not taken is not evaluated and lies inside
 * the greyed body already. {@link ActiveItems#inactiveRanges()} covers error groups as well, which is why the ranges
 * are computed here from the outcomes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class InactiveRegions {

    /**
     * Number of branches between cancellation polls.
     */
    private static final int POLL_INTERVAL = 1_024;

    /**
     * Prevents construction of a static utility class.
     */
    private InactiveRegions() {
        throw new AssertionError("no instances");
    }

    /**
     * Returns the greyed ranges of the root document of a load, in the model's unit of that document.
     *
     * <p>This is the one computation behind both the inactive-range hints of the diagnostics and the inactive marks of
     * the outline.
     *
     * @param load load of the check or request
     * @return immutable ascending, disjoint ranges; empty when the load has no root document or was not evaluated
     * @throws NullPointerException if {@code load} is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static List<TextRange> of(@NotNull final XiniEditorLoad load) {
        Objects.requireNonNull(load, "load");
        if (!load.isLoaded() || load.graph().root() == null) {
            return List.of();
        }
        return of(load.evaluator().get(XiniModelQueries.ACTIVE_ITEMS, load.rootFile()), load.cancellation());
    }

    /**
     * Returns the non-empty bodies of branches not taken, ascending, with overlapping and nested bodies merged.
     *
     * @param items branch outcomes of one file
     * @param cancellation token polled every 1,024 branches
     * @return immutable ascending, disjoint ranges; empty when the file was not evaluated
     * @throws NullPointerException if an argument is {@code null}
     * @throws de.splatgames.aether.nodes.control.CancelledException if cancellation is observed
     */
    @NotNull
    public static List<TextRange> of(@NotNull final ActiveItems items, @NotNull final Cancellation cancellation) {
        Objects.requireNonNull(items, "items");
        Objects.requireNonNull(cancellation, "cancellation");
        if (!items.isEvaluated()) {
            return List.of();
        }
        final List<TextRange> bodies = new ArrayList<>();
        int count = 0;
        for (final ConditionResult condition : items.conditions()) {
            if (count++ % POLL_INTERVAL == 0) {
                cancellation.checkCancelled();
            }
            if (condition.outcome() == ConditionResult.Outcome.NOT_TAKEN && !condition.body().isEmpty()) {
                bodies.add(condition.body());
            }
        }
        bodies.sort(Comparator.comparingInt(TextRange::start));
        final List<TextRange> merged = new ArrayList<>(bodies.size());
        for (final TextRange body : bodies) {
            final TextRange last = merged.isEmpty() ? null : merged.getLast();
            if (last != null && body.start() <= last.end()) {
                merged.set(merged.size() - 1, TextRange.of(last.start(), Math.max(last.end(), body.end())));
            } else {
                merged.add(body);
            }
        }
        return List.copyOf(merged);
    }
}
