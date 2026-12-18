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

import com.code_intelligence.jazzer.api.CannedFuzzedDataProvider;
import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.HirExpr;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes the checker with generated bodies over the whole supported vocabulary.
 *
 * <p>The generator is not type-directed, so most bodies contain type errors; that is the point. The oracles: the check
 * never throws, never reports an internal bug, resolves every node type, keeps the tree within the depth limit, gives
 * equal trees and equal diagnostics for equal input, and reports only coded diagnostics.
 *
 * <p>The header declares quantity types, two of which share the unit {@code sec}, and one more drawn declaration: a
 * unit named like a reserved word or a declaration that the model rejects. The vocabulary writes unit literals,
 * postfix units behind any expression and the constructor form {@code Ticks::sec(e)}; the fixed seeds assert that a
 * fair share of the bodies write such a form and that the check applies a unit in some of them, so the properties
 * never hold only because no unit was reached. Each route of the two forms has a committed seed that is asserted to
 * take it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeCheckerFuzzTest {
    private static final String DECLARATIONS = "const K: int = 5;\n fn f(a: int) -> int = a;\n"
            + " fn g(a: long, b: string) -> string = b; struct Point { x: int, y: List<int> }"
            + " enum Sink { Console, File(string, int), Syslog { host: string } }"
            + " fn twice(h: fn(int) -> int, a: int) -> int = h(h(a));"
            + " impl Point { fn plus(self, by: long) -> Point = self;"
            + " fn make(by: int) -> Result<Point, string> = Err(\"a\"); }";
    private static final String PARAMETERS = "n: int, l: long, x: double, c: boolean, s: string,"
            + " o: int?, p: Point, e: List<int>, m: Map<string, int>, t: (int, (string, long)), q: Ticks, w: u64";
    /**
     * The header lines of every generated file: a symbol and four quantity types.
     */
    private static final String UNITS = "#define PORT 8080\nunit Ticks: long { t = 1, sec = 20t, minute = 60sec }\n"
            + "unit Health: int { hp = 1, heart = 2hp }\nunit Frames: long { fr = 1, sec = 24fr }\n"
            + "unit Px: u8 { px = 1 }\n";
    /**
     * The drawn header line: none, a unit named like the reserved word {@code in}, or a type the model rejects, whose
     * unit {@code rs} is then a name that no type in scope declares.
     */
    private static final List<String> EXTRA_UNITS = List.of("", "unit Len: long { mm = 1, in = 25mm }\n",
            "unit Result: long { rs = 1, rsec = 20rs }\n");
    private static final List<String> LITERALS = List.of("0", "1", "42", "255", "256", "3_000_000_000",
            "18_446_744_073_709_551_615", "0x1F", "0b101", "0o17", "1_000", "5L", "2F", "30d", "42l", "1.5", "1e3",
            "0.1D", "NaN", "Infinity", "true", "false", "\"a\"", "\"\\u{1F600}\"", "\"\\q\"", "'raw'", "1h30min",
            "512MiB", "()", "None", "[]", "[:]", "Sink::Console", "Console", "Sink::Nope", "Sink::File", "Some",
            "gone::x", "int::MAX", "u8::BITS", "size::MIN", "List::MAX", "min", "5t", "1minute30sec", "3sec",
            "2.5heart", "300px", "5in");
    private static final List<String> PATTERN_LITERALS = List.of("0", "1", "-1", "255", "3_000_000_000", "1.5",
            "-1.5", "NaN", "Infinity", "true", "false", "\"a\"", "\"\\q\"", "'raw'", "1h30min", "-5s", "512MiB", "()",
            "None", "Sink::Console", "Console", "Sink::Nope", "gone::x", "K", "PORT", "n", "f", "int::MAX",
            "u8::MIN", "duration::ZERO", "int::GONE", "min");
    private static final List<String> FUNCTIONS = List.of("min", "max", "clamp", "fail", "todo", "assert", "debug");
    private static final List<String> METHODS = List.of("abs", "pow", "checked_add", "to<long>", "to<char>",
            "try_to<u8>", "saturating_to<int>", "to", "to_string", "len", "is_empty", "chars", "substring",
            "parse<int>", "parse<Point>", "split", "get", "first", "contains", "push", "insert", "remove", "concat",
            "map", "flat_map", "filter", "fold", "find", "zip", "enumerate", "sum", "min", "sorted", "sorted_by_key",
            "join", "keys", "entries", "merge", "map_values", "is_some", "and_then", "unwrap_or", "ok_or", "map_err",
            "ok", "unwrap", "expect", "as_nanos", "as_bytes", "plus", "gone", "abs<int>", "count");
    /**
     * The postfix units: declared, ambiguous, built-in and unknown names.
     */
    private static final List<String> POSTFIX = List.of(".t", ".sec", ".minute", ".ms", ".MiB", ".hp", ".nope", ".rs");
    /**
     * A unit name as the factor of an applied unit spans it: letters only, where a unit literal starts with a digit.
     */
    private static final Pattern UNIT_NAME = Pattern.compile("[A-Za-z]+");
    /**
     * A postfix unit as the generator writes it: behind a name, a literal or a closing parenthesis, without a call.
     */
    private static final Pattern POSTFIX_FORM = Pattern.compile("[\\w)]\\.(t|sec|minute|ms|MiB|hp|nope|rs)\\b(?!\\()");
    /**
     * The smallest number of the 400 fixed-seed bodies that write a postfix unit or a unit constructor.
     */
    private static final int WRITTEN = 200;
    /**
     * The smallest number of the 400 fixed-seed bodies in which the check applies a unit.
     */
    private static final int APPLIED = 25;
    /**
     * The routes of the postfix and constructor forms, each with a committed seed of its name.
     */
    private static final Map<String, Predicate<Generated>> ROUTES = Map.ofEntries(
            Map.entry("postfix-applied", generated -> appliedUnits(generated).stream()
                    .anyMatch(unit -> unit.startsWith(".") && !unit.endsWith(":duration") && !unit.endsWith(":size"))),
            Map.entry("postfix-builtin", generated -> appliedUnits(generated).stream()
                    .anyMatch(unit -> unit.startsWith(".") && (unit.endsWith(":duration") || unit.endsWith(":size")))),
            Map.entry("postfix-partner", generated -> appliedUnits(generated).stream()
                    .anyMatch(unit -> unit.startsWith(".sec:"))),
            Map.entry("postfix-not-integer", generated -> reported(generated, "XINI2323", "")),
            Map.entry("postfix-ambiguous", generated -> reported(generated, "XINI2212", "")
                    && generated.body().contains(".sec") && !generated.body().contains("3sec")
                    && !generated.body().contains("30sec")),
            Map.entry("postfix-unknown", generated -> reported(generated, "XINI2209", "or unit")),
            Map.entry("ctor-applied", generated -> appliedUnits(generated).contains("::sec:Ticks")),
            Map.entry("ctor-unknown", generated -> reported(generated, "XINI2211", "in `Ticks`")),
            Map.entry("ctor-not-a-value", generated -> reported(generated, "XINI2208", "unit constructor")),
            Map.entry("unit-reserved", generated -> generated.source().contains("in = 25mm")
                    && CheckSupport.nodes(generated.outcome().function().body()).stream()
                    .anyMatch(node -> node instanceof HirExpr.Literal && node.type().name().equals("Len"))),
            Map.entry("unit-poisoned", TypeCheckerFuzzTest::poisonedReported));
    /**
     * The routes that the 400 fixed-seed bodies reach as well, so the generator keeps reaching them; an applied
     * {@code .sec} beside a {@code Ticks} operand is rarer and has its seed only.
     */
    private static final Set<String> SEEDED_ROUTES = Set.of("postfix-applied", "postfix-builtin",
            "postfix-not-integer", "postfix-ambiguous", "postfix-unknown", "ctor-applied", "ctor-unknown",
            "ctor-not-a-value", "unit-reserved", "unit-poisoned");
    private static final List<String> FIELDS = List.of("x", "y", "0", "1", "00", "2", "\"x\"", "nope");
    private static final List<String> BINARY = List.of("+", "-", "*", "/", "%", "+%", "-%", "*%", "+|", "-|", "*|",
            "&", "|", "^", "<<", ">>", "==", "!=", "<", "<=", ">", ">=", "&&", "||");
    private static final List<String> CHAINABLE = List.of("+", "-", "*", "/", "%", "+%", "-%", "*%", "+|", "-|", "*|",
            "&", "|", "^", "<<", ">>", "&&", "||");
    private static final List<String> COMPOUND = List.of("=", "+=", "-=", "*=", "/=", "%=", "&=", "|=", "^=", "<<=",
            ">>=");

    /**
     * Source of the decisions of the generator.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private interface Choices {

        /**
         * Chooses a number.
         *
         * @param low the smallest number
         * @param high the largest number
         * @return a number in the range
         */
        int consumeInt(final int low, final int high);

        /**
         * Chooses a truth value.
         *
         * @return the value
         */
        boolean consumeBoolean();
    }

    /**
     * Takes the decisions from a pseudo-random sequence.
     *
     * @param random the sequence
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record RandomChoices(@NotNull Random random) implements Choices {

        @Override
        public int consumeInt(final int low, final int high) {
            return this.random.nextInt(low, high + 1);
        }

        @Override
        public boolean consumeBoolean() {
            return this.random.nextBoolean();
        }
    }

    /**
     * Takes the decisions from the fuzzer.
     *
     * @param data the bytes of the fuzzer
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record FuzzedChoices(@NotNull FuzzedDataProvider data) implements Choices {

        @Override
        public int consumeInt(final int low, final int high) {
            return this.data.consumeInt(low, high);
        }

        @Override
        public boolean consumeBoolean() {
            return this.data.consumeBoolean();
        }
    }

    /**
     * Takes the decisions from bytes, as the fuzzer's data provider does: an integer reads as few bytes as its range
     * needs from the end of the input, most significant first, and an exhausted input gives the low end. The fuzz
     * target and the seed replay both read through it, so a committed seed means the same body in both.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ByteChoices implements Choices {
        private final byte[] data;
        private int remaining;

        /**
         * Creates the decisions of an input.
         *
         * @param data the input
         */
        private ByteChoices(@NotNull final byte[] data) {
            this.data = data.clone();
            this.remaining = data.length;
        }

        @Override
        public int consumeInt(final int low, final int high) {
            final long range = (long) high - low;
            long result = 0;
            int offset = 0;
            while (offset < Integer.SIZE && (range >> offset) > 0 && this.remaining > 0) {
                this.remaining--;
                result = (result << Byte.SIZE) | Byte.toUnsignedInt(this.data[this.remaining]);
                offset += Byte.SIZE;
            }
            return (int) (low + result % (range + 1));
        }

        @Override
        public boolean consumeBoolean() {
            return (this.consumeInt(0, 255) & 1) == 1;
        }
    }

    /**
     * One generated input and the outcome of its first check.
     *
     * @param body the generated body
     * @param source the complete source text
     * @param outcome the outcome of the first check
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Generated(@NotNull String body, @NotNull String source, @NotNull CheckSupport.Outcome outcome) {
    }

    /**
     * Builds one body from a sequence of decisions.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Generator {
        private final Choices data;
        private final List<String> locals = new ArrayList<>();

        private Generator(@NotNull final Choices data) {
            this.data = data;
        }

        @NotNull
        private String name() {
            final List<String> names = new ArrayList<>(List.of("n", "l", "x", "c", "s", "K", "PORT", "o", "p", "e",
                    "m", "t", "q", "w"));
            names.addAll(this.locals);
            return names.get(this.data.consumeInt(0, names.size() - 1));
        }

        @NotNull
        private String expression(final int depth) {
            final int choice = depth <= 0 ? this.data.consumeInt(0, 1) : this.data.consumeInt(0, 44);
            return switch (choice) {
                case 0 -> LITERALS.get(this.data.consumeInt(0, LITERALS.size() - 1));
                case 1 -> this.name();
                case 2 -> (this.data.consumeBoolean() ? "-" : "!") + " (" + this.expression(depth - 1) + ")";
                case 3, 4, 5 -> "(" + this.expression(depth - 1) + ") "
                        + BINARY.get(this.data.consumeInt(0, BINARY.size() - 1)) + " ("
                        + this.expression(depth - 1) + ")";
                case 6 -> "(" + this.expression(depth - 1) + ")";
                case 7 -> "{ " + this.statements(depth - 1) + this.expression(depth - 1) + " }";
                case 8 -> "if " + this.expression(depth - 1) + " { " + this.expression(depth - 1) + " }"
                        + (this.data.consumeBoolean() ? " else if " + this.expression(depth - 1) + " { "
                        + this.expression(depth - 1) + " }" : "")
                        + (this.data.consumeBoolean() ? " else { " + this.expression(depth - 1) + " }" : "");
                case 9 -> "f(" + this.expression(depth - 1) + ")";
                case 10 -> "g(" + this.expression(depth - 1) + ", " + this.expression(depth - 1) + ")";
                case 12 -> "[" + this.expression(depth - 1) + ", " + this.expression(depth - 1) + "]";
                case 13 -> "[" + this.expression(depth - 1) + ": " + this.expression(depth - 1) + "]";
                case 14 -> "(" + this.expression(depth - 1) + ", " + this.expression(depth - 1) + ")";
                case 15 -> List.of("Some", "Ok", "Err", "None").get(this.data.consumeInt(0, 3)) + "("
                        + this.expression(depth - 1) + ")";
                case 16 -> "Point { x: " + this.expression(depth - 1)
                        + List.of("", ", y: []", ", y: [], x: 1", ", z: 1", ", ..p", ", e", ", .. }; { 1")
                        .get(this.data.consumeInt(0, 6)) + " }";
                case 17 -> List.of("Sink::File(\"a\", ", "Sink::Console(", "Sink::Syslog(", "Some(")
                        .get(this.data.consumeInt(0, 3)) + this.expression(depth - 1) + ")";
                case 18 -> "(" + this.expression(depth - 1) + ")."
                        + FIELDS.get(this.data.consumeInt(0, FIELDS.size() - 1));
                case 19 -> "(" + this.expression(depth - 1) + ")[" + this.expression(depth - 1) + "]";
                case 20 -> "(" + this.expression(depth - 1) + ") ?? (" + this.expression(depth - 1) + ")";
                case 21 -> "\"a\\{" + this.expression(depth - 1) + "}\\{" + this.expression(depth - 1) + "}b\"";
                case 22 -> this.closure(depth - 1);
                case 23 -> "(" + this.expression(depth - 1) + ")(" + this.expression(depth - 1) + ")";
                case 24 -> "(" + List.of("p", "p", "origin()", "v0", "e").get(this.data.consumeInt(0, 4)) + ")."
                        + List.of("plus", "make", "nope").get(this.data.consumeInt(0, 2)) + "("
                        + this.expression(depth - 1) + ")";
                case 25 -> List.of("Point::make(", "Point::plus(", "Point::gone(")
                        .get(this.data.consumeInt(0, 2)) + this.expression(depth - 1) + ")";
                case 26 -> "(" + this.expression(depth - 1) + ")?";
                case 27 -> "loop { " + this.statements(depth - 1) + "break "
                        + (this.data.consumeBoolean() ? this.expression(depth - 1) : "") + "; }";
                case 28 -> "{ while " + this.expression(depth - 1) + " { " + this.statements(depth - 1) + "} "
                        + this.expression(depth - 1) + " }";
                case 29 -> "{ for w in " + this.expression(depth - 1) + " { " + this.statements(depth - 1)
                        + "let u = w; } 1 }";
                case 30 -> "{ for _ in (" + this.expression(depth - 1) + ").." + (this.data.consumeBoolean() ? "=" : "")
                        + "(" + this.expression(depth - 1) + ") { " + this.statements(depth - 1) + "} 1 }";
                case 31 -> List.of("f", "twice").get(this.data.consumeInt(0, 1)) + "(" + this.closure(depth - 1)
                        + ", 1)";
                case 32, 33 -> this.match(depth - 1);
                case 34 -> {
                    final int visible = this.locals.size();
                    final String value = this.expression(depth - 1);
                    final String text = "if let " + this.pattern(2) + " = " + value + " { "
                            + this.expression(depth - 1) + " }";
                    this.locals.subList(visible, this.locals.size()).clear();
                    yield text + " else { " + this.expression(depth - 1) + " }";
                }
                case 35 -> "(|" + this.pattern(2) + ": " + List.of("(int, int)", "int?", "Point", "gone")
                        .get(this.data.consumeInt(0, 3)) + "| " + this.expression(depth - 1) + ")";
                case 36 -> FUNCTIONS.get(this.data.consumeInt(0, FUNCTIONS.size() - 1)) + this.arguments(depth - 1);
                case 37, 38, 39 -> "(" + this.expression(depth - 1) + ")." + this.method(depth - 1);
                case 40, 41 -> List.of("e", "e.map(|i| [i])", "m", "o", "s", "n", "x").get(this.data.consumeInt(0, 6))
                        + "." + this.method(depth - 1);
                case 42 -> "(" + this.expression(depth - 1) + ")" + this.postfix();
                case 43 -> (this.data.consumeBoolean() ? LITERALS.get(this.data.consumeInt(0, LITERALS.size() - 1))
                        : this.name()) + this.postfix();
                case 44 -> switch (this.data.consumeInt(0, 5)) {
                    case 0, 1 -> "Ticks::sec(" + this.expression(depth - 1) + ")";
                    case 2 -> "Ticks::nope(1)";
                    case 3 -> "Ticks::MAX";
                    case 4 -> "Ticks::sec";
                    default -> "q " + (this.data.consumeBoolean() ? "+" : "<") + " "
                            + (this.data.consumeBoolean() ? LITERALS.get(this.data.consumeInt(0, LITERALS.size() - 1))
                            : this.name()) + this.postfix();
                };
                default -> this.chain();
            };
        }

        /**
         * Chooses a postfix unit.
         *
         * @return the unit name behind its point
         */
        @NotNull
        private String postfix() {
            return POSTFIX.get(this.data.consumeInt(0, POSTFIX.size() - 1));
        }

        @NotNull
        private String method(final int depth) {
            return METHODS.get(this.data.consumeInt(0, METHODS.size() - 1)) + this.arguments(depth);
        }

        @NotNull
        private String arguments(final int depth) {
            final List<String> values = new ArrayList<>();
            final int count = this.data.consumeInt(0, 3);
            for (int index = 0; index < count; index++) {
                values.add(this.data.consumeInt(0, 2) == 0 ? this.closure(depth) : this.expression(depth));
            }
            return "(" + String.join(", ", values) + ")";
        }

        @NotNull
        private String match(final int depth) {
            final StringBuilder text = new StringBuilder("match ").append(this.expression(depth)).append(" { ");
            final int arms = this.data.consumeInt(0, 4);
            for (int index = 0; index < arms; index++) {
                final int visible = this.locals.size();
                text.append(this.pattern(3));
                if (this.data.consumeInt(0, 3) == 0) {
                    text.append(" if ").append(this.expression(depth));
                }
                text.append(" => ").append(this.data.consumeInt(0, 30) == 0 ? "" : this.expression(depth))
                        .append(", ");
                this.locals.subList(visible, this.locals.size()).clear();
            }
            return text.append(this.data.consumeBoolean() ? "_ => 1 }" : "}").toString();
        }

        @NotNull
        private String pattern(final int depth) {
            return switch (this.data.consumeInt(0, depth <= 0 ? 3 : 14)) {
                case 0 -> "_";
                case 1, 2 -> PATTERN_LITERALS.get(this.data.consumeInt(0, PATTERN_LITERALS.size() - 1));
                case 3 -> this.binding();
                case 4 -> this.binding() + " @ " + this.pattern(depth - 1);
                case 5, 6 -> "(" + this.pattern(depth - 1) + ", " + this.pattern(depth - 1) + ")";
                case 7 -> "Some(" + this.pattern(depth - 1) + ")";
                case 8 -> (this.data.consumeBoolean() ? "Ok(" : "Err(") + this.pattern(depth - 1) + ")";
                case 9 -> "Point { x: " + this.pattern(depth - 1) + (this.data.consumeBoolean() ? ", .. }" : " }");
                case 10 -> "Sink::File(" + this.pattern(depth - 1) + ", " + this.pattern(depth - 1) + ")";
                case 11 -> "Sink::Syslog { host }";
                case 12 -> this.pattern(0) + (this.data.consumeBoolean() ? " ..= " : " .. ") + this.pattern(0);
                case 13 -> this.pattern(depth - 1) + " | " + this.pattern(depth - 1);
                default -> "(" + this.pattern(depth - 1) + ",";
            };
        }

        @NotNull
        private String binding() {
            final String name = "b" + this.data.consumeInt(0, 3);
            this.locals.add(name);
            return name;
        }

        @NotNull
        private String closure(final int depth) {
            final String local = "a" + this.locals.size();
            this.locals.add(local);
            return "|" + local + (this.data.consumeBoolean() ? ": int" : "") + "| { " + this.statements(depth)
                    + this.expression(depth) + " }";
        }

        @NotNull
        private String chain() {
            final int length = this.data.consumeInt(0, 300);
            final String operator = CHAINABLE.get(this.data.consumeInt(0, CHAINABLE.size() - 1));
            final String operand = this.data.consumeBoolean() ? "n" : "1";
            final StringBuilder text = new StringBuilder();
            if (this.data.consumeBoolean()) {
                text.append((this.data.consumeBoolean() ? "- " : "! ").repeat(length)).append(operand);
            } else {
                text.append(operand);
                for (int index = 0; index < length; index++) {
                    text.append(' ').append(operator).append(' ').append(operand);
                }
            }
            return text.toString();
        }

        @NotNull
        private String place() {
            final String name = this.name();
            return this.data.consumeBoolean() ? "(" + name + ")" : name;
        }

        @NotNull
        private String statements(final int depth) {
            final StringBuilder text = new StringBuilder();
            final int count = this.data.consumeInt(0, 4);
            for (int index = 0; index < count; index++) {
                switch (this.data.consumeInt(0, 10)) {
                    case 0, 1 -> {
                        final String local = "v" + this.locals.size();
                        text.append("let ").append(this.data.consumeBoolean() ? "mut " : "").append(local)
                                .append(this.data.consumeBoolean() ? ": int" : "").append(" = ")
                                .append(this.expression(depth)).append("; ");
                        this.locals.add(local);
                    }
                    case 2 -> text.append(this.place()).append(' ')
                            .append(COMPOUND.get(this.data.consumeInt(0, COMPOUND.size() - 1))).append(' ')
                            .append(this.expression(depth)).append("; ");
                    case 5 -> text.append(this.place())
                            .append(List.of(".x", "[0]", ".y[1].x", ".nope", "[\"k\"]").get(this.data.consumeInt(0, 4)))
                            .append(' ').append(COMPOUND.get(this.data.consumeInt(0, COMPOUND.size() - 1)))
                            .append(' ').append(this.expression(depth)).append("; ");
                    case 8 -> text.append("let ").append(this.pattern(2)).append(" = ").append(this.expression(depth))
                            .append("; ");
                    case 9 -> text.append("for ").append(this.pattern(2)).append(" in e { ")
                            .append(depth <= 0 ? "" : this.statements(depth - 1)).append("} ");
                    case 10 -> text.append(this.place())
                            .append(List.of("", ".y", "[0]").get(this.data.consumeInt(0, 2))).append('.')
                            .append(List.of("push", "insert", "remove").get(this.data.consumeInt(0, 2)))
                            .append(this.arguments(depth)).append("; ");
                    case 6 -> text.append("break; ");
                    case 7 -> text.append("continue; ");
                    case 3 -> text.append("return ").append(this.expression(depth)).append("; ");
                    default -> text.append(this.expression(depth)).append("; ");
                }
            }
            return text.toString();
        }
    }

    @FuzzTest(maxDuration = "10s")
    void checksGeneratedBodies(@NotNull final byte[] input) {
        checkGenerated(new ByteChoices(input));
    }

    /**
     * Generates one header and body, checks it twice and asserts the properties of every generated input.
     *
     * @param choices the decisions
     * @return the generated input and its first outcome
     */
    @NotNull
    private static Generated checkGenerated(@NotNull final Choices choices) {
        final String header = UNITS + EXTRA_UNITS.get(choices.consumeInt(0, EXTRA_UNITS.size() - 1));
        final Generator generator = new Generator(choices);
        final String body = generator.statements(3) + generator.expression(4);
        final String source = CheckSupport.wrapWithHeader(header, PARAMETERS, "int", body)
                .replace("script {\n", "script {\n" + DECLARATIONS + "\n");
        final CheckSupport.Prepared first = CheckSupport.prepare(source, CheckSupport.NAME, Budget.builder().build());
        final CheckSupport.Prepared second = CheckSupport.prepare(source, CheckSupport.NAME,
                Budget.builder().build());
        final CheckSupport.Outcome one = CheckSupport.check(first);
        final CheckSupport.Outcome two = CheckSupport.check(second);

        assertThat(one.diagnostics()).as(body).filteredOn(item -> item.code().equals("BUG"))
                .isEmpty();
        assertThat(one.diagnostics()).isEqualTo(two.diagnostics());
        assertNoFollowUp(body, one.diagnostics());
        assertThat(one.function()).isEqualTo(two.function());
        assertThat(CheckSupport.fullDepth(one.function().body())).isLessThanOrEqualTo(TypeChecker.MAX_DEPTH + 2);
        assertThat(one.diagnostics()).hasSizeLessThanOrEqualTo(TypeChecker.MAX_DIAGNOSTICS);
        if (one.errors().isEmpty() && first.syntaxErrors().isEmpty()) {
            assertThat(CheckSupport.errorNodes(one.function().body())).as(body).isEmpty();
        }
        for (final HirExpr node : CheckSupport.nodes(one.function().body())) {
            assertThat(node.type().isResolved()).as(body + " :: " + node).isTrue();
            if (node.type().hasError() && !(node instanceof HirExpr.Error)
                    && !first.declaration().syntax().containsError()) {
                assertThat(one.errors()).as(body).isNotEmpty();
            }
        }
        return new Generated(body, source, one);
    }

    /**
     * A type that cannot be inferred is never reported at a place where an error was reported before: the first
     * report poisons what is open there.
     *
     * @param body the generated body
     * @param diagnostics the diagnostics in report order
     */
    private static void assertNoFollowUp(@NotNull final String body,
                                         @NotNull final List<CheckSupport.Reported> diagnostics) {
        final java.util.Set<String> places = new java.util.HashSet<>();
        for (final CheckSupport.Reported item : diagnostics) {
            final String place = item.line() + ":" + item.column();
            if (item.code().equals("XINI2304")) {
                assertThat(places).as(body + " :: 2304 at " + place + " after another report").doesNotContain(place);
            } else if (!item.severity().equals("WARNING")) {
                places.add(place);
            }
        }
    }

    /**
     * Lists the unit factors that the check applied: the left operand of a multiplication whose literal stands at a
     * unit name, written behind {@code .} or {@code ::}, and not at a unit literal.
     *
     * @param generated the generated input
     * @return the written forms, as {@code .sec:Ticks} or {@code ::sec:Ticks}
     */
    @NotNull
    private static List<String> appliedUnits(@NotNull final Generated generated) {
        final List<String> applied = new ArrayList<>();
        for (final HirExpr node : CheckSupport.nodes(generated.outcome().function().body())) {
            if (node instanceof final HirExpr.Binary binary && binary.operator() == BinaryOperator.MULTIPLY
                    && binary.left() instanceof final HirExpr.Literal factor && factor.span().start() > 0) {
                final String text = generated.source().substring(factor.span().start(), factor.span().end());
                final char before = generated.source().charAt(factor.span().start() - 1);
                if (UNIT_NAME.matcher(text).matches() && (before == '.' || before == ':')) {
                    applied.add((before == '.' ? "." : "::") + text + ":" + factor.type().name());
                }
            }
        }
        return applied;
    }

    /**
     * Tests the route of a poisoned unit declaration: its unit {@code rs} is written once as a postfix unit, and the
     * check reports that no unit of this name is known exactly once, at the place of the name.
     *
     * @param generated the generated input
     * @return whether the declaration is the poisoned one and the report happened as described
     */
    private static boolean poisonedReported(@NotNull final Generated generated) {
        if (!generated.source().contains("unit Result")) {
            return false;
        }
        final java.util.regex.Matcher written = Pattern.compile("[\\w)]\\.rs\\b(?!\\()").matcher(generated.body());
        int references = 0;
        while (written.find()) {
            references++;
        }
        return references == 1 && generated.outcome().diagnostics().stream()
                .filter(item -> item.message().contains("`rs`")).count() == 1;
    }

    /**
     * Tests whether a check reported a code whose message contains a text.
     *
     * @param generated the generated input
     * @param code the code identifier
     * @param text the part of the message
     * @return whether such a diagnostic was reported
     */
    private static boolean reported(@NotNull final Generated generated, @NotNull final String code,
                                    @NotNull final String text) {
        return generated.outcome().diagnostics().stream()
                .anyMatch(item -> item.code().equals(code) && item.message().contains(text));
    }

    @Test
    @DisplayName("a canned fuzz path checks a chain over a name")
    void cannedDataChecksAChain() {
        final Generated generated = checkGenerated(new FuzzedChoices(
                CannedFuzzedDataProvider.create(List.of(0, 0, 11, 120, 1, true, false))));

        assertThat(generated.body()).startsWith("n - n - n").hasSize(1 + 120 * 4);
    }

    @Test
    @DisplayName("bodies built from fixed seeds of every form satisfy the same properties")
    void checksSeededBodies() {
        int written = 0;
        int applied = 0;
        final Set<String> routes = new TreeSet<>();
        for (int seed = 0; seed < 400; seed++) {
            final Generated generated = checkGenerated(new RandomChoices(new Random(seed)));
            if (POSTFIX_FORM.matcher(generated.body()).find() || generated.body().contains("Ticks::")) {
                written++;
            }
            if (!appliedUnits(generated).isEmpty()) {
                applied++;
            }
            for (final Map.Entry<String, Predicate<Generated>> route : ROUTES.entrySet()) {
                if (route.getValue().test(generated)) {
                    routes.add(route.getKey());
                }
            }
        }

        assertThat(written).as("bodies that write a postfix unit or a constructor").isGreaterThanOrEqualTo(WRITTEN);
        assertThat(applied).as("bodies in which a unit is applied").isGreaterThanOrEqualTo(APPLIED);
        assertThat(routes).as("routes reached by the fixed seeds").containsAll(SEEDED_ROUTES);
    }

    @Test
    @DisplayName("each committed route seed generates a body that takes the route it is named after")
    void routeSeedsReachTheirRoutes() throws java.io.IOException {
        for (final Map.Entry<String, Predicate<Generated>> route : ROUTES.entrySet()) {
            final String name = "TypeCheckerFuzzTestInputs/checksGeneratedBodies/" + route.getKey();
            try (java.io.InputStream input = TypeCheckerFuzzTest.class.getResourceAsStream(name)) {
                assertThat(input).as(name).isNotNull();
                final Generated generated = checkGenerated(new ByteChoices(input.readAllBytes()));

                assertThat(route.getValue().test(generated)).as(route.getKey() + " :: " + generated.body()).isTrue();
            }
        }
    }

    @Test
    @DisplayName("the byte decisions read integers from the end, high byte first, and end at the low end")
    void byteChoicesReadFromTheEnd() {
        final ByteChoices choices = new ByteChoices(new byte[]{0x05, 0x2C, 0x01, 0x07});

        assertThat(choices.consumeInt(0, 3)).isEqualTo(3);
        assertThat(choices.consumeInt(0, 300)).isEqualTo(300);
        assertThat(choices.consumeBoolean()).isTrue();
        assertThat(choices.consumeInt(7, 7)).isEqualTo(7);
        assertThat(choices.consumeInt(2, 9)).isEqualTo(2);
        assertThat(choices.consumeBoolean()).isFalse();
    }
}
