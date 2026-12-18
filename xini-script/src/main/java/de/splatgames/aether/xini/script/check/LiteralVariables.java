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

package de.splatgames.aether.xini.script.check;

import de.splatgames.aether.nodes.analysis.unify.InferenceVar;
import de.splatgames.aether.nodes.analysis.unify.UnificationTable;
import de.splatgames.aether.nodes.analysis.unify.Unifier;
import de.splatgames.aether.nodes.analysis.unify.UnifyResult;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.type.CheckType;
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
 * Keeps the open obligations of adaptable literals, one list per inference variable.
 *
 * <p>An adaptable literal such as {@code 42} or {@code 1.5} has no type of its own until its position or its partner
 * operand decides one. The checker gives it a fresh inference variable and records an obligation: the literal's value,
 * its source text and span, and whether it is an integer or a decimal. Two literal variables that meet are unified and
 * their obligation lists merge in creation order. When a variable is about to be bound to a concrete type, the checker
 * first asks whether every obligation conforms to that type; when a variable stays unsolved until the body ends, it
 * takes the default computed here.
 *
 * <p>The default of a variable is {@code double} when any of its obligations is a decimal. Otherwise it is
 * {@code int} when every value is an {@code int} and {@code long} when one is larger; a value that only an unsigned
 * 64-bit integer can hold also yields {@code long}, so that it is reported as a literal that does not fit. A variable
 * without any obligation has no default, except the result of a closure whose body never ends: it is {@code never}
 * when no use gives it another type.
 *
 * <p>Two marks belong to a root as well and move with it. A <b>poisoned</b> variable met a mistake that was reported
 * already; it is never reported again and ends as the error type. A <b>held</b> variable is joined with a position
 * that a later use may still decide, so that an early default must not fix it.
 *
 * <p>Lookups go through a hash map and are constant time; the map is never iterated for output. The instance is
 * confined to the checker that owns the unifier.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LiteralVariables {

    /**
     * Level of every variable of a body; the open variables of a type are those above level zero.
     */
    private static final int OPEN_LEVEL = 1;

    /**
     * Tells what kind of number an obligation came from.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    enum Kind {
        /**
         * An integer literal or an integer symbol.
         */
        INTEGER,
        /**
         * A decimal literal, {@code NaN} or {@code Infinity}.
         */
        DECIMAL
    }

    /**
     * One adaptable literal waiting for its type.
     *
     * <p>{@code failed} is set once a diagnostic was reported for the literal, which turns its node into an error
     * node; {@code conformed} is set by the finishing pass.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Obligation {
        /**
         * The classified value, adaptable.
         */
        @NotNull private final XiniValue value;
        /**
         * Source text shown in diagnostics.
         */
        @NotNull private final String text;
        /**
         * Source span of the literal.
         */
        @NotNull private final Span span;
        /**
         * Number kind.
         */
        @NotNull private final Kind kind;
        /**
         * Variable created for this obligation.
         */
        @NotNull private final InferenceVar variable;
        /**
         * Creation order.
         */
        private final int sequence;
        /**
         * Whether a diagnostic was reported for this literal.
         */
        private boolean failed;
        /**
         * Value conformed to the final type, or {@code null}.
         */
        @Nullable private XiniValue conformed;

        /**
         * Stores one obligation.
         *
         * @param value classified value
         * @param text source text shown in diagnostics
         * @param span source span
         * @param kind number kind
         * @param variable variable created for it
         * @param sequence creation order
         */
        private Obligation(@NotNull final XiniValue value, @NotNull final String text, @NotNull final Span span,
                           @NotNull final Kind kind, @NotNull final InferenceVar variable, final int sequence) {
            this.value = value;
            this.text = text;
            this.span = span;
            this.kind = kind;
            this.variable = variable;
            this.sequence = sequence;
        }

        /**
         * Returns the classified value.
         *
         * @return the adaptable value
         */
        @NotNull
        XiniValue value() {
            return this.value;
        }

        /**
         * Returns the text shown in diagnostics.
         *
         * @return the literal text, or the name of a symbol
         */
        @NotNull
        String text() {
            return this.text;
        }

        /**
         * Returns the source span.
         *
         * @return the span of the literal
         */
        @NotNull
        Span span() {
            return this.span;
        }

        /**
         * Returns the number kind.
         *
         * @return the kind
         */
        @NotNull
        Kind kind() {
            return this.kind;
        }

        /**
         * Returns the variable that was created with the obligation.
         *
         * @return the original variable; its root may be another one after a union
         */
        @NotNull
        InferenceVar variable() {
            return this.variable;
        }

        /**
         * Reports whether a diagnostic was reported for this literal.
         *
         * @return whether the literal is poisoned
         */
        boolean failed() {
            return this.failed;
        }

        /**
         * Marks the literal as reported.
         */
        void fail() {
            this.failed = true;
        }

        /**
         * Returns the conformed value.
         *
         * @return the value conformed to the final type, or {@code null} before the finishing pass
         */
        @Nullable
        XiniValue conformed() {
            return this.conformed;
        }

        /**
         * Stores the conformed value.
         *
         * @param value value conformed to the final type
         * @throws NullPointerException if {@code value} is {@code null}
         */
        void conform(@NotNull final XiniValue value) {
            this.conformed = Objects.requireNonNull(value, "value");
        }
    }

    /**
     * Unifier that owns the table.
     */
    @NotNull private final Unifier<CheckType> unifier;
    /**
     * Obligation lists keyed by the index of the root variable.
     */
    @NotNull private final Map<Integer, List<Obligation>> byRoot = new HashMap<>();
    /**
     * Indices of the roots that met a reported mistake.
     */
    @NotNull private final Set<Integer> poisoned = new HashSet<>();
    /**
     * Indices of the roots that no early default may fix.
     */
    @NotNull private final Set<Integer> held = new HashSet<>();
    /**
     * Indices of the roots that stand for the result of a closure whose body never ends.
     */
    @NotNull private final Set<Integer> diverging = new HashSet<>();
    /**
     * Every obligation in creation order.
     */
    @NotNull private final List<Obligation> all = new ArrayList<>();
    /**
     * Every variable created, in creation order.
     */
    @NotNull private final List<InferenceVar> variables = new ArrayList<>();

    /**
     * Stores the unifier.
     *
     * @param unifier unifier whose table creates the variables
     * @throws NullPointerException if {@code unifier} is {@code null}
     */
    LiteralVariables(@NotNull final Unifier<CheckType> unifier) {
        this.unifier = Objects.requireNonNull(unifier, "unifier");
    }

    /**
     * Creates a variable without an obligation, for a position that is solved by unification alone.
     *
     * @return a type that holds a fresh variable
     */
    @NotNull
    CheckType fresh() {
        final InferenceVar variable = this.unifier.table().newVar(OPEN_LEVEL);
        this.variables.add(variable);
        return CheckType.variable(variable);
    }

    /**
     * Creates a variable with one obligation.
     *
     * @param value classified adaptable value
     * @param text source text shown in diagnostics
     * @param span source span
     * @param kind number kind
     * @return the new obligation; its {@link Obligation#variable()} is the new variable
     */
    @NotNull
    Obligation create(@NotNull final XiniValue value, @NotNull final String text, @NotNull final Span span,
                      @NotNull final Kind kind) {
        final InferenceVar variable = this.unifier.table().newVar(OPEN_LEVEL);
        this.variables.add(variable);
        final Obligation obligation = new Obligation(value, text, span, kind, variable, this.all.size());
        this.all.add(obligation);
        final List<Obligation> own = new ArrayList<>(1);
        own.add(obligation);
        this.byRoot.put(variable.index(), own);
        return obligation;
    }

    /**
     * Reports whether a resolved type is an unbound variable.
     *
     * @param type type to inspect
     * @return whether the type is a variable
     */
    boolean isVariable(@NotNull final CheckType type) {
        return type.form() == CheckType.Form.VARIABLE;
    }

    /**
     * Returns the obligations of an unbound variable in creation order.
     *
     * @param variable type that holds a variable
     * @return the obligations of its root; empty when it has none
     */
    @NotNull
    List<Obligation> obligations(@NotNull final CheckType variable) {
        return this.owned(this.unifier.table().root(Objects.requireNonNull(variable.variable(), "variable")));
    }

    /**
     * Returns the obligations recorded for one variable, whether it is still a root or not.
     *
     * @param root a variable that is or was a root
     * @return its obligations in creation order; empty when it has none
     */
    @NotNull
    List<Obligation> owned(@NotNull final InferenceVar root) {
        final List<Obligation> list = this.byRoot.get(root.index());
        if (list == null) {
            return List.of();
        }
        // a join appends the smaller list to the larger one unsorted; creation order is restored once per read
        list.sort((left, right) -> Integer.compare(left.sequence, right.sequence));
        return List.copyOf(list);
    }

    /**
     * Unifies two variables and merges their obligations, the smaller list into the larger one.
     *
     * @param first first variable type
     * @param second second variable type
     * @return the variable type that stands for both
     * @throws IllegalStateException if the unifier rejects two variables, which cannot happen
     */
    @NotNull
    CheckType join(@NotNull final CheckType first, @NotNull final CheckType second) {
        final UnificationTable<CheckType> table = this.unifier.table();
        final InferenceVar rootA = table.root(Objects.requireNonNull(first.variable(), "first"));
        final InferenceVar rootB = table.root(Objects.requireNonNull(second.variable(), "second"));
        if (rootA.equals(rootB)) {
            return CheckType.variable(rootA);
        }
        final UnifyResult<CheckType> result = this.unifier.unify(first, second);
        if (!result.isUnified()) {
            throw new IllegalStateException("two literal variables did not unify: " + result);
        }
        final InferenceVar root = table.root(rootA);
        this.move(rootA, root);
        this.move(rootB, root);
        return CheckType.variable(root);
    }

    /**
     * Hands the obligations and marks of a former root to the root that replaced it, the smaller list into the larger
     * one.
     *
     * @param from the former root
     * @param to the root that stands for it now
     */
    void move(@NotNull final InferenceVar from, @NotNull final InferenceVar to) {
        if (from.index() == to.index()) {
            return;
        }
        final List<Obligation> moved = this.byRoot.remove(from.index());
        if (moved != null) {
            this.byRoot.merge(to.index(), moved, LiteralVariables::merged);
        }
        if (this.poisoned.remove(from.index())) {
            this.poisoned.add(to.index());
        }
        if (this.held.remove(from.index())) {
            this.held.add(to.index());
        }
        if (this.diverging.remove(from.index())) {
            this.diverging.add(to.index());
        }
    }

    /**
     * Appends the smaller of two lists to the larger one.
     *
     * @param first one list
     * @param second the other list
     * @return the list that holds both
     */
    @NotNull
    private static List<Obligation> merged(@NotNull final List<Obligation> first,
                                           @NotNull final List<Obligation> second) {
        final boolean firstLarger = first.size() >= second.size();
        final List<Obligation> larger = firstLarger ? first : second;
        larger.addAll(firstLarger ? second : first);
        return larger;
    }

    /**
     * Lists the unbound variables of a type.
     *
     * @param type type that may hold variables
     * @return the roots that are open, in the order they occur; empty for a resolved type
     */
    @NotNull
    List<InferenceVar> open(@NotNull final CheckType type) {
        return type.isResolved() ? List.of() : this.unifier.generalizable(type, OPEN_LEVEL - 1);
    }

    /**
     * Marks every open variable of a type as poisoned.
     *
     * @param type type that met a reported mistake
     */
    void poison(@NotNull final CheckType type) {
        for (final InferenceVar root : this.open(type)) {
            this.poisoned.add(root.index());
        }
    }

    /**
     * Protects every open variable of a type from an early default.
     *
     * @param type type whose variables a later use may decide
     */
    void hold(@NotNull final CheckType type) {
        for (final InferenceVar root : this.open(type)) {
            this.held.add(root.index());
        }
    }

    /**
     * Gives every open variable of a type {@code never} as the type it takes when nothing else decides it.
     *
     * @param type the result type of a closure whose body never ends
     */
    void diverge(@NotNull final CheckType type) {
        for (final InferenceVar root : this.open(type)) {
            this.diverging.add(root.index());
        }
    }

    /**
     * Reports whether a variable is poisoned.
     *
     * @param root a variable that is or was a root
     * @return whether it met a reported mistake
     */
    boolean isPoisoned(@NotNull final InferenceVar root) {
        return this.poisoned.contains(root.index());
    }

    /**
     * Reports whether a variable is protected from an early default.
     *
     * @param root a variable that is or was a root
     * @return whether it is held
     */
    boolean isHeld(@NotNull final InferenceVar root) {
        return this.held.contains(root.index());
    }

    /**
     * Computes the type a variable takes when nothing else decides it.
     *
     * @param variable type that holds an unbound variable
     * @return {@code double} for a variable with a decimal obligation, {@code int} when every value is an
     *         {@code int}, otherwise {@code long}; without an obligation {@code never} for the result of a closure
     *         whose body never ends, and {@code null} for any other variable
     */
    @Nullable
    CheckType defaultType(@NotNull final CheckType variable) {
        final List<Obligation> list = this.obligations(variable);
        if (list.isEmpty()) {
            final InferenceVar root = this.unifier.table().root(Objects.requireNonNull(variable.variable(),
                    "variable"));
            return this.diverging.contains(root.index()) ? CheckType.NEVER : null;
        }
        boolean allInt = true;
        for (final Obligation obligation : list) {
            if (obligation.kind == Kind.DECIMAL) {
                return CheckType.DOUBLE;
            }
            allInt &= obligation.value.type().equals(XiniType.INT);
        }
        return allInt ? CheckType.INT : CheckType.LONG;
    }

    /**
     * Returns every obligation in creation order.
     *
     * @return an unmodifiable copy
     */
    @NotNull
    List<Obligation> all() {
        return List.copyOf(this.all);
    }

    /**
     * Returns every variable created, in creation order.
     *
     * @return an unmodifiable copy
     */
    @NotNull
    List<InferenceVar> variables() {
        return List.copyOf(this.variables);
    }
}
