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

package de.splatgames.aether.xini.model.condition;

import de.splatgames.aether.nodes.source.text.TextRange;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Identifies active and inactive branch bodies and the resulting symbols of one file.
 *
 * <p>Directive text and its line terminator are always active and unconditional. Inactive ranges cover branch bodies
 * only; they are ascending, disjoint, and non-empty. Offsets behind the file are active and unconditional. The result
 * holds no syntax tree, token, or source text.
 *
 * <h2>Evaluation state</h2>
 * An INI-level file, an unsupported language version, or a tree cut by a frontend limit is not evaluated. Such a result
 * has no condition outcomes, every offset is active, and the symbols are exactly the host table supplied to the load.
 *
 * <h2>Thread safety and performance</h2>
 * Instances are immutable and thread-safe. Activity lookup uses binary search. Branch lookup and exclusion are bounded
 * by binary search plus the file's conditional nesting depth.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConditionResult
 */
@ApiStatus.Experimental
public final class ActiveItems {

    /**
     * Symbols after active header directives.
     */
    @NotNull
    private final XiniSymbols symbols;
    /**
     * Branch results in directive order.
     */
    @NotNull
    private final List<ConditionResult> conditions;
    /**
     * Whether semantic evaluation ran.
     */
    private final boolean evaluated;
    /**
     * Outermost inactive body ranges.
     */
    @NotNull
    private final List<TextRange> inactiveRanges;
    /**
     * Condition indexes ordered by body start and then index.
     */
    private final int[] byBodyStart;
    /**
     * Source-order rank of each condition's group.
     */
    private final int[] groupRanks;

    /**
     * Stores validated copied results and builds search indexes.
     *
     * @param symbols resulting symbol table
     * @param conditions validated branch results
     * @param evaluated whether evaluation ran
     */
    private ActiveItems(@NotNull final XiniSymbols symbols, @NotNull final List<ConditionResult> conditions,
                        final boolean evaluated) {
        this.symbols = symbols;
        this.conditions = conditions;
        this.evaluated = evaluated;
        this.inactiveRanges = inactiveRanges(conditions);
        final Integer[] indexes = new Integer[conditions.size()];
        this.groupRanks = new int[conditions.size()];
        final Map<Integer, Integer> rankByGroup = new HashMap<>();
        int nextRank = 0;
        for (int index = 0; index < indexes.length; index++) {
            indexes[index] = index;
            final int group = conditions.get(index).group();
            final Integer knownRank = rankByGroup.get(group);
            final int rank;
            if (knownRank == null) {
                rank = nextRank;
                rankByGroup.put(group, rank);
                nextRank++;
            } else {
                rank = knownRank;
            }
            this.groupRanks[index] = rank;
        }
        Arrays.sort(indexes, Comparator.comparingInt((Integer index) -> conditions.get(index).body().start())
                .thenComparingInt(Integer::intValue));
        this.byBodyStart = new int[indexes.length];
        for (int index = 0; index < indexes.length; index++) {
            this.byBodyStart[index] = indexes[index];
        }
    }

    /**
     * Creates an unevaluated result in which every offset is active and unconditional.
     *
     * @param symbols host and built-in symbols visible to the file
     * @return a new result without condition outcomes
     * @throws NullPointerException if {@code symbols} is {@code null}
     */
    @NotNull
    @Contract(value = "_ -> new", pure = true)
    public static ActiveItems unconditional(@NotNull final XiniSymbols symbols) {
        return new ActiveItems(Objects.requireNonNull(symbols, "symbols"), List.of(), false);
    }

    /**
     * Creates a conditional result after validating ordering, parents, groups, and branch-body nesting.
     *
     * <p>For {@code n} caller-held branch results, construction takes {@code O(n log n)} work and retains
     * {@code O(n)} index storage.
     *
     * @param symbols resulting file symbol table
     * @param conditions branch results in directive order
     * @param evaluated whether conditional evaluation ran
     * @return a new immutable result
     * @throws NullPointerException if an argument or condition is {@code null}
     * @throws IllegalArgumentException if directives are out of order, a parent is not the nearest earlier containing
     *                                  branch, siblings have different parents, or bodies overlap without nesting
     */
    @NotNull
    @Contract(value = "_, _, _ -> new", pure = true)
    public static ActiveItems of(@NotNull final XiniSymbols symbols,
                                 @NotNull final List<ConditionResult> conditions, final boolean evaluated) {
        Objects.requireNonNull(symbols, "symbols");
        final List<ConditionResult> copied = List.copyOf(Objects.requireNonNull(conditions, "conditions"));
        validate(copied);
        return new ActiveItems(symbols, copied, evaluated);
    }

    /**
     * Returns symbols after all active file directives.
     *
     * @return immutable layered symbol table
     */
    @NotNull
    @Contract(pure = true)
    public XiniSymbols symbols() {
        return this.symbols;
    }

    /**
     * Reports whether conditional and symbol directives were evaluated.
     *
     * @return semantic-evaluation flag
     */
    @Contract(pure = true)
    public boolean isEvaluated() {
        return this.evaluated;
    }

    /**
     * Returns every branch result in opening-directive order.
     *
     * @return immutable condition list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<ConditionResult> conditions() {
        return this.conditions;
    }

    /**
     * Returns outermost inactive branch bodies.
     *
     * <p>A nested inactive body is omitted when an inactive enclosing body already covers it. Empty bodies are omitted.
     *
     * @return immutable ascending, disjoint range list
     */
    @NotNull
    @Contract(pure = true)
    public @Unmodifiable List<TextRange> inactiveRanges() {
        return this.inactiveRanges;
    }

    /**
     * Reports whether an offset lies outside every inactive branch body.
     *
     * @param offset nonnegative UTF-16 source offset
     * @return whether the item at the offset is active
     * @throws IllegalArgumentException if {@code offset} is negative
     */
    @Contract(pure = true)
    public boolean isActive(@Range(from = 0, to = Integer.MAX_VALUE) final int offset) {
        requireOffset(offset);
        int low = 0;
        int high = this.inactiveRanges.size() - 1;
        while (low <= high) {
            final int middle = (low + high) >>> 1;
            final TextRange range = this.inactiveRanges.get(middle);
            if (offset < range.start()) {
                high = middle - 1;
            } else if (offset >= range.end()) {
                low = middle + 1;
            } else {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether an offset lies in any branch body, active or inactive.
     *
     * @param offset nonnegative UTF-16 source offset
     * @return whether the offset belongs to a branch body
     * @throws IllegalArgumentException if {@code offset} is negative
     */
    @Contract(pure = true)
    public boolean isConditional(@Range(from = 0, to = Integer.MAX_VALUE) final int offset) {
        return this.branchAt(offset) >= 0;
    }

    /**
     * Finds the innermost branch body containing an offset.
     *
     * @param offset nonnegative UTF-16 source offset
     * @return index in {@link #conditions()}, or {@code -1} outside every body
     * @throws IllegalArgumentException if {@code offset} is negative
     */
    @Contract(pure = true)
    public @Range(from = -1, to = Integer.MAX_VALUE) int branchAt(
            @Range(from = 0, to = Integer.MAX_VALUE) final int offset) {
        requireOffset(offset);
        int low = 0;
        int high = this.byBodyStart.length;
        while (low < high) {
            final int middle = (low + high) >>> 1;
            final ConditionResult candidate = this.conditions.get(this.byBodyStart[middle]);
            if (candidate.body().start() <= offset) {
                low = middle + 1;
            } else {
                high = middle;
            }
        }
        if (low == 0) {
            return -1;
        }
        int candidate = this.byBodyStart[low - 1];
        while (candidate >= 0) {
            final ConditionResult result = this.conditions.get(candidate);
            if (result.body().contains(offset)) {
                return candidate;
            }
            candidate = result.parent();
        }
        return -1;
    }

    /**
     * Reports whether two offsets stand in mutually exclusive sibling branches of any shared group.
     *
     * <p>The operation is symmetric. Equal offsets and offsets outside conditional bodies are never exclusive.
     *
     * @param first first nonnegative UTF-16 offset
     * @param second second nonnegative UTF-16 offset
     * @return whether one shared group places the offsets in different branches
     * @throws IllegalArgumentException if an offset is negative
     */
    @Contract(pure = true)
    public boolean excludes(@Range(from = 0, to = Integer.MAX_VALUE) final int first,
                            @Range(from = 0, to = Integer.MAX_VALUE) final int second) {
        requireOffset(first);
        requireOffset(second);
        if (first == second) {
            return false;
        }
        return this.excludesBranch(this.branchAt(first), second);
    }

    /**
     * Reports whether a branch and an offset stand in mutually exclusive sibling branches of any shared group.
     *
     * <p>Unlike {@link #excludes(int, int)} this also answers for a branch whose body is empty, which no offset names.
     *
     * @param branch index of a branch in {@link #conditions()}, or {@code -1} for none
     * @param offset nonnegative UTF-16 offset
     * @return whether one shared group places the branch and the offset in different branches
     * @throws IllegalArgumentException if the offset is negative
     * @throws IndexOutOfBoundsException if the branch is no index of a condition and not {@code -1}
     * @since 0.2.0
     */
    @Contract(pure = true)
    public boolean excludesBranch(@Range(from = -1, to = Integer.MAX_VALUE) final int branch,
                                  @Range(from = 0, to = Integer.MAX_VALUE) final int offset) {
        requireOffset(offset);
        Objects.checkIndex(branch + 1, this.conditions.size() + 1);
        final int firstBranch = branch;
        final int secondBranch = this.branchAt(offset);
        if (firstBranch < 0 || secondBranch < 0) {
            return false;
        }
        int left = firstBranch;
        int right = secondBranch;
        while (left >= 0 && right >= 0) {
            final int leftRank = this.groupRanks[left];
            final int rightRank = this.groupRanks[right];
            if (leftRank == rightRank) {
                if (left != right) {
                    return true;
                }
                left = this.conditions.get(left).parent();
                right = this.conditions.get(right).parent();
            } else if (leftRank > rightRank) {
                left = this.conditions.get(left).parent();
            } else {
                right = this.conditions.get(right).parent();
            }
        }
        return false;
    }

    /**
     * Validates ordered branch metadata with an iterative nesting stack.
     *
     * @param conditions copied result list
     * @throws IllegalArgumentException if ordering, parentage, or body nesting is inconsistent
     */
    private static void validate(@NotNull final List<ConditionResult> conditions) {
        int previousStart = -1;
        final Map<Integer, Integer> parentByGroup = new HashMap<>();
        for (int index = 0; index < conditions.size(); index++) {
            final ConditionResult result = Objects.requireNonNull(conditions.get(index), "conditions element");
            if (result.directive().start() < previousStart) {
                throw new IllegalArgumentException("conditions must be in ascending directive order");
            }
            previousStart = result.directive().start();
            if (result.parent() >= index) {
                throw new IllegalArgumentException("a parent must be an earlier condition index");
            }
            if (result.parent() >= 0
                    && !conditions.get(result.parent()).body().contains(result.directive())) {
                throw new IllegalArgumentException("a parent body must contain the nested directive");
            }
            final Integer previousParent = parentByGroup.putIfAbsent(result.group(), result.parent());
            if (previousParent != null && previousParent != result.parent()) {
                throw new IllegalArgumentException("branches of one group must have one parent");
            }
        }
        final List<Integer> byStart = new ArrayList<>(conditions.size());
        for (int index = 0; index < conditions.size(); index++) {
            byStart.add(index);
        }
        byStart.sort(Comparator.comparingInt((Integer index) -> conditions.get(index).body().start())
                .thenComparing((left, right) -> Integer.compare(
                        conditions.get(right).body().end(), conditions.get(left).body().end())));
        final ArrayDeque<Integer> open = new ArrayDeque<>();
        for (final int index : byStart) {
            final ConditionResult result = conditions.get(index);
            final TextRange body = result.body();
            if (body.isEmpty()) {
                continue;
            }
            while (!open.isEmpty() && body.start() >= conditions.get(open.peek()).body().end()) {
                open.pop();
            }
            if (!open.isEmpty() && body.end() > conditions.get(open.peek()).body().end()) {
                throw new IllegalArgumentException("branch bodies must be nested or disjoint");
            }
            final int enclosing = open.isEmpty() ? -1 : open.peek();
            if (result.parent() != enclosing) {
                throw new IllegalArgumentException("a parent must be the nearest enclosing branch");
            }
            open.push(index);
        }
    }

    /**
     * Selects outermost non-empty inactive bodies.
     *
     * @param conditions validated condition list
     * @return immutable ascending range list
     */
    @NotNull
    private static List<TextRange> inactiveRanges(@NotNull final List<ConditionResult> conditions) {
        final List<TextRange> candidates = new ArrayList<>();
        for (final ConditionResult condition : conditions) {
            if (!condition.isActive() && !condition.body().isEmpty()) {
                candidates.add(condition.body());
            }
        }
        candidates.sort(Comparator.comparingInt(TextRange::start)
                .thenComparing((left, right) -> Integer.compare(right.end(), left.end())));
        final List<TextRange> result = new ArrayList<>();
        for (final TextRange candidate : candidates) {
            if (result.isEmpty() || candidate.start() >= result.getLast().end()) {
                result.add(candidate);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Rejects a negative public source offset.
     *
     * @param offset candidate offset
     * @throws IllegalArgumentException if {@code offset} is negative
     */
    private static void requireOffset(final int offset) {
        if (offset < 0) {
            throw new IllegalArgumentException("offset must be nonnegative: " + offset);
        }
    }

    /**
     * Compares symbols, branch results, and evaluation state.
     *
     * @param other candidate value
     * @return structural equality
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ActiveItems that && this.evaluated == that.evaluated
                && this.symbols.equals(that.symbols) && this.conditions.equals(that.conditions));
    }

    /**
     * Hashes symbols, branch results, and evaluation state.
     *
     * @return deterministic structural hash
     */
    @Override
    public int hashCode() {
        int result = this.symbols.hashCode();
        result = 31 * result + this.conditions.hashCode();
        return 31 * result + Boolean.hashCode(this.evaluated);
    }

    /**
     * Returns only symbol, condition, inactive-range, and evaluation counts.
     *
     * @return bounded source-free summary
     */
    @NotNull
    @Override
    public String toString() {
        return "ActiveItems[" + this.symbols.size() + " symbols, " + this.conditions.size() + " conditions, "
                + this.inactiveRanges.size() + " inactive, evaluated=" + this.evaluated + ']';
    }
}
