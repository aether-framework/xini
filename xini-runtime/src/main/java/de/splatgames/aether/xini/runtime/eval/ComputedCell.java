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

package de.splatgames.aether.xini.runtime.eval;

import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.runtime.ScriptOutcome;
import de.splatgames.aether.xini.runtime.diagnostic.XiniTrap;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.util.Objects;
import java.util.Set;

/**
 * Settled result of one definition of a computed key in one published state.
 *
 * <p>A cell is created once, when an evaluation of its definition ends with a result that may be kept, and never
 * changes afterwards. It holds either the value or the deterministic failure, together with the paths the evaluation
 * read: keys, among them other computed keys, whose own inputs are not repeated here. A change of any of those paths
 * drops the cell in the derived state.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ComputedCells
 */
@ApiStatus.Experimental
public sealed interface ComputedCell permits ComputedCell.Value, ComputedCell.Failed {

    /**
     * Returns the paths the evaluation read.
     *
     * @return the distinct paths, in no particular order
     */
    @NotNull
    @Unmodifiable
    Set<XiniPath> reads();

    /**
     * Reports whether the result is secret.
     *
     * @return {@code true} if the definition is declared {@code secret}
     */
    boolean isSecret();

    /**
     * Cell of an evaluation that ended with a value or with nothing.
     *
     * @param value real value, or {@code null} for an absent optional result
     * @param reads paths the evaluation read
     * @param isSecret whether the value is secret
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Value(@Nullable XiniValue value, @NotNull @Unmodifiable Set<XiniPath> reads,
                 boolean isSecret) implements ComputedCell {

        /**
         * Copies the read set.
         *
         * @throws NullPointerException if {@code reads} is {@code null} or holds {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Value {
            reads = Set.copyOf(reads);
        }

        /**
         * Describes the cell; the value only when it is not secret.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            final String shown = this.value == null ? "nothing" : this.isSecret ? "secret" : this.value.text();
            return "ComputedCell.Value[" + shown + ", reads=" + (this.isSecret ? "secret" : this.reads.size()) + ']';
        }
    }

    /**
     * Cell of an evaluation that ended with a deterministic failure.
     *
     * <p>A cell settled by a nested read keeps the trap it caught, so a later nested read throws it again without
     * evaluating; its key chain starts below this cell's own key. A cell settled by a host request keeps no trap: a
     * nested read of it evaluates the definition again, under the budget of the reader.
     *
     * @param outcome outcome a host read of the key receives, already masked when the cell is secret
     * @param trap trap to throw again into a nested reader, or {@code null}
     * @param reads paths the evaluation read up to the failure
     * @param isSecret whether the result is secret
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @ApiStatus.Experimental
    record Failed(@NotNull ScriptOutcome.Trapped outcome, @Nullable XiniTrap trap,
                  @NotNull @Unmodifiable Set<XiniPath> reads, boolean isSecret) implements ComputedCell {

        /**
         * Validates the outcome and copies the read set.
         *
         * @throws NullPointerException if {@code outcome} or {@code reads} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Failed {
            Objects.requireNonNull(outcome, "outcome");
            reads = Set.copyOf(reads);
        }

        /**
         * Describes the cell; the failure only when it is not secret.
         *
         * @return the description
         */
        @NotNull
        @Override
        public final String toString() {
            return "ComputedCell.Failed[" + (this.isSecret ? "secret" : this.outcome.failure().code().spec().id())
                    + ", reads=" + (this.isSecret ? "secret" : this.reads.size()) + ']';
        }
    }
}
