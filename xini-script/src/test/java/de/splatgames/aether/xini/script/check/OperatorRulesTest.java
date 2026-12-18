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

import de.splatgames.aether.xini.script.hir.BinaryOperator;
import de.splatgames.aether.xini.script.hir.UnaryOperator;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeMembers;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the type classification and the unary table of the operator rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OperatorRulesTest {

    @Test
    @DisplayName("bounded integer types are integers and exactly the u types are unsigned")
    void classifiesIntegers() {
        for (final String name : new String[] {"u8", "u16", "u32", "u64", "i8", "i16", "int", "long"}) {
            assertThat(OperatorRules.isInteger(CheckType.builtIn(name))).as(name).isTrue();
        }
        for (final String name : new String[] {"u8", "u16", "u32", "u64"}) {
            assertThat(OperatorRules.isUnsigned(CheckType.builtIn(name))).as(name).isTrue();
        }
        for (final String name : new String[] {"i8", "i16", "int", "long", "float", "string", "boolean"}) {
            assertThat(OperatorRules.isUnsigned(CheckType.builtIn(name))).as(name).isFalse();
        }
    }

    @Test
    @DisplayName("other types are not integers")
    void classifiesOthers() {
        assertThat(OperatorRules.isInteger(CheckType.DOUBLE)).isFalse();
        assertThat(OperatorRules.isInteger(CheckType.STRING)).isFalse();
        assertThat(OperatorRules.isInteger(CheckType.UNIT)).isFalse();
        assertThat(OperatorRules.isInteger(CheckType.ERROR)).isFalse();
        assertThat(OperatorRules.isInteger(CheckType.listOf(CheckType.INT))).isFalse();
        assertThat(OperatorRules.isFloat(CheckType.FLOAT)).isTrue();
        assertThat(OperatorRules.isFloat(CheckType.DOUBLE)).isTrue();
        assertThat(OperatorRules.isFloat(CheckType.INT)).isFalse();
    }

    @Test
    @DisplayName("negation is defined for signed numbers and not for unsigned ones")
    void definesNegation() {
        assertThat(OperatorRules.definedFor(UnaryOperator.NEGATE, CheckType.INT)).isTrue();
        assertThat(OperatorRules.definedFor(UnaryOperator.NEGATE, CheckType.builtIn("i8"))).isTrue();
        assertThat(OperatorRules.definedFor(UnaryOperator.NEGATE, CheckType.FLOAT)).isTrue();
        assertThat(OperatorRules.definedFor(UnaryOperator.NEGATE, CheckType.builtIn("u8"))).isFalse();
        assertThat(OperatorRules.definedFor(UnaryOperator.NEGATE, CheckType.BOOLEAN)).isFalse();
        assertThat(OperatorRules.definedFor(UnaryOperator.NEGATE, CheckType.STRING)).isFalse();
    }

    @Test
    @DisplayName("not is defined for booleans and integers only")
    void definesNot() {
        assertThat(OperatorRules.definedFor(UnaryOperator.NOT, CheckType.BOOLEAN)).isTrue();
        assertThat(OperatorRules.definedFor(UnaryOperator.NOT, CheckType.builtIn("u16"))).isTrue();
        assertThat(OperatorRules.definedFor(UnaryOperator.NOT, CheckType.DOUBLE)).isFalse();
        assertThat(OperatorRules.definedFor(UnaryOperator.NOT, CheckType.STRING)).isFalse();
    }

    @Test
    @DisplayName("logical operators are defined for booleans only, and nothing is defined for the error type")
    void definesLogicalOperators() {
        assertThat(OperatorRules.definedFor(BinaryOperator.AND, CheckType.BOOLEAN, TypeMembers.OPAQUE)).isTrue();
        assertThat(OperatorRules.definedFor(BinaryOperator.OR, CheckType.INT, TypeMembers.OPAQUE)).isFalse();
        for (final BinaryOperator operator : BinaryOperator.values()) {
            assertThat(OperatorRules.definedFor(operator, CheckType.ERROR, TypeMembers.OPAQUE))
                    .as(operator.name()).isFalse();
        }
    }

    @Test
    @DisplayName("a type with units has the operators that take and give itself")
    void definesUnitOperators() {
        final List<BinaryOperator> common = List.of(BinaryOperator.ADD, BinaryOperator.SUBTRACT,
                BinaryOperator.REMAINDER, BinaryOperator.ADD_SATURATING, BinaryOperator.SUBTRACT_SATURATING,
                BinaryOperator.EQUAL, BinaryOperator.NOT_EQUAL, BinaryOperator.LESS, BinaryOperator.LESS_EQUAL,
                BinaryOperator.GREATER, BinaryOperator.GREATER_EQUAL);
        for (final BinaryOperator operator : BinaryOperator.values()) {
            final boolean wraps = operator == BinaryOperator.ADD_WRAPPING
                    || operator == BinaryOperator.SUBTRACT_WRAPPING;
            assertThat(OperatorRules.definedFor(operator, CheckType.DURATION, TypeMembers.OPAQUE))
                    .as(operator.name()).isEqualTo(common.contains(operator) || wraps);
            assertThat(OperatorRules.definedFor(operator, CheckType.SIZE, TypeMembers.OPAQUE))
                    .as(operator.name()).isEqualTo(common.contains(operator));
        }
        assertThat(OperatorRules.isNeverNegative(CheckType.SIZE)).isTrue();
        assertThat(OperatorRules.isNeverNegative(CheckType.builtIn("u8"))).isTrue();
        assertThat(OperatorRules.isNeverNegative(CheckType.DURATION)).isFalse();
        assertThat(OperatorRules.isNeverNegative(CheckType.INT)).isFalse();
    }

    @Test
    @DisplayName("equality reaches into composite types and stops at a function")
    void definesEquality() {
        final CheckType function = CheckType.functionOf(List.of(), CheckType.INT);
        for (final CheckType type : List.of(CheckType.INT, CheckType.BOOLEAN, CheckType.UNIT, CheckType.VALUE,
                CheckType.listOf(CheckType.DOUBLE), CheckType.mapOf(CheckType.STRING, CheckType.INT),
                CheckType.optionalOf(CheckType.SIZE), CheckType.resultOf(CheckType.UNIT, CheckType.STRING))) {
            assertThat(OperatorRules.definedFor(BinaryOperator.EQUAL, type, TypeMembers.OPAQUE))
                    .as(type.name()).isTrue();
        }
        for (final CheckType type : List.of(function, CheckType.listOf(function),
                CheckType.resultOf(CheckType.INT, function), CheckType.NEVER)) {
            assertThat(OperatorRules.definedFor(BinaryOperator.NOT_EQUAL, type, TypeMembers.OPAQUE))
                    .as(type.name()).isFalse();
        }
    }

    @Test
    @DisplayName("null arguments are rejected by name")
    void rejectsNulls() {
        assertThatThrownBy(() -> OperatorRules.definedFor(null, CheckType.INT, TypeMembers.OPAQUE))
                .isInstanceOf(NullPointerException.class).hasMessage("operator");
        assertThatThrownBy(() -> OperatorRules.definedFor(BinaryOperator.ADD, null, TypeMembers.OPAQUE))
                .isInstanceOf(NullPointerException.class).hasMessage("type");
        assertThatThrownBy(() -> OperatorRules.definedFor(BinaryOperator.ADD, CheckType.INT, null))
                .isInstanceOf(NullPointerException.class).hasMessage("members");
        assertThatThrownBy(() -> OperatorRules.isInteger(null)).isInstanceOf(NullPointerException.class);
    }
}
