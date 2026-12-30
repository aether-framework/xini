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

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.control.BudgetLimits;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirPattern;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.hir.ValueVariant;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.Duration;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies coverage, examples and unreachable arms on finished patterns, and the bounds of the search.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MatchCheckerTest {
    private static final ResourceId FILE = ResourceId.parse("mem:/app.xini");
    private static final Span SPAN = Span.of(0, 0, 1);
    private static final CheckType U8 = CheckType.of(XiniType.sized(8, false));
    private static final CheckType I64 = CheckType.of(XiniType.sized(64, true));
    private static final CheckType U64 = CheckType.of(XiniType.sized(64, false));
    private static final CheckType BIGINT = CheckType.of(XiniType.BIGINT);
    private static final CheckType DECIMAL = CheckType.of(XiniType.DECIMAL);
    private static final XiniSymbol.Item SINK = item("Sink", ItemKind.ENUM);
    private static final XiniSymbol.Item VOID = item("Void", ItemKind.ENUM);
    private static final XiniSymbol.Item ONLY = item("Only", ItemKind.ENUM);
    private static final XiniSymbol.Item POINT = item("Point", ItemKind.STRUCT);
    private static final XiniSymbol.Item HOLDER = item("Holder", ItemKind.STRUCT);
    private static final XiniSymbol.Item MAX = item("MAX", ItemKind.CONST);
    @SuppressWarnings("removal")
    private static final TypeTable TYPES = TypeTable.create(
            Map.of(POINT, new TypeTable.StructType(POINT, List.of(new TypeTable.Field("a", CheckType.BOOLEAN),
                            new TypeTable.Field("b", CheckType.BOOLEAN))),
                    HOLDER, new TypeTable.StructType(HOLDER,
                            List.of(new TypeTable.Field("gone", CheckType.declared(VOID))))),
            Map.of(SINK, new TypeTable.EnumType(SINK, List.of(
                            new TypeTable.Variant("Console", TypeTable.Form.UNIT, List.of()),
                            new TypeTable.Variant("File", TypeTable.Form.TUPLE,
                                    List.of(new TypeTable.Field("0", CheckType.STRING),
                                            new TypeTable.Field("1", CheckType.BOOLEAN))),
                            new TypeTable.Variant("Net", TypeTable.Form.STRUCT,
                                    List.of(new TypeTable.Field("host", CheckType.STRING),
                                            new TypeTable.Field("tls", CheckType.BOOLEAN))),
                            new TypeTable.Variant("Bare", TypeTable.Form.STRUCT, List.of()))),
                    VOID, new TypeTable.EnumType(VOID, List.of()),
                    ONLY, new TypeTable.EnumType(ONLY, List.of(new TypeTable.Variant("It", TypeTable.Form.TUPLE,
                            List.of(new TypeTable.Field("0", CheckType.INT)))))),
            Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of());

    @Test
    @DisplayName("a signed 64-bit type is cut at both of its ends")
    void cutsSignedEnds() {
        assertThat(witnesses(I64, number(I64, "0"))).containsExactly("-9223372036854775808 ..= -1",
                "1 ..= 9223372036854775807");
        assertThat(witnesses(I64, range(I64, "-9223372036854775808", "0", true),
                range(I64, "1", "9223372036854775807", true))).isEmpty();
        assertThat(witnesses(I64, range(I64, "-9223372036854775807", "9223372036854775807", false)))
                .containsExactly("-9223372036854775808", "9223372036854775807");
    }

    @Test
    @DisplayName("an unsigned 64-bit type is cut at both of its ends")
    void cutsUnsignedEnds() {
        assertThat(witnesses(U64, range(U64, "1", "18446744073709551614", true)))
                .containsExactly("0", "18446744073709551615");
        assertThat(witnesses(U64, range(U64, "0", "9223372036854775807", true),
                range(U64, "9223372036854775808", "18446744073709551615", true))).isEmpty();
    }

    @Test
    @DisplayName("adjacent ranges leave no gap, and an exclusive end leaves one")
    void joinsAdjacentRanges() {
        assertThat(witnesses(U8, range(U8, "0", "9", true), range(U8, "10", "255", true))).isEmpty();
        assertThat(witnesses(U8, range(U8, "0", "10", false), range(U8, "10", "255", true))).isEmpty();
        assertThat(witnesses(U8, range(U8, "0", "9", false), range(U8, "10", "255", true))).containsExactly("9");
        assertThat(witnesses(U8, range(U8, "0", "255", false))).containsExactly("255");
    }

    @Test
    @DisplayName("an arm inside the union of earlier ranges is unreachable, an overlapping one is not")
    void findsCoveredRanges() {
        assertThat(analyse(U8, range(U8, "0", "9", true), range(U8, "10", "19", true), range(U8, "5", "15", true),
                range(U8, "15", "20", true), number(U8, "20"), any(U8)).unreachable().stream())
                .containsExactly(2, 4);
    }

    @Test
    @DisplayName("an integer type without limits needs a catch-all arm")
    void leavesUnlimitedIntegersOpen() {
        assertThat(witnesses(BIGINT, number(BIGINT, "0"), number(BIGINT, "2"))).containsExactly("_", "1");
        assertThat(witnesses(BIGINT, number(BIGINT, "0"), any(BIGINT))).isEmpty();
    }

    @Test
    @DisplayName("the surrogates are no gap between characters")
    void joinsCharactersAcrossSurrogates() {
        assertThat(witnesses(CheckType.CHAR, characters(0, 0xD7FF, true), characters(0xE000, 0x10FFFF, true)))
                .isEmpty();
        assertThat(witnesses(CheckType.CHAR, characters(0, 0xD7FE, true), characters(0xE001, 0x10FFFF, true)))
                .containsExactly("\"\\u{D7FF}\" ..= \"\\u{E000}\"");
        assertThat(witnesses(CheckType.CHAR, characters(0, 0xE000, false), characters(0xE000, 0x10FFFF, true)))
                .isEmpty();
        assertThat(witnesses(CheckType.CHAR, characters(0, 'a', false), characters('c', 0x10FFFF, true)))
                .containsExactly("\"a\" ..= \"b\"");
        assertThat(witnesses(CheckType.CHAR, characters(0, '"', false), characters('#', 0x10FFFF, true)))
                .containsExactly("\"\\u{22}\"");
    }

    @Test
    @DisplayName("the negative zero equals the positive one, and no value equals NaN")
    void comparesFloatsAsTheLanguageDoes() {
        final MatchChecker.Result result = analyse(CheckType.DOUBLE, real(0.0d), real(-0.0d), real(Double.NaN),
                real(1.5d), real(1.5d), any(CheckType.DOUBLE));

        assertThat(result.unreachable().stream()).containsExactly(1, 2, 4);
        assertThat(result.witnesses()).isEmpty();
        assertThat(witnesses(CheckType.DOUBLE, real(0.0d), real(Double.POSITIVE_INFINITY))).containsExactly("_");
    }

    @Test
    @DisplayName("decimals are equal when their numbers are, whatever their scale")
    void comparesDecimalsByNumber() {
        assertThat(analyse(DECIMAL, decimal("1.0"), decimal("1.00"), decimal("0"), decimal("0.00"),
                decimal("10"), decimal("1E+1"), any(DECIMAL)).unreachable().stream()).containsExactly(1, 3, 5);
    }

    @Test
    @DisplayName("strings, durations and sizes are open, and equal literals repeat each other")
    void leavesOpenTypesOpen() {
        assertThat(witnesses(CheckType.STRING, text("a"), text("b"))).containsExactly("_");
        assertThat(analyse(CheckType.STRING, text("a"), text("b"), text("a"), any(CheckType.STRING))
                .unreachable().stream()).containsExactly(2);
        assertThat(analyse(CheckType.DURATION, literal(CheckType.DURATION, XiniValue.of(Duration.ofSeconds(60))),
                literal(CheckType.DURATION, XiniValue.of(Duration.ofMinutes(1))), any(CheckType.DURATION))
                .unreachable().stream()).containsExactly(1);
        assertThat(analyse(CheckType.SIZE, literal(CheckType.SIZE, XiniValue.ofSize(1024)),
                literal(CheckType.SIZE, XiniValue.ofSize(1024)), any(CheckType.SIZE))
                .unreachable().stream()).containsExactly(1);
    }

    @Test
    @DisplayName("missing variants are written as patterns in the order of their declaration")
    void writesVariants() {
        final CheckType sink = CheckType.declared(SINK);

        assertThat(witnesses(sink, variant(SINK, 0))).containsExactly("Sink::File(_, _)", "Sink::Net { .. }",
                "Sink::Bare {}");
        assertThat(witnesses(sink, variant(SINK, 0), variant(SINK, 1, any(CheckType.STRING), bool(true)),
                variant(SINK, 2, text("a"), bool(false)), variant(SINK, 3)))
                .containsExactly("Sink::File(_, false)", "Sink::Net { .. }");
        assertThat(witnesses(sink, variant(SINK, 0), variant(SINK, 1), variant(SINK, 3),
                variant(SINK, 2, any(CheckType.STRING), bool(false)))).containsExactly("Sink::Net { tls: true, .. }");
    }

    @Test
    @DisplayName("missing parts of tuples, structs, optional values and results are written with their place")
    void writesNestedParts() {
        final CheckType pair = CheckType.tupleOf(List.of(CheckType.BOOLEAN, CheckType.optionalOf(CheckType.BOOLEAN)));
        final CheckType result = CheckType.resultOf(CheckType.BOOLEAN, CheckType.STRING);

        assertThat(witnesses(pair, tuple(pair, bool(true), any(CheckType.BOOLEAN)),
                tuple(pair, any(CheckType.BOOLEAN), some(bool(true))))).containsExactly("(false, None)",
                "(false, Some(false))");
        assertThat(witnesses(CheckType.declared(POINT), point(bool(true), bool(true))))
                .containsExactly("Point { a: false, .. }", "Point { a: true, b: false }");
        assertThat(witnesses(result, new HirPattern.ResultOf(true, bool(true), result, SPAN)))
                .containsExactly("Ok(false)", "Err(_)");
    }

    @Test
    @DisplayName("without any arm the example is a placeholder, and at most three examples are given")
    void limitsExamples() {
        final MatchChecker.Result many = analyse(U8, number(U8, "1"), number(U8, "3"), number(U8, "5"),
                number(U8, "7"));

        assertThat(witnesses(CheckType.INT)).containsExactly("_");
        assertThat(witnesses(CheckType.declared(SINK))).containsExactly("_");
        assertThat(many.witnesses()).containsExactly("0", "2", "4");
        assertThat(many.moreWitnesses()).isTrue();
        assertThat(analyse(U8, number(U8, "1"), number(U8, "3"), range(U8, "5", "255", true)).moreWitnesses())
                .isFalse();
    }

    @Test
    @DisplayName("an example shows four nested levels")
    void limitsDepthOfExamples() {
        CheckType type = CheckType.BOOLEAN;
        HirPattern pattern = bool(true);
        final List<String> texts = new ArrayList<>();
        for (int level = 0; level < 5; level++) {
            type = CheckType.resultOf(type, CheckType.declared(VOID));
            pattern = new HirPattern.ResultOf(true, pattern, type, SPAN);
            texts.addAll(witnesses(type, pattern));
        }

        assertThat(texts).containsExactly("Ok(false)", "Ok(Ok(false))", "Ok(Ok(Ok(false)))", "Ok(Ok(Ok(Ok(_))))",
                "Ok(Ok(Ok(Ok(_))))");
    }

    @Test
    @DisplayName("a type without values needs no arm, and an arm for it is unreachable")
    void needsNoArmForEmptyTypes() {
        final CheckType gone = CheckType.declared(VOID);
        final CheckType result = CheckType.resultOf(CheckType.BOOLEAN, gone);

        assertThat(witnesses(CheckType.NEVER)).isEmpty();
        assertThat(witnesses(gone)).isEmpty();
        assertThat(witnesses(CheckType.declared(HOLDER))).isEmpty();
        assertThat(witnesses(CheckType.tupleOf(List.of(CheckType.INT, CheckType.declared(HOLDER))))).isEmpty();
        assertThat(witnesses(CheckType.optionalOf(gone), none(CheckType.optionalOf(gone)))).isEmpty();
        assertThat(analyse(result, new HirPattern.ResultOf(true, any(CheckType.BOOLEAN), result, SPAN),
                new HirPattern.ResultOf(false, any(gone), result, SPAN)).unreachable().stream()).containsExactly(1);
    }

    @Test
    @DisplayName("a guarded arm can be chosen but covers nothing")
    void ignoresGuardedArmsForCoverage() {
        final BitSet guarded = new BitSet();
        guarded.set(0);
        final MatchChecker.Result open = MatchChecker.analyse(TYPES, budget(), CheckType.BOOLEAN,
                List.of(any(CheckType.BOOLEAN), bool(true)), guarded, MatchChecker.MAX_WORK);

        assertThat(open.witnesses()).containsExactly("false");
        assertThat(open.unreachable().isEmpty()).isTrue();
    }

    @Test
    @DisplayName("a constant covers nothing, makes nothing unreachable and can itself be unreachable")
    void treatsConstantsAsUnknown() {
        final HirPattern constant = new HirPattern.Constant(new HirExpr.Constant(MAX, U8, SPAN), U8, SPAN);
        final HirPattern upTo = new HirPattern.Range(number(U8, "0"), constant, true, U8, SPAN);

        assertThat(witnesses(U8, constant, upTo)).containsExactly("_");
        assertThat(analyse(U8, constant, constant, upTo, number(U8, "1"), any(U8), constant).unreachable().stream())
                .containsExactly(5);
    }

    @Test
    @DisplayName("a pattern accepts everything when its type offers nothing else")
    void recognizesIrrefutablePatterns() {
        final MatchChecker checker = MatchChecker.create(TYPES, new CheckReports(Diagnostics.create()),
                budget());
        final CheckType pair = CheckType.tupleOf(List.of(CheckType.INT, CheckType.BOOLEAN));
        final HirPattern name = new HirPattern.Binding(new LocalId(0, "n"), null, CheckType.INT, SPAN);

        assertThat(checker.isIrrefutable(name)).isTrue();
        assertThat(checker.isIrrefutable(tuple(pair, name, any(CheckType.BOOLEAN)))).isTrue();
        assertThat(checker.isIrrefutable(variant(ONLY, 0, name))).isTrue();
        assertThat(checker.isIrrefutable(or(CheckType.BOOLEAN, bool(true), bool(false)))).isTrue();
        assertThat(checker.isIrrefutable(new HirPattern.Error(SPAN))).isTrue();
        assertThat(checker.isIrrefutable(variant(ONLY, 0, number(CheckType.INT, "1")))).isFalse();
        assertThat(checker.isIrrefutable(tuple(pair, name, bool(true)))).isFalse();
        assertThat(checker.isIrrefutable(variant(SINK, 0))).isFalse();
        assertThat(checker.isIrrefutable(new HirPattern.Never(List.of(), SPAN))).isTrue();
    }

    @Test
    @DisplayName("ten thousand arms stay far below the bound")
    void checksManyArms() {
        final List<HirPattern> texts = new ArrayList<>();
        final List<HirPattern> numbers = new ArrayList<>();
        for (int index = 0; index < 10_000; index++) {
            texts.add(text("k" + index));
            numbers.add(number(I64, Integer.toString(index)));
        }
        texts.add(any(CheckType.STRING));

        final MatchChecker.Result open = MatchChecker.analyse(TYPES, budget(), CheckType.STRING, texts, new BitSet(),
                MatchChecker.MAX_WORK / 4);
        final MatchChecker.Result ordered = MatchChecker.analyse(TYPES, budget(), I64, numbers, new BitSet(),
                MatchChecker.MAX_WORK / 4);

        assertThat(open.complete()).isTrue();
        assertThat(open.witnesses()).isEmpty();
        assertThat(open.unreachable().isEmpty()).isTrue();
        assertThat(ordered.complete()).isTrue();
        assertThat(ordered.witnesses()).containsExactly("-9223372036854775808 ..= -1",
                "10000 ..= 9223372036854775807");
        assertThat(ordered.unreachable().isEmpty()).isTrue();
    }

    @Test
    @DisplayName("a match beyond the bound is an error once, unless an arm accepts everything")
    void reportsTheBoundOnce() {
        final int width = 24;
        final CheckType wide = CheckType.tupleOf(Collections.nCopies(width, CheckType.BOOLEAN));
        final HirPattern either = or(CheckType.BOOLEAN, bool(true), bool(false));
        final HirPattern all = new HirPattern.Tuple(Collections.nCopies(width, either), wide, SPAN);

        assertThat(codes(wide, List.of(all))).containsExactly("XINI2408");
        assertThat(codes(wide, List.of(all, any(wide)))).isEmpty();
    }

    @Test
    @DisplayName("a binding beyond the bound is too complex and not called refutable")
    void reportsTooLargeBindings() {
        final int width = 600;
        final HirPattern only = variant(ONLY, 0, any(CheckType.INT));
        final CheckType wide = CheckType.tupleOf(Collections.nCopies(width, only.type()));
        final Diagnostics diagnostics = Diagnostics.create();
        final MatchChecker checker = MatchChecker.create(TYPES, new CheckReports(diagnostics), budget());

        checker.binding(new HirPattern.Tuple(Collections.nCopies(width, only), wide, SPAN));
        checker.binding(only);

        assertThat(diagnostics.snapshot().all()).extracting(item -> item.code().id()).containsExactly("XINI2408");
    }

    @Test
    @DisplayName("finding the declarations without a value costs time in proportion to their size")
    @SuppressWarnings("removal")
    void findsEmptyDeclarationsInOnePass() {
        final int count = 4_000;
        final List<XiniSymbol.Item> items = new ArrayList<>();
        final Map<XiniSymbol.Item, TypeTable.StructType> structs = new HashMap<>();
        for (int index = 0; index < count; index++) {
            final XiniSymbol.Item item = item("S" + index, ItemKind.STRUCT);
            final List<TypeTable.Field> parts = new ArrayList<>();
            if (index == count - 1) {
                for (int part = index - 1; part >= 0; part--) {
                    parts.add(new TypeTable.Field("f" + part, CheckType.declared(items.get(part))));
                }
            } else {
                parts.add(new TypeTable.Field("f", index == 0 ? CheckType.NEVER
                        : CheckType.declared(items.getLast())));
            }
            items.add(item);
            structs.put(item, new TypeTable.StructType(item, parts));
        }
        final TypeTable table = TypeTable.create(structs, Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(),
                Map.of());
        final long[] cost = new long[1];
        final EmptyTypes types = new EmptyTypes(table, units -> cost[0] += units);

        assertThat(types.isEmpty(CheckType.declared(items.getLast()))).isTrue();
        assertThat(types.isEmpty(CheckType.declared(items.get(count / 2)))).isTrue();
        assertThat(cost[0]).isLessThan(16L * count);
    }

    @Test
    @DisplayName("a tuple with more tested parts than the depth bound is too complex")
    void boundsTheDepth() {
        final int width = 600;
        final CheckType wide = CheckType.tupleOf(Collections.nCopies(width, CheckType.BOOLEAN));
        final HirPattern all = new HirPattern.Tuple(Collections.nCopies(width, bool(true)), wide, SPAN);

        assertThat(codes(wide, List.of(all))).containsExactly("XINI2408");
        assertThat(codes(wide, List.of(all, any(wide)))).isEmpty();
    }

    @Test
    @DisplayName("a match reports its uncovered values and each arm that is never chosen")
    void reportsBothFindings() {
        // equal reports at one place are kept once, so every arm has its own
        final HirPattern second = new HirPattern.Literal(XiniValue.of(true), CheckType.BOOLEAN, Span.of(0, 2, 3));
        final HirPattern third = new HirPattern.Literal(XiniValue.of(true), CheckType.BOOLEAN, Span.of(0, 4, 5));

        assertThat(codes(CheckType.BOOLEAN, List.of(bool(true), second, third)))
                .containsExactly("XINI2401", "XINI2402", "XINI2402");
        assertThat(codes(CheckType.BOOLEAN, List.of(bool(true), new HirPattern.Error(SPAN)))).isEmpty();
        assertThat(codes(CheckType.ERROR, List.of())).isEmpty();
        assertThat(codes(CheckType.NEVER, List.of())).isEmpty();
    }

    @Test
    @DisplayName("a small budget and a cancelled one end the search")
    void obeysTheBudget() {
        final List<HirPattern> arms = new ArrayList<>();
        for (int index = 0; index < 5_000; index++) {
            arms.add(number(I64, Integer.toString(index)));
        }
        final Budget small = Budget.builder().limits(BudgetLimits.defaults().withMaxSteps(10)).build();
        final CancellationSource source = CancellationSource.create();
        source.cancel();
        final Budget cancelled = Budget.builder().cancellation(source.token()).build();
        // enough arms to reach the interval at which a budget looks at its token
        final List<HirPattern> wide = Collections.nCopies(60_000, number(I64, "1"));

        assertThatThrownBy(() -> MatchChecker.analyse(TYPES, small, I64, arms, new BitSet(), MatchChecker.MAX_WORK))
                .isInstanceOf(BudgetExceededException.class);
        assertThatThrownBy(() -> MatchChecker.analyse(TYPES, cancelled, I64, wide, new BitSet(),
                MatchChecker.MAX_WORK)).isInstanceOf(CancelledException.class);
    }

    @Test
    @DisplayName("Value has a variant of later versions outside the library, which only a catch-all covers")
    void valueGainsVariantsOutsideTheLibrary() {
        final List<HirPattern> every = new ArrayList<>();
        for (final ValueVariant variant : ValueVariant.values()) {
            every.add(new HirPattern.DynamicValue(variant, any(variant.payload()), SPAN));
        }
        final List<HirPattern> wrapped = new ArrayList<>(every.stream().map(MatchCheckerTest::some).toList());
        wrapped.add(none(CheckType.optionalOf(CheckType.VALUE)));
        final List<HirPattern> caught = new ArrayList<>(every);
        caught.add(any(CheckType.VALUE));

        final MatchChecker.Result outside = later(CheckType.VALUE, every, false);
        final MatchChecker.Result inside = later(CheckType.VALUE, every, true);
        final MatchChecker.Result optional = later(CheckType.optionalOf(CheckType.VALUE), wrapped, false);
        final MatchChecker.Result covered = later(CheckType.VALUE, caught, false);

        assertThat(outside.witnesses()).isEmpty();
        assertThat(outside.later()).containsExactly("_");
        assertThat(inside.witnesses()).isEmpty();
        assertThat(inside.later()).isEmpty();
        assertThat(optional.witnesses()).isEmpty();
        assertThat(optional.later()).containsExactly("Some(_)");
        assertThat(covered.later()).isEmpty();
        assertThat(covered.unreachable().isEmpty()).isTrue();
        assertThat(later(CheckType.VALUE, caught, true).unreachable().get(every.size())).isTrue();
        assertThat(codes(CheckType.VALUE, every)).containsExactly("XINI2409");
        assertThat(codes(CheckType.VALUE, caught)).isEmpty();
    }

    @Test
    @DisplayName("a pattern that takes every variant of Value apart warns outside the library only")
    void bindingOverEveryValueVariant() {
        final List<HirPattern> every = new ArrayList<>();
        for (final ValueVariant variant : ValueVariant.values()) {
            every.add(new HirPattern.DynamicValue(variant, any(variant.payload()), SPAN));
        }
        final HirPattern pattern = or(CheckType.VALUE, every.toArray(HirPattern[]::new));

        assertThat(bindingCodes(pattern, false, false)).containsExactly("XINI2409");
        assertThat(bindingCodes(pattern, true, false)).isEmpty();
        assertThat(bindingCodes(pattern, false, true)).isEmpty();
        assertThat(bindingCodes(or(CheckType.VALUE, every.subList(1, every.size()).toArray(HirPattern[]::new)),
                true, false)).containsExactly("XINI2403");
    }

    @Test
    @DisplayName("the variants of later versions do not count toward the work bound of a match")
    void laterVariantsCostNoWork() {
        final CheckType type = CheckType.tupleOf(Collections.nCopies(4, CheckType.VALUE));
        final List<HirPattern> rows = staircase(4);
        // with every variant known the search needs 174144 units, behind the later variants 51572 more
        final MatchChecker.Result inside = MatchChecker.analyse(TYPES, budget(), type, rows, new BitSet(), 180_000L,
                true);
        final MatchChecker.Result outside = MatchChecker.analyse(TYPES, budget(), type, rows, new BitSet(), 180_000L,
                false);

        assertThat(inside.complete()).isTrue();
        assertThat(outside.complete()).isTrue();
        assertThat(outside.witnesses()).isEmpty();
        assertThat(outside.later()).isNotEmpty();
        assertThat(MatchChecker.analyse(TYPES, budget(), type, rows, new BitSet(), 170_000L, false).complete())
                .isFalse();
    }

    @Test
    @DisplayName("a spent room for the later variants leaves the match and the next columns decided")
    void laterRoomSpentKeepsTheMatch() {
        final int flags = 10;
        final List<CheckType> columns = new ArrayList<>(List.of(CheckType.BOOLEAN, CheckType.VALUE));
        columns.addAll(Collections.nCopies(flags, CheckType.BOOLEAN));
        final CheckType type = CheckType.tupleOf(columns);
        final List<HirPattern> rows = new ArrayList<>();
        for (final ValueVariant variant : ValueVariant.values()) {
            final HirPattern[] parts = new HirPattern[columns.size()];
            for (int j = 0; j < parts.length; j++) {
                parts[j] = j == 1 ? new HirPattern.DynamicValue(variant, any(variant.payload()), SPAN)
                        : any(columns.get(j));
            }
            rows.add(tuple(type, parts));
        }
        // behind the later variants only these rows are left, and they need far more than the bound
        for (int i = flags - 1; i >= 0; i--) {
            final HirPattern[] parts = new HirPattern[columns.size()];
            for (int j = 0; j < parts.length; j++) {
                parts[j] = j == i + 2 ? bool(true) : any(columns.get(j));
            }
            rows.add(tuple(type, parts));
        }
        final HirPattern[] last = new HirPattern[columns.size()];
        for (int j = 0; j < last.length; j++) {
            last[j] = j < 2 ? any(columns.get(j)) : bool(false);
        }
        rows.add(tuple(type, last));

        final MatchChecker.Result spent = MatchChecker.analyse(TYPES, budget(), type, rows, new BitSet(), 2_000L,
                false);
        final MatchChecker.Result roomy = MatchChecker.analyse(TYPES, budget(), type, rows, new BitSet(),
                MatchChecker.MAX_WORK, false);

        assertThat(spent.complete()).isTrue();
        assertThat(spent.witnesses()).isEmpty();
        assertThat(roomy.complete()).isTrue();
        assertThat(roomy.witnesses()).isEmpty();
        assertThat(roomy.later()).isEmpty();
    }

    @NotNull
    private static List<HirPattern> staircase(final int k) {
        final CheckType type = CheckType.tupleOf(Collections.nCopies(k, CheckType.VALUE));
        final List<HirPattern> rows = new ArrayList<>();
        for (int i = k - 1; i >= 0; i--) {
            for (final ValueVariant variant : ValueVariant.values()) {
                if (variant == ValueVariant.OTHER) {
                    continue;
                }
                final HirPattern[] parts = new HirPattern[k];
                for (int j = 0; j < k; j++) {
                    parts[j] = j == i ? new HirPattern.DynamicValue(variant, any(variant.payload()), SPAN)
                            : any(CheckType.VALUE);
                }
                rows.add(tuple(type, parts));
            }
        }
        final HirPattern[] last = new HirPattern[k];
        for (int j = 0; j < k; j++) {
            last[j] = new HirPattern.DynamicValue(ValueVariant.OTHER, any(ValueVariant.OTHER.payload()), SPAN);
        }
        rows.add(tuple(type, last));
        return rows;
    }

    @NotNull
    private static XiniSymbol.Item item(@NotNull final String name, @NotNull final ItemKind kind) {
        return new XiniSymbol.Item(Name.of(name), kind, FILE);
    }

    @NotNull
    private static Budget budget() {
        return Budget.builder().build();
    }

    @NotNull
    private static List<String> codes(@NotNull final CheckType type, @NotNull final List<HirPattern> patterns) {
        final Diagnostics sink = Diagnostics.create();
        final List<HirExpr.Match.Arm> arms = patterns.stream()
                .map(pattern -> new HirExpr.Match.Arm(pattern, null, new HirExpr.Constant(MAX, CheckType.INT, SPAN),
                        SPAN))
                .toList();
        MatchChecker.create(TYPES, new CheckReports(sink), budget())
                .match(new HirExpr.Match(new HirExpr.Constant(MAX, type, SPAN), arms, CheckType.INT, SPAN));
        return sink.snapshot().all().stream().map(item -> item.code() == null ? "none" : item.code().id()).toList();
    }

    @NotNull
    private static List<String> bindingCodes(@NotNull final HirPattern pattern, final boolean library,
                                             final boolean silenced) {
        final Diagnostics sink = Diagnostics.create();
        MatchChecker.create(TYPES, new CheckReports(sink), budget(), (_, _) -> null, library, _ -> silenced)
                .binding(pattern);
        return sink.snapshot().all().stream().map(item -> item.code() == null ? "none" : item.code().id()).toList();
    }

    @NotNull
    private static MatchChecker.Result analyse(@NotNull final CheckType type, @NotNull final HirPattern... arms) {
        final MatchChecker.Result result = MatchChecker.analyse(TYPES, budget(), type, List.of(arms), new BitSet(),
                MatchChecker.MAX_WORK);
        assertThat(result.complete()).isTrue();
        return result;
    }

    @NotNull
    private static MatchChecker.Result later(@NotNull final CheckType type, @NotNull final List<HirPattern> arms,
                                             final boolean library) {
        final MatchChecker.Result result = MatchChecker.analyse(TYPES, budget(), type, arms, new BitSet(),
                MatchChecker.MAX_WORK, library);
        assertThat(result.complete()).isTrue();
        return result;
    }

    @NotNull
    private static List<String> witnesses(@NotNull final CheckType type, @NotNull final HirPattern... arms) {
        return analyse(type, arms).witnesses();
    }

    @NotNull
    private static HirPattern any(@NotNull final CheckType type) {
        return new HirPattern.Wildcard(type, SPAN);
    }

    @NotNull
    private static HirPattern literal(@NotNull final CheckType type, @NotNull final XiniValue value) {
        return new HirPattern.Literal(value, type, SPAN);
    }

    @NotNull
    private static HirPattern bool(final boolean value) {
        return literal(CheckType.BOOLEAN, XiniValue.of(value));
    }

    @NotNull
    private static HirPattern text(@NotNull final String value) {
        return literal(CheckType.STRING, XiniValue.of(value));
    }

    @NotNull
    private static HirPattern real(final double value) {
        return literal(CheckType.DOUBLE, XiniValue.of(value));
    }

    @NotNull
    private static HirPattern decimal(@NotNull final String value) {
        return literal(DECIMAL, XiniValue.of(new BigDecimal(value)));
    }

    @NotNull
    private static HirPattern number(@NotNull final CheckType type, @NotNull final String value) {
        return literal(type, new XiniValue.Int(new BigInteger(value), type.atom(), false, null));
    }

    @NotNull
    private static HirPattern range(@NotNull final CheckType type, @NotNull final String start,
                                    @NotNull final String end, final boolean inclusive) {
        return new HirPattern.Range(number(type, start), number(type, end), inclusive, type, SPAN);
    }

    @NotNull
    private static HirPattern characters(final int start, final int end, final boolean inclusive) {
        return new HirPattern.Range(literal(CheckType.CHAR, XiniValue.ofChar(start)),
                literal(CheckType.CHAR, XiniValue.ofChar(end)), inclusive, CheckType.CHAR, SPAN);
    }

    @NotNull
    private static HirPattern or(@NotNull final CheckType type, @NotNull final HirPattern... alternatives) {
        return new HirPattern.Or(List.of(alternatives), type, SPAN);
    }

    @NotNull
    private static HirPattern tuple(@NotNull final CheckType type, @NotNull final HirPattern... elements) {
        return new HirPattern.Tuple(List.of(elements), type, SPAN);
    }

    @NotNull
    private static HirPattern some(@NotNull final HirPattern value) {
        return optional(value, CheckType.optionalOf(value.type()));
    }

    @NotNull
    private static HirPattern none(@NotNull final CheckType type) {
        return optional(null, type);
    }

    @NotNull
    private static HirPattern optional(@Nullable final HirPattern value, @NotNull final CheckType type) {
        return new HirPattern.OptionalOf(value, type, SPAN);
    }

    @NotNull
    private static HirPattern point(@NotNull final HirPattern... fields) {
        return new HirPattern.Struct(POINT, fields(fields), CheckType.declared(POINT), SPAN);
    }

    @NotNull
    private static HirPattern variant(@NotNull final XiniSymbol.Item declaration, final int index,
                                      @NotNull final HirPattern... fields) {
        return new HirPattern.Variant(declaration, index, fields(fields), CheckType.declared(declaration), SPAN);
    }

    @NotNull
    private static List<HirPattern.FieldPattern> fields(@NotNull final HirPattern... patterns) {
        final List<HirPattern.FieldPattern> result = new ArrayList<>();
        for (final HirPattern pattern : patterns) {
            result.add(new HirPattern.FieldPattern(result.size(), pattern));
        }
        return result;
    }
}
