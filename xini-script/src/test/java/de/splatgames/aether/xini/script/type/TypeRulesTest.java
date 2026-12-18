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
package de.splatgames.aether.xini.script.type;

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies structural data, storage and boundary rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeRulesTest {

    @Test
    @DisplayName("data accepts composites but applies the map-key rule first")
    void checksData() {
        assertThat(TypeRules.data(CheckType.VALUE, TypeMembers.OPAQUE).reason())
                .isEqualTo(TypeVerdict.Reason.ACCEPTED);
        assertThat(TypeRules.data(CheckType.tupleOf(List.of(CheckType.INT, CheckType.STRING)),
                TypeMembers.OPAQUE).reason()).isEqualTo(TypeVerdict.Reason.ACCEPTED);
        assertThat(TypeRules.data(CheckType.mapOf(CheckType.DOUBLE, CheckType.INT), TypeMembers.OPAQUE).reason())
                .isEqualTo(TypeVerdict.Reason.MAP_KEY);
        assertThat(TypeRules.data(CheckType.resultOf(CheckType.INT, CheckType.STRING),
                TypeMembers.OPAQUE).reason()).isEqualTo(TypeVerdict.Reason.RESULT);
    }

    @Test
    @DisplayName("map keys admit only stable scalar and plain-enum identities")
    void checksMapKeys() {
        final XiniType quantity = XiniType.quantity("Ticks", XiniType.LONG, List.of(XiniUnit.of("t", 1)));
        final TypeMembers plainEnum = new FixedMembers(List.of(), true);
        assertThat(List.of(CheckType.STRING, CheckType.BOOLEAN, CheckType.CHAR, CheckType.DURATION, CheckType.SIZE,
                CheckType.of(XiniType.sized(8, true)), CheckType.of(XiniType.sized(64, false)),
                CheckType.of(quantity), CheckType.of(XiniType.named("Mode"))))
                .allMatch(type -> TypeRules.mapKey(type, type.isDeclared() ? plainEnum : TypeMembers.OPAQUE)
                        .isAccepted());
        assertThat(List.of(CheckType.FLOAT, CheckType.DOUBLE, CheckType.of(XiniType.BIGINT),
                CheckType.of(XiniType.DECIMAL), CheckType.of(XiniType.DATE), CheckType.of(XiniType.PATH),
                CheckType.listOf(CheckType.INT), CheckType.optionalOf(CheckType.INT), CheckType.VALUE,
                CheckType.UNIT)).allMatch(type -> TypeRules.mapKey(type, TypeMembers.OPAQUE).reason()
                        == TypeVerdict.Reason.MAP_KEY);
    }

    @Test
    @DisplayName("key storage allows only one outer optional and string-keyed maps")
    void checksKeyStorage() {
        final CheckType nested = CheckType.optionalOf(CheckType.optionalOf(CheckType.INT));
        final CheckType inner = CheckType.listOf(CheckType.optionalOf(CheckType.INT));
        assertThat(TypeRules.keyStorable(nested, TypeMembers.OPAQUE).reason())
                .isEqualTo(TypeVerdict.Reason.NESTED_OPTIONAL);
        final TypeVerdict innerVerdict = TypeRules.keyStorable(inner, TypeMembers.OPAQUE);
        assertThat(innerVerdict.reason()).isEqualTo(TypeVerdict.Reason.INNER_OPTIONAL);
        assertThat(innerVerdict.phrase()).isEqualTo("an optional inside a list");
        assertThat(TypeRules.keyStorable(CheckType.mapOf(CheckType.INT, CheckType.STRING),
                TypeMembers.OPAQUE).reason()).isEqualTo(TypeVerdict.Reason.MAP_KEY_NOT_STRING);
        assertThat(TypeRules.keyStorable(CheckType.optionalOf(CheckType.STRING), TypeMembers.OPAQUE).isAccepted())
                .isTrue();
    }

    @Test
    @DisplayName("key storage rejects nested collections beyond the key-type depth")
    void rejectsCollectionsBeyondKeyTypeDepth() {
        CheckType list = CheckType.INT;
        CheckType map = CheckType.INT;
        for (int index = 0; index <= XiniType.MAX_DEPTH; index++) {
            list = CheckType.listOf(list);
            map = CheckType.mapOf(CheckType.STRING, map);
        }

        assertThat(list.withinLimits()).isTrue();
        assertThat(map.withinLimits()).isTrue();
        assertThat(list.toKeyType()).isNull();
        assertThat(map.toKeyType()).isNull();
        assertThat(TypeRules.keyStorable(list, TypeMembers.OPAQUE).reason())
                .isEqualTo(TypeVerdict.Reason.TOO_LARGE);
        assertThat(TypeRules.hostParameter(map, TypeMembers.OPAQUE).reason())
                .isEqualTo(TypeVerdict.Reason.TOO_LARGE);
        assertThat(TypeRules.hostResult(list, TypeMembers.OPAQUE).reason())
                .isEqualTo(TypeVerdict.Reason.TOO_LARGE);
        assertThat(FunctionResultType.from(list)).isNull();
    }

    @Test
    @DisplayName("host results admit unit and one result with a required error")
    void checksHostResults() {
        assertThat(TypeRules.hostResult(CheckType.UNIT, TypeMembers.OPAQUE).isAccepted()).isTrue();
        assertThat(TypeRules.hostResult(CheckType.resultOf(CheckType.UNIT, CheckType.STRING),
                TypeMembers.OPAQUE).isAccepted()).isTrue();
        assertThat(TypeRules.hostResult(CheckType.resultOf(CheckType.INT, CheckType.UNIT),
                TypeMembers.OPAQUE).reason()).isEqualTo(TypeVerdict.Reason.UNIT);
        assertThat(TypeRules.hostResult(CheckType.resultOf(CheckType.INT,
                CheckType.optionalOf(CheckType.STRING)), TypeMembers.OPAQUE).reason())
                .isEqualTo(TypeVerdict.Reason.OPTIONAL_ERROR);
        assertThat(TypeRules.hostResult(CheckType.resultOf(CheckType.optionalOf(CheckType.INT), CheckType.STRING),
                TypeMembers.OPAQUE).isAccepted()).isTrue();
    }

    @Test
    @DisplayName("recursive declarations terminate and inner optional fields retain declaration context")
    void checksDeclaredMembers() {
        final XiniType node = XiniType.named("Node");
        final CheckType nodeType = CheckType.of(node);
        final TypeMembers recursive = new FixedMembers(List.of(CheckType.listOf(nodeType)), false);
        assertThat(TypeRules.keyStorable(nodeType, recursive).isAccepted()).isTrue();

        final XiniType struct = XiniType.named("S");
        final TypeVerdict verdict = TypeRules.keyStorable(CheckType.of(struct),
                new FixedMembers(List.of(CheckType.optionalOf(CheckType.INT)), false));
        assertThat(verdict.reason()).isEqualTo(TypeVerdict.Reason.INNER_OPTIONAL);
        assertThat(verdict.phrase()).isEqualTo("an optional inside `S`");
        assertThat(TypeRules.data(nodeType, recursive).isAccepted()).isTrue();
        assertThat(TypeRules.data(nodeType, TypeMembers.NONE).isReportable()).isFalse();
        assertThat(TypeRules.mapKey(CheckType.of(XiniType.named("Struct")), TypeMembers.OPAQUE).reason())
                .isEqualTo(TypeVerdict.Reason.MAP_KEY);
        assertThat(TypeRules.mapKey(CheckType.of(XiniType.named("Mode")),
                new FixedMembers(java.util.Arrays.asList((CheckType) null), true)).reason())
                .isEqualTo(TypeVerdict.Reason.POISONED);
    }

    @Test
    @DisplayName("member lookup receives the nominal checker leaf rather than its display atom")
    void passesNominalLeafToMembers() {
        final CheckType first = CheckType.declared(new XiniSymbol.Item(Name.of("Endpoint"), ItemKind.STRUCT,
                ResourceId.parse("mem:/first.xini")));
        final CheckType second = CheckType.declared(new XiniSymbol.Item(Name.of("Endpoint"), ItemKind.STRUCT,
                ResourceId.parse("mem:/second.xini")));
        final TypeMembers members = new TypeMembers() {
            /* Returns fields for the exact nominal declaration. */
            @NotNull
            @SuppressWarnings("RequireJavadocPresent")
            @Override
            public List<CheckType> members(@NotNull final CheckType declared) {
                return declared.equals(first) ? List.of(CheckType.optionalOf(CheckType.INT)) : List.of(CheckType.INT);
            }

            /* Reports that neither declaration is an enumeration. */
            @SuppressWarnings("RequireJavadocPresent")
            @Override
            public boolean isPlainEnum(@NotNull final CheckType declared) {
                return false;
            }
        };

        assertThat(TypeRules.keyStorable(first, members).reason()).isEqualTo(TypeVerdict.Reason.INNER_OPTIONAL);
        assertThat(TypeRules.keyStorable(second, members).isAccepted()).isTrue();
    }

    @Test
    @DisplayName("poison and limits take precedence over source-order findings")
    void appliesCommonOrder() {
        final CheckType poisoned = CheckType.tupleOf(List.of(CheckType.UNIT, CheckType.ERROR));
        assertThat(TypeRules.keyStorable(poisoned, TypeMembers.OPAQUE).reason())
                .isEqualTo(TypeVerdict.Reason.POISONED);
        final CheckType[] chain = {CheckType.INT};
        for (int index = 0; index <= CheckType.MAX_DEPTH; index++) {
            chain[0] = CheckType.optionalOf(chain[0]);
        }
        assertThat(TypeRules.data(chain[0], TypeMembers.OPAQUE).reason()).isEqualTo(TypeVerdict.Reason.TOO_LARGE);
    }

    @Test
    @DisplayName("key storage visits source order and rejects every non-key leaf")
    void checksKeyStorageOrderAndLeaves() {
        assertThat(TypeRules.keyStorable(CheckType.VALUE, TypeMembers.OPAQUE).reason())
                .isEqualTo(TypeVerdict.Reason.DYNAMIC_VALUE);
        assertThat(TypeRules.keyStorable(CheckType.tupleOf(List.of(CheckType.INT, CheckType.STRING)),
                TypeMembers.OPAQUE).reason()).isEqualTo(TypeVerdict.Reason.TUPLE);
        assertThat(TypeRules.keyStorable(CheckType.mapOf(CheckType.STRING, CheckType.optionalOf(CheckType.INT)),
                TypeMembers.OPAQUE).reason()).isEqualTo(TypeVerdict.Reason.INNER_OPTIONAL);
        final XiniType declaration = XiniType.named("Order");
        final CheckType tuple = CheckType.tupleOf(List.of(CheckType.INT, CheckType.STRING));
        final CheckType variable = CheckType.variable(new de.splatgames.aether.nodes.analysis.unify.InferenceVar(0));
        assertThat(TypeRules.keyStorable(CheckType.of(declaration), new FixedMembers(List.of(tuple, variable), false))
                .reason()).isEqualTo(TypeVerdict.Reason.TUPLE);
        assertThat(TypeRules.keyStorable(CheckType.of(declaration), new FixedMembers(List.of(variable, tuple), false))
                .reason()).isEqualTo(TypeVerdict.Reason.UNRESOLVED);
    }

    @Test
    @DisplayName("host results reject nested results unit and tuple forms")
    void rejectsNestedHostResultForms() {
        assertThat(TypeRules.hostResult(CheckType.listOf(CheckType.UNIT), TypeMembers.OPAQUE).reason())
                .isEqualTo(TypeVerdict.Reason.UNIT);
        assertThat(TypeRules.hostResult(CheckType.resultOf(CheckType.resultOf(CheckType.INT, CheckType.STRING),
                CheckType.STRING), TypeMembers.OPAQUE).reason()).isEqualTo(TypeVerdict.Reason.RESULT);
        assertThat(TypeRules.hostResult(CheckType.listOf(CheckType.resultOf(CheckType.INT, CheckType.STRING)),
                TypeMembers.OPAQUE).reason()).isEqualTo(TypeVerdict.Reason.RESULT);
        assertThat(TypeRules.hostResult(CheckType.tupleOf(List.of(CheckType.INT, CheckType.INT)), TypeMembers.OPAQUE)
                .reason()).isEqualTo(TypeVerdict.Reason.TUPLE);
    }

    @Test
    @DisplayName("a growing declaration graph stops at the structural work limit")
    void boundsGrowingDeclarations() {
        final TypeVerdict verdict = TypeRules.keyStorable(CheckType.of(XiniType.named("Root")), new TypeMembers() {
            private int index;

            /* Returns a new declaration reference on every expansion. */
            @SuppressWarnings("RequireJavadocPresent")
            @Override
            public @NotNull List<CheckType> members(@NotNull final CheckType declared) {
                this.index++;
                return List.of(CheckType.of(XiniType.named("N" + this.index)));
            }

            /* Reports that every generated declaration is a struct-like type. */
            @SuppressWarnings("RequireJavadocPresent")
            @Override
            public boolean isPlainEnum(@NotNull final CheckType declared) {
                return false;
            }
        });
        assertThat(verdict.reason()).isEqualTo(TypeVerdict.Reason.TOO_LARGE);
        assertThat(verdict.offender().name()).isEqualTo("Root");
    }

    @Test
    @DisplayName("equality accepts unit and results, and finds a function behind a declaration")
    void checksEquality() {
        final CheckType function = CheckType.functionOf(List.of(), CheckType.INT);
        final CheckType node = CheckType.of(XiniType.named("Node"));
        final TypeMembers recursive = new FixedMembers(List.of(CheckType.INT, CheckType.optionalOf(node)), false);
        final TypeMembers callback = new FixedMembers(List.of(CheckType.listOf(function)), false);

        assertThat(TypeRules.equatable(CheckType.UNIT, TypeMembers.OPAQUE)).isEqualTo(TypeVerdict.ACCEPTED);
        assertThat(TypeRules.equatable(CheckType.resultOf(CheckType.UNIT, CheckType.INT), TypeMembers.OPAQUE))
                .isEqualTo(TypeVerdict.ACCEPTED);
        assertThat(TypeRules.equatable(node, recursive)).isEqualTo(TypeVerdict.ACCEPTED);
        assertThat(TypeRules.equatable(node, callback).reason()).isEqualTo(TypeVerdict.Reason.FUNCTION);
        assertThat(TypeRules.equatable(CheckType.mapOf(CheckType.STRING, function), TypeMembers.OPAQUE).offender())
                .isEqualTo(function);
    }

    @Test
    @DisplayName("the groups of atoms hold exactly their types")
    void groupsAtoms() {
        final CheckType quantity = CheckType.of(
                XiniType.quantity("Ticks", XiniType.LONG, List.of(XiniUnit.of("t", 1))));
        final CheckType declared = CheckType.of(XiniType.named("Server"));
        for (final CheckType type : List.of(CheckType.INT, CheckType.DOUBLE, CheckType.STRING, CheckType.CHAR,
                CheckType.DURATION, CheckType.SIZE, quantity, CheckType.of(XiniType.DATE),
                CheckType.of(XiniType.TIME), CheckType.of(XiniType.DATETIME),
                CheckType.of(XiniType.OFFSET_DATETIME))) {
            assertThat(TypeRules.isOrdered(type)).as(type.name()).isTrue();
            assertThat(TypeRules.isDisplayable(type)).as(type.name()).isTrue();
        }
        for (final CheckType type : List.of(CheckType.BOOLEAN, CheckType.of(XiniType.PERIOD), declared,
                CheckType.UNIT, CheckType.ERROR, CheckType.NEVER, CheckType.listOf(CheckType.INT))) {
            assertThat(TypeRules.isOrdered(type)).as(type.name()).isFalse();
        }
        assertThat(TypeRules.isDisplayable(CheckType.BOOLEAN)).isTrue();
        assertThat(TypeRules.isDisplayable(declared)).isFalse();
        assertThat(TypeRules.isInteger(CheckType.builtIn("u64"))).isTrue();
        assertThat(TypeRules.isInteger(CheckType.DOUBLE)).isFalse();
        assertThat(TypeRules.isInteger(CheckType.DURATION)).isFalse();
        assertThat(TypeRules.isFloat(CheckType.FLOAT)).isTrue();
        assertThat(TypeRules.isFloat(CheckType.ERROR)).isFalse();
    }

    /**
     * Supplies one fixed declaration shape to a rule.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FixedMembers implements TypeMembers {
        /**
         * Returned members.
         */
        @NotNull private final List<CheckType> members;
        /**
         * Plain-enum answer.
         */
        private final boolean plainEnum;

        /**
         * Stores fixed answers.
         * @param members returned members
         * @param plainEnum plain-enum answer
         */
        private FixedMembers(@NotNull final List<CheckType> members, final boolean plainEnum) {
            this.members = members;
            this.plainEnum = plainEnum;
        }

        /**
         * Returns fixed members.
         * @param declared ignored non-null declaration
         * @return fixed members
         */
        @NotNull
        @Override
        public List<CheckType> members(@NotNull final CheckType declared) {
            return this.members;
        }

        /**
         * Returns the fixed plain-enum answer.
         * @param declared ignored non-null declaration
         * @return fixed answer
         */
        @Override
        public boolean isPlainEnum(@NotNull final CheckType declared) {
            return this.plainEnum;
        }
    }
}
