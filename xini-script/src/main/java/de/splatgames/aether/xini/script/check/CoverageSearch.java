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

import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.xini.model.type.XiniValueKind;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.hir.HirPattern;
import de.splatgames.aether.xini.script.hir.ValueVariant;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.PreludeNames;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.BitSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Decides in one pass which values no arm of a match covers and which arms can be chosen at all.
 *
 * <p>The arms are the rows of a matrix with one column, the tested value. A step takes the first column that some
 * row tests. For every constructor that occurs there the rows that accept it go on, with the parts of the
 * constructor as new columns in front. One more matrix stands for all constructors that do not occur; only the rows
 * without a test go on. Integers and characters are cut at the bounds of all literals and ranges of the column, and
 * each piece acts as one constructor. When no row tests a column any more, the rows can be chosen in their order up
 * to the first that always matches; without such a row the decisions so far describe an uncovered value.
 *
 * <p>Outside the standard library an enum of the library that later versions extend has one more constructor, which
 * stands for the variants those versions add. It comes last, so an uncovered value of the variants that exist is found
 * first, and a value behind it is described apart and counts as covered: it is a warning, never an error.
 *
 * <p>An arm with a guard, and one that compares with a value that is unknown here, matches perhaps: it can be chosen,
 * but it covers nothing.
 *
 * <p>The search is exponential in the worst case, so its work and its depth are bounded. One unit is one row looked at
 * in one step. The work behind the constructor for later variants has a bound of its own: a match that fits the
 * bound when every variant counts as known still fits it, and once the second bound is spent the variants of later
 * versions are searched no further. The instance serves one match and is confined to one thread.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CoverageSearch {

    /**
     * Units of work for one step of the budget.
     */
    private static final int UNITS_PER_STEP = 64;
    /**
     * Number of Unicode scalar values below the surrogates.
     */
    private static final int SURROGATE_START = 0xD800;
    /**
     * Number of surrogates, which no {@code char} holds.
     */
    private static final int SURROGATES = 0x800;
    /**
     * Position of the last Unicode scalar value.
     */
    @NotNull private static final BigInteger LAST_CHAR = BigInteger.valueOf(Character.MAX_CODE_POINT - SURROGATES);
    /**
     * Decision that leaves the value of a column open.
     */
    @NotNull private static final Witness.Step ANY = new Witness.Step(null, false);
    /**
     * Constructors of {@code Value} in the order of its variants.
     */
    @NotNull private static final List<Constructor> DYNAMIC_VALUES = Arrays.stream(ValueVariant.values())
            .map(variant -> new Constructor(variant, call("Value::" + variant.text(), variant.payload()))).toList();

    /**
     * The patterns a row still has to test, from left to right.
     *
     * @param pattern the pattern of the first column, or {@code null} when the row accepts every value there
     * @param next the patterns of the other columns, or {@code null} behind the last one
     * @param free whether the row accepts every value in this and all further columns
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Cells(@Nullable HirPattern pattern, @Nullable Cells next, boolean free) {

        /**
         * Puts a pattern in front of others.
         *
         * @param pattern the pattern, or {@code null} for every value
         * @param next the patterns behind it, or {@code null}
         * @return the longer list
         */
        @NotNull
        static Cells of(@Nullable final HirPattern pattern, @Nullable final Cells next) {
            final boolean any = pattern == null || pattern instanceof HirPattern.Wildcard;
            return new Cells(any ? null : pattern, next, any && (next == null || next.free));
        }
    }

    /**
     * The types of the columns, from left to right.
     *
     * @param type the type of the first column
     * @param next the types of the other columns, or {@code null} behind the last one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Columns(@NotNull CheckType type, @Nullable Columns next) {
    }

    /**
     * One arm, or one alternative of it, inside a matrix.
     *
     * @param arm the position of the arm
     * @param perhaps whether the arm may fail although all its patterns match
     * @param cells the open patterns, or {@code null} when there are none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Row(int arm, boolean perhaps, @Nullable Cells cells) {

        /**
         * Reports whether the row accepts every value in all its columns.
         *
         * @return {@code true} when nothing is left to test
         */
        boolean free() {
            return this.cells == null || this.cells.free();
        }
    }

    /**
     * A row with the test of the column that is taken.
     *
     * @param row the row
     * @param perhaps whether the row may fail although all its patterns match
     * @param test the test, or {@code null} when the row accepts every value of the column
     * @param key what the test asks for: a position, a truth value or the value of a literal
     * @param low the first accepted position of an ordered type, otherwise {@code null}
     * @param high the last accepted position of an ordered type, otherwise {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Entry(@NotNull Row row, boolean perhaps, @Nullable HirPattern test, @Nullable Object key,
                         @Nullable BigInteger low, @Nullable BigInteger high) {

        /**
         * Creates an entry without a test.
         *
         * @param row the row
         * @param perhaps whether the row may fail although all its patterns match
         * @return the entry
         */
        @NotNull
        static Entry free(@NotNull final Row row, final boolean perhaps) {
            return new Entry(row, perhaps, null, null, null, null);
        }
    }

    /**
     * One constructor of a type with a fixed set of them.
     *
     * @param key the key that tests for it have
     * @param shape how it is written and what it holds
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Constructor(@NotNull Object key, @NotNull Witness.Shape shape) {
    }

    /**
     * The key of the constructor that stands for the variants that later versions add to an enum of the library.
     *
     * @param type the name of the enum
     * @author Erik Pförtner
     * @since 0.2.0
     */
    private record Later(@NotNull String type) {
    }

    /**
     * Declarations of the program.
     */
    @NotNull private final TypeTable types;
    /**
     * Budget that bounds and cancels the surrounding check.
     */
    @NotNull private final Budget budget;
    /**
     * Largest number of units.
     */
    private final long maxWork;
    /**
     * Whether an arm is known to cover everything, so that only the choice of arms is open.
     */
    private final boolean exhaustive;
    /**
     * Whether the match belongs to the standard library, which knows every variant of its enums.
     *
     * @since 0.2.0
     */
    private final boolean library;
    /**
     * Types without a value.
     */
    @NotNull private final EmptyTypes emptyTypes;
    /**
     * Constructors of the declared enums met so far.
     */
    @NotNull private final Map<XiniSymbol.Item, List<Constructor>> enums = new HashMap<>();
    /**
     * Declared types met so far, whose names the examples can hold.
     *
     * @since 0.2.0
     */
    @NotNull private final Set<XiniSymbol.Item> met = new LinkedHashSet<>();
    /**
     * Arms that can be chosen.
     */
    @NotNull private final BitSet chosen = new BitSet();
    /**
     * Texts of uncovered values, at most one more than are shown.
     */
    @NotNull private final Set<String> witnesses = new LinkedHashSet<>();
    /**
     * Texts of values that only the variants of later versions make, at most one more than are shown.
     *
     * @since 0.2.0
     */
    @NotNull private final Set<String> later = new LinkedHashSet<>();
    /**
     * Name of the first enum whose later variants no arm covers, or {@code null}.
     *
     * @since 0.2.0
     */
    @Nullable private String extended;
    /**
     * Name of the enum whose later variants the current decisions stand in, or {@code null} outside them.
     *
     * @since 0.2.0
     */
    @Nullable private String beyond;
    /**
     * Decisions on the way to the current matrix.
     */
    @NotNull private final List<Witness.Step> steps = new ArrayList<>();
    /**
     * Number of surrounding matrices whose uncovered values are described already.
     */
    private int silent;
    /**
     * Units used so far, outside the search behind the constructor for later variants.
     */
    private long work;
    /**
     * Units used so far behind the constructor for later variants.
     *
     * @since 0.2.0
     */
    private long hidden;
    /**
     * Units since the last step of the budget.
     */
    private long unpaid;
    /**
     * Whether a bound was reached.
     */
    private boolean stopped;

    /**
     * Stores what the search needs.
     *
     * @param types the declarations of the program
     * @param budget the budget of the surrounding check
     * @param maxWork the largest number of units
     * @param exhaustive whether an arm is known to cover everything
     * @param library whether the match belongs to the standard library, which knows every variant of its enums
     * @throws NullPointerException if a reference is {@code null}
     */
    CoverageSearch(@NotNull final TypeTable types, @NotNull final Budget budget, final long maxWork,
                   final boolean exhaustive, final boolean library) {
        this.types = Objects.requireNonNull(types, "types");
        this.budget = Objects.requireNonNull(budget, "budget");
        this.maxWork = maxWork;
        this.exhaustive = exhaustive;
        this.library = library;
        this.emptyTypes = new EmptyTypes(types, this::charge);
    }

    /**
     * Runs the search.
     *
     * @param scrutinee the type of the tested value
     * @param patterns the patterns of the arms
     * @param guarded the positions of the arms with a guard
     * @return whether the search ended within its bounds
     */
    boolean run(@NotNull final CheckType scrutinee, @NotNull final List<HirPattern> patterns,
                @NotNull final BitSet guarded) {
        if (!this.emptyTypes.isEmpty(scrutinee)) {
            final List<Row> rows = new ArrayList<>(patterns.size());
            for (int arm = 0; arm < patterns.size(); arm++) {
                add(rows, new Row(arm, guarded.get(arm), Cells.of(patterns.get(arm), null)));
            }
            this.search(rows, new Columns(scrutinee, null), 1);
        }
        return !this.stopped;
    }

    /**
     * Returns the arms that can be chosen.
     *
     * @return the live set of positions
     */
    @NotNull
    BitSet chosen() {
        return this.chosen;
    }

    /**
     * Returns descriptions of uncovered values.
     *
     * @return the texts in the order they were found, at most {@link MatchChecker#MAX_WITNESSES} and one
     */
    @NotNull
    @Unmodifiable
    List<String> witnesses() {
        return List.copyOf(this.witnesses);
    }

    /**
     * Returns descriptions of values that only the variants of later versions of an enum of the library make.
     *
     * @return the texts in the order they were found, at most {@link MatchChecker#MAX_WITNESSES} and one; empty
     *         inside the library
     * @since 0.2.0
     */
    @NotNull
    @Unmodifiable
    List<String> later() {
        return List.copyOf(this.later);
    }

    /**
     * Returns the name of the first enum of the library whose later variants no arm covers.
     *
     * @return the name, or {@code null} when there is none
     * @since 0.2.0
     */
    @Nullable
    String extended() {
        return this.extended;
    }

    /**
     * Pays for work and notices when the bound is reached.
     *
     * @param units the units to pay for
     */
    private void charge(final int units) {
        if (this.beyond == null) {
            this.work += units;
        } else {
            this.hidden += units;
        }
        this.unpaid += units;
        while (this.unpaid >= UNITS_PER_STEP) {
            this.unpaid -= UNITS_PER_STEP;
            this.budget.step();
        }
        if (this.work > this.maxWork || (this.beyond != null && this.hidden > this.maxWork)) {
            this.stopped = true;
        }
    }

    /**
     * Reports whether another description of an uncovered value is of use.
     *
     * @return {@code false} when the match is exhaustive, enough are known, or a more general one was found
     */
    private boolean wantsWitness() {
        return !this.exhaustive && this.silent == 0 && this.witnesses.size() <= MatchChecker.MAX_WITNESSES;
    }

    /**
     * Searches one matrix.
     *
     * @param rows the rows in the order of the arms
     * @param types the types of the columns, or {@code null} without columns
     * @param depth the number of matrices on the way here, this one included
     * @return whether an uncovered value was found
     */
    private boolean search(@NotNull final List<Row> rows, @Nullable final Columns types, final int depth) {
        final int mark = this.steps.size();
        List<Row> current = rows;
        Columns columns = types;
        boolean uncovered = false;
        while (!this.isSettled(current)) {
            if (columns == null || current.stream().allMatch(Row::free)) {
                uncovered = this.finish(current);
                break;
            }
            final List<Entry> entries = this.entries(current, columns.type());
            if (entries.stream().anyMatch(entry -> entry.test() != null)) {
                uncovered = this.split(entries, columns, depth);
                break;
            }
            this.steps.add(ANY);
            current = this.matrix(entries, List.of(), positions(entries, false), null);
            columns = columns.next();
        }
        this.steps.subList(mark, this.steps.size()).clear();
        return uncovered;
    }

    /**
     * Reports whether a matrix can tell nothing new, and pays for looking at its rows.
     *
     * @param rows the rows
     * @return {@code true} when the search need not go on here
     */
    private boolean isSettled(@NotNull final List<Row> rows) {
        this.charge(rows.size() + 1);
        return this.stopped
                || (!this.wantsWitness() && rows.stream().allMatch(row -> this.chosen.get(row.arm())));
    }

    /**
     * Handles a matrix without open tests.
     *
     * @param rows the rows
     * @return whether no row always matches
     */
    private boolean finish(@NotNull final List<Row> rows) {
        for (final Row row : rows) {
            this.chosen.set(row.arm());
            if (!row.perhaps()) {
                return false;
            }
        }
        if (this.beyond != null) {
            // the variants of later versions do not make the match fail today, so they count as covered
            if (this.wantsWitness() && this.later.size() <= MatchChecker.MAX_WITNESSES) {
                this.later.add(Witness.render(this.steps));
                this.extended = this.extended == null ? this.beyond : this.extended;
            }
            return false;
        }
        if (this.wantsWitness()) {
            this.witnesses.add(Witness.render(this.steps));
        }
        return true;
    }

    /**
     * Takes a column that some row tests.
     *
     * @param entries the rows with their tests
     * @param columns the types of the columns
     * @param depth the number of matrices on the way here
     * @return whether an uncovered value was found
     */
    private boolean split(@NotNull final List<Entry> entries, @NotNull final Columns columns, final int depth) {
        if (depth >= MatchChecker.MAX_COLUMNS) {
            this.stopped = true;
            return false;
        }
        if (entries.stream().anyMatch(entry -> entry.low() != null)) {
            return this.sweep(entries, columns, depth);
        }
        final Map<Object, List<Integer>> groups = new LinkedHashMap<>();
        for (final int position : positions(entries, true)) {
            groups.computeIfAbsent(Objects.requireNonNull(entries.get(position).key(), "key"),
                    _ -> new ArrayList<>()).add(position);
        }
        final List<Integer> free = positions(entries, false);
        final List<Constructor> constructors = this.constructors(columns.type());
        boolean uncovered = false;
        if (constructors == null) {
            // what the values without an arm of their own miss, every literal misses as well
            uncovered = this.missing(entries, free, columns, ANY, depth);
            this.silent += uncovered ? 1 : 0;
            final int silenced = uncovered ? 1 : 0;
            for (final List<Integer> group : groups.values()) {
                uncovered |= this.present(entries, group, free, columns, Witness.Shape.plain(Witness.ANY), depth);
            }
            this.silent -= silenced;
            return uncovered;
        }
        boolean open = true;
        for (final Constructor constructor : constructors) {
            if (!(constructor.key() instanceof Later)) {
                this.charge(1);
            }
            final List<Integer> group = groups.get(constructor.key());
            if (group != null) {
                uncovered |= this.present(entries, group, free, columns, constructor.shape(), depth);
            } else if (constructor.key() instanceof final Later later) {
                this.beyondLater(entries, free, columns, constructor.shape(), later.type(), depth);
            } else if (open) {
                open = this.missing(entries, free, columns, new Witness.Step(constructor.shape(), false), depth)
                        && this.wantsWitness();
                uncovered |= open;
            }
            if (this.stopped) {
                break;
            }
        }
        return uncovered;
    }

    /**
     * Cuts a column of an ordered type at the bounds of its tests and searches every piece.
     *
     * @param entries the rows with their tests
     * @param columns the types of the columns
     * @param depth the number of matrices on the way here
     * @return whether an uncovered value was found
     */
    private boolean sweep(@NotNull final List<Entry> entries, @NotNull final Columns columns, final int depth) {
        final List<Integer> free = positions(entries, false);
        final Map<BigInteger, List<Integer>> starts = new HashMap<>();
        final Map<BigInteger, List<Integer>> ends = new HashMap<>();
        final TreeSet<BigInteger> cuts = new TreeSet<>();
        for (final int position : positions(entries, true)) {
            this.charge(1);
            final Entry entry = entries.get(position);
            final BigInteger low = Objects.requireNonNull(entry.low(), "low");
            final BigInteger behind = Objects.requireNonNull(entry.high(), "high").add(BigInteger.ONE);
            starts.computeIfAbsent(low, _ -> new ArrayList<>()).add(position);
            ends.computeIfAbsent(behind, _ -> new ArrayList<>()).add(position);
            cuts.add(low);
            cuts.add(behind);
        }
        final boolean character = columns.type().equals(CheckType.CHAR);
        final BigInteger least = character ? BigInteger.ZERO
                : Objects.requireNonNull(columns.type().atom(), "atom").minValue();
        final BigInteger most = character ? LAST_CHAR
                : Objects.requireNonNull(columns.type().atom(), "atom").maxValue();
        // a type without limits gets one more piece on either side, which has no text of its own
        cuts.add(least == null ? cuts.getFirst().subtract(BigInteger.ONE) : least);
        cuts.add(most == null ? cuts.getLast().add(BigInteger.ONE) : most.add(BigInteger.ONE));
        final List<BigInteger> order = List.copyOf(cuts);
        final TreeSet<Integer> active = new TreeSet<>();
        boolean open = true;
        boolean uncovered = false;
        for (int index = 0; index + 1 < order.size() && !this.stopped; index++) {
            this.charge(1);
            final BigInteger low = order.get(index);
            final BigInteger high = order.get(index + 1).subtract(BigInteger.ONE);
            active.addAll(starts.getOrDefault(low, List.of()));
            ends.getOrDefault(low, List.of()).forEach(active::remove);
            final boolean unlimited = (index == 0 && least == null) || (index + 2 == order.size() && most == null);
            final Witness.Shape shape = Witness.Shape.plain(unlimited ? Witness.ANY : range(low, high, character));
            if (!active.isEmpty()) {
                uncovered |= this.present(entries, new ArrayList<>(active), free, columns, shape, depth);
            } else if (open) {
                open = this.missing(entries, free, columns, new Witness.Step(shape, false), depth)
                        && this.wantsWitness();
                uncovered |= open;
            }
        }
        return uncovered;
    }

    /**
     * Searches the values of a constructor that a row tests for.
     *
     * @param entries the rows with their tests
     * @param group the positions of the rows that test for the constructor, ascending
     * @param free the positions of the rows without a test, ascending
     * @param columns the types of the columns
     * @param shape the constructor
     * @param depth the number of matrices on the way here
     * @return whether an uncovered value was found
     */
    private boolean present(@NotNull final List<Entry> entries, @NotNull final List<Integer> group,
                            @NotNull final List<Integer> free, @NotNull final Columns columns,
                            @NotNull final Witness.Shape shape, final int depth) {
        final List<Row> rows = this.matrix(entries, group, free, shape);
        Columns parts = columns.next();
        for (final CheckType part : shape.parts().reversed()) {
            parts = new Columns(part, parts);
        }
        this.steps.add(new Witness.Step(shape, true));
        final boolean uncovered = this.search(rows, parts, depth + 1);
        this.steps.removeLast();
        return uncovered;
    }

    /**
     * Searches the values that the variants of later versions of an enum of the library make.
     *
     * <p>The work of this search counts toward a bound of its own, so the search for the existing variants keeps the
     * room it has inside the standard library.
     *
     * @param entries the rows with their tests
     * @param free the positions of the rows without a test, ascending
     * @param columns the types of the columns
     * @param shape the constructor that stands for the later variants
     * @param type the name of the enum
     * @param depth the number of matrices on the way here
     * @since 0.2.0
     */
    private void beyondLater(@NotNull final List<Entry> entries, @NotNull final List<Integer> free,
                             @NotNull final Columns columns, @NotNull final Witness.Shape shape,
                             @NotNull final String type, final int depth) {
        final String outer = this.beyond;
        this.beyond = outer == null ? type : outer;
        this.missing(entries, free, columns, new Witness.Step(shape, false), depth);
        this.beyond = outer;
        if (outer == null && this.stopped && this.hidden > this.maxWork && this.work <= this.maxWork) {
            // the later variants only ever add a warning, so running out of their room leaves the match decided
            this.stopped = false;
        }
    }

    /**
     * Searches the values of a constructor that no row tests for.
     *
     * @param entries the rows with their tests
     * @param free the positions of the rows without a test, ascending
     * @param columns the types of the columns
     * @param step the decision for the constructor
     * @param depth the number of matrices on the way here
     * @return whether an uncovered value was found
     */
    private boolean missing(@NotNull final List<Entry> entries, @NotNull final List<Integer> free,
                            @NotNull final Columns columns, @NotNull final Witness.Step step, final int depth) {
        this.steps.add(step);
        final boolean uncovered = this.search(this.matrix(entries, List.of(), free, null), columns.next(), depth + 1);
        this.steps.removeLast();
        return uncovered;
    }

    /**
     * Builds the matrix behind a constructor.
     *
     * @param entries the rows with their tests
     * @param group the positions of the rows that test for the constructor, ascending
     * @param free the positions of the rows without a test, ascending
     * @param shape the constructor whose parts become columns, or {@code null} to drop the column
     * @return the rows in their order, up to the first that always matches
     */
    @NotNull
    private List<Row> matrix(@NotNull final List<Entry> entries, @NotNull final List<Integer> group,
                             @NotNull final List<Integer> free, @Nullable final Witness.Shape shape) {
        final int width = shape == null ? 0 : shape.parts().size();
        final List<Row> rows = new ArrayList<>(Math.min(group.size() + free.size(), UNITS_PER_STEP));
        int tested = 0;
        int open = 0;
        while ((tested < group.size() || open < free.size()) && !this.stopped) {
            this.charge(1 + width);
            final boolean first = open >= free.size()
                    || (tested < group.size() && group.get(tested) < free.get(open));
            final Entry entry = entries.get(first ? group.get(tested++) : free.get(open++));
            final Cells rest = Objects.requireNonNull(entry.row().cells(), "cells").next();
            if (!add(rows, new Row(entry.row().arm(), entry.perhaps(), parts(entry.test(), width, rest)))) {
                break;
            }
        }
        return rows;
    }

    /**
     * Adds a row to a matrix unless it says nothing new.
     *
     * @param rows the matrix
     * @param row the row
     * @return {@code false} when the row always matches, so that no further row matters
     */
    private static boolean add(@NotNull final List<Row> rows, @NotNull final Row row) {
        final Row last = rows.isEmpty() ? null : rows.getLast();
        // equal alternatives of one arm would double the matrix in every column
        if (last == null || last.arm() != row.arm() || last.perhaps() != row.perhaps()
                || !(last.cells() == row.cells() || (last.free() && row.free()))) {
            rows.add(row);
        }
        return row.perhaps() || !row.free();
    }

    /**
     * Puts the patterns of the parts of a constructor in front of the other open patterns.
     *
     * @param test the test for the constructor, or {@code null} when every value is accepted
     * @param width the number of parts
     * @param rest the other open patterns, or {@code null}
     * @return all open patterns, or {@code null} without any
     */
    @Nullable
    private static Cells parts(@Nullable final HirPattern test, final int width, @Nullable final Cells rest) {
        if (width == 0) {
            return rest;
        }
        final HirPattern[] parts = new HirPattern[width];
        switch (test) {
            case final HirPattern.Tuple tuple -> tuple.elements().toArray(parts);
            case final HirPattern.OptionalOf optional -> parts[0] = optional.value();
            case final HirPattern.ResultOf result -> parts[0] = result.value();
            case final HirPattern.Struct struct ->
                    struct.fields().forEach(field -> parts[field.index()] = field.pattern());
            case final HirPattern.Variant variant ->
                    variant.fields().forEach(field -> parts[field.index()] = field.pattern());
            case final HirPattern.DynamicValue dynamic -> parts[0] = dynamic.value();
            case null, default -> {
            }
        }
        Cells cells = rest;
        for (int index = width - 1; index >= 0; index--) {
            cells = Cells.of(parts[index], cells);
        }
        return cells;
    }

    /**
     * Lists the positions of the rows with or without a test.
     *
     * @param entries the rows with their tests
     * @param tested whether the rows with a test are wanted
     * @return the positions in ascending order
     */
    @NotNull
    private static List<Integer> positions(@NotNull final List<Entry> entries, final boolean tested) {
        final List<Integer> result = new ArrayList<>();
        for (int index = 0; index < entries.size(); index++) {
            if ((entries.get(index).test() != null) == tested) {
                result.add(index);
            }
        }
        return result;
    }

    // ---------------------------------------------------------------------------------------------- tests

    /**
     * Splits the alternatives of the first column and finds the test of each.
     *
     * @param rows the rows
     * @param type the type of the column
     * @return the tests in order; a row that matches no value of the column is left out
     */
    @NotNull
    private List<Entry> entries(@NotNull final List<Row> rows, @NotNull final CheckType type) {
        final List<Entry> result = new ArrayList<>(rows.size());
        final ArrayDeque<HirPattern> pending = new ArrayDeque<>();
        for (final Row row : rows) {
            final HirPattern head = Objects.requireNonNull(row.cells(), "cells").pattern();
            if (head == null) {
                result.add(Entry.free(row, row.perhaps()));
                continue;
            }
            pending.push(head);
            while (!pending.isEmpty() && !this.stopped) {
                this.charge(1);
                final HirPattern pattern = pending.pop();
                switch (pattern) {
                    case final HirPattern.Or either -> either.alternatives().reversed().forEach(pending::push);
                    case final HirPattern.Binding binding when binding.pattern() != null ->
                            pending.push(binding.pattern());
                    case final HirPattern.Binding _, final HirPattern.Wildcard _ -> {
                        result.add(Entry.free(row, row.perhaps()));
                        // the other alternatives of this row accept nothing more
                        pending.clear();
                    }
                    default -> {
                        final Entry entry = test(row, pattern, type);
                        if (entry != null) {
                            result.add(entry);
                        }
                    }
                }
            }
            pending.clear();
        }
        return result;
    }

    /**
     * Finds what a pattern without alternatives tests for.
     *
     * @param row the row
     * @param pattern the pattern
     * @param type the type of the column
     * @return the row with its test, or {@code null} when the pattern matches no value
     */
    @Nullable
    private static Entry test(@NotNull final Row row, @NotNull final HirPattern pattern,
                              @NotNull final CheckType type) {
        return switch (pattern) {
            case final HirPattern.Literal literal -> {
                if (isOrdered(type)) {
                    final BigInteger position = position(literal.value());
                    yield position == null ? Entry.free(row, true) : between(row, pattern, position, position);
                }
                final XiniValue value = literal.value();
                if (value instanceof final XiniValue.Real real && Double.isNaN(real.value())) {
                    yield null;
                }
                final Object key = key(value);
                yield key == null ? Entry.free(row, true)
                        : new Entry(row, row.perhaps(), pattern, key, null, null);
            }
            case final HirPattern.Range range -> {
                final BigInteger low = range.start() instanceof final HirPattern.Literal start
                        ? position(start.value()) : null;
                final BigInteger end = range.end() instanceof final HirPattern.Literal bound
                        ? position(bound.value()) : null;
                if (low == null || end == null || !isOrdered(type)) {
                    yield Entry.free(row, true);
                }
                yield between(row, pattern, low, range.inclusive() ? end : end.subtract(BigInteger.ONE));
            }
            case final HirPattern.Tuple _, final HirPattern.Struct _ ->
                    new Entry(row, row.perhaps(), pattern, 0, null, null);
            case final HirPattern.OptionalOf optional ->
                    new Entry(row, row.perhaps(), pattern, optional.value() != null, null, null);
            case final HirPattern.ResultOf result ->
                    new Entry(row, row.perhaps(), pattern, result.ok(), null, null);
            case final HirPattern.Variant variant ->
                    new Entry(row, row.perhaps(), pattern, variant.variant(), null, null);
            case final HirPattern.DynamicValue dynamic ->
                    new Entry(row, row.perhaps(), pattern, dynamic.variant(), null, null);
            case final HirPattern.Never _ -> null;
            // the value of a constant is not known, so nothing can be said about what it leaves over
            case final HirPattern.Constant _, final HirPattern.Error _, final HirPattern.Wildcard _,
                    final HirPattern.Binding _, final HirPattern.Or _ -> Entry.free(row, true);
        };
    }

    /**
     * Creates the test for a run of positions.
     *
     * @param row the row
     * @param pattern the pattern
     * @param low the first position
     * @param high the last position
     * @return the row with its test, or {@code null} for an empty run
     */
    @Nullable
    private static Entry between(@NotNull final Row row, @NotNull final HirPattern pattern,
                                 @NotNull final BigInteger low, @NotNull final BigInteger high) {
        return low.compareTo(high) > 0 ? null : new Entry(row, row.perhaps(), pattern, null, low, high);
    }

    /**
     * Returns a key that equal literals of a type without an order of positions share.
     *
     * @param value the value of the literal
     * @return the key, or {@code null} when equality is not known here
     */
    @Nullable
    private static Object key(@NotNull final XiniValue value) {
        return switch (value) {
            case final XiniValue.Bool bool -> bool.value();
            case final XiniValue.Text text -> text.value();
            // adding zero turns the negative zero into the positive one, which it equals
            case final XiniValue.Real real -> real.value() + 0.0d;
            case final XiniValue.Decimal decimal -> decimal.value().signum() == 0 ? BigDecimal.ZERO
                    : decimal.value().stripTrailingZeros();
            case final XiniValue.DurationValue duration -> duration.value();
            case final XiniValue.Size size -> size.bytes();
            default -> null;
        };
    }

    /**
     * Reports whether the values of a type are positions on a line without gaps.
     *
     * @param type the type
     * @return {@code true} for integers and {@code char}
     */
    private static boolean isOrdered(@NotNull final CheckType type) {
        return type.equals(CheckType.CHAR) || (type.atom() != null && !type.isDeclared()
                && type.atom().kind() == XiniValueKind.INTEGER);
    }

    /**
     * Returns the position of an integer or a character; characters are counted without the surrogates.
     *
     * @param value the value
     * @return the position, or {@code null} for another value
     */
    @Nullable
    static BigInteger position(@NotNull final XiniValue value) {
        if (value instanceof final XiniValue.Int number) {
            return number.value();
        }
        if (value instanceof final XiniValue.Text text && !text.value().isEmpty()) {
            final int point = text.value().codePointAt(0);
            return BigInteger.valueOf(point < SURROGATE_START ? point : point - SURROGATES);
        }
        return null;
    }

    /**
     * Writes a run of positions as a pattern.
     *
     * @param low the first position
     * @param high the last position
     * @param character whether the positions stand for characters
     * @return the text
     */
    @NotNull
    private static String range(@NotNull final BigInteger low, @NotNull final BigInteger high,
                                final boolean character) {
        final String first = character ? character(low) : low.toString();
        return low.equals(high) ? first : first + " ..= " + (character ? character(high) : high.toString());
    }

    /**
     * Writes the character at a position as a literal.
     *
     * @param position the position
     * @return the literal, escaped unless it is a printable ASCII character
     */
    @NotNull
    private static String character(@NotNull final BigInteger position) {
        final int index = position.intValueExact();
        final int point = index < SURROGATE_START ? index : index + SURROGATES;
        if (point >= ' ' && point <= '~' && point != '"' && point != '\\') {
            return "\"" + Character.toString(point) + "\"";
        }
        return "\"\\u{" + Integer.toHexString(point).toUpperCase(Locale.ROOT) + "}\"";
    }

    // --------------------------------------------------------------------------------------- constructors

    /**
     * Lists the constructors of a type that can build a value.
     *
     * @param type the type
     * @return the constructors in the order of their declaration, or {@code null} when they cannot be listed
     */
    @Nullable
    private List<Constructor> constructors(@NotNull final CheckType type) {
        if (type.equals(CheckType.BOOLEAN)) {
            return List.of(new Constructor(false, Witness.Shape.plain("false")),
                    new Constructor(true, Witness.Shape.plain("true")));
        }
        return switch (type.form()) {
            case VALUE -> this.extend(DYNAMIC_VALUES, "Value");
            case OPTIONAL -> this.extend(this.inhabited(List.of(new Constructor(false, Witness.Shape.plain("None")),
                    new Constructor(true, call("Some", type.arguments().getFirst())))), "Option");
            case RESULT -> this.extend(this.inhabited(List.of(new Constructor(true,
                    call("Ok", type.arguments().getFirst())), new Constructor(false,
                    call("Err", type.arguments().getLast())))), "Result");
            case TUPLE -> List.of(new Constructor(0, new Witness.Shape(Witness.Form.PARENTHESES, "", true, List.of(),
                    type.arguments())));
            case ATOM -> type.declaration() == null ? null : this.declared(type.declaration());
            default -> null;
        };
    }

    /**
     * Adds the constructor for the variants of later versions to an enum of the library that its declaration marks
     * {@code #[non_exhaustive]}, unless the match belongs to the library itself.
     *
     * @param constructors the constructors of the variants that exist
     * @param type the name of the enum in the library
     * @return the constructors, with the one for later variants last where it applies
     * @since 0.2.0
     */
    @NotNull
    private List<Constructor> extend(@NotNull final List<Constructor> constructors, @NotNull final String type) {
        if (this.library || !PreludeNames.isNonExhaustive(type)) {
            return constructors;
        }
        final List<Constructor> result = new ArrayList<>(constructors.size() + 1);
        result.addAll(constructors);
        result.add(new Constructor(new Later(type), Witness.Shape.plain(Witness.ANY)));
        return result;
    }

    /**
     * Lists the constructors of a struct or an enum.
     *
     * @param declaration the declaration
     * @return the constructors, or {@code null} for an unknown declaration
     */
    @Nullable
    private List<Constructor> declared(@NotNull final XiniSymbol.Item declaration) {
        this.met.add(declaration);
        final TypeTable.StructType struct = this.types.struct(declaration);
        if (struct != null) {
            this.charge(struct.fields().size());
            return List.of(new Constructor(0, braces(declaration.name().text(), true, struct.fields())));
        }
        final TypeTable.EnumType enumeration = this.types.enumType(declaration);
        if (enumeration == null) {
            return null;
        }
        List<Constructor> result = this.enums.get(declaration);
        if (result == null) {
            result = new ArrayList<>();
            for (int index = 0; index < enumeration.variants().size(); index++) {
                final TypeTable.Variant variant = enumeration.variants().get(index);
                this.charge(1 + variant.fields().size());
                final String path = declaration.name().text() + "::" + variant.name();
                result.add(new Constructor(index, switch (variant.form()) {
                    case UNIT -> Witness.Shape.plain(path);
                    case TUPLE -> new Witness.Shape(Witness.Form.PARENTHESES, path, false, List.of(),
                            variant.fields().stream().map(TypeTable.Field::type).toList());
                    case STRUCT -> braces(path, false, variant.fields());
                }));
            }
            result = this.inhabited(result);
            this.enums.put(declaration, result);
        }
        return result;
    }

    /**
     * Lists the declared types that the search met.
     *
     * @return the declarations in the order in which they were met
     * @since 0.2.0
     */
    @NotNull
    List<XiniSymbol.Item> met() {
        return List.copyOf(this.met);
    }

    /**
     * Leaves out the constructors that need a value that does not exist.
     *
     * @param constructors the constructors
     * @return the others in the same order
     */
    @NotNull
    private List<Constructor> inhabited(@NotNull final List<Constructor> constructors) {
        return constructors.stream()
                .filter(constructor -> constructor.shape().parts().stream().noneMatch(this.emptyTypes::isEmpty))
                .toList();
    }

    /**
     * Creates the shape of a value with one part in parentheses.
     *
     * @param text the text in front
     * @param part the type of the part
     * @return the shape
     */
    @NotNull
    private static Witness.Shape call(@NotNull final String text, @NotNull final CheckType part) {
        return new Witness.Shape(Witness.Form.PARENTHESES, text, false, List.of(), List.of(part));
    }

    /**
     * Creates the shape of a value with named fields.
     *
     * @param text the text in front
     * @param single whether the type has no other constructor
     * @param fields the declared fields
     * @return the shape
     */
    @NotNull
    private static Witness.Shape braces(@NotNull final String text, final boolean single,
                                        @NotNull final List<TypeTable.Field> fields) {
        return new Witness.Shape(Witness.Form.BRACES, text, single,
                fields.stream().map(TypeTable.Field::name).toList(),
                fields.stream().map(TypeTable.Field::type).toList());
    }
}
