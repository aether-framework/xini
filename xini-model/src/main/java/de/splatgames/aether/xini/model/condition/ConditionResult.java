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
import de.splatgames.aether.xini.syntax.view.condition.ConditionalBranchView;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

import java.util.Objects;

/**
 * Describes one conditional branch and the outcome of its opening directive.
 *
 * <p>Directive and body ranges are UTF-16 offsets in one file. The body begins behind the directive line terminator
 * and can be empty. A parent is the earlier result for the enclosing branch, while a group number identifies sibling
 * branches.
 * Instances hold no tree or source text and are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ActiveItems
 */
@ApiStatus.Experimental
public final class ConditionResult {

    /**
     * Opening conditional directive range.
     */
    @NotNull
    private final TextRange directive;
    /**
     * Branch body range excluding its opening directive line and terminator.
     */
    @NotNull
    private final TextRange body;
    /**
     * Position within the group.
     */
    @NotNull
    private final ConditionalBranchView.Kind kind;
    /**
     * Evaluation outcome.
     */
    @NotNull
    private final Outcome outcome;
    /**
     * Document-order group number.
     */
    private final int group;
    /**
     * Index of the enclosing branch result, or minus one.
     */
    private final int parent;

    /**
     * Stores one validated result.
     *
     * @param directive opening directive range
     * @param body branch body range
     * @param kind branch position
     * @param outcome evaluation outcome
     * @param group nonnegative group number
     * @param parent earlier enclosing branch index, or {@code -1}
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if the body starts before the directive ends, group is negative, or parent is
     *                                  below {@code -1}
     */
    private ConditionResult(@NotNull final TextRange directive, @NotNull final TextRange body,
                            @NotNull final ConditionalBranchView.Kind kind, @NotNull final Outcome outcome,
                            final int group, final int parent) {
        this.directive = Objects.requireNonNull(directive, "directive");
        this.body = Objects.requireNonNull(body, "body");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.outcome = Objects.requireNonNull(outcome, "outcome");
        if (body.start() < directive.end()) {
            throw new IllegalArgumentException("body must start at or behind the directive end");
        }
        if (group < 0) {
            throw new IllegalArgumentException("group must be nonnegative: " + group);
        }
        if (parent < -1) {
            throw new IllegalArgumentException("parent must be at least -1: " + parent);
        }
        this.group = group;
        this.parent = parent;
    }

    /**
     * Creates one branch result for the model evaluator.
     *
     * @param directive opening directive range
     * @param body branch body range
     * @param kind branch position
     * @param outcome evaluation outcome
     * @param group nonnegative group number
     * @param parent enclosing branch result index, or {@code -1}
     * @return a new immutable result
     * @throws NullPointerException if a reference argument is {@code null}
     * @throws IllegalArgumentException if the body starts before the directive ends, group is negative, or parent is
     *                                  below {@code -1}
     */
    @NotNull
    @Contract(value = "_, _, _, _, _, _ -> new", pure = true)
    public static ConditionResult of(@NotNull final TextRange directive, @NotNull final TextRange body,
                                     @NotNull final ConditionalBranchView.Kind kind, @NotNull final Outcome outcome,
                                     @Range(from = 0, to = Integer.MAX_VALUE) final int group,
                                     @Range(from = -1, to = Integer.MAX_VALUE) final int parent) {
        return new ConditionResult(directive, body, kind, outcome, group, parent);
    }

    /**
     * Returns the complete opening directive range.
     *
     * @return UTF-16 directive range
     */
    @NotNull
    @Contract(pure = true)
    public TextRange directive() {
        return this.directive;
    }

    /**
     * Returns the branch body range excluding its opening directive line and terminator.
     *
     * @return UTF-16 body range, possibly empty
     */
    @NotNull
    @Contract(pure = true)
    public TextRange body() {
        return this.body;
    }

    /**
     * Returns the branch position within its group.
     *
     * @return if, elif, or else kind
     */
    @NotNull
    @Contract(pure = true)
    public ConditionalBranchView.Kind kind() {
        return this.kind;
    }

    /**
     * Returns the branch evaluation outcome.
     *
     * @return immutable outcome
     */
    @NotNull
    @Contract(pure = true)
    public Outcome outcome() {
        return this.outcome;
    }

    /**
     * Reports whether this branch contributes active items.
     *
     * @return whether the outcome is {@link Outcome#TAKEN}
     */
    @Contract(pure = true)
    public boolean isActive() {
        return this.outcome == Outcome.TAKEN;
    }

    /**
     * Returns the document-order index of the conditional group.
     *
     * @return nonnegative group number shared by sibling branches
     */
    @Contract(pure = true)
    public @Range(from = 0, to = Integer.MAX_VALUE) int group() {
        return this.group;
    }

    /**
     * Returns the enclosing branch result index.
     *
     * @return earlier condition index, or {@code -1} for a top-level group
     */
    @Contract(pure = true)
    public @Range(from = -1, to = Integer.MAX_VALUE) int parent() {
        return this.parent;
    }

    /**
     * Compares all source-free result facts.
     *
     * @param other candidate value
     * @return structural equality
     */
    @Override
    @Contract(value = "null -> false", pure = true)
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof final ConditionResult that
                && this.group == that.group && this.parent == that.parent
                && this.directive.equals(that.directive) && this.body.equals(that.body)
                && this.kind == that.kind && this.outcome == that.outcome);
    }

    /**
     * Hashes every result fact.
     *
     * @return deterministic structural hash
     */
    @Override
    @SuppressWarnings("EnumOrdinal")
    public int hashCode() {
        int result = this.directive.hashCode();
        result = 31 * result + this.body.hashCode();
        result = 31 * result + this.kind.ordinal();
        result = 31 * result + this.outcome.ordinal();
        result = 31 * result + this.group;
        return 31 * result + this.parent;
    }

    /**
     * Returns branch kind, outcome, and body range without source text.
     *
     * @return bounded source-free description
     */
    @NotNull
    @Override
    public String toString() {
        return "ConditionResult[" + this.kind + ' ' + this.outcome + ' ' + this.body.start() + ".."
                + this.body.end() + ']';
    }

    /**
     * Classifies a branch after structural checking and conditional evaluation.
     *
     * <p>Constants may be added in later minor versions. A {@code switch} over the constants keeps a
     * {@code default} branch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    public enum Outcome {
        /**
         * The condition is true, or an eligible else branch is selected.
         */
        TAKEN,
        /**
         * The condition is false, or an earlier sibling branch was selected.
         */
        NOT_TAKEN,
        /**
         * An enclosing branch is inactive or the file was not evaluated.
         */
        NOT_EVALUATED,
        /**
         * Structural or semantic failure makes every branch of the group inactive.
         */
        ERROR
    }
}
