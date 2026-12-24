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

import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.HirStmt;
import de.splatgames.aether.xini.script.hir.LocalId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies blocks, {@code let}, assignment, {@code if}, {@code return} and the lints that belong to them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeCheckerBlockTest {

    @Test
    @DisplayName("all branches of an if have one type, and the literal of the first adapts to the later one")
    void joinsBranches() {
        final CheckSupport.Outcome outcome = CheckSupport.body("c: boolean", "long",
                "if c { 1 } else { 2L }");
        final HirExpr.If conditional = (HirExpr.If) CheckSupport.tail(outcome);

        assertThat(outcome.codes()).isEmpty();
        assertThat(conditional.type().name()).isEqualTo("long");
        assertThat(CheckSupport.show(conditional.branches().getFirst().block().tail())).isEqualTo("long:1");
    }

    @Test
    @DisplayName("an if without an expectation is typed by its first block that is not never")
    void infersBranchType() {
        final CheckSupport.Outcome outcome = CheckSupport.body("c: boolean", "long",
                "let r = if c { 1 } else { 2L }; r");

        assertThat(outcome.codes()).isEmpty();
        assertThat(CheckSupport.show(((HirExpr.If) CheckSupport.letValue(outcome, 0)).otherwise().tail()))
                .isEqualTo("long:2");
    }

    @Test
    @DisplayName("branches of different types are XINI2301 at the value of the later block")
    void reportsIncompatibleBranches() {
        final CheckSupport.Outcome outcome = CheckSupport.body("c: boolean", "int",
                "if c { 1 } else { \"a\" }");

        assertThat(outcome.codes()).containsExactly("XINI2301");
        assertThat(outcome.first("XINI2301").message()).isEqualTo("expected `int`, but this is `string`");
        assertThat(outcome.first("XINI2301").line()).isEqualTo(7);
        assertThat(outcome.first("XINI2301").column()).isEqualTo(20);
    }

    @Test
    @DisplayName("an incompatible later branch without an expectation names the type of the first block")
    void reportsIncompatibleInferredBranches() {
        final CheckSupport.Outcome outcome = CheckSupport.body("c: boolean", "int",
                "let r = if c { 1 } else { \"a\" }; 0");

        assertThat(outcome.errors()).containsExactly("XINI2301");
        assertThat(outcome.first("XINI2301").message()).isEqualTo("expected `int`, but this is `string`");
    }

    @Test
    @DisplayName("a condition that is not a boolean is XINI2313")
    void reportsNonBooleanCondition() {
        final CheckSupport.Outcome outcome = CheckSupport.body("n: int", "int", "if n { 1 } else { 2 }");
        final CheckSupport.Outcome literal = CheckSupport.body("", "int", "if 1 { 1 } else { 2 }");

        assertThat(outcome.codes()).containsExactly("XINI2313");
        assertThat(outcome.first("XINI2313").message()).isEqualTo("expected `boolean`, but this is `int`");
        assertThat(literal.codes()).containsExactly("XINI2313");
    }

    @Test
    @DisplayName("an if without else is the unit type and its block must be the unit type")
    void checksIfWithoutElse() {
        final CheckSupport.Outcome outcome = CheckSupport.body("c: boolean", "()", "if c { 1 }");
        final CheckSupport.Outcome unit = CheckSupport.body("c: boolean", "()", "if c { let a = 1; a; }");

        assertThat(outcome.codes()).containsExactly("XINI2301");
        assertThat(outcome.first("XINI2301").message()).isEqualTo("expected no value, but this is `int`");
        assertThat(unit.errors()).isEmpty();
        assertThat(CheckSupport.tail(unit).type().name()).isEqualTo("()");
    }

    @Test
    @DisplayName("an else-if chain is one flat if with one branch per condition")
    void keepsChainsFlat() {
        final CheckSupport.Outcome outcome = CheckSupport.body("a: boolean, b: boolean", "int",
                "if a { 1 } else if b { 2 } else if a { 3 } else { 4 }");
        final HirExpr.If conditional = (HirExpr.If) CheckSupport.tail(outcome);

        assertThat(outcome.codes()).isEmpty();
        assertThat(conditional.branches()).hasSize(3);
        assertThat(CheckSupport.show(conditional.otherwise().tail())).isEqualTo("int:4");
    }

    @Test
    @DisplayName("returns in every branch make the if never and need no tail")
    void ignoresNeverBranches() {
        final CheckSupport.Outcome outcome = CheckSupport.body("c: boolean", "int",
                "if c { return 1; } else { return 2; }");
        final CheckSupport.Outcome mixed = CheckSupport.body("c: boolean", "int",
                "if c { return 1; } else { 2 }");

        assertThat(outcome.codes()).isEmpty();
        assertThat(CheckSupport.tail(outcome).type().name()).isEqualTo("never");
        assertThat(mixed.codes()).isEmpty();
        assertThat(CheckSupport.tail(mixed).type().name()).isEqualTo("int");
    }

    @Test
    @DisplayName("return is checked against the result type, and a block that ends in return is never")
    void checksReturn() {
        final CheckSupport.Outcome valid = CheckSupport.body("", "int", "return 1;");
        final CheckSupport.Outcome empty = CheckSupport.body("", "int", "");
        final CheckSupport.Outcome bare = CheckSupport.body("", "int", "return;");
        final CheckSupport.Outcome wrong = CheckSupport.body("", "int", "return \"a\";");
        final CheckSupport.Outcome unit = CheckSupport.body("", "()", "return;");

        assertThat(valid.codes()).isEmpty();
        assertThat(valid.function().body().type().name()).isEqualTo("never");
        assertThat(empty.codes()).containsExactly("XINI2325");
        assertThat(empty.first("XINI2325").message()).isEqualTo("missing return statement");
        assertThat(bare.codes()).containsExactly("XINI2301");
        assertThat(bare.first("XINI2301").line()).isEqualTo(7);
        assertThat(bare.first("XINI2301").column()).isEqualTo(2);
        assertThat(wrong.codes()).containsExactly("XINI2301");
        assertThat(unit.codes()).isEmpty();
    }

    @Test
    @DisplayName("an expression statement with a value is XINI2801, a unit or never statement is not")
    void lintsDiscardedValues() {
        final CheckSupport.Outcome outcome = CheckSupport.body("", "()", "{ let a = 1; a + 1; }");
        final CheckSupport.Outcome unit = CheckSupport.body("c: boolean", "()", "if c { } ; ()");
        final CheckSupport.Outcome diverging = CheckSupport.body("", "int", "return 1; ");

        assertThat(outcome.codes()).containsExactly("XINI2801");
        assertThat(outcome.first("XINI2801").message()).isEqualTo("this value is never used");
        assertThat(outcome.first("XINI2801").severity()).isEqualTo("WARNING");
        assertThat(unit.codes()).isEmpty();
        assertThat(diverging.codes()).isEmpty();
    }

    @Test
    @DisplayName("an unused local is XINI2801 unless it is a parameter or starts with an underscore")
    void lintsUnusedLocals() {
        final CheckSupport.Outcome unused = CheckSupport.body("p: int", "int", "let a = 1; 0");
        final CheckSupport.Outcome silent = CheckSupport.body("p: int", "int", "let _a = 1; let _ = 2; 0");

        assertThat(unused.codes()).containsExactly("XINI2801");
        assertThat(unused.first("XINI2801").message()).isEqualTo("variable `a` is never used");
        assertThat(silent.codes()).isEmpty();
        assertThat(CheckSupport.block(silent).statements()).hasSize(2);
        assertThat(((HirStmt.Let) CheckSupport.block(silent).statements().get(1)).local()).isNull();
    }

    @Test
    @DisplayName("assignment needs a let mut local and reports XINI2311 otherwise")
    void checksAssignment() {
        final CheckSupport.Outcome immutable = CheckSupport.body("", "int", "let x = 1; x = 2; x");
        final CheckSupport.Outcome mutable = CheckSupport.body("", "int", "let mut x = 1; x = 2; x");
        final CheckSupport.Outcome parameter = CheckSupport.body("p: int", "int", "p = 2; p");
        final CheckSupport.Outcome constant = CheckSupport.bodyWith("const LIMIT: int = 5;", "", "int",
                "LIMIT = 6; LIMIT");
        final CheckSupport.Outcome unknown = CheckSupport.body("", "int", "y = 1; 0");
        final CheckSupport.Outcome wrongType = CheckSupport.body("", "int", "let mut x = 1; x = \"a\"; x");

        assertThat(immutable.errors()).containsExactly("XINI2311");
        assertThat(immutable.first("XINI2311").message())
                .isEqualTo("`x` cannot be changed: it is declared without `mut`");
        assertThat(immutable.first("XINI2311").column()).isEqualTo(13);
        assertThat(CheckSupport.block(immutable).statements().get(1)).isInstanceOf(HirStmt.Expr.class);
        assertThat(mutable.codes()).isEmpty();
        assertThat(CheckSupport.block(mutable).statements().get(1)).isInstanceOf(HirStmt.Assign.class);
        assertThat(parameter.errors()).containsExactly("XINI2311");
        assertThat(constant.errors()).containsExactly("XINI2311");
        assertThat(unknown.errors()).containsExactly("XINI2201");
        assertThat(wrongType.errors()).containsExactly("XINI2301");
    }

    @Test
    @DisplayName("an assignment still checks its value, so names inside it are reported")
    void checksTheValueOfAFailedAssignment() {
        final CheckSupport.Outcome outcome = CheckSupport.body("", "int", "let x = 1; x = zzz; x");

        assertThat(outcome.errors()).containsExactly("XINI2311", "XINI2201");
    }

    @Test
    @DisplayName("shadowing in one block with another type is XINI2802, shadowing in an inner block is not")
    void lintsShadowing() {
        final CheckSupport.Outcome same = CheckSupport.body("", "int", "let x = 1; let x = \"a\"; 0");
        final CheckSupport.Outcome inner = CheckSupport.body("", "int", "let x = 1; { let x = \"a\"; x; } x");
        final CheckSupport.Outcome sameType = CheckSupport.body("", "int", "let x = 1; let x = 2; x");

        assertThat(same.codes()).contains("XINI2802");
        assertThat(same.first("XINI2802").message())
                .isEqualTo("`x` is shadowed with a different type in the same block");
        assertThat(inner.codes()).doesNotContain("XINI2802");
        assertThat(sameType.codes()).doesNotContain("XINI2802");
    }

    @Test
    @DisplayName("locals get unique ids in allocation order, parameters first, and shadowing gets a new id")
    void allocatesLocals() {
        final CheckSupport.Outcome outcome = CheckSupport.body("x: int, y: long", "int",
                "let x = x + 1; let z = x; { let z = 2; z } ; z");
        final HirStmt.Let first = (HirStmt.Let) CheckSupport.block(outcome).statements().get(0);
        final HirExpr.Binary sum = (HirExpr.Binary) first.value();

        assertThat(outcome.function().locals()).containsExactly(new LocalId(0, "x"), new LocalId(1, "y"),
                new LocalId(2, "x"), new LocalId(3, "z"), new LocalId(4, "z"));
        assertThat(outcome.function().parameters()).containsExactly(new LocalId(0, "x"), new LocalId(1, "y"));
        assertThat(((HirExpr.Local) sum.left()).local()).isEqualTo(new LocalId(0, "x"));
        assertThat(first.local()).isEqualTo(new LocalId(2, "x"));
    }

    @Test
    @DisplayName("a type annotation error is reported once by the annotation seam and poisons the local")
    void poisonsAfterAnnotationError() {
        final CheckSupport.Outcome outcome = CheckSupport.body("", "int", "let x: Foo = 1; x");

        assertThat(outcome.codes()).containsExactly("XINI2202");
    }

    @Test
    @DisplayName("an annotation that lowers to a list type is a list for the checker")
    void usesAnnotationTypes() {
        final CheckSupport.Outcome outcome = CheckSupport.body("l: List<int>", "int", "let k: List<int> = l; 0");

        assertThat(outcome.errors()).isEmpty();
        assertThat(((HirStmt.Let) CheckSupport.block(outcome).statements().getFirst()).value().type().name())
                .isEqualTo("List<int>");
    }

    @Test
    @DisplayName("a let initialiser is checked before the binding enters scope")
    void readsOuterBindingInInitialiser() {
        final CheckSupport.Outcome outcome = CheckSupport.body("x: int", "int", "let x = x + 1; x");

        assertThat(outcome.codes()).isEmpty();
    }

    @Test
    @DisplayName("an unknown name is XINI2201 with a suggestion, a type name used as a value is XINI2208")
    void reportsUnknownAndWrongKindNames() {
        final CheckSupport.Outcome unknown = CheckSupport.bodyWith("const LIMIT: int = 5;", "", "int", "LIMT");
        final CheckSupport.Outcome kind = CheckSupport.bodyWith("struct Point { x: int }", "", "int", "Point");

        assertThat(unknown.codes()).containsExactly("XINI2201");
        assertThat(unknown.first("XINI2201").message()).isEqualTo("`LIMT` is not defined");
        assertThat(kind.codes()).containsExactly("XINI2208");
        assertThat(kind.first("XINI2208").message()).isEqualTo("expected a value, found struct `Point`");
    }

    @Test
    @DisplayName("a const item is read with its declared type")
    void readsConstants() {
        final CheckSupport.Outcome outcome = CheckSupport.bodyWith("const LIMIT: u16 = 5;", "", "u16", "LIMIT");

        assertThat(outcome.codes()).isEmpty();
        assertThat(CheckSupport.tail(outcome)).isInstanceOf(HirExpr.Constant.class);
        assertThat(CheckSupport.tail(outcome).type().name()).isEqualTo("u16");
    }
}
