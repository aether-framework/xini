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

package de.splatgames.aether.xini.script.type;

import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Applies the structural type predicates used by data values, comparisons, keys and host boundaries.
 *
 * <h2>Usage</h2>
 * <!-- @formatter:off -->
 * {@snippet lang=java id=typeRulesBoundary :
 * final TypeVerdict tuple = TypeRules.hostResult(
 *         CheckType.tupleOf(List.of(CheckType.INT, CheckType.INT)), TypeMembers.OPAQUE);
 * final TypeVerdict optionalElement = TypeRules.hostResult(
 *         CheckType.listOf(CheckType.optionalOf(CheckType.INT)), TypeMembers.OPAQUE);
 * return List.of(tuple.phrase(), optionalElement.phrase());
 * }
 * <!-- @formatter:on -->
 *
 * <p>Every operation is total for non-null collaborators. It returns the first pre-order finding and suppresses a
 * poisoned type. Walks are iterative, stop after {@value #MAX_STEPS} charged nodes and declaration members, and reject
 * a type beyond the cached checker limits. Recursive declarations terminate after the first visit to each declared
 * atom.
 *
 * <p>The class holds no mutable state and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TypeVerdict
 */
public final class TypeRules {

    /**
     * Maximum charged work of one structural rule.
     */
    public static final int MAX_STEPS = 1_048_576;
    /**
     * Atoms with an order besides the numbers and the quantity types.
     */
    @NotNull private static final Set<XiniType> ORDERED_SCALARS = Set.of(XiniType.STRING, XiniType.CHAR,
            XiniType.DURATION, XiniType.SIZE, XiniType.DATE, XiniType.TIME, XiniType.DATETIME,
            XiniType.OFFSET_DATETIME);

    /**
     * Prevents instantiation of the static namespace.
     */
    private TypeRules() {
    }

    /**
     * Tests whether a type is data, including tuples and dynamic values.
     *
     * @param type type to inspect
     * @param members declaration-member provider
     * @return first finding or {@link TypeVerdict#ACCEPTED}
     * @throws NullPointerException if either argument is {@code null}
     */
    @NotNull
    public static TypeVerdict data(@NotNull final CheckType type, @NotNull final TypeMembers members) {
        return valueWalk(Objects.requireNonNull(type, "type"), Objects.requireNonNull(members, "members"), false);
    }

    /**
     * Tests whether {@code ==} and {@code !=} compare two values of a type.
     *
     * <p>Every data type has an equality, and so have {@code ()} and a {@code Result} of two types with an equality. A
     * function anywhere inside, also in a declaration that is reached through others, leaves the type without one.
     *
     * @param type type to inspect
     * @param members declaration-member provider
     * @return first finding or {@link TypeVerdict#ACCEPTED}
     * @throws NullPointerException if either argument is {@code null}
     */
    @NotNull
    public static TypeVerdict equatable(@NotNull final CheckType type, @NotNull final TypeMembers members) {
        return valueWalk(Objects.requireNonNull(type, "type"), Objects.requireNonNull(members, "members"), true);
    }

    /**
     * Tests whether {@code <} and its relatives compare two values of a type.
     *
     * @param type type to inspect
     * @return whether the type is a number, {@code string}, {@code char}, {@code duration}, {@code size}, a quantity
     *         type, {@code date}, {@code time}, {@code datetime} or {@code offsetdatetime}
     * @throws NullPointerException if {@code type} is {@code null}
     */
    public static boolean isOrdered(@NotNull final CheckType type) {
        if (!isDisplayable(type)) {
            return false;
        }
        final XiniType atom = Objects.requireNonNull(type.atom(), "atom");
        return switch (atom.kind()) {
            case INTEGER, FLOAT, DECIMAL, QUANTITY -> true;
            default -> ORDERED_SCALARS.contains(atom);
        };
    }

    /**
     * Tests whether values of a type have a text form, which interpolation and {@code to_string()} use.
     *
     * @param type type to inspect
     * @return whether the type is an atom that no script declares
     * @throws NullPointerException if {@code type} is {@code null}
     */
    public static boolean isDisplayable(@NotNull final CheckType type) {
        Objects.requireNonNull(type, "type");
        return type.form() == CheckType.Form.ATOM && !type.isDeclared();
    }

    /**
     * Tests whether a type is a bounded integer type.
     *
     * @param type type to inspect
     * @return whether the type is one of {@code u8}, {@code u16}, {@code u32}, {@code u64}, {@code i8},
     *         {@code i16}, {@code int} or {@code long}
     * @throws NullPointerException if {@code type} is {@code null}
     */
    public static boolean isInteger(@NotNull final CheckType type) {
        return isDisplayable(type) && Objects.requireNonNull(type.atom(), "atom").kind() == XiniValueKind.INTEGER
                && type.atom().minValue() != null;
    }

    /**
     * Tests whether a type is {@code float} or {@code double}.
     *
     * @param type type to inspect
     * @return whether the type is a floating-point type
     * @throws NullPointerException if {@code type} is {@code null}
     */
    public static boolean isFloat(@NotNull final CheckType type) {
        Objects.requireNonNull(type, "type");
        return CheckType.FLOAT.equals(type) || CheckType.DOUBLE.equals(type);
    }

    /**
     * Walks a type whose values are compared or stored as data.
     *
     * @param type type to inspect
     * @param members declaration-member provider
     * @param equality whether {@code ()}, {@code Result} and every key of a formed map are accepted, as {@code ==}
     *        needs it
     * @return first finding or {@link TypeVerdict#ACCEPTED}
     */
    @NotNull
    private static TypeVerdict valueWalk(@NotNull final CheckType type, @NotNull final TypeMembers members,
                                         final boolean equality) {
        final TypeVerdict initial = initial(type);
        if (initial != null) {
            return initial;
        }
        final Counter counter = new Counter(type);
        final Set<CheckType> visited = new HashSet<>();
        final ArrayDeque<CheckType> pending = new ArrayDeque<>();
        pending.push(type);
        while (!pending.isEmpty()) {
            final CheckType current = pending.pop();
            final TypeVerdict common = common(current, counter);
            if (common != null) {
                return common;
            }
            switch (current.form()) {
                case ATOM -> {
                    if (current.isDeclared()) {
                        if (!visited.add(current)) {
                            continue;
                        }
                        final List<CheckType> declarationMembers = members.members(current);
                        if (declarationMembers == null) {
                            return verdict(TypeVerdict.Reason.POISONED, current, null);
                        }
                        final TypeVerdict pushed = pushMembers(declarationMembers, pending, counter);
                        if (pushed != null) {
                            return pushed;
                        }
                    }
                }
                case VALUE -> {
                    // Accepted leaf.
                }
                case LIST, OPTIONAL, TUPLE -> pushChildren(current.arguments(), pending);
                case MAP -> {
                    if (equality) {
                        pushChildren(current.arguments(), pending);
                        continue;
                    }
                    final TypeVerdict key = mapKeyWalk(current.arguments().getFirst(), members, counter);
                    if (!key.isAccepted()) {
                        return key;
                    }
                    pending.push(current.arguments().get(1));
                }
                case UNIT -> {
                    if (!equality) {
                        return verdict(TypeVerdict.Reason.UNIT, current, null);
                    }
                }
                case NEVER -> { return verdict(TypeVerdict.Reason.NEVER, current, null); }
                case SECTION -> { return verdict(TypeVerdict.Reason.SECTION, current, null); }
                case FUNCTION -> { return verdict(TypeVerdict.Reason.FUNCTION, current, null); }
                case RESULT -> {
                    if (!equality) {
                        return verdict(TypeVerdict.Reason.RESULT, current, null);
                    }
                    pushChildren(current.arguments(), pending);
                }
                case VARIABLE -> { return verdict(TypeVerdict.Reason.UNRESOLVED, current, null); }
                case ERROR -> { return verdict(TypeVerdict.Reason.POISONED, current, null); }
            }
        }
        return TypeVerdict.ACCEPTED;
    }

    /**
     * Tests whether a type may be the key of a script map.
     *
     * @param type type to inspect
     * @param members declaration-member provider
     * @return acceptance, poison, a limit finding or {@link TypeVerdict.Reason#MAP_KEY}
     * @throws NullPointerException if either argument is {@code null}
     */
    @NotNull
    public static TypeVerdict mapKey(@NotNull final CheckType type, @NotNull final TypeMembers members) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(members, "members");
        final TypeVerdict initial = initial(type);
        if (initial != null) {
            return initial;
        }
        return mapKeyWalk(type, members, new Counter(type));
    }

    /**
     * Checks one map-key node while sharing a containing rule's work counter.
     *
     * @param type map-key type
     * @param members declaration-member provider
     * @param counter shared work counter
     * @return map-key verdict
     */
    @NotNull
    private static TypeVerdict mapKeyWalk(@NotNull final CheckType type, @NotNull final TypeMembers members,
                                          @NotNull final Counter counter) {
        final TypeVerdict common = common(type, counter);
        if (common != null) {
            return common;
        }
        if (type.form() != CheckType.Form.ATOM) {
            return verdict(TypeVerdict.Reason.MAP_KEY, type, null);
        }
        final XiniType atom = type.atom();
        if (type.isDeclared()) {
            final List<CheckType> declarationMembers = members.members(type);
            if (declarationMembers == null) {
                return verdict(TypeVerdict.Reason.POISONED, type, null);
            }
            for (int index = 0; index < declarationMembers.size(); index++) {
                if (!counter.charge()) {
                    return counter.tooLarge();
                }
                if (declarationMembers.get(index) == null) {
                    return verdict(TypeVerdict.Reason.POISONED, type, null);
                }
            }
            return members.isPlainEnum(type) ? TypeVerdict.ACCEPTED
                    : verdict(TypeVerdict.Reason.MAP_KEY, type, null);
        }
        final boolean scalar = atom.equals(XiniType.STRING) || atom.equals(XiniType.BOOLEAN)
                || atom.equals(XiniType.CHAR) || atom.equals(XiniType.DURATION) || atom.equals(XiniType.SIZE);
        final boolean sizedInteger = atom.kind() == XiniValueKind.INTEGER && atom.minValue() != null;
        final boolean quantity = atom.kind() == XiniValueKind.QUANTITY;
        return scalar || sizedInteger || quantity ? TypeVerdict.ACCEPTED
                : verdict(TypeVerdict.Reason.MAP_KEY, type, null);
    }

    /**
     * Tests whether a type can be stored in a configuration key.
     *
     * <p>Acceptance requires both the storage rules and an equivalent {@link XiniType}. A structurally valid checker
     * type that exceeds the key-type nesting bound therefore receives {@link TypeVerdict.Reason#TOO_LARGE}.
     *
     * @param type type to inspect
     * @param members declaration-member provider
     * @return first finding or acceptance when the type is expressible as a key type
     * @throws NullPointerException if either argument is {@code null}
     */
    @NotNull
    public static TypeVerdict keyStorable(@NotNull final CheckType type, @NotNull final TypeMembers members) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(members, "members");
        final TypeVerdict initial = initial(type);
        if (initial != null) {
            return initial;
        }
        return keyStorableVerdict(type, members, new Counter(type), new HashSet<>());
    }

    /**
     * Tests a host function parameter, which follows the key-storage rule.
     *
     * @param type type to inspect
     * @param members declaration-member provider
     * @return first finding or acceptance
     * @throws NullPointerException if either argument is {@code null}
     */
    @NotNull
    public static TypeVerdict hostParameter(@NotNull final CheckType type, @NotNull final TypeMembers members) {
        return keyStorable(Objects.requireNonNull(type, "type"), Objects.requireNonNull(members, "members"));
    }

    /**
     * Tests a host function result, admitting unit and one outer {@code Result<T, E>}.
     *
     * @param type type to inspect
     * @param members declaration-member provider
     * @return first finding or acceptance
     * @throws NullPointerException if either argument is {@code null}
     */
    @NotNull
    public static TypeVerdict hostResult(@NotNull final CheckType type, @NotNull final TypeMembers members) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(members, "members");
        final TypeVerdict initial = initial(type);
        if (initial != null) {
            return initial;
        }
        final Counter counter = new Counter(type);
        final Set<CheckType> visited = new HashSet<>();
        if (type.form() == CheckType.Form.UNIT) {
            final TypeVerdict unitCommon = common(type, counter);
            return unitCommon == null ? TypeVerdict.ACCEPTED : unitCommon;
        }
        if (type.form() != CheckType.Form.RESULT) {
            return keyStorableVerdict(type, members, counter, visited);
        }
        final TypeVerdict resultCommon = common(type, counter);
        if (resultCommon != null) {
            return resultCommon;
        }
        final CheckType value = type.arguments().getFirst();
        if (value.form() == CheckType.Form.UNIT) {
            final TypeVerdict valueCommon = common(value, counter);
            if (valueCommon != null) {
                return valueCommon;
            }
        } else {
            final TypeVerdict valueVerdict = keyStorableVerdict(value, members, counter, visited);
            if (!valueVerdict.isAccepted()) {
                return valueVerdict;
            }
        }
        final CheckType error = type.arguments().get(1);
        if (error.form() == CheckType.Form.UNIT || error.form() == CheckType.Form.OPTIONAL) {
            final TypeVerdict errorCommon = common(error, counter);
            if (errorCommon != null) {
                return errorCommon;
            }
            return verdict(error.form() == CheckType.Form.UNIT ? TypeVerdict.Reason.UNIT
                    : TypeVerdict.Reason.OPTIONAL_ERROR, error, null);
        }
        return keyStorableVerdict(error, members, counter, visited);
    }

    /**
     * Applies key-storage rules and requires a model representation after structural acceptance.
     *
     * @param type outer type
     * @param members declaration-member provider
     * @param counter shared work counter
     * @param visited declared atoms already expanded by this rule
     * @return first finding or acceptance when the type has a key-type representation
     */
    @NotNull
    private static TypeVerdict keyStorableVerdict(@NotNull final CheckType type, @NotNull final TypeMembers members,
                                                  @NotNull final Counter counter,
                                                  @NotNull final Set<CheckType> visited) {
        final TypeVerdict verdict = keyStorableWalk(type, members, counter, visited);
        return verdict.isAccepted() && type.toKeyType() == null
                ? verdict(TypeVerdict.Reason.TOO_LARGE, type, null)
                : verdict;
    }

    /**
     * Walks a key-storable type with explicit container context.
     *
     * @param type outer type
     * @param members declaration-member provider
     * @param counter shared work counter
     * @param visited declared atoms already expanded by this rule
     * @return first finding or acceptance
     */
    @NotNull
    private static TypeVerdict keyStorableWalk(@NotNull final CheckType type, @NotNull final TypeMembers members,
                                               @NotNull final Counter counter,
                                               @NotNull final Set<CheckType> visited) {
        final ArrayDeque<Frame> pending = new ArrayDeque<>();
        pending.push(new Frame(type, true, null));
        while (!pending.isEmpty()) {
            final Frame frame = pending.pop();
            final CheckType current = frame.type;
            final TypeVerdict common = common(current, counter);
            if (common != null) {
                return common;
            }
            switch (current.form()) {
                case ATOM -> {
                    if (current.isDeclared()) {
                        if (!visited.add(current)) {
                            continue;
                        }
                        final List<CheckType> declarationMembers = members.members(current);
                        if (declarationMembers == null) {
                            return verdict(TypeVerdict.Reason.POISONED, current, null);
                        }
                        for (int index = declarationMembers.size() - 1; index >= 0; index--) {
                            if (!counter.charge()) {
                                return counter.tooLarge();
                            }
                            final CheckType member = declarationMembers.get(index);
                            if (member == null) {
                                return verdict(TypeVerdict.Reason.POISONED, current, null);
                            }
                            pending.push(new Frame(member, false, current));
                        }
                    }
                }
                case LIST -> pending.push(new Frame(current.arguments().getFirst(), false, current));
                case MAP -> {
                    final CheckType key = current.arguments().getFirst();
                    final TypeVerdict keyVerdict = mapKeyWalk(key, members, counter);
                    if (!keyVerdict.isAccepted()) {
                        return keyVerdict;
                    }
                    if (!key.equals(CheckType.STRING)) {
                        return verdict(TypeVerdict.Reason.MAP_KEY_NOT_STRING, key, null);
                    }
                    pending.push(new Frame(current.arguments().get(1), false, current));
                }
                case OPTIONAL -> {
                    if (!frame.top) {
                        return verdict(TypeVerdict.Reason.INNER_OPTIONAL, current, frame.enclosing);
                    }
                    final CheckType inner = current.arguments().getFirst();
                    if (inner.form() == CheckType.Form.OPTIONAL) {
                        return verdict(TypeVerdict.Reason.NESTED_OPTIONAL, current, null);
                    }
                    pending.push(new Frame(inner, true, null));
                }
                case VALUE -> { return verdict(TypeVerdict.Reason.DYNAMIC_VALUE, current, null); }
                case UNIT -> { return verdict(TypeVerdict.Reason.UNIT, current, null); }
                case NEVER -> { return verdict(TypeVerdict.Reason.NEVER, current, null); }
                case SECTION -> { return verdict(TypeVerdict.Reason.SECTION, current, null); }
                case FUNCTION -> { return verdict(TypeVerdict.Reason.FUNCTION, current, null); }
                case RESULT -> { return verdict(TypeVerdict.Reason.RESULT, current, null); }
                case TUPLE -> { return verdict(TypeVerdict.Reason.TUPLE, current, null); }
                case VARIABLE -> { return verdict(TypeVerdict.Reason.UNRESOLVED, current, null); }
                case ERROR -> { return verdict(TypeVerdict.Reason.POISONED, current, null); }
            }
        }
        return TypeVerdict.ACCEPTED;
    }

    /**
     * Applies poison and cached-size checks before a walk.
     *
     * @param type outer type
     * @return an immediate verdict, or {@code null}
     */
    @Nullable
    private static TypeVerdict initial(@NotNull final CheckType type) {
        if (type.hasError()) {
            return verdict(TypeVerdict.Reason.POISONED, type, null);
        }
        if (!type.withinLimits()) {
            return verdict(TypeVerdict.Reason.TOO_LARGE, type, null);
        }
        return null;
    }

    /**
     * Applies per-node poison, limit and variable checks.
     *
     * @param type current type
     * @param counter work counter
     * @return an immediate verdict, or {@code null}
     */
    @Nullable
    private static TypeVerdict common(@NotNull final CheckType type, @NotNull final Counter counter) {
        if (!counter.charge()) {
            return counter.tooLarge();
        }
        if (type.hasError()) {
            return verdict(TypeVerdict.Reason.POISONED, type, null);
        }
        if (!type.withinLimits()) {
            return verdict(TypeVerdict.Reason.TOO_LARGE, type, null);
        }
        if (type.form() == CheckType.Form.VARIABLE) {
            return verdict(TypeVerdict.Reason.UNRESOLVED, type, null);
        }
        return null;
    }

    /**
     * Pushes declaration members in source order and charges each member entry.
     *
     * @param members members to push
     * @param pending traversal stack
     * @param counter work counter
     * @return a poison or limit verdict, or {@code null}
     */
    @Nullable
    private static TypeVerdict pushMembers(@NotNull final List<CheckType> members,
                                           @NotNull final ArrayDeque<CheckType> pending,
                                           @NotNull final Counter counter) {
        for (int index = members.size() - 1; index >= 0; index--) {
            if (!counter.charge()) {
                return counter.tooLarge();
            }
            final CheckType member = members.get(index);
            if (member == null) {
                return verdict(TypeVerdict.Reason.POISONED, counter.outer, null);
            }
            pending.push(member);
        }
        return null;
    }

    /**
     * Pushes children in reverse so the first child is visited first.
     *
     * @param children ordered children
     * @param pending traversal stack
     */
    private static void pushChildren(@NotNull final List<CheckType> children,
                                     @NotNull final ArrayDeque<CheckType> pending) {
        for (int index = children.size() - 1; index >= 0; index--) {
            pending.push(children.get(index));
        }
    }

    /**
     * Creates one non-accepted verdict.
     *
     * @param reason finding reason
     * @param offender offending type
     * @param enclosing optional enclosing type
     * @return verdict value
     */
    @NotNull
    private static TypeVerdict verdict(@NotNull final TypeVerdict.Reason reason,
                                       @NotNull final CheckType offender,
                                       @Nullable final CheckType enclosing) {
        return new TypeVerdict(reason, offender, enclosing);
    }

    /**
     * Holds one explicit traversal frame.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Frame {
        /**
         * Current term.
         */
        @NotNull private final CheckType type;
        /**
         * Whether an optional is at the storable root.
         */
        private final boolean top;
        /**
         * Nearest enclosing list, map or declaration.
         */
        @Nullable
        private final CheckType enclosing;

        /**
         * Stores traversal context.
         * @param type current type
         * @param top whether the position is outermost
         * @param enclosing nearest enclosing type
         */
        private Frame(@NotNull final CheckType type, final boolean top, @Nullable final CheckType enclosing) {
            this.type = type;
            this.top = top;
            this.enclosing = enclosing;
        }
    }

    /**
     * Counts bounded work while retaining the outer offender.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Counter {
        /**
         * Outer type named by a step-limit finding.
         */
        @NotNull private final CheckType outer;
        /**
         * Number of charged nodes and member entries.
         */
        private int steps;

        /**
         * Starts a counter for one rule application.
         * @param outer outer type
         */
        private Counter(@NotNull final CheckType outer) {
            this.outer = outer;
        }

        /**
         * Charges one unit of work.
         * @return whether the limit still holds
         */
        private boolean charge() {
            this.steps++;
            return this.steps <= MAX_STEPS;
        }

        /**
         * Returns the standard step-limit outcome.
         * @return too-large verdict for the outer type
         */
        @NotNull
        private TypeVerdict tooLarge() {
            return verdict(TypeVerdict.Reason.TOO_LARGE, this.outer, null);
        }
    }
}
