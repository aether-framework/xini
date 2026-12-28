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
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirFunction;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies that bodies of any depth are checked on a small thread stack and that the depth limit is counted over every
 * level of the typed tree, except that a chain of binary operations along its left side counts as one.
 *
 * <p>The parser bounds the nesting of brackets and blocks, but a sum of twenty thousand terms, two thousand prefix
 * operators or a long chain of calls is built by loops and parses into a tree as deep as the chain. The checker counts
 * prefix and postfix links as levels. A body may have {@link TypeChecker#MAX_DEPTH} levels: the block is level one, so
 * a chain of {@code k} prefix operators over a name needs {@code k + 2} levels and the longest accepted one has 254.
 * Binary operator chains are typed in a loop and are accepted at any length.
 *
 * <h2>Stack measurement</h2>
 * Every check here runs on a thread with a stack of {@value #STACK_KIB} KiB. The stack the deepest accepted body
 * needs was measured by running the 254-operator chain, including the structural {@code equals}, {@code hashCode} and
 * {@code toString} of the result, on threads of shrinking stack size after a warm-up: the interpreter alone
 * ({@code -Xint}) needed {@value #MEASURED_INTERPRETED_KIB} KiB, the first compilation tier alone
 * ({@code -XX:TieredStopAtLevel=1}) {@value #MEASURED_C1_KIB} KiB and the default compilers in a JVM that had run
 * other tests {@value #MEASURED_DEFAULT_KIB} KiB. The thread here has at least one and a half times the largest
 * figure.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("deep-nesting")
class TypeCheckerDeepNestingTest {

    /**
     * Stack of the checking thread in KiB.
     */
    static final int STACK_KIB = 768;
    /**
     * Stack the deepest accepted body needed in the interpreter alone, in KiB.
     */
    static final int MEASURED_INTERPRETED_KIB = 512;
    /**
     * Stack the deepest accepted body needed with the first compilation tier alone, in KiB.
     */
    static final int MEASURED_C1_KIB = 480;
    /**
     * Stack the deepest accepted body needed with the default compilers, in KiB.
     */
    static final int MEASURED_DEFAULT_KIB = 144;
    /**
     * Longest prefix operator chain over a name that stays within the depth limit.
     */
    static final int LONGEST_CHAIN = TypeChecker.MAX_DEPTH - 2;
    /**
     * Processor time that a checking thread may use, in seconds.
     */
    private static final int MAX_CHECK_SECONDS = 20;
    /**
     * Time after which a checking thread counts as hung, whether it works or waits, in seconds.
     */
    private static final int HANG_SECONDS = 120;
    /**
     * Measures the processor time of threads.
     */
    private static final ThreadMXBean THREADS = ManagementFactory.getThreadMXBean();

    /**
     * Checks a prepared function on a thread with a small stack and waits for it with a bound.
     *
     * <p>The load, the parse and the queries run on the calling thread; only the checker runs on the small stack,
     * twice over two loads of the same text, followed by the structural {@code equals}, {@code hashCode} and
     * {@code toString} of the two results, which recurse as deep as the trees do.
     *
     * @param prepared the loaded function
     * @param twin a second load of the same text
     * @return the outcome of the first check
     */
    @NotNull
    static CheckSupport.Outcome onSmallStack(@NotNull final CheckSupport.Prepared prepared,
                                             @NotNull final CheckSupport.Prepared twin) {
        final AtomicReference<HirFunction> result = new AtomicReference<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final Thread thread = new Thread(null, () -> {
            try {
                final HirFunction function = TypeChecker.create(prepared.environment())
                        .checkFunction(prepared.item(), prepared.declaration());
                final HirFunction other = TypeChecker.create(twin.environment())
                        .checkFunction(twin.item(), twin.declaration());
                if (!function.equals(other) || function.hashCode() != other.hashCode()
                        || !function.toString().equals(other.toString())) {
                    throw new AssertionError("two checks of one text differ");
                }
                result.set(function);
            } catch (final Throwable error) {
                failure.set(error);
            }
        }, "deep-nesting", STACK_KIB * 1024L);
        thread.start();
        long used = 0;
        try {
            // the limit is on the work of the thread, so that a loaded machine does not look like a slow checker
            for (int second = 0; second < HANG_SECONDS && used < MAX_CHECK_SECONDS * 1_000_000_000L
                    && !thread.join(Duration.ofSeconds(60)); second++) {
                used = Math.max(used, THREADS.getThreadCpuTime(thread.threadId()));
            }
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while waiting for the checking thread", interrupted);
        }
        assertThat(thread.isAlive()).as("the checking thread ended; it used %d ms", used / 1_000_000L).isFalse();
        assertThat(failure.get()).as("no throwable on the checking thread").isNull();
        return new CheckSupport.Outcome(result.get(), prepared.reported());
    }

    @NotNull
    private static String chain(@NotNull final String operand, @NotNull final String operator, final int count) {
        final StringBuilder text = new StringBuilder(operand);
        for (int index = 0; index < count; index++) {
            text.append(' ').append(operator).append(' ').append(operand);
        }
        return text.toString();
    }

    @NotNull
    private static String prefix(@NotNull final String operator, @NotNull final String operand, final int count) {
        return (operator + " ").repeat(count) + operand;
    }

    @NotNull
    private static CheckSupport.Outcome check(@NotNull final String parameters, @NotNull final String result,
                                              @NotNull final String body) {
        return checkWith("", parameters, result, body);
    }

    @NotNull
    private static CheckSupport.Outcome checkWith(@NotNull final String declarations,
                                                  @NotNull final String parameters, @NotNull final String result,
                                                  @NotNull final String body) {
        final String source = CheckSupport.wrap(declarations, parameters, result, body);
        return onSmallStack(CheckSupport.prepare(source, CheckSupport.NAME, Budget.builder().build()),
                CheckSupport.prepare(source, CheckSupport.NAME, Budget.builder().build()));
    }

    @Test
    @DisplayName("the longest accepted sum has no diagnostic, and its tree compares and prints on a small stack")
    void acceptsTheLongestChain() {
        final CheckSupport.Outcome outcome = check("n: int", "int", chain("n", "+", LONGEST_CHAIN));
        final CheckSupport.Outcome again = check("n: int", "int", chain("n", "+", LONGEST_CHAIN));

        assertThat(outcome.codes()).isEmpty();
        assertThat(CheckSupport.depth(outcome.function().body())).isEqualTo(LONGEST_CHAIN + 2);
        assertThat(outcome.function()).isEqualTo(again.function()).hasSameHashCodeAs(again.function());
        assertThat(outcome.function().toString()).isEqualTo(again.function().toString());
    }

    @Test
    @DisplayName("an operator chain longer than the depth limit is accepted")
    void acceptsAChainPastTheDepthLimit() {
        final CheckSupport.Outcome outcome = check("n: int", "int", chain("n", "+", TypeChecker.MAX_DEPTH + 44));

        assertThat(outcome.codes()).isEmpty();
    }

    @Test
    @DisplayName("the name of a called value is one level of the tree")
    void countsTheCalledName() {
        final String declarations = "fn yes() -> boolean { true }";
        final CheckSupport.Outcome accepted = checkWith(declarations, "f: fn() -> boolean", "boolean",
                prefix("!", "f()", LONGEST_CHAIN - 1));
        final CheckSupport.Outcome rejected = checkWith(declarations, "f: fn() -> boolean", "boolean",
                prefix("!", "f()", LONGEST_CHAIN));
        final CheckSupport.Outcome item = checkWith(declarations, "", "boolean",
                prefix("!", "yes()", LONGEST_CHAIN));

        assertThat(accepted.codes()).isEmpty();
        assertThat(CheckSupport.fullDepth(accepted.function().body())).isEqualTo(TypeChecker.MAX_DEPTH);
        assertThat(rejected.codes()).containsExactly("XINI2118");
        assertThat(item.codes()).isEmpty();
        assertThat(CheckSupport.fullDepth(item.function().body())).isEqualTo(TypeChecker.MAX_DEPTH);
    }

    @ParameterizedTest
    @DisplayName("no accepted tree is deeper than the limit, whatever stands at the bottom")
    @ValueSource(strings = {"b", "f()", "(f)()", "yes()", "F()", "make()()", "{ f(); b }", "{ return f(); }",
            "{ let q = || f(); q() }", "{ if b { f(); } b }", "if b { f() } else { f() }", "b && f()",
            "{ let mut x = b; x = f(); x }", "{ let mut n = 1; n += n; b }", "{ let mut l = [1]; l[0] += 1; b }",
            "{ let mut l = [1]; l[l[0]] = 1; b }", "(\"\\{b}\" == \"\")", "[b][0]", "(b, b).0", "P { x: b }.x",
            "{ let v = E::T(b); b }", "{ let v = E::U; b }", "{ let v = Some(Some(b)); b }",
            "{ let v: Result<boolean, int> = Ok(b); b }", "{ let v = [1: f()]; b }", "(Some(b) ?? b)",
            "P { x: b }.get()", "P::of(b).x", "{ while b { break; } b }", "{ loop { break; } b }", "loop { break b }",
            "{ for i in 0..1 { continue; } b }", "{ for i in [b] { } b }", "{ for (p, _) in [(b, b)] { } b }",
            "match b { true => f(), _ => b }", "match b { K => b, _ => b }", "match 1 { 0..=1 => b, _ => b }",
            "match 1 { 0 | 1 if b => b, _ => b }", "match P { x: b } { P { x } => x }",
            "match E::U { E::T(true) => b, E::T(_) => b, E::U => b }", "{ if let Some(x) = Some(b) { x } else { b } }",
            "{ let (p, q) = (b, b); p }", "{ let q = |(x, _): (boolean, boolean)| x; b }", "{ ; b }", "(-1 == 1)"})
    void keepsEveryAcceptedTreeWithinTheLimit(@NotNull final String bottom) {
        final String declarations = "fn yes() -> boolean { true } fn make() -> fn() -> boolean { yes }"
                + " const K: boolean = true; const F: fn() -> boolean = yes; enum E { U, T(boolean) }"
                + " struct P { x: boolean } impl P { fn get(self) -> boolean { self.x }"
                + " fn of(x: boolean) -> P { P { x: x } } }";
        int accepted = 0;
        for (int count = 236; count <= 256; count++) {
            final CheckSupport.Outcome outcome = CheckSupport.check(CheckSupport.prepare(CheckSupport.wrap(
                    declarations, "b: boolean, f: fn() -> boolean", "boolean",
                    "!".repeat(count) + bottom), CheckSupport.NAME, Budget.builder().build()));
            if (outcome.errors().isEmpty()) {
                accepted++;
                assertThat(CheckSupport.fullDepth(outcome.function().body())).as("%d operators", count)
                        .isLessThanOrEqualTo(TypeChecker.MAX_DEPTH);
            } else {
                assertThat(outcome.errors()).as("%d operators", count).contains("XINI2118");
            }
        }
        assertThat(accepted).isBetween(1, 20);
    }

    @Test
    @DisplayName("a sum of twenty thousand terms is accepted, and its tree compares and prints on a small stack")
    void acceptsLongSums() {
        final CheckSupport.Outcome outcome = check("n: int", "int", chain("n", "+", 20_000));
        final CheckSupport.Outcome again = check("n: int", "int", chain("n", "+", 20_000));

        assertThat(outcome.codes()).isEmpty();
        assertThat(outcome.function()).isEqualTo(again.function()).hasSameHashCodeAs(again.function());
        assertThat(outcome.function().toString()).isEqualTo(again.function().toString());
    }

    @Test
    @DisplayName("a chain of two thousand prefix minus signs is exactly one XINI2118")
    void rejectsLongNegations() {
        final CheckSupport.Outcome accepted = check("n: int", "int", prefix("-", "n", LONGEST_CHAIN));
        final CheckSupport.Outcome rejected = check("n: int", "int", prefix("-", "n", 2_000));

        assertThat(accepted.codes()).isEmpty();
        assertThat(rejected.codes()).containsExactly("XINI2118");
    }

    @Test
    @DisplayName("a chain of two thousand logical nots is exactly one XINI2118")
    void rejectsLongNots() {
        final CheckSupport.Outcome accepted = check("b: boolean", "boolean", prefix("!", "b", LONGEST_CHAIN));
        final CheckSupport.Outcome rejected = check("b: boolean", "boolean", prefix("!", "b", 2_000));

        assertThat(accepted.codes()).isEmpty();
        assertThat(rejected.codes()).containsExactly("XINI2118");
    }

    @Test
    @DisplayName("a long chain joined by && is accepted")
    void acceptsLongConjunctions() {
        final CheckSupport.Outcome outcome = check("b: boolean", "boolean", chain("b", "&&", 5_000));

        assertThat(outcome.codes()).isEmpty();
    }

    @Test
    @DisplayName("compound assignments nested in blocks keep the tree within the depth limit on a small stack")
    void boundsCompoundAssignmentNesting() {
        for (final int levels : new int[] {60, 100, 125}) {
            String text = "x";
            for (int index = 0; index < levels; index++) {
                text = "{ x += " + text + "; x }";
            }
            final CheckSupport.Outcome outcome = check("", "int", "let mut x = 0; x += " + text + "; x");

            assertThat(CheckSupport.fullDepth(outcome.function().body()))
                    .as("levels " + levels).isLessThanOrEqualTo(TypeChecker.MAX_DEPTH + 2);
            if (outcome.codes().isEmpty()) {
                assertThat(outcome.function().toString()).isNotEmpty();
            } else {
                assertThat(outcome.codes()).containsExactly("XINI2118");
            }
        }
    }

    @Test
    @Timeout(value = HANG_SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    @DisplayName("an else-if chain of forty thousand arms under inference is checked in bounded time")
    void checksLongElseIfChainQuickly() {
        final StringBuilder text = new StringBuilder("let x = if c { 0 }");
        for (int index = 0; index < 40_000; index++) {
            text.append(" else if c { ").append(index % 2).append(" }");
        }
        text.append(" else { 1 }; x");
        final long started = THREADS.getCurrentThreadCpuTime();
        final CheckSupport.Outcome outcome = CheckSupport.check(CheckSupport.prepare(
                CheckSupport.wrap("", "c: bool", "int", text.toString()), CheckSupport.NAME,
                Budget.builder().build()));

        assertThat(outcome.codes()).isEmpty();
        assertThat((THREADS.getCurrentThreadCpuTime() - started) / 1_000_000L).as("milliseconds").isLessThan(2_000L);
    }

    @Test
    @DisplayName("calls nested up to the parser's limit are checked on a small stack")
    void checksNestedCalls() {
        final String text = "f(".repeat(100) + "n" + ")".repeat(100);
        final CheckSupport.Outcome outcome = checkWith("fn f(a: int) -> int = a;", "n: int", "int", text);

        assertThat(outcome.codes()).isEmpty();
        assertThat(CheckSupport.depth(outcome.function().body())).isEqualTo(102);
    }

    @Test
    @DisplayName("parentheses nested up to the parser's limit are checked on a small stack")
    void checksNestedParentheses() {
        final String text = "(".repeat(120) + "n" + ")".repeat(120);
        final CheckSupport.Outcome outcome = check("n: int", "int", text);

        assertThat(outcome.codes()).isEmpty();
        assertThat(CheckSupport.tail(outcome)).isInstanceOf(HirExpr.Local.class);
    }

    @Test
    @DisplayName("blocks and conditionals nested up to the parser's limit are checked on a small stack")
    void checksNestedBlocksAndConditionals() {
        final String blocks = "{ ".repeat(120) + "n" + " }".repeat(120);
        final String conditionals = "if c { ".repeat(60) + "n" + " } else { 0 }".repeat(60);
        final CheckSupport.Outcome block = check("n: int", "int", blocks);
        final CheckSupport.Outcome conditional = check("n: int, c: boolean", "int",
                conditionals);

        assertThat(block.codes()).isEmpty();
        assertThat(conditional.codes()).isEmpty();
    }

    @Test
    @DisplayName("an else-if chain of three thousand arms adds one level and is accepted")
    void keepsLongElseIfChainsFlat() {
        final StringBuilder text = new StringBuilder("if c { 0 }");
        for (int index = 0; index < 3_000; index++) {
            text.append(" else if c { ").append(index).append(" }");
        }
        text.append(" else { 1 }");
        final CheckSupport.Outcome outcome = check("c: boolean", "int", text.toString());

        assertThat(outcome.codes()).isEmpty();
        assertThat(((HirExpr.If) CheckSupport.tail(outcome)).branches()).hasSize(3_001);
        assertThat(CheckSupport.depth(outcome.function().body())).isLessThan(10);
    }

    @Test
    @DisplayName("twenty thousand let statements are one level each and are checked in a flat tree")
    void checksManyStatements() {
        final StringBuilder text = new StringBuilder();
        for (int index = 0; index < 20_000; index++) {
            text.append("let a").append(index).append(" = ").append(index % 100).append(";\n");
        }
        text.append("a19999");
        final CheckSupport.Outcome outcome = check("", "int", text.toString());

        assertThat(outcome.errors()).isEmpty();
        assertThat(outcome.function().locals()).hasSize(20_000);
        assertThat(CheckSupport.depth(outcome.function().body())).isLessThan(10);
    }

    @Test
    @DisplayName("five thousand field accesses, index accesses or coalescings are one XINI2118 and no stack overflow")
    void rejectsLongDataChains() {
        final String declarations = "struct Node { next: List<Node> }";
        final CheckSupport.Outcome links = checkWith(declarations, "n: Node", "int",
                "let v = n" + ".next[0]".repeat(5_000) + "; 0");
        final CheckSupport.Outcome names = check("n: int", "int", "let v = n" + ".a".repeat(5_000) + "; 0");
        final CheckSupport.Outcome coalesced = check("a: int?", "int", chain("a", "??", 5_000) + " ?? 0");

        assertThat(links.errors()).containsExactly("XINI2118");
        assertThat(names.errors()).containsExactly("XINI2118");
        assertThat(coalesced.errors()).containsExactly("XINI2118");
        assertThat(CheckSupport.fullDepth(links.function().body())).isLessThanOrEqualTo(TypeChecker.MAX_DEPTH + 2);
    }

    @Test
    @DisplayName("data expressions nested up to the parser's limit are checked on a small stack")
    void checksNestedData() {
        final String declarations = "enum Tree { Leaf, Node(List<Tree>) } struct Link { next: Link? }";
        final List<String> bodies = List.of(
                "let mut v = " + "[".repeat(120) + "n" + "]".repeat(120) + "; 0",
                "let v = " + "(n, ".repeat(60) + "n" + ")".repeat(60) + "; 0",
                "let v = " + "[n: ".repeat(60) + "n" + "]".repeat(60) + "; 0",
                "let v = " + "Some(".repeat(60) + "n" + ")".repeat(60) + "; 0",
                "let v = " + "Tree::Node([".repeat(60) + "Tree::Leaf" + "])".repeat(60) + "; 0",
                "let v = " + "Link { next: Some(".repeat(50) + "Link { next: None }" + ") }".repeat(50) + "; 0");
        for (final String body : bodies) {
            final CheckSupport.Outcome outcome = checkWith(declarations, "n: int", "int", body);

            assertThat(CheckSupport.fullDepth(outcome.function().body())).as(body)
                    .isLessThanOrEqualTo(TypeChecker.MAX_DEPTH + 2);
            assertThat(outcome.errors()).as(body).hasSizeLessThanOrEqualTo(1)
                    .doesNotContain("BUG", "XINI2301", "XINI2304");
        }
    }

    @Test
    @DisplayName("five thousand method calls, calls of values, question marks or place links end with one diagnostic")
    void rejectsLongPostfixChains() {
        final String declarations = "struct Node { next: List<Node> } impl Node { fn same(self) -> Node = self; }";
        final List<String> bodies = List.of(
                "let v = n" + ".same()".repeat(5_000) + "; 0",
                "let v = f" + "()".repeat(5_000) + "; 0",
                "let v = o" + "?".repeat(5_000) + "; 0");
        for (final String body : bodies) {
            final CheckSupport.Outcome outcome = checkWith(declarations, "n: Node, f: fn() -> int, o: int?", "int",
                    body);

            assertThat(outcome.errors()).as(body.substring(0, 20)).containsExactly("XINI2118");
            assertThat(CheckSupport.fullDepth(outcome.function().body()))
                    .isLessThanOrEqualTo(TypeChecker.MAX_DEPTH + 2);
        }
        final CheckSupport.Outcome place = checkWith(declarations, "n: Node", "int",
                "let mut v = n; v" + ".next[0]".repeat(5_000) + " = n; 0");
        assertThat(place.errors()).isEmpty();
        assertThat(CheckSupport.fullDepth(place.function().body())).isLessThan(10);
    }

    @Test
    @DisplayName("ten thousand calls of built-in methods, or a long place before one, stay within the limits")
    void rejectsLongBuiltinChains() {
        final String declarations = "struct Node { next: List<Node> }";
        for (final String link : List.of(".abs()", ".pow(1)", ".to<int>()", ".pow(2).checked_neg().unwrap_or(1)")) {
            final CheckSupport.Outcome outcome = check("n: int", "int", "let v = n" + link.repeat(10_000) + "; 0");

            assertThat(outcome.errors()).as(link).containsExactly("XINI2118");
            assertThat(CheckSupport.fullDepth(outcome.function().body()))
                    .isLessThanOrEqualTo(TypeChecker.MAX_DEPTH + 2);
        }
        final CheckSupport.Outcome nested = check("n: int", "int", "min(".repeat(100) + "n" + ", 1)".repeat(100));
        assertThat(nested.errors()).isEmpty();
        final CheckSupport.Outcome closures = check("e: List<int>", "int",
                "let v = " + "e.map(|x| ".repeat(60) + "x" + ")".repeat(60) + "; 0");
        assertThat(closures.errors()).doesNotContain("BUG", "XINI2301", "XINI2304");
        final CheckSupport.Outcome place = checkWith(declarations, "n: Node", "int",
                "let mut v = n; v" + ".next[0]".repeat(100) + ".next.push(n); 0");
        assertThat(place.errors()).isEmpty();
        assertThat(CheckSupport.fullDepth(place.function().body())).isLessThan(10);
    }

    @Test
    @DisplayName("one hundred nested closures, loops or indexes of places are checked on a small stack")
    void checksNestedFlow() {
        final List<String> bodies = List.of(
                "let v = " + "|_: int| ".repeat(100) + "n; 0",
                "let v = " + "|| { ".repeat(60) + "n" + " }".repeat(60) + "; 0",
                "loop { ".repeat(60) + "break; " + "}; ".repeat(60).replace("};", "break; };") + "0",
                "while c { ".repeat(60) + "}".repeat(60) + " 0",
                "for i in 0..n { ".repeat(60) + "}".repeat(60) + " 0",
                "let mut v = l; " + "v[{ ".repeat(50) + "v[0] = 1; " + "0 }] = 1; ".repeat(50) + "0");
        for (final String body : bodies) {
            final CheckSupport.Outcome outcome = check("n: int, c: boolean, l: List<int>", "int", body);

            assertThat(outcome.errors()).as(body).isSubsetOf("XINI2118").hasSizeLessThanOrEqualTo(1);
            assertThat(CheckSupport.fullDepth(outcome.function().body())).as(body)
                    .isLessThanOrEqualTo(TypeChecker.MAX_DEPTH + 2);
        }
    }

    @Test
    @Timeout(value = HANG_SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    @DisplayName("a local read through one hundred closures is captured by each of them in bounded time")
    void capturesThroughManyClosures() {
        final StringBuilder names = new StringBuilder();
        for (int index = 0; index < 200; index++) {
            names.append("let x").append(index).append(" = n; ");
        }
        final StringBuilder reads = new StringBuilder("0");
        for (int index = 0; index < 200; index++) {
            reads.append("; x").append(index);
        }
        final CheckSupport.Prepared prepared = CheckSupport.prepare(CheckSupport.wrap("", "n: int", "int",
                names + "let f = " + "|| { ".repeat(100) + reads + " }".repeat(100) + "; 0"), CheckSupport.NAME,
                Budget.builder().build());
        final long started = THREADS.getCurrentThreadCpuTime();
        final CheckSupport.Outcome outcome = CheckSupport.check(prepared);

        assertThat(outcome.errors()).isEmpty();
        assertThat((THREADS.getCurrentThreadCpuTime() - started) / 1_000_000L).as("milliseconds").isLessThan(2_000L);
    }

    @Test
    @Timeout(value = HANG_SECONDS, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    @DisplayName("a tuple doubled thirty times is one XINI2300 and is checked in bounded time")
    void boundsTypeGrowth() {
        final StringBuilder text = new StringBuilder("let a0 = (n, n);");
        for (int index = 1; index <= 30; index++) {
            text.append(" let a").append(index).append(" = (a").append(index - 1).append(", a").append(index - 1)
                    .append(");");
        }
        final CheckSupport.Prepared prepared = CheckSupport.prepare(CheckSupport.wrap("", "n: int", "int",
                text + " 0"), CheckSupport.NAME, Budget.builder().build());
        final long started = THREADS.getCurrentThreadCpuTime();
        final CheckSupport.Outcome outcome = CheckSupport.check(prepared);

        assertThat(outcome.errors()).containsExactly("XINI2300");
        assertThat((THREADS.getCurrentThreadCpuTime() - started) / 1_000_000L).as("milliseconds").isLessThan(2_000L);
    }

    @Test
    @DisplayName("an empty map at the depth limit is never both XINI2118 and XINI2304")
    void reportsTheDepthOfAnEmptyMapOnly() {
        for (int count = 245; count <= 262; count++) {
            final CheckSupport.Outcome outcome = check("", "int", "let q = [] == " + "- ".repeat(count) + "[:]; 0");

            assertThat(outcome.errors().contains("XINI2118") && outcome.errors().contains("XINI2304"))
                    .as("prefix of %d: %s", count, outcome.errors()).isFalse();
        }
    }

    @Test
    @DisplayName("patterns and matches nested up to the parser's limit are checked on a small stack")
    void checksNestedPatterns() {
        final String declarations = "struct Link { next: Link? }";
        final List<String> bodies = List.of(
                "match n { " + "(".repeat(60) + "a" + ", _)".repeat(60) + " => 1, _ => 2 }",
                "match l { " + "Link { next: Some(".repeat(50) + "_" + ") }".repeat(50) + " => 1, _ => 2 }",
                "let " + "Link { next: Some(".repeat(50) + "Link { next }" + ") }".repeat(50) + " = l; 0",
                "let g = |" + "Link { next: Some(".repeat(50) + "Link { next }" + ") }".repeat(50) + ": Link| 1; 0",
                "match n { _ => ".repeat(100) + "n" + " }".repeat(100),
                "if let _ = n { ".repeat(60) + "n" + " } else { 0 }".repeat(60),
                "for (a, _) in t { ".repeat(60) + "}".repeat(60) + " 0",
                "let g = " + "|(a, _): (int, int)| ".repeat(100) + "n; 0");
        for (final String body : bodies) {
            final CheckSupport.Outcome outcome = checkWith(declarations, "n: int, l: Link, t: List<(int, int)>",
                    "int", body);

            assertThat(outcome.errors()).as(body).doesNotContain("BUG", "XINI2201", "XINI2304", "XINI2401")
                    .filteredOn(code -> code.equals("XINI2118")).hasSizeLessThanOrEqualTo(1);
            assertThat(CheckSupport.fullDepth(outcome.function().body())).as(body)
                    .isLessThanOrEqualTo(TypeChecker.MAX_DEPTH + 2);
        }
    }

    @Test
    @DisplayName("alternatives in the thousands are one level")
    void acceptsManyAlternatives() {
        final StringBuilder text = new StringBuilder("match n { 0");
        for (int index = 1; index < 2_000; index++) {
            text.append(" | ").append(index);
        }
        final CheckSupport.Outcome outcome = check("n: int", "int", text + " => 1, _ => 2 }");

        assertThat(outcome.codes()).isEmpty();
        assertThat(CheckSupport.fullDepth(outcome.function().body())).isLessThan(12);
    }
}
