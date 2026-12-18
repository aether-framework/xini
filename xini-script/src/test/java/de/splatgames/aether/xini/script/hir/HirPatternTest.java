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
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the constructor contracts, the fixed types and the structural equality of the pattern records.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HirPatternTest {
    private static final ResourceId FILE = ResourceId.parse("mem:/app.xini");
    private static final Span SPAN = Span.of(0, 0, 1);
    private static final XiniSymbol.Item STRUCT = new XiniSymbol.Item(Name.of("Point"), ItemKind.STRUCT, FILE);
    private static final XiniSymbol.Item ENUM = new XiniSymbol.Item(Name.of("Env"), ItemKind.ENUM, FILE);
    private static final XiniSymbol.Item CONST = new XiniSymbol.Item(Name.of("MAX"), ItemKind.CONST, FILE);
    private static final HirPattern ANY = new HirPattern.Wildcard(CheckType.INT, SPAN);
    private static final HirPattern ONE = new HirPattern.Literal(XiniValue.of(1), CheckType.INT, SPAN);

    @Test
    @DisplayName("a literal pattern needs an atom type and a value of exactly that atom")
    void validatesLiterals() {
        assertThat(ONE.type()).isEqualTo(CheckType.INT);
        assertThatThrownBy(() -> new HirPattern.Literal(XiniValue.of(1), CheckType.LONG, SPAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirPattern.Literal(XiniValue.of(1), CheckType.optionalOf(CheckType.INT), SPAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirPattern.Literal(null, CheckType.INT, SPAN))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a constant pattern reads a constant or a symbol and nothing else")
    void validatesConstants() {
        final HirExpr constant = new HirExpr.Constant(CONST, CheckType.INT, SPAN);

        assertThat(new HirPattern.Constant(constant, CheckType.INT, SPAN).value()).isEqualTo(constant);
        assertThatThrownBy(() -> new HirPattern.Constant(new HirExpr.Literal(XiniValue.of(1), CheckType.INT, SPAN),
                CheckType.INT, SPAN)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirPattern.Constant(null, CheckType.INT, SPAN))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a pattern on a value whose type is known at run time has a variant and a pattern for what it holds")
    void validatesDynamicValues() {
        final HirPattern long1 = new HirPattern.Literal(XiniValue.of(1L), CheckType.LONG, SPAN);
        final HirPattern pattern = new HirPattern.DynamicValue(ValueVariant.INT, long1, SPAN);

        assertThat(pattern.type()).isEqualTo(CheckType.VALUE);
        assertThat(pattern).isEqualTo(new HirPattern.DynamicValue(ValueVariant.INT, long1, SPAN))
                .isNotEqualTo(new HirPattern.DynamicValue(ValueVariant.OTHER, long1, SPAN));
        assertThatThrownBy(() -> new HirPattern.DynamicValue(null, long1, SPAN))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirPattern.DynamicValue(ValueVariant.INT, null, SPAN))
                .isInstanceOf(NullPointerException.class);
        assertThat(ValueVariant.find("UInt")).isEqualTo(ValueVariant.UINT);
        assertThat(ValueVariant.find("uint")).isNull();
        assertThat(ValueVariant.MAP.payload()).hasToString("Map<string, Value>");
    }

    @Test
    @DisplayName("the bounds of a range are literals or constants")
    void validatesRanges() {
        final HirPattern constant = new HirPattern.Constant(new HirExpr.Constant(CONST, CheckType.INT, SPAN),
                CheckType.INT, SPAN);

        assertThat(new HirPattern.Range(ONE, constant, true, CheckType.INT, SPAN).inclusive()).isTrue();
        assertThatThrownBy(() -> new HirPattern.Range(ANY, ONE, true, CheckType.INT, SPAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirPattern.Range(ONE, ANY, false, CheckType.INT, SPAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirPattern.Range(ONE, null, false, CheckType.INT, SPAN))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("tuples and alternatives copy their lists and hold at least two patterns")
    void copiesLists() {
        final CheckType type = CheckType.tupleOf(List.of(CheckType.INT, CheckType.INT));
        final List<HirPattern> parts = new ArrayList<>(List.of(ONE, ANY));
        final HirPattern.Tuple tuple = new HirPattern.Tuple(parts, type, SPAN);
        final HirPattern.Or either = new HirPattern.Or(parts, CheckType.INT, SPAN);
        parts.clear();

        assertThat(tuple.elements()).containsExactly(ONE, ANY);
        assertThat(either.alternatives()).containsExactly(ONE, ANY);
        assertThatThrownBy(() -> new HirPattern.Tuple(List.of(ONE), type, SPAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirPattern.Or(List.of(ONE), CheckType.INT, SPAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirPattern.Or(null, CheckType.INT, SPAN))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("struct and variant patterns name their declaration and copy their fields")
    void validatesNominals() {
        final List<HirPattern.FieldPattern> fields = new ArrayList<>(List.of(new HirPattern.FieldPattern(1, ONE)));
        final CheckType point = CheckType.declared(STRUCT);
        final CheckType env = CheckType.declared(ENUM);
        final HirPattern.Struct struct = new HirPattern.Struct(STRUCT, fields, point, SPAN);
        final HirPattern.Variant variant = new HirPattern.Variant(ENUM, 2, fields, env, SPAN);
        fields.clear();

        assertThat(struct.fields()).containsExactly(new HirPattern.FieldPattern(1, ONE));
        assertThat(variant.fields()).containsExactly(new HirPattern.FieldPattern(1, ONE));
        assertThatThrownBy(() -> new HirPattern.Struct(ENUM, List.of(), env, SPAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirPattern.Variant(STRUCT, 0, List.of(), point, SPAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirPattern.Variant(ENUM, -1, List.of(), env, SPAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirPattern.FieldPattern(-1, ONE)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirPattern.FieldPattern(0, null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a pattern for a value that cannot exist copies its locals and tests the type never")
    void copiesLocalsOfNever() {
        final List<LocalId> locals = new ArrayList<>(List.of(new LocalId(3, "a")));
        final HirPattern.Never pattern = new HirPattern.Never(locals, SPAN);
        locals.clear();

        assertThat(pattern.locals()).containsExactly(new LocalId(3, "a"));
        assertThat(pattern.type()).isEqualTo(CheckType.NEVER);
        assertThatThrownBy(() -> new HirPattern.Never(null, SPAN)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirPattern.Never(List.of(), null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("optional parts may be absent, every other component is required")
    void checksNulls() {
        final CheckType optional = CheckType.optionalOf(CheckType.INT);
        final CheckType result = CheckType.resultOf(CheckType.INT, CheckType.STRING);

        assertThat(new HirPattern.OptionalOf(null, optional, SPAN).value()).isNull();
        assertThat(new HirPattern.Binding(new LocalId(0, "n"), null, CheckType.INT, SPAN).pattern()).isNull();
        assertThat(new HirPattern.ResultOf(true, ONE, result, SPAN).ok()).isTrue();
        assertThat(new HirPattern.Error(SPAN).type()).isEqualTo(CheckType.ERROR);
        assertThatThrownBy(() -> new HirPattern.ResultOf(true, null, result, SPAN))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirPattern.Binding(null, ONE, CheckType.INT, SPAN))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirPattern.Wildcard(null, SPAN)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirPattern.Wildcard(CheckType.INT, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirPattern.Error(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("patterns compare by structure, spans included")
    void comparesStructurally() {
        assertThat(new HirPattern.Literal(XiniValue.of(1), CheckType.INT, SPAN)).isEqualTo(ONE);
        assertThat(new HirPattern.Literal(XiniValue.of(1), CheckType.INT, Span.of(0, 2, 3))).isNotEqualTo(ONE);
    }
}
