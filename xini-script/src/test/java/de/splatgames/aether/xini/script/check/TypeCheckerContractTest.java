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
import de.splatgames.aether.nodes.analysis.unify.Expectation;
import de.splatgames.aether.nodes.control.Budget;
import de.splatgames.aether.nodes.control.BudgetExceededException;
import de.splatgames.aether.nodes.control.BudgetLimits;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.control.CancellationSource;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirFunction;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the contract of the checker's entry points: one body per instance, argument checks, determinism, the tree
 * invariants, budget and cancellation, the diagnostic cap and the entry for bodies that are not functions.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeCheckerContractTest {
    private static final String SOURCE = CheckSupport.wrap("", "n: int", "int",
            "let a = 1; let b = a + 2; if n > b { n } else { b * 2 }");

    @Test
    @DisplayName("a second body on one checker is an illegal state")
    void checksOneBody() {
        final CheckSupport.Prepared prepared = CheckSupport.prepare(SOURCE, CheckSupport.NAME,
                Budget.builder().build());
        final TypeChecker checker = TypeChecker.create(prepared.environment());

        checker.checkFunction(prepared.item(), prepared.declaration());

        assertThatThrownBy(() -> checker.checkFunction(prepared.item(), prepared.declaration()))
                .isInstanceOf(IllegalStateException.class).hasMessage("a type checker checks one body");
        assertThatThrownBy(() -> checker.checkBody(BodyKind.VALUE, List.of(), null, Span.of(0, 0, 1),
                Expectation.infer()))
                .isInstanceOf(IllegalStateException.class).hasMessage("a type checker checks one body");
    }

    @Test
    @DisplayName("an item that is not a function, or of another file, is an illegal argument")
    void rejectsForeignItems() {
        final CheckSupport.Prepared prepared = CheckSupport.prepare(SOURCE, CheckSupport.NAME,
                Budget.builder().build());
        final XiniSymbol.Item constant = new XiniSymbol.Item(Name.of("LIMIT"), ItemKind.CONST,
                prepared.item().file());
        final XiniSymbol.Item foreign = new XiniSymbol.Item(Name.of("t"), ItemKind.FN,
                ResourceId.parse("mem:/other.xini"));

        assertThatThrownBy(() -> TypeChecker.create(prepared.environment())
                .checkFunction(constant, prepared.declaration())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TypeChecker.create(prepared.environment())
                .checkFunction(foreign, prepared.declaration())).isInstanceOf(IllegalArgumentException.class);
        assertThat(prepared.reported()).isEmpty();
    }

    @Test
    @DisplayName("null arguments are rejected by name")
    void rejectsNulls() {
        final CheckSupport.Prepared prepared = CheckSupport.prepare(SOURCE, CheckSupport.NAME,
                Budget.builder().build());

        assertThatThrownBy(() -> TypeChecker.create(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("environment");
        assertThatThrownBy(() -> TypeChecker.create(prepared.environment())
                .checkFunction(null, prepared.declaration())).isInstanceOf(NullPointerException.class)
                .hasMessage("function");
        assertThatThrownBy(() -> TypeChecker.create(prepared.environment())
                .checkFunction(prepared.item(), null)).isInstanceOf(NullPointerException.class)
                .hasMessage("declaration");
        assertThatThrownBy(() -> TypeChecker.create(prepared.environment())
                .checkBody(BodyKind.VALUE, null, null, Span.of(0, 0, 1), Expectation.infer()))
                .isInstanceOf(NullPointerException.class).hasMessage("statements");
        assertThatThrownBy(() -> TypeChecker.create(prepared.environment())
                .checkBody(BodyKind.VALUE, List.of(), null, null, Expectation.infer()))
                .isInstanceOf(NullPointerException.class).hasMessage("span");
        assertThatThrownBy(() -> TypeChecker.create(prepared.environment())
                .checkBody(BodyKind.VALUE, List.of(), null, Span.of(0, 0, 1), null))
                .isInstanceOf(NullPointerException.class).hasMessage("expected");
        assertThatThrownBy(() -> CheckEnvironment.of(null, null, null, null, null, null, null))
                .isInstanceOf(NullPointerException.class).hasMessage("file");
    }

    @Test
    @DisplayName("two checks of one body give equal trees, equal hashes and the same diagnostics in order")
    void isDeterministic() {
        final String source = CheckSupport.wrap("", "n: int, c: boolean", "int",
                "let a = 1; let mut b = a + 2L; b = \"x\"; let a = 2.5; let xs = [a, [], (1, None)];"
                        + " let m = [:]; let t = \"\\{xs}\\{m}\"; let mut l = []; l.push(min(1, 2L));"
                        + " let w = l.map(|i| i.to<int>()).sum(); if c { n } else { 1.5 }");
        final CheckSupport.Outcome first = CheckSupport.run(source, CheckSupport.NAME);
        final CheckSupport.Outcome second = CheckSupport.run(source, CheckSupport.NAME);

        assertThat(first.diagnostics()).isNotEmpty().isEqualTo(second.diagnostics());
        assertThat(first.function()).isEqualTo(second.function()).hasSameHashCodeAs(second.function());
        assertThat(first.function().toString()).isEqualTo(second.function().toString());
    }

    @Test
    @DisplayName("no node of a checked tree has a variable type, and a node with an error type has a diagnostic")
    void resolvesEveryType() {
        final String[] bodies = {
            "let a = 1; let b = 2.5; let c = a; if n > 0 { a } else { c }",
            "let x = 1 + 2 + 3; let y = x << 2; -y",
            "let f = if n > 0 { 1 } else { 2 }; f",
            "let z = (1); z",
            "1 << 2",
            "{ 1 }",
            "let xs = [[], [1]]; let m = [1: None, 2: Some(1.5)]; let t = (1, Ok(2)); 0",
            "let t = (nope, 1); let u = [nope, None]; t.0 ?? 1",
            "let s = \"a\\{1}\\{[1]}\"; let o = None ?? 1; o",
            "let f = |x| x + 1; let g = |y| f(y); g(2)",
            "let f = |x| x; 0",
            "let f = |x| nope(x); 0",
            "let v = loop { if n > 0 { break []; } break [1]; }; 0",
            "let v = loop { break nope; }; 0",
            "let f = || { let a = Ok(1)?; Ok(a) }; 0",
            "let f = || nope?; for x in nope { let y = x; } 0",
            "let mut v = []; v[0] = 1; 0",
            "let mut v = [1]; v[nope] += 2; v.x = []; 0",
            "return 3;"};
        for (final String body : bodies) {
            final CheckSupport.Outcome outcome = CheckSupport.body("n: int", "int", body);
            for (final HirExpr node : CheckSupport.nodes(outcome.function().body())) {
                assertThat(node.type().isResolved()).as(body + " :: " + node).isTrue();
                assertThat(node.type().form()).isNotEqualTo(CheckType.Form.VARIABLE);
                if (node.type().hasError()) {
                    assertThat(outcome.errors()).as(body).isNotEmpty();
                }
            }
        }
    }

    @Test
    @DisplayName("a tree keeps its depth far below the limit for ordinary code")
    void boundsDepthOfOrdinaryBodies() {
        final CheckSupport.Outcome outcome = CheckSupport.body("n: int", "int",
                "let a = n + 1; if a > 2 { a * 3 } else { a - 1 }");

        assertThat(CheckSupport.depth(outcome.function().body())).isLessThan(TypeChecker.MAX_DEPTH);
    }

    @Test
    @DisplayName("a budget that is too small ends the check with a budget exception")
    void stopsAtBudget() {
        final StringBuilder body = new StringBuilder("0");
        for (int index = 0; index < 100; index++) {
            body.append(" + 1");
        }
        final Budget small = Budget.builder().limits(BudgetLimits.defaults().withMaxSteps(10)).build();
        final CheckSupport.Prepared prepared = CheckSupport.prepare(CheckSupport.wrap("", "", "int",
                body.toString()), CheckSupport.NAME, small);

        assertThatThrownBy(() -> TypeChecker.create(prepared.environment())
                .checkFunction(prepared.item(), prepared.declaration()))
                .isInstanceOf(BudgetExceededException.class);
    }

    @Test
    @DisplayName("a budget ends the check inside every form of data expression")
    void stopsAtBudgetInsideData() {
        final String declarations = "struct Point { x: int } enum Sink { File(int) }"
                + " impl Point { fn read(self) -> int = 1; }";
        final List<String> parts = List.of("[1]", "[1: 2]", "(1, 2)", "Some(1)", "Point { x: 1 }", "Sink::File(1)",
                "Point { x: 1 }.x", "[1][0]", "None ?? 1", "\"a\\{1}\"",
                "|x: int| x", "(|| 1)()", "Point { x: 1 }.read()", "loop { break 1; }", "Some(1)?",
                "{ while true { } }", "{ for i in 0..1 { } }", "{ let mut a = [1]; a[0] = 1; }");
        for (final String part : parts) {
            final Budget small = Budget.builder().limits(BudgetLimits.defaults().withMaxSteps(60)).build();
            final CheckSupport.Prepared prepared = CheckSupport.prepare(CheckSupport.wrap(declarations, "", "int",
                    "[" + (part + ", ").repeat(100) + "]; 0"), CheckSupport.NAME, small);

            assertThatThrownBy(() -> TypeChecker.create(prepared.environment())
                    .checkFunction(prepared.item(), prepared.declaration())).as(part)
                    .isInstanceOf(BudgetExceededException.class);
        }
    }

    @Test
    @DisplayName("a cancelled token ends the check with a cancellation exception within one check interval")
    void stopsWhenCancelled() {
        final StringBuilder body = new StringBuilder();
        for (int index = 0; index < 3_000; index++) {
            body.append("let a").append(index).append(" = ").append(index).append(";\n");
        }
        body.append("0");
        final CancellationSource source = CancellationSource.create();
        source.cancel();
        final Budget budget = Budget.builder().cancellation(source.token()).build();
        final CheckSupport.Prepared prepared = CheckSupport.prepare(CheckSupport.wrap("", "", "int",
                body.toString()), CheckSupport.NAME, budget);

        assertThatThrownBy(() -> TypeChecker.create(prepared.environment())
                .checkFunction(prepared.item(), prepared.declaration()))
                .isInstanceOf(CancelledException.class);
    }

    @Test
    @DisplayName("only the first 4096 diagnostics of one checker are reported")
    void capsDiagnostics() {
        final StringBuilder body = new StringBuilder();
        for (int index = 0; index < 5_000; index++) {
            body.append("let a: int = \"x\";\n");
        }
        body.append("0");
        final CheckSupport.Outcome outcome = CheckSupport.body("", "int", body.toString());

        assertThat(outcome.diagnostics()).hasSize(TypeChecker.MAX_DIAGNOSTICS);
        assertThat(outcome.codes()).containsOnly("XINI2301");
        assertThat(TypeChecker.MAX_DIAGNOSTICS).isEqualTo(4_096);
    }

    @Test
    @DisplayName("a host value never reaches a message, whatever the mismatch")
    void keepsHostValuesOutOfMessages() {
        final String marker = "xini-private-host-value-7e314ec6";
        final String header = "#define TOKEN '" + marker + "'\n#define LIMIT 70000\n";
        final CheckSupport.Outcome outcome = CheckSupport.run(CheckSupport.wrapWithHeader(header, "", "int",
                "let a: int = TOKEN; let b: u8 = LIMIT; let c = TOKEN + 1; let d = LIMIT + TOKEN;"
                        + " let e = [LIMIT, TOKEN]; let f: int = \"\\{TOKEN}" + marker + "\"; let g = TOKEN.\"\\{LIMIT}"
                        + marker + "\"; let mut h = TOKEN; h[0] = 1; h.x = LIMIT; let i = TOKEN?;"
                        + " let j = || LIMIT()?; for k in TOKEN { } for k in 0..TOKEN { } a"), CheckSupport.NAME);

        assertThat(outcome.errors()).isNotEmpty();
        assertThat(outcome.diagnostics()).allSatisfy(item -> assertThat(item.message())
                .doesNotContain(marker).doesNotContain("70000"));
    }

    @Test
    @DisplayName("a body that is not a function is checked with an expectation and its own locals")
    void checksBodies() {
        final CheckSupport.Prepared prepared = CheckSupport.prepare(CheckSupport.wrap("", "", "int",
                "let a: long = 40; a + 2"), CheckSupport.NAME, Budget.builder().build());
        final CheckedBody body = TypeChecker.create(prepared.environment()).checkBody(
                BodyKind.VALUE, prepared.declaration().block().statements(), prepared.declaration().block().tail(),
                prepared.declaration().block().syntax().span(), Expectation.check(CheckType.LONG));

        assertThat(prepared.reported()).isEmpty();
        assertThat(body.type().name()).isEqualTo("long");
        assertThat(body.locals()).hasSize(1);
        assertThat(CheckSupport.show(((HirExpr.Binary) body.body().tail()).right())).isEqualTo("long:2");
    }

    @Test
    @DisplayName("a missing tail and a return inside a body give poison without a diagnostic of the checker")
    void poisonsMissingTails() {
        final CheckSupport.Prepared noTail = CheckSupport.prepare(CheckSupport.wrap("", "", "int",
                "let a = 1;"), CheckSupport.NAME, Budget.builder().build());
        final CheckedBody missing = TypeChecker.create(noTail.environment()).checkBody(
                BodyKind.VALUE, noTail.declaration().block().statements(), null,
                noTail.declaration().block().syntax().span(),
                Expectation.infer());
        final CheckSupport.Prepared returning = CheckSupport.prepare(CheckSupport.wrap("", "", "int",
                "return 1;"), CheckSupport.NAME, Budget.builder().build());
        final CheckedBody returned = TypeChecker.create(returning.environment()).checkBody(
                BodyKind.VALUE, returning.declaration().block().statements(), null,
                returning.declaration().block().syntax().span(), Expectation.infer());

        assertThat(missing.body().tail()).isInstanceOf(HirExpr.Error.class);
        assertThat(noTail.reported().stream().map(CheckSupport.Reported::code).toList())
                .doesNotContain("XINI2301", "BUG");
        assertThat(returned.body().statements()).hasSize(1);
        assertThat(returning.reported()).isEmpty();
    }

    @Test
    @DisplayName("a function without a signature in the type table is checked with error types and no diagnostics")
    void poisonsFunctionsWithoutSignature() {
        final CheckSupport.Prepared prepared = CheckSupport.prepare(SOURCE, CheckSupport.NAME,
                Budget.builder().build());
        final XiniSymbol.Item ghost = new XiniSymbol.Item(Name.of("ghost"), ItemKind.FN, prepared.item().file());

        final HirFunction function = TypeChecker.create(prepared.environment())
                .checkFunction(ghost, prepared.declaration());

        assertThat(function.signature().name()).isEqualTo("ghost");
        assertThat(function.signature().result()).isEqualTo(CheckType.ERROR);
        assertThat(function.signature().parameterTypes()).containsExactly(CheckType.ERROR);
        assertThat(function.parameters()).containsExactly(new LocalId(0, "n"));
        assertThat(prepared.reported()).isEmpty();
    }

    @Test
    @DisplayName("an environment names its file and nothing else in its description")
    void describesTheEnvironment() {
        final CheckSupport.Prepared prepared = CheckSupport.prepare(SOURCE, CheckSupport.NAME,
                Budget.builder().build());

        assertThat(prepared.environment().toString()).startsWith("CheckEnvironment[file=").endsWith("]");
        assertThat(prepared.environment().file()).isEqualTo(prepared.item().file());
        assertThat(prepared.environment().budget()).isNotNull();
        assertThat(prepared.environment().diagnostics()).isSameAs(prepared.diagnostics());
        assertThat(prepared.environment().annotations()).isNotNull();
        assertThat(prepared.environment().scopes()).isNotNull();
        assertThat(prepared.environment().symbols()).isNotNull();
        assertThat(prepared.environment().types()).isNotNull();
    }

    @Test
    @Timeout(60)
    @DisplayName("two checkers on two threads with their own environments are independent")
    void runsIndependentlyOnTwoThreads() throws InterruptedException {
        final List<HirFunction> results = new ArrayList<>();
        final AtomicReference<Throwable> failure = new AtomicReference<>();
        final List<Thread> threads = new ArrayList<>();
        for (int index = 0; index < 2; index++) {
            threads.add(new Thread(() -> {
                try {
                    final HirFunction function = CheckSupport.run(SOURCE, CheckSupport.NAME).function();
                    synchronized (results) {
                        results.add(function);
                    }
                } catch (final RuntimeException | AssertionError error) {
                    failure.set(error);
                }
            }));
        }
        threads.forEach(Thread::start);
        for (final Thread thread : threads) {
            thread.join(60_000);
            assertThat(thread.isAlive()).isFalse();
        }

        assertThat(failure.get()).isNull();
        assertThat(results).hasSize(2);
        assertThat(results.get(0)).isEqualTo(results.get(1));
    }
}
