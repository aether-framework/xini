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

import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirPattern;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeTable;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.IntBinaryOperator;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Compares the coverage search with a brute-force oracle.
 *
 * <p>The oracle lists every value of a small type and tries the arms on each, one value at a time. Integers and
 * characters are represented by the literals the generator uses and their successors, so that every piece between two
 * bounds holds at least one listed value. An arm with an unknown part is tried twice: as if the part matched, to find
 * out whether the arm can be chosen, and as if it did not, to find out what is covered for certain. Examples are read
 * back from their text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MatchCheckerFuzzTest {
    private static final ResourceId FILE = ResourceId.parse("mem:/app.xini");
    private static final Span SPAN = Span.of(0, 0, 1);
    private static final CheckType U8 = CheckType.of(XiniType.sized(8, false));
    private static final List<Integer> BYTES = List.of(0, 1, 2, 5, 9, 10, 254, 255);
    private static final List<Integer> ALL_BYTES = List.of(0, 1, 2, 3, 5, 6, 9, 10, 11, 254, 255);
    private static final List<Integer> CHARACTERS = List.of(0, 0x22, 0x61, 0x62, 0xD7FF, 0xE000, 0x1F600, 0x10FFFF);
    private static final List<Integer> ALL_CHARACTERS = List.of(0, 1, 0x22, 0x23, 0x61, 0x62, 0x63, 0xD7FF, 0xE000,
            0xE001, 0x1F600, 0x1F601, 0x10FFFF);

    private static final Plain NEVER = new Plain(CheckType.NEVER);
    private static final Plain BOOL = new Plain(CheckType.BOOLEAN);
    private static final Plain BYTE = new Plain(U8);
    private static final Plain CHARACTER = new Plain(CheckType.CHAR);
    private static final Composite INNER = declared("Inner", ItemKind.ENUM, new Case("A", List.of(), List.of()),
            new Case("B", List.of(), List.of(BOOL)), new Case("C", List.of("flag", "other"), List.of(BOOL, BOOL)));
    private static final Composite OUTER = declared("Outer", ItemKind.ENUM, new Case("P", List.of(), List.of()),
            new Case("Q", List.of(), List.of(INNER, BOOL)), new Case("R", List.of("inner"), List.of(INNER)));
    private static final Composite PAIR = declared("Pair", ItemKind.STRUCT,
            new Case("", List.of("a", "b"), List.of(BOOL, INNER)));
    private static final Composite VOID = declared("Void", ItemKind.ENUM);
    private static final List<Shape> SHAPES = List.of(BOOL, BYTE, CHARACTER, INNER, OUTER, PAIR, VOID,
            optional(BOOL), optional(INNER), optional(VOID), optional(optional(BOOL)), result(BOOL, INNER),
            result(BOOL, VOID), result(tuple(BOOL, BOOL), optional(BYTE)), tuple(BOOL, INNER), tuple(BYTE, BOOL),
            tuple(BYTE, BYTE), tuple(CHARACTER, CHARACTER), tuple(BOOL, BOOL, BOOL, BOOL), tuple(PAIR, optional(BOOL)),
            tuple(OUTER, BOOL), tuple(BOOL, VOID), optional(tuple(CHARACTER, BOOL)), optional(NEVER),
            result(BOOL, NEVER), result(NEVER, INNER), result(tuple(BOOL, BOOL), NEVER), tuple(NEVER, BOOL),
            tuple(optional(NEVER), BOOL), result(tuple(BOOL, NEVER), BOOL));
    private static final TypeTable TYPES = types();
    private static final String DECLARATIONS = "const FLAG: bool = true; const BYTE: u8 = 5; "
            + "const LETTER: char = \"a\"; enum Inner { A, B(bool), C { flag: bool, other: bool } } "
            + "enum Outer { P, Q(Inner, bool), R { inner: Inner } } struct Pair { a: bool, b: Inner } enum Void { } "
            + "type Maybe = bool?;";

    /**
     * A type with everything the oracle needs to list its values.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private sealed interface Shape {

        /**
         * Returns the type.
         *
         * @return the type of the checker
         */
        @NotNull
        CheckType type();
    }

    /**
     * A type whose values have no parts: they are listed as truth values and numbers.
     *
     * @param type the type
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Plain(@NotNull CheckType type) implements Shape {
    }

    /**
     * A type whose values consist of parts.
     *
     * @param type the type
     * @param cases the ways to build a value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Composite(@NotNull CheckType type, @NotNull List<Case> cases) implements Shape {
    }

    /**
     * One way to build a value.
     *
     * @param name the name in front of the parts
     * @param names the names of the parts, empty when they have none
     * @param parts the types of the parts
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Case(@NotNull String name, @NotNull List<String> names, @NotNull List<Shape> parts) {
    }

    /**
     * A value with parts.
     *
     * @param index the position of the case
     * @param parts the values of the parts
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Node(int index, @NotNull List<Object> parts) {
    }

    /**
     * Builds patterns from a sequence of decisions.
     *
     * @param choices chooses a number between two others, both included
     * @param source whether the patterns are printed, so that constants with parts and empty ranges are avoided
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Generator(@NotNull IntBinaryOperator choices, boolean source) {

        private int upTo(final int high) {
            return this.choices.applyAsInt(0, high);
        }

        @NotNull
        private HirPattern pattern(@NotNull final Shape shape, final int depth) {
            final CheckType type = shape.type();
            return switch (this.upTo(depth > 0 ? 13 : 9)) {
                case 0, 1 -> new HirPattern.Wildcard(type, SPAN);
                case 2 -> new HirPattern.Binding(new LocalId(0, "n"),
                        this.upTo(1) == 0 ? null : this.pattern(shape, depth - 1), type, SPAN);
                case 3 -> this.upTo(2) > 0 ? this.test(shape, depth) : this.constant(shape);
                case 10, 11, 12 -> {
                    final List<HirPattern> alternatives = new ArrayList<>();
                    final int count = 2 + this.upTo(2);
                    for (int index = 0; index < count; index++) {
                        alternatives.add(this.pattern(shape, depth - 1));
                    }
                    yield new HirPattern.Or(alternatives, type, SPAN);
                }
                default -> this.test(shape, depth);
            };
        }

        @NotNull
        private HirPattern constant(@NotNull final Shape shape) {
            if (shape.equals(NEVER)) {
                return new HirPattern.Never(List.of(), SPAN);
            }
            return this.source && shape instanceof Composite ? new HirPattern.Wildcard(shape.type(), SPAN)
                    : MatchCheckerFuzzTest.constant(shape.type());
        }

        @NotNull
        private HirPattern test(@NotNull final Shape shape, final int depth) {
            if (shape instanceof final Composite composite) {
                if (composite.cases().isEmpty()) {
                    return new HirPattern.Wildcard(shape.type(), SPAN);
                }
                return this.composite(composite, this.upTo(composite.cases().size() - 1), depth);
            }
            if (shape.equals(NEVER)) {
                return new HirPattern.Never(List.of(), SPAN);
            }
            if (shape.equals(BOOL)) {
                return new HirPattern.Literal(XiniValue.of(this.upTo(1) == 1), CheckType.BOOLEAN, SPAN);
            }
            if (this.upTo(1) == 0) {
                return this.literal(shape);
            }
            final HirPattern start = this.upTo(9) == 0 ? this.constant(shape) : this.literal(shape);
            final HirPattern end = this.upTo(9) == 0 ? this.constant(shape) : this.literal(shape);
            final boolean inclusive = this.upTo(1) == 0;
            if (this.source && start instanceof final HirPattern.Literal low
                    && end instanceof final HirPattern.Literal high) {
                final int order = Integer.compare((Integer) plain(low), (Integer) plain(high));
                return new HirPattern.Range(order > 0 ? end : start, order > 0 ? start : end,
                        inclusive || order == 0, shape.type(), SPAN);
            }
            return new HirPattern.Range(start, end, inclusive, shape.type(), SPAN);
        }

        @NotNull
        private HirPattern literal(@NotNull final Shape shape) {
            final int choice = this.upTo(7);
            return new HirPattern.Literal(shape.equals(BYTE)
                    ? new XiniValue.Int(BigInteger.valueOf(BYTES.get(choice)), U8.atom(), false, null)
                    : XiniValue.ofChar(CHARACTERS.get(choice)), shape.type(), SPAN);
        }

        @NotNull
        private HirPattern composite(@NotNull final Composite shape, final int index, final int depth) {
            final CheckType type = shape.type();
            final List<HirPattern> parts = new ArrayList<>();
            for (final Shape part : shape.cases().get(index).parts()) {
                parts.add(this.pattern(part, depth - 1));
            }
            return switch (type.form()) {
                case OPTIONAL -> new HirPattern.OptionalOf(index == 0 ? null : parts.getFirst(), type, SPAN);
                case RESULT -> new HirPattern.ResultOf(index == 0, parts.getFirst(), type, SPAN);
                case TUPLE -> new HirPattern.Tuple(parts, type, SPAN);
                default -> {
                    final List<HirPattern.FieldPattern> fields = new ArrayList<>();
                    for (int part = parts.size() - 1; part >= 0; part--) {
                        if (this.upTo(4) > 0) {
                            fields.add(new HirPattern.FieldPattern(part, parts.get(part)));
                        }
                    }
                    final XiniSymbol.Item declaration = type.declaration();
                    yield declaration.kind() == ItemKind.STRUCT
                            ? new HirPattern.Struct(declaration, fields, type, SPAN)
                            : new HirPattern.Variant(declaration, index, fields, type, SPAN);
                }
            };
        }
    }

    /**
     * What the oracle finds by trying every value.
     *
     * @param uncovered the values that no arm accepts for certain
     * @param unreachable the arms that are never chosen
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Verdict(@NotNull List<Object> uncovered, @NotNull BitSet unreachable) {
    }

    /**
     * Writes types and patterns as source text.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Printer {
        /**
         * Patterns for a value that cannot exist; none of them is a mistake.
         */
        private static final List<String> TESTS = List.of("true", "1", "\"a\"", "None", "Some(_)", "Ok(1)",
                "Err((_, true))", "(_, 2)", "0 ..= 9", "None ..= None", "BYTE", "Inner::A", "Inner::C { flag, .. }",
                "Pair { .. }", "Some(Inner::B(true))", "(first, second)");
        private int names;
        private int tests;

        @NotNull
        private static String type(@NotNull final Shape shape) {
            if (shape.type().declaration() != null) {
                return shape.type().declaration().name().text();
            }
            if (shape instanceof final Composite composite) {
                final List<String> parts = composite.cases().stream().flatMap(item -> item.parts().stream())
                        .map(Printer::type).toList();
                return switch (shape.type().form()) {
                    // a type may have one `?` only, so the optional value inside another one has a name
                    case OPTIONAL -> (parts.getFirst().endsWith("?") ? "Maybe" : parts.getFirst()) + "?";
                    case RESULT -> "Result<" + String.join(", ", parts) + ">";
                    default -> "(" + String.join(", ", parts) + ")";
                };
            }
            return shape.equals(BOOL) ? "bool" : shape.equals(BYTE) ? "u8" : shape.equals(NEVER) ? "never" : "char";
        }

        /**
         * Writes a pattern.
         *
         * @param pattern the pattern
         * @param named whether names may be bound, which alternatives may not do on their own
         * @return the text
         */
        @NotNull
        private String pattern(@NotNull final HirPattern pattern, final boolean named) {
            return switch (pattern) {
                case final HirPattern.Wildcard _ -> "_";
                case final HirPattern.Binding binding -> {
                    final String name = "n" + this.names++;
                    HirPattern inner = binding.pattern();
                    while (inner instanceof final HirPattern.Binding nested) {
                        inner = nested.pattern();
                    }
                    if (inner == null) {
                        yield named ? name : "_";
                    }
                    final String text = this.pattern(inner, named);
                    yield named && !(inner instanceof HirPattern.Or) ? name + " @ " + text : text;
                }
                case final HirPattern.Literal literal -> switch (literal.value()) {
                    case final XiniValue.Bool bool -> Boolean.toString(bool.value());
                    case final XiniValue.Int number -> number.value().toString();
                    default -> "\"\\u{" + Integer.toHexString((Integer) plain(literal)) + "}\"";
                };
                case final HirPattern.Constant constant -> constant.type().equals(CheckType.BOOLEAN) ? "FLAG"
                        : constant.type().equals(U8) ? "BYTE" : "LETTER";
                case final HirPattern.Range range -> this.pattern(range.start(), false)
                        + (range.inclusive() ? " ..= " : " .. ") + this.pattern(range.end(), false);
                case final HirPattern.Tuple tuple -> "(" + String.join(", ", tuple.elements().stream()
                        .map(part -> this.pattern(part, named)).toList()) + ")";
                case final HirPattern.OptionalOf optional -> optional.value() == null ? "None"
                        : "Some(" + this.pattern(optional.value(), named) + ")";
                case final HirPattern.ResultOf result -> (result.ok() ? "Ok(" : "Err(")
                        + this.pattern(result.value(), named) + ")";
                case final HirPattern.Struct struct -> "Pair" + this.fields(struct.fields(),
                        PAIR.cases().getFirst(), named);
                case final HirPattern.Variant variant -> {
                    final Composite shape = variant.declaration().equals(INNER.type().declaration()) ? INNER : OUTER;
                    final Case item = shape.cases().get(variant.variant());
                    yield type(shape) + "::" + item.name() + this.fields(variant.fields(), item, named);
                }
                case final HirPattern.Or either -> String.join(" | ", either.alternatives().stream()
                        .map(part -> this.pattern(part, false)).toList());
                case final HirPattern.Never _ -> {
                    final String text = TESTS.get(this.tests++ % TESTS.size());
                    yield named || !text.contains("first") && !text.contains("flag") ? this.unique(text) : "true";
                }
                case final HirPattern.DynamicValue _, final HirPattern.Error _ ->
                        throw new AssertionError("not generated");
            };
        }

        @NotNull
        private String unique(@NotNull final String text) {
            final int number = this.names++;
            return text.replace("first", "p" + number).replace("second", "q" + number)
                    .replace("{ flag,", "{ flag: r" + number + ",");
        }

        @NotNull
        private String fields(@NotNull final List<HirPattern.FieldPattern> given, @NotNull final Case item,
                              final boolean named) {
            if (item.parts().isEmpty()) {
                return "";
            }
            if (!item.names().isEmpty()) {
                return " { " + String.join("", given.stream().map(field -> item.names().get(field.index()) + ": "
                        + this.pattern(field.pattern(), named) + ", ").toList()) + ".. }";
            }
            final List<String> parts = new ArrayList<>(Collections.nCopies(item.parts().size(), "_"));
            given.forEach(field -> parts.set(field.index(), this.pattern(field.pattern(), named)));
            return "(" + String.join(", ", parts) + ")";
        }
    }

    /**
     * Reads the text of an example back.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Reader {
        private final String text;
        private int at;

        private Reader(@NotNull final String text) {
            this.text = text;
        }

        private boolean skip(@NotNull final String expected) {
            if (this.text.startsWith(expected, this.at)) {
                this.at += expected.length();
                return true;
            }
            return false;
        }

        private void need(@NotNull final String expected) {
            assertThat(this.skip(expected)).as("%s needs %s at %s", this.text, expected, this.at).isTrue();
        }

        @NotNull
        private Predicate<Object> read(@NotNull final Shape shape) {
            if (this.skip("_")) {
                return _ -> true;
            }
            if (shape instanceof final Composite composite) {
                return this.composite(composite);
            }
            if (shape.equals(BOOL)) {
                final boolean value = this.skip("true");
                if (!value) {
                    this.need("false");
                }
                return Boolean.valueOf(value)::equals;
            }
            final int low = shape.equals(BYTE) ? this.number(10) : this.character();
            final int high = !this.skip(" ..= ") ? low : shape.equals(BYTE) ? this.number(10) : this.character();
            return value -> low <= (Integer) value && (Integer) value <= high;
        }

        private int number(final int radix) {
            final int start = this.at;
            while (this.at < this.text.length() && Character.digit(this.text.charAt(this.at), radix) >= 0) {
                this.at++;
            }
            return Integer.parseInt(this.text.substring(start, this.at), radix);
        }

        private int character() {
            this.need("\"");
            final int value;
            if (this.skip("\\u{")) {
                value = this.number(16);
                this.need("}");
            } else {
                value = this.text.codePointAt(this.at++);
            }
            this.need("\"");
            return value;
        }

        @NotNull
        private Predicate<Object> composite(@NotNull final Composite shape) {
            final boolean isEnum = shape.type().declaration() != null
                    && shape.type().declaration().kind() == ItemKind.ENUM;
            if (shape.type().declaration() != null) {
                this.need(shape.type().declaration().name().text());
            }
            int index = 0;
            while (isEnum ? !this.skip("::" + shape.cases().get(index).name())
                    : !this.skip(shape.cases().get(index).name())) {
                index++;
            }
            final Case found = shape.cases().get(index);
            final List<Predicate<Object>> parts = new ArrayList<>();
            if (!found.names().isEmpty()) {
                this.need(" { ");
                for (int part = 0; part < found.parts().size(); part++) {
                    final boolean given = this.skip(found.names().get(part) + ": ");
                    parts.add(given ? this.read(found.parts().get(part)) : _ -> true);
                    if (given) {
                        this.skip(", ");
                    }
                }
                this.skip("..");
                this.need(" }");
            } else if (!found.parts().isEmpty()) {
                this.need("(");
                for (final Shape part : found.parts()) {
                    if (!parts.isEmpty()) {
                        this.need(", ");
                    }
                    parts.add(this.read(part));
                }
                this.need(")");
            }
            final int expected = index;
            return value -> {
                final Node node = (Node) value;
                boolean matches = node.index() == expected;
                for (int part = 0; matches && part < parts.size(); part++) {
                    matches = parts.get(part).test(node.parts().get(part));
                }
                return matches;
            };
        }
    }

    @FuzzTest(maxDuration = "10s")
    void agreesWithTheOracle(@NotNull final FuzzedDataProvider data) {
        compare(data::consumeInt);
    }

    @Test
    @DisplayName("matches built from fixed seeds agree with trying every value")
    void agreesForSeeds() {
        int exhaustive = 0;
        int unreachable = 0;
        for (int seed = 0; seed < 20_000; seed++) {
            final Random random = new Random(seed);
            final MatchChecker.Result result = compare((low, high) -> random.nextInt(low, high + 1));
            exhaustive += result.witnesses().isEmpty() ? 1 : 0;
            unreachable += result.unreachable().isEmpty() ? 0 : 1;
        }

        // the sequence of decisions is fixed, so the bounds only show that both answers are common
        assertThat(exhaustive).isBetween(4_000, 16_000);
        assertThat(unreachable).isBetween(4_000, 16_000);
    }

    @Test
    @DisplayName("matches written as source are accepted exactly when trying every value finds none left over")
    void agreesFromSource() {
        int exhaustive = 0;
        int never = 0;
        final int count = 2_000;
        for (int seed = 0; seed < count; seed++) {
            final Random random = new Random(seed);
            final Generator generator = new Generator((low, high) -> random.nextInt(low, high + 1), true);
            final Shape shape = SHAPES.get(seed % SHAPES.size());
            final List<HirPattern> patterns = new ArrayList<>();
            final BitSet guarded = new BitSet();
            final int arms = generator.upTo(7);
            final Printer printer = new Printer();
            final StringBuilder text = new StringBuilder("match s {");
            for (int arm = 0; arm < arms; arm++) {
                patterns.add(generator.pattern(shape, 3));
                guarded.set(arm, generator.upTo(5) == 0);
                text.append(arm == 0 ? " " : ", ").append(printer.pattern(patterns.get(arm), true))
                        .append(guarded.get(arm) ? " if c" : "").append(" => ").append(arm);
            }
            final Verdict verdict = verdict(shape, patterns, guarded);

            final CheckSupport.Prepared prepared = CheckSupport.prepare(CheckSupport.wrap(DECLARATIONS,
                    "c: bool, s: " + Printer.type(shape), "int", text + " }"), CheckSupport.NAME,
                    Budget.builder().build());
            final CheckSupport.Outcome outcome = CheckSupport.check(prepared);

            final String description = Printer.type(shape) + ": " + text + " }";
            assertThat(prepared.syntaxErrors()).as(description).isEmpty();
            assertThat(outcome.errors()).as(description)
                    .isEqualTo(verdict.uncovered().isEmpty() ? List.of() : List.of("XINI2401"));
            assertThat(outcome.codes().stream().filter("XINI2402"::equals)).as(description)
                    .hasSize(verdict.unreachable().cardinality());
            assertThat(CheckSupport.errorNodes(outcome.function().body())).as(description).isEmpty();
            exhaustive += verdict.uncovered().isEmpty() ? 1 : 0;
            never += printer.tests > 0 ? 1 : 0;
        }

        assertThat(exhaustive).isBetween(count / 5, count * 4 / 5);
        assertThat(never).isGreaterThan(count / 10);
    }

    @NotNull
    private static MatchChecker.Result compare(@NotNull final IntBinaryOperator choices) {
        final Generator generator = new Generator(choices, false);
        final Shape shape = SHAPES.get(generator.upTo(SHAPES.size() - 1));
        final List<HirPattern> patterns = new ArrayList<>();
        final BitSet guarded = new BitSet();
        final int count = generator.upTo(7);
        for (int arm = 0; arm < count; arm++) {
            patterns.add(generator.pattern(shape, 3));
            guarded.set(arm, generator.upTo(5) == 0);
        }

        final MatchChecker.Result result = MatchChecker.analyse(TYPES, Budget.builder().build(), shape.type(),
                patterns, guarded, MatchChecker.MAX_WORK);

        final Verdict verdict = verdict(shape, patterns, guarded);
        final List<Object> uncovered = verdict.uncovered();
        final String description = shape + " " + patterns + " guarded " + guarded;
        assertThat(result.complete()).as(description).isTrue();
        assertThat(result.unreachable()).as(description).isEqualTo(verdict.unreachable());
        assertThat(result.witnesses().isEmpty()).as(description).isEqualTo(uncovered.isEmpty());
        assertThat(result.witnesses()).as(description).doesNotHaveDuplicates().hasSizeLessThanOrEqualTo(3);
        for (final String witness : result.witnesses()) {
            if (!witness.endsWith("...")) {
                final Reader reader = new Reader(witness);
                final List<Object> described = values(shape).stream().filter(reader.read(shape)).toList();
                assertThat(reader.at).as(witness).isEqualTo(witness.length());
                assertThat(described).as(witness + " for " + description).isNotEmpty();
                assertThat(uncovered).as(witness + " for " + description).containsAll(described);
            }
        }
        return result;
    }

    @NotNull
    private static Verdict verdict(@NotNull final Shape shape, @NotNull final List<HirPattern> patterns,
                                   @NotNull final BitSet guarded) {
        final List<Object> uncovered = new ArrayList<>();
        final BitSet unreachable = new BitSet();
        unreachable.set(0, patterns.size());
        for (final Object value : values(shape)) {
            boolean covered = false;
            for (int arm = 0; arm < patterns.size() && !covered; arm++) {
                if (matches(patterns.get(arm), value, true)) {
                    unreachable.clear(arm);
                }
                covered = !guarded.get(arm) && matches(patterns.get(arm), value, false);
            }
            if (!covered) {
                uncovered.add(value);
            }
        }
        return new Verdict(uncovered, unreachable);
    }

    private static boolean matches(@NotNull final HirPattern pattern, @NotNull final Object value,
                                   final boolean unknown) {
        return switch (pattern) {
            case final HirPattern.Wildcard _ -> true;
            case final HirPattern.Binding binding ->
                    binding.pattern() == null || matches(binding.pattern(), value, unknown);
            case final HirPattern.Literal literal -> plain(literal).equals(value);
            case final HirPattern.Constant _ -> unknown;
            case final HirPattern.Range range -> {
                if (range.start() instanceof HirPattern.Constant || range.end() instanceof HirPattern.Constant) {
                    yield unknown;
                }
                final int number = (Integer) value;
                final int end = (Integer) plain((HirPattern.Literal) range.end());
                yield (Integer) plain((HirPattern.Literal) range.start()) <= number
                        && (range.inclusive() ? number <= end : number < end);
            }
            case final HirPattern.Tuple tuple -> {
                boolean all = true;
                for (int index = 0; index < tuple.elements().size(); index++) {
                    all &= matches(tuple.elements().get(index), ((Node) value).parts().get(index), unknown);
                }
                yield all;
            }
            case final HirPattern.OptionalOf optional -> optional.value() == null ? ((Node) value).index() == 0
                    : ((Node) value).index() == 1
                    && matches(optional.value(), ((Node) value).parts().getFirst(), unknown);
            case final HirPattern.ResultOf result -> (((Node) value).index() == 0) == result.ok()
                    && matches(result.value(), ((Node) value).parts().getFirst(), unknown);
            case final HirPattern.Struct struct -> fields(struct.fields(), (Node) value, unknown);
            case final HirPattern.Variant variant -> ((Node) value).index() == variant.variant()
                    && fields(variant.fields(), (Node) value, unknown);
            case final HirPattern.Or either ->
                    either.alternatives().stream().anyMatch(part -> matches(part, value, unknown));
            case final HirPattern.Never _ -> false;
            case final HirPattern.DynamicValue _, final HirPattern.Error _ ->
                    throw new AssertionError("not generated");
        };
    }

    private static boolean fields(@NotNull final List<HirPattern.FieldPattern> fields, @NotNull final Node value,
                                  final boolean unknown) {
        return fields.stream()
                .allMatch(field -> matches(field.pattern(), value.parts().get(field.index()), unknown));
    }

    @NotNull
    private static Object plain(@NotNull final HirPattern.Literal literal) {
        return switch (literal.value()) {
            case final XiniValue.Bool bool -> bool.value();
            case final XiniValue.Int number -> number.value().intValueExact();
            case final XiniValue.Text text -> text.value().codePointAt(0);
            default -> throw new AssertionError("not generated");
        };
    }

    @NotNull
    private static List<Object> values(@NotNull final Shape shape) {
        if (shape instanceof final Composite composite) {
            final List<Object> result = new ArrayList<>();
            for (int index = 0; index < composite.cases().size(); index++) {
                List<List<Object>> rows = List.of(List.of());
                for (final Shape part : composite.cases().get(index).parts()) {
                    final List<List<Object>> longer = new ArrayList<>();
                    for (final List<Object> row : rows) {
                        for (final Object value : values(part)) {
                            final List<Object> next = new ArrayList<>(row);
                            next.add(value);
                            longer.add(next);
                        }
                    }
                    rows = longer;
                }
                for (final List<Object> row : rows) {
                    result.add(new Node(index, row));
                }
            }
            return result;
        }
        if (shape.equals(NEVER)) {
            return List.of();
        }
        return shape.equals(BOOL) ? List.of(true, false)
                : List.copyOf(shape.equals(BYTE) ? ALL_BYTES : ALL_CHARACTERS);
    }

    @NotNull
    private static HirPattern constant(@NotNull final CheckType type) {
        return new HirPattern.Constant(new HirExpr.Constant(
                new XiniSymbol.Item(Name.of("LIMIT"), ItemKind.CONST, FILE), type, SPAN), type, SPAN);
    }

    @NotNull
    private static Composite declared(@NotNull final String name, @NotNull final ItemKind kind,
                                      @NotNull final Case... cases) {
        return new Composite(CheckType.declared(new XiniSymbol.Item(Name.of(name), kind, FILE)), List.of(cases));
    }

    @NotNull
    private static Composite optional(@NotNull final Shape inner) {
        return new Composite(CheckType.optionalOf(inner.type()),
                List.of(new Case("None", List.of(), List.of()), new Case("Some", List.of(), List.of(inner))));
    }

    @NotNull
    private static Composite result(@NotNull final Shape value, @NotNull final Shape error) {
        return new Composite(CheckType.resultOf(value.type(), error.type()),
                List.of(new Case("Ok", List.of(), List.of(value)), new Case("Err", List.of(), List.of(error))));
    }

    @NotNull
    private static Composite tuple(@NotNull final Shape... parts) {
        return new Composite(CheckType.tupleOf(List.of(parts).stream().map(Shape::type).toList()),
                List.of(new Case("", List.of(), List.of(parts))));
    }

    @NotNull
    @SuppressWarnings("removal")
    private static TypeTable types() {
        return TypeTable.create(
                Map.of(PAIR.type().declaration(), new TypeTable.StructType(PAIR.type().declaration(),
                        fields(PAIR.cases().getFirst()))),
                Map.of(INNER.type().declaration(), enumeration(INNER), OUTER.type().declaration(), enumeration(OUTER),
                        VOID.type().declaration(), enumeration(VOID)),
                Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of());
    }

    @NotNull
    private static TypeTable.EnumType enumeration(@NotNull final Composite shape) {
        return new TypeTable.EnumType(shape.type().declaration(), shape.cases().stream()
                .map(item -> new TypeTable.Variant(item.name(), item.parts().isEmpty() ? TypeTable.Form.UNIT
                        : item.names().isEmpty() ? TypeTable.Form.TUPLE : TypeTable.Form.STRUCT, fields(item)))
                .toList());
    }

    @NotNull
    private static List<TypeTable.Field> fields(@NotNull final Case item) {
        final List<TypeTable.Field> result = new ArrayList<>();
        for (int index = 0; index < item.parts().size(); index++) {
            result.add(new TypeTable.Field(item.names().isEmpty() ? Integer.toString(index)
                    : item.names().get(index), item.parts().get(index).type()));
        }
        return result;
    }
}
