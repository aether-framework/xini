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

package de.splatgames.aether.xini.runtime.value;

import de.splatgames.aether.nodes.runtime.ExecutionContext;
import de.splatgames.aether.xini.model.value.XiniValue;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

/**
 * Performs explicit-stack equality walks for immutable runtime carriers.
 *
 * <p>Java equality uses {@link Double#equals(Object)} semantics and records only composite identity pairs, so shared
 * structures are compared once without retaining every scalar occurrence. Script equality uses numeric floating
 * equality, charges every walked composite or string and polls cancellation every 4,096 compared pairs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Walk {

    /**
     * Number of pair comparisons between cancellation polls.
     */
    private static final int POLL_MASK = 4_096 - 1;

    /**
     * Prevents construction of the walk helper.
     *
     * @throws AssertionError always
     */
    private Walk() {
        throw new AssertionError("no instances");
    }

    /**
     * Compares two carrier roots under Java object equality.
     *
     * @param left left carrier
     * @param right right carrier
     * @return whether the complete ordered structures are equal
     */
    static boolean javaEqual(@NotNull final Object left, @NotNull final Object right) {
        return equal(null, left, right, false);
    }

    /**
     * Compares two carrier roots under charged script equality.
     *
     * @param context active execution context
     * @param left left carrier
     * @param right right carrier
     * @return whether the complete ordered structures are script-equal
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if a carrier class is unsupported or the two classes differ
     * @throws de.splatgames.aether.nodes.runtime.StepLimitExceeded if the charged work exceeds its limit
     * @throws de.splatgames.aether.nodes.runtime.EvaluationAbort if evaluation is cancelled
     */
    static boolean scriptEqual(@NotNull final ExecutionContext context, @NotNull final Object left,
                               @NotNull final Object right) {
        Objects.requireNonNull(context, "context");
        return equal(context, left, right, true);
    }

    /**
     * Executes one iterative pair walk.
     *
     * @param context active context for script equality, or {@code null} for Java equality
     * @param left root on the left
     * @param right root on the right
     * @param script whether to apply script semantics and charges
     * @return whether every pair is equal
     * @throws IllegalArgumentException for an unsupported script carrier
     */
    @SuppressWarnings("ReferenceEquality")
    private static boolean equal(@Nullable final ExecutionContext context, @NotNull final Object left,
                                 @NotNull final Object right, final boolean script) {
        final ArrayDeque<Pair> pending = new ArrayDeque<>();
        final Set<IdentityPair> comparedComposites = new HashSet<>();
        pending.push(new Pair(left, right));
        long compared = 0L;
        while (!pending.isEmpty()) {
            if (context != null && (compared & POLL_MASK) == 0L) {
                context.checkpoint();
            }
            compared++;
            final Pair pair = pending.pop();
            final Object first = pair.left();
            final Object second = pair.right();
            if (!script && first == second) {
                continue;
            }
            if (first.getClass() != second.getClass()) {
                if (script) {
                    throw new IllegalArgumentException("script equality requires carriers of the same class");
                }
                return false;
            }
            if (!script && isRuntimeComposite(first)
                    && !comparedComposites.add(new IdentityPair(first, second))) {
                continue;
            }
            if (first instanceof final XiniList firstList) {
                final XiniList secondList = (XiniList) second;
                if (firstList.size() != secondList.size()
                        || (firstList.hashCode() != secondList.hashCode() && !script)) {
                    return false;
                }
                if (context != null) {
                    context.step(firstList.size());
                }
                for (int index = firstList.size() - 1; index >= 0; index--) {
                    pending.push(new Pair(firstList.get(index), secondList.get(index)));
                }
                continue;
            }
            if (first instanceof final XiniMap firstMap) {
                final XiniMap secondMap = (XiniMap) second;
                if (firstMap.size() != secondMap.size()
                        || (firstMap.hashCode() != secondMap.hashCode() && !script)) {
                    return false;
                }
                if (context != null) {
                    context.step(2L * firstMap.size());
                }
                for (int index = firstMap.size() - 1; index >= 0; index--) {
                    pending.push(new Pair(firstMap.valueAt(index), secondMap.valueAt(index)));
                    pending.push(new Pair(firstMap.keyAt(index), secondMap.keyAt(index)));
                }
                continue;
            }
            if (first instanceof final XiniVariant firstVariant) {
                final XiniVariant secondVariant = (XiniVariant) second;
                if (firstVariant.family() != secondVariant.family()
                        || !Objects.equals(firstVariant.type(), secondVariant.type())
                        || firstVariant.tag() != secondVariant.tag()
                        || !firstVariant.name().equals(secondVariant.name())
                        || firstVariant.arity() != secondVariant.arity()
                        || (firstVariant.hashCode() != secondVariant.hashCode() && !script)) {
                    return false;
                }
                if (context != null) {
                    context.step(firstVariant.arity());
                }
                for (int index = firstVariant.arity() - 1; index >= 0; index--) {
                    pending.push(new Pair(firstVariant.field(index), secondVariant.field(index)));
                }
                continue;
            }
            if (script) {
                if (!scriptScalarEqual(context, first, second)) {
                    return false;
                }
            } else if (!first.equals(second)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Reports whether a carrier has children whose shared comparison can be memoized.
     *
     * @param carrier carrier to classify
     * @return whether the carrier is a runtime composite
     */
    private static boolean isRuntimeComposite(@NotNull final Object carrier) {
        return carrier instanceof XiniList || carrier instanceof XiniMap || carrier instanceof XiniVariant;
    }

    /**
     * Compares one non-composite script carrier.
     *
     * @param context active execution context
     * @param left left scalar
     * @param right right scalar of the same class
     * @return whether the scalars are script-equal
     * @throws IllegalArgumentException if the carrier class is unsupported
     */
    private static boolean scriptScalarEqual(@NotNull final ExecutionContext context, @NotNull final Object left,
                                             @NotNull final Object right) {
        if (left instanceof final Long leftLong) {
            return leftLong.longValue() == ((Long) right).longValue();
        }
        if (left instanceof final Double leftDouble) {
            return leftDouble.doubleValue() == ((Double) right).doubleValue();
        }
        if (left instanceof final Boolean leftBoolean) {
            return leftBoolean.booleanValue() == ((Boolean) right).booleanValue();
        }
        if (left instanceof final String leftString) {
            final String rightString = (String) right;
            if (leftString.length() != rightString.length()) {
                return false;
            }
            context.step(leftString.length());
            return leftString.equals(rightString);
        }
        if (left instanceof final XiniValue.Decimal leftDecimal) {
            return leftDecimal.value().compareTo(((XiniValue.Decimal) right).value()) == 0;
        }
        if (left instanceof XiniValue) {
            return left.equals(right);
        }
        throw new IllegalArgumentException("unsupported carrier class for script equality: "
                + left.getClass().getName());
    }

    /**
     * Keys an ordered pair by carrier identity rather than carrier equality.
     *
     * @param left left composite carrier
     * @param right right composite carrier
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record IdentityPair(@NotNull Object left, @NotNull Object right) {

        /**
         * Validates pair references.
         *
         * @throws NullPointerException if either carrier is {@code null}
         */
        private IdentityPair {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
        }

        /**
         * Compares both references by identity so carrier-defined equality cannot recurse through this set.
         *
         * @param other candidate pair
         * @return whether both carrier references are identical
         */
        @Override
        @SuppressWarnings("ReferenceEquality")
        public boolean equals(@Nullable final Object other) {
            return other instanceof final IdentityPair candidate
                    && this.left == candidate.left && this.right == candidate.right;
        }

        /**
         * Mixes the two identity hash codes for this in-memory traversal key.
         *
         * @return hash code consistent with identity equality
         */
        @Override
        public int hashCode() {
            return 31 * System.identityHashCode(this.left) + System.identityHashCode(this.right);
        }
    }

    /**
     * Holds one pending equality comparison.
     *
     * @param left left carrier
     * @param right right carrier
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Pair(@NotNull Object left, @NotNull Object right) {

        /**
         * Validates a pending pair.
         *
         * @throws NullPointerException if either carrier is {@code null}
         */
        private Pair {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
        }
    }
}
