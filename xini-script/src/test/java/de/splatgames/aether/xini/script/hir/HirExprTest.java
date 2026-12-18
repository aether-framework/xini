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

package de.splatgames.aether.xini.script.hir;

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.condition.SymbolType;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.BuiltinSignature;
import de.splatgames.aether.xini.script.type.BuiltinSignatures;
import de.splatgames.aether.xini.script.type.CapabilityFunction;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the constructor contracts, the fixed types and the structural equality of the expression records.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HirExprTest {
    private static final ResourceId FILE = ResourceId.parse("mem:/app.xini");
    private static final Span SPAN = Span.of(0, 0, 1);
    private static final Span OTHER = Span.of(0, 2, 3);

    @NotNull
    private static XiniSymbol.Item item(@NotNull final String name, @NotNull final ItemKind kind) {
        return new XiniSymbol.Item(Name.of(name), kind, FILE);
    }

    @Test
    @DisplayName("a literal needs an atom type and a value of exactly that atom")
    void validatesLiterals() {
        final XiniValue.Int three = XiniValue.of(3);

        assertThat(new HirExpr.Literal(three, CheckType.INT, SPAN).type()).isEqualTo(CheckType.INT);
        assertThatThrownBy(() -> new HirExpr.Literal(three, CheckType.LONG, SPAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirExpr.Literal(three, CheckType.UNIT, SPAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirExpr.Literal(three, CheckType.listOf(CheckType.INT), SPAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirExpr.Literal(null, CheckType.INT, SPAN))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("unit, return and error nodes have their fixed types")
    void fixesTypes() {
        assertThat(new HirExpr.Unit(SPAN).type()).isEqualTo(CheckType.UNIT);
        assertThat(new HirExpr.Return(null, SPAN).type()).isEqualTo(CheckType.NEVER);
        assertThat(new HirExpr.Error(SPAN).type()).isEqualTo(CheckType.ERROR);
        assertThat(new HirExpr.Return(new HirExpr.Unit(SPAN), SPAN).value()).isEqualTo(new HirExpr.Unit(SPAN));
    }

    @Test
    @DisplayName("a constant names a const item and a call names an fn item")
    void validatesItemKinds() {
        assertThat(new HirExpr.Constant(item("LIMIT", ItemKind.CONST), CheckType.INT, SPAN).item().name().text())
                .isEqualTo("LIMIT");
        assertThatThrownBy(() -> new HirExpr.Constant(item("f", ItemKind.FN), CheckType.INT, SPAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new HirExpr.Call(item("f", ItemKind.FN), List.of(), CheckType.INT, SPAN).arguments()).isEmpty();
        assertThatThrownBy(() -> new HirExpr.Call(item("LIMIT", ItemKind.CONST), List.of(), CheckType.INT, SPAN))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a host call names an extern fn item, copies its arguments and has no null part")
    void validatesHostCalls() {
        final XiniSymbol.Item function = item("f", ItemKind.EXTERN_FN);
        final List<HirExpr> arguments = new ArrayList<>(List.of(new HirExpr.Unit(SPAN)));
        final HirExpr.CallHost call = new HirExpr.CallHost(function, arguments, true, CheckType.INT, SPAN);
        arguments.clear();

        assertThat(call.arguments()).containsExactly(new HirExpr.Unit(SPAN));
        assertThat(call.isVolatile()).isTrue();
        assertThat(call.type()).isEqualTo(CheckType.INT);
        assertThatThrownBy(() -> call.arguments().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> new HirExpr.CallHost(item("f", ItemKind.FN), List.of(), false, CheckType.INT, SPAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirExpr.CallHost(null, List.of(), false, CheckType.INT, SPAN))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirExpr.CallHost(function, null, false, CheckType.INT, SPAN))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirExpr.CallHost(function, List.of(), false, null, SPAN))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirExpr.CallHost(function, List.of(), false, CheckType.INT, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a capability call copies its arguments, and a read of the environment names one literal")
    void validatesCapabilityCalls() {
        final HirExpr name = new HirExpr.Literal(XiniValue.of("HOME"), CheckType.STRING, SPAN);
        final CheckType text = CheckType.optionalOf(CheckType.STRING);
        final List<HirExpr> arguments = new ArrayList<>(List.of(name));
        final HirExpr.CallCapability call = new HirExpr.CallCapability(CapabilityFunction.ENV_GET, arguments, text,
                SPAN);
        arguments.clear();

        assertThat(call.arguments()).containsExactly(name);
        assertThatThrownBy(() -> call.arguments().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThat(new HirExpr.CallCapability(CapabilityFunction.CLOCK_UNIX_MILLIS, List.of(), CheckType.LONG, SPAN)
                .arguments()).isEmpty();
        for (final List<HirExpr> wrong : List.<List<HirExpr>>of(List.of(), List.of(name, name),
                List.of(new HirExpr.Unit(SPAN)),
                List.of(new HirExpr.Literal(XiniValue.of(1), CheckType.INT, SPAN)))) {
            assertThatThrownBy(() -> new HirExpr.CallCapability(CapabilityFunction.ENV_GET, wrong, text, SPAN))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> new HirExpr.CallCapability(null, List.of(), text, SPAN))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirExpr.CallCapability(CapabilityFunction.CLOCK_NOW, null, text, SPAN))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirExpr.CallCapability(CapabilityFunction.CLOCK_NOW, List.of(), null, SPAN))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirExpr.CallCapability(CapabilityFunction.CLOCK_NOW, List.of(), text, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a symbol node needs an atom type and a value of exactly that atom")
    void validatesSymbols() {
        final XiniSymbol.Constant symbol = new XiniSymbol.Constant(Name.of("PORT"), SymbolType.LONG,
                XiniSymbols.Origin.FILE, FILE);

        assertThat(new HirExpr.Symbol(symbol, XiniValue.of(8080), CheckType.INT, SPAN).value())
                .isEqualTo(XiniValue.of(8080));
        assertThatThrownBy(() -> new HirExpr.Symbol(symbol, XiniValue.of(8080), CheckType.LONG, SPAN))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("an if needs a branch and copies its lists")
    void validatesIf() {
        final HirExpr.Block block = new HirExpr.Block(List.of(), null, CheckType.UNIT, SPAN);
        final HirExpr condition = new HirExpr.Literal(XiniValue.of(true), CheckType.BOOLEAN, SPAN);
        final List<HirExpr.If.Branch> branches = new ArrayList<>(List.of(new HirExpr.If.Branch(condition, block)));
        final HirExpr.If conditional = new HirExpr.If(branches, null, CheckType.UNIT, SPAN);
        branches.clear();

        assertThat(conditional.branches()).hasSize(1);
        assertThatThrownBy(() -> new HirExpr.If(List.of(), null, CheckType.UNIT, SPAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> conditional.branches().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("a block and a call copy their lists")
    void copiesLists() {
        final List<HirStmt> statements = new ArrayList<>();
        statements.add(new HirStmt.Expr(new HirExpr.Unit(SPAN), SPAN));
        final HirExpr.Block block = new HirExpr.Block(statements, null, CheckType.UNIT, SPAN);
        statements.clear();
        final List<HirExpr> arguments = new ArrayList<>(List.of(new HirExpr.Unit(SPAN)));
        final HirExpr.Call call = new HirExpr.Call(item("f", ItemKind.FN), arguments, CheckType.UNIT, SPAN);
        arguments.clear();

        assertThat(block.statements()).hasSize(1);
        assertThat(call.arguments()).hasSize(1);
    }

    @Test
    @DisplayName("nodes compare structurally with their spans")
    void comparesStructurally() {
        final HirExpr first = new HirExpr.Unary(UnaryOperator.NEGATE,
                new HirExpr.Literal(XiniValue.of(1), CheckType.INT, SPAN), CheckType.INT, SPAN);
        final HirExpr same = new HirExpr.Unary(UnaryOperator.NEGATE,
                new HirExpr.Literal(XiniValue.of(1), CheckType.INT, SPAN), CheckType.INT, SPAN);
        final HirExpr moved = new HirExpr.Unary(UnaryOperator.NEGATE,
                new HirExpr.Literal(XiniValue.of(1), CheckType.INT, SPAN), CheckType.INT, OTHER);

        assertThat(first).isEqualTo(same).hasSameHashCodeAs(same).isNotEqualTo(moved);
    }

    @Test
    @DisplayName("nodes that differ only in a deep operand hash apart")
    void hashesDeepStructure() {
        HirExpr left = new HirExpr.Local(new LocalId(0, "x"), CheckType.INT, SPAN);
        HirExpr right = new HirExpr.Local(new LocalId(1, "x"), CheckType.INT, SPAN);
        for (int level = 0; level < 20; level++) {
            left = new HirExpr.Unary(UnaryOperator.NEGATE, left, CheckType.INT, SPAN);
            right = new HirExpr.Unary(UnaryOperator.NEGATE, right, CheckType.INT, SPAN);
        }

        assertThat(left).isNotEqualTo(right);
        assertThat(left.hashCode()).isNotEqualTo(right.hashCode());
    }

    @Test
    @DisplayName("data nodes copy their lists and reject null parts")
    void copiesDataLists() {
        final HirExpr one = new HirExpr.Literal(XiniValue.of(1), CheckType.INT, SPAN);
        final List<HirExpr> parts = new ArrayList<>(List.of(one, one));
        final HirExpr.ListOf list = new HirExpr.ListOf(parts, CheckType.listOf(CheckType.INT), SPAN);
        final HirExpr.TupleOf tuple = new HirExpr.TupleOf(parts,
                CheckType.tupleOf(List.of(CheckType.INT, CheckType.INT)), SPAN);
        final HirExpr.Interpolation template = new HirExpr.Interpolation(parts, SPAN);
        final List<HirExpr.MapOf.Entry> entries = new ArrayList<>(List.of(new HirExpr.MapOf.Entry(one, one)));
        final HirExpr.MapOf map = new HirExpr.MapOf(entries, CheckType.mapOf(CheckType.INT, CheckType.INT), SPAN);
        parts.clear();
        entries.clear();

        assertThat(list.elements()).containsExactly(one, one);
        assertThat(tuple.elements()).containsExactly(one, one);
        assertThat(template.parts()).containsExactly(one, one);
        assertThat(template.type()).isEqualTo(CheckType.STRING);
        assertThat(map.entries()).hasSize(1);
        assertThatThrownBy(() -> new HirExpr.TupleOf(List.of(one), CheckType.INT, SPAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirExpr.MapOf.Entry(null, one)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirExpr.ListOf(null, CheckType.INT, SPAN))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirExpr.Coalesce(one, null, CheckType.INT, SPAN))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a struct literal names a struct, a variant names an enum and an index is not negative")
    void validatesDeclarations() {
        final HirExpr one = new HirExpr.Literal(XiniValue.of(1), CheckType.INT, SPAN);
        final List<HirExpr.FieldValue> fields = List.of(new HirExpr.FieldValue(1, one));
        final XiniSymbol.Item struct = item("Point", ItemKind.STRUCT);
        final XiniSymbol.Item choice = item("Sink", ItemKind.ENUM);

        assertThat(new HirExpr.StructOf(struct, fields, null, CheckType.declared(struct), SPAN).fields())
                .containsExactly(new HirExpr.FieldValue(1, one));
        assertThat(new HirExpr.VariantOf(choice, 2, fields, CheckType.declared(choice), SPAN).variant()).isEqualTo(2);
        assertThatThrownBy(() -> new HirExpr.StructOf(choice, fields, null, CheckType.INT, SPAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirExpr.VariantOf(struct, 0, fields, CheckType.INT, SPAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirExpr.VariantOf(choice, -1, fields, CheckType.INT, SPAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirExpr.FieldValue(-1, one)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirExpr.Field(one, -1, CheckType.INT, SPAN))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("loops and jumps have their fixed types")
    void fixesLoopTypes() {
        final HirExpr.Block body = new HirExpr.Block(List.of(), null, CheckType.UNIT, SPAN);
        final HirExpr one = new HirExpr.Literal(XiniValue.of(1), CheckType.INT, SPAN);

        assertThat(new HirExpr.While(one, body, SPAN).type()).isEqualTo(CheckType.UNIT);
        assertThat(new HirExpr.ForEach(null, CheckType.INT, one, body, SPAN).type()).isEqualTo(CheckType.UNIT);
        assertThat(new HirExpr.ForRange(null, one, one, true, body, SPAN).type()).isEqualTo(CheckType.UNIT);
        assertThat(new HirExpr.Break(null, SPAN).type()).isEqualTo(CheckType.NEVER);
        assertThat(new HirExpr.Continue(SPAN).type()).isEqualTo(CheckType.NEVER);
        assertThat(new HirExpr.Loop(body, CheckType.NEVER, SPAN).body()).isEqualTo(body);
        assertThatThrownBy(() -> new HirExpr.ForRange(null, one, null, true, body, SPAN))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a closure starts its locals with its parameters, and a function value names an fn item")
    void validatesClosures() {
        final HirExpr one = new HirExpr.Literal(XiniValue.of(1), CheckType.INT, SPAN);
        final CheckType type = CheckType.functionOf(List.of(CheckType.INT), CheckType.INT);
        final LocalId x = new LocalId(1, "x");
        final List<LocalId> captures = new ArrayList<>(List.of(new LocalId(0, "a")));
        final HirExpr.Closure closure = new HirExpr.Closure(List.of(x), captures, List.of(x), one, type, SPAN);
        captures.clear();

        assertThat(closure.captures()).containsExactly(new LocalId(0, "a"));
        assertThatThrownBy(() -> new HirExpr.Closure(List.of(x), List.of(), List.of(), one, type, SPAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new HirExpr.FunctionValue(item("f", ItemKind.FN), type, SPAN).function().name().text())
                .isEqualTo("f");
        assertThatThrownBy(() -> new HirExpr.FunctionValue(item("K", ItemKind.CONST), type, SPAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirExpr.Try(one, null, CheckType.INT, SPAN))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a match copies its arms, and an arm may have no guard")
    void validatesMatches() {
        final HirExpr one = new HirExpr.Literal(XiniValue.of(1), CheckType.INT, SPAN);
        final HirPattern any = new HirPattern.Wildcard(CheckType.INT, SPAN);
        final HirExpr.Match.Arm arm = new HirExpr.Match.Arm(any, null, one, SPAN);
        final List<HirExpr.Match.Arm> arms = new ArrayList<>(List.of(arm));
        final HirExpr.Match match = new HirExpr.Match(one, arms, CheckType.INT, SPAN);
        arms.clear();

        assertThat(match.arms()).containsExactly(arm);
        assertThat(new HirExpr.Match(one, List.of(), CheckType.NEVER, SPAN).arms()).isEmpty();
        assertThat(new HirExpr.Matches(one, any, SPAN).type()).isEqualTo(CheckType.BOOLEAN);
        assertThatThrownBy(() -> new HirExpr.Match(one, null, CheckType.INT, SPAN))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirExpr.Match.Arm(null, null, one, SPAN))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirExpr.Match.Arm(any, null, null, SPAN))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirExpr.Matches(one, null, SPAN)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirExpr.Matches(null, any, SPAN)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("calls of built-ins copy their lists and refuse a signature of the other kind")
    void validatesBuiltins() {
        final BuiltinSignatures signatures = BuiltinSignatures.standard();
        final BuiltinSignature length = Objects.requireNonNull(signatures.find("string.len"), "len");
        final BuiltinSignature push = Objects.requireNonNull(signatures.find("List.push"), "push");
        final BuiltinSignature constant = Objects.requireNonNull(signatures.find("integer.MAX"), "MAX");
        final Span span = Span.of(0, 0, 1);
        final LocalId local = new LocalId(0, "xs");
        final List<HirExpr> arguments = new ArrayList<>(List.of(new HirExpr.Unit(span)));
        final HirExpr.CallBuiltin call = new HirExpr.CallBuiltin(length, arguments, null, CheckType.UNIT, span);
        final HirExpr.UpdateBuiltin update = new HirExpr.UpdateBuiltin(push, local, List.of(), arguments,
                CheckType.UNIT, span);
        arguments.clear();

        assertThat(call.arguments()).hasSize(1);
        assertThat(update.arguments()).hasSize(1);
        assertThat(update.path()).isEmpty();
        assertThatThrownBy(() -> new HirExpr.CallBuiltin(push, List.of(), null, CheckType.UNIT, span))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("List.push");
        assertThatThrownBy(() -> new HirExpr.CallBuiltin(constant, List.of(), null, CheckType.UNIT, span))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("integer.MAX");
        assertThatThrownBy(() -> new HirExpr.UpdateBuiltin(length, local, List.of(), List.of(), CheckType.UNIT, span))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("string.len");
        assertThatThrownBy(() -> new HirExpr.CallBuiltin(null, List.of(), null, CheckType.UNIT, span))
                .isInstanceOf(NullPointerException.class).hasMessage("function");
        assertThatThrownBy(() -> new HirExpr.UpdateBuiltin(push, null, List.of(), List.of(), CheckType.UNIT, span))
                .isInstanceOf(NullPointerException.class).hasMessage("target");
    }
}
