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
import de.splatgames.aether.nodes.analysis.unify.InferenceVar;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies checker type construction, conversion, names and equality.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CheckTypeTest {

    @Test
    @DisplayName("the texts of declared and quantity types can be supplied, all other parts stay")
    void nameWithSuppliedTexts() {
        final CheckType point = CheckType.declared(new XiniSymbol.Item(Name.of("Point"), ItemKind.STRUCT,
                ResourceId.parse("mem:/t.xini")));
        final CheckType type = CheckType.mapOf(CheckType.STRING, CheckType.optionalOf(CheckType.listOf(point)));

        assertThat(type.name(part -> "shop::" + part.name())).isEqualTo("Map<string, List<shop::Point>?>");
        assertThat(CheckType.INT.name(part -> "never asked")).isEqualTo("int");
        assertThatNullPointerException().isThrownBy(() -> type.name(part -> null));
        assertThatNullPointerException().isThrownBy(() -> CheckType.INT.name(null));
    }

    @Test
    @DisplayName("aliases share canonical diagnostic spellings")
    void canonicalizesAliases() {
        assertThat(List.of(CheckType.builtIn("i32").name(), CheckType.builtIn("int").name(),
                CheckType.builtIn("i64").name(), CheckType.builtIn("long").name(),
                CheckType.builtIn("f32").name(), CheckType.builtIn("float").name(),
                CheckType.builtIn("f64").name(), CheckType.builtIn("double").name(),
                CheckType.builtIn("bool").name(), CheckType.builtIn("boolean").name()))
                .containsExactly("int", "int", "long", "long", "float", "float", "double", "double",
                        "boolean", "boolean");
        assertThat(CheckType.builtIn("never")).isSameAs(CheckType.NEVER);
        assertThat(CheckType.builtIn("byte")).isNull();
        assertThat(CheckType.builtIn("Int")).isNull();
        assertThat(CheckType.builtIn("()")).isNull();
        assertThat(CheckType.builtIn("List")).isNull();
    }

    @Test
    @DisplayName("built-in type names are the scalars, never and the generic types")
    void builtInNames() {
        assertThat(List.of("int", "long", "u16", "bool", "string", "duration", "size", "never", "List", "Map",
                "Result", "Section", "Value")).allMatch(CheckType::isBuiltInName);
        assertThat(List.of("Ticks", "Int", "list", "byte", "", "Option")).noneMatch(CheckType::isBuiltInName);
        assertThatNullPointerException().isThrownBy(() -> CheckType.isBuiltInName(null)).withMessage("name");
    }

    @Test
    @DisplayName("the primitive names are the scalars and never, without the generic and dynamic types")
    void primitiveNames() {
        assertThat(List.of("int", "long", "u16", "bool", "string", "duration", "size", "never"))
                .allMatch(CheckType::isPrimitiveName);
        assertThat(List.of("List", "Map", "Result", "Section", "Value", "Option", "Int", ""))
                .noneMatch(CheckType::isPrimitiveName);
        assertThatNullPointerException().isThrownBy(() -> CheckType.isPrimitiveName(null)).withMessage("name");
    }

    @Test
    @DisplayName("every term form has its canonical name")
    void namesForms() {
        assertThat(List.of(
                CheckType.optionalOf(CheckType.optionalOf(CheckType.INT)).name(),
                CheckType.optionalOf(CheckType.functionOf(List.of(CheckType.INT), CheckType.INT)).name(),
                CheckType.functionOf(List.of(), CheckType.UNIT).name(),
                CheckType.functionOf(List.of(CheckType.INT),
                        CheckType.functionOf(List.of(CheckType.LONG), CheckType.STRING)).name(),
                CheckType.tupleOf(List.of(CheckType.INT, CheckType.STRING)).name(),
                CheckType.resultOf(CheckType.UNIT, CheckType.STRING).name()))
                .containsExactly("(int?)?", "(fn(int) -> int)?", "fn()", "fn(int) -> fn(long) -> string",
                        "(int, string)", "Result<(), string>");
    }

    @Test
    @DisplayName("key types round trip through decomposed checker forms")
    void roundTripsKeyTypes() {
        final XiniType quantity = XiniType.quantity("Ticks", XiniType.LONG, List.of(XiniUnit.of("t", 1)));
        final List<XiniType> types = List.of(XiniType.STRING, XiniType.CHAR, XiniType.BOOLEAN, XiniType.INT,
                XiniType.LONG, XiniType.FLOAT, XiniType.DOUBLE, XiniType.BIGINT, XiniType.DECIMAL,
                XiniType.DURATION, XiniType.PERIOD, XiniType.SIZE, XiniType.DATE, XiniType.TIME,
                XiniType.DATETIME, XiniType.OFFSET_DATETIME, XiniType.PATH, XiniType.URI,
                XiniType.sized(8, true), XiniType.sized(16, false), quantity, XiniType.named("Endpoint"),
                XiniType.mapOf(XiniType.INT.optional()).optional());
        for (final XiniType type : types) {
            assertThat(CheckType.of(type).toKeyType()).isEqualTo(type);
        }
    }

    @Test
    @DisplayName("unresolved and quantity names remain checker atoms")
    void preservesReservedNamesAsAtoms() {
        final List<XiniUnit> units = List.of(XiniUnit.of("t", 1));
        for (final XiniType type : List.of(XiniType.named("Value"), XiniType.named("Section"),
                XiniType.named("never"), XiniType.quantity("Value", XiniType.LONG, units),
                XiniType.quantity("Section", XiniType.LONG, units), XiniType.quantity("never", XiniType.LONG, units))) {
            final CheckType checked = CheckType.of(type);
            assertThat(checked.form()).isEqualTo(CheckType.Form.ATOM);
            assertThat(checked.atom()).isEqualTo(type);
            assertThat(checked.toKeyType()).isEqualTo(type);
        }
    }

    @Test
    @DisplayName("depth size flags and declaration recognition are cached")
    void cachesProperties() {
        final CheckType type = CheckType.mapOf(CheckType.STRING,
                CheckType.listOf(CheckType.optionalOf(CheckType.INT)));
        assertThat(type.depth()).isEqualTo(3);
        assertThat(type.size()).isEqualTo(5);
        assertThat(type.isResolved()).isTrue();
        assertThat(CheckType.listOf(CheckType.variable(new InferenceVar(0))).isResolved()).isFalse();
        assertThat(CheckType.tupleOf(List.of(CheckType.INT, CheckType.ERROR)).hasError()).isTrue();
        assertThat(CheckType.of(XiniType.named("Endpoint")).isDeclared()).isTrue();
        assertThat(CheckType.of(XiniType.PATH).isDeclared()).isFalse();
    }

    @Test
    @DisplayName("replacement preserves identity only when every child is identical")
    void replacesArguments() {
        final CheckType list = CheckType.listOf(CheckType.INT);
        assertThat(list.withArguments(List.of(CheckType.INT))).isSameAs(list);
        assertThat(list.withArguments(List.of(CheckType.LONG))).isEqualTo(CheckType.listOf(CheckType.LONG));
        assertThatIllegalArgumentException().isThrownBy(() -> list.withArguments(List.of()));
    }

    @Test
    @DisplayName("large DAGs saturate size print bounded text and compare only by identity")
    void boundsLargeDags() {
        final CheckType[] left = {CheckType.INT};
        final CheckType[] right = {CheckType.INT};
        for (int index = 0; index < 31; index++) {
            left[0] = CheckType.tupleOf(List.of(left[0], left[0]));
            right[0] = CheckType.tupleOf(List.of(right[0], right[0]));
        }
        assertThat(left[0].size()).isEqualTo(Integer.MAX_VALUE);
        assertThat(left[0].name()).endsWith("...");
        assertThat(left[0]).isSameAs(left[0]).isNotEqualTo(right[0]);
        assertThat(left[0].toKeyType()).isNull();
        assertThat(CheckType.listOf(CheckType.VALUE).toKeyType()).isNull();
        assertThat(CheckType.mapOf(CheckType.STRING, CheckType.VALUE).toKeyType()).isNull();
    }

    @Test
    @DisplayName("deep optional chains stay iterative and are refused by structural rules")
    void handlesDeepOptionalChains() {
        CheckType chain = CheckType.INT;
        for (int index = 0; index < 100_000; index++) {
            chain = CheckType.optionalOf(chain);
        }
        assertThat(chain.depth()).isEqualTo(100_000);
        assertThat(chain.withinLimits()).isFalse();
        assertThat(chain.name()).contains("...");
        assertThat(chain.hashCode()).isNotZero();
        assertThat(chain).isSameAs(chain);
        assertThat(TypeRules.data(chain, TypeMembers.OPAQUE).reason()).isEqualTo(TypeVerdict.Reason.TOO_LARGE);
        assertThat(TypeRules.keyStorable(chain, TypeMembers.OPAQUE).reason()).isEqualTo(TypeVerdict.Reason.TOO_LARGE);
    }

    @Test
    @DisplayName("hashes distinguish repeated cheap shapes")
    void hashesDistinguishShapes() {
        final Set<Integer> hashes = new HashSet<>();
        final CheckType[] type = {CheckType.INT};
        for (int index = 0; index < 64; index++) {
            type[0] = CheckType.optionalOf(type[0]);
            hashes.add(type[0].hashCode());
        }
        assertThat(hashes).hasSize(64);
        assertThat(CheckType.tupleOf(List.of(CheckType.INT, CheckType.LONG)).hashCode())
                .isNotEqualTo(CheckType.tupleOf(List.of(CheckType.LONG, CheckType.INT)).hashCode());
    }

    @Test
    @DisplayName("each form compares unequal to every other form")
    void distinguishesFormsInEquality() {
        final List<CheckType> types = List.of(CheckType.INT, CheckType.UNIT, CheckType.NEVER, CheckType.SECTION,
                CheckType.VALUE, CheckType.listOf(CheckType.INT), CheckType.mapOf(CheckType.STRING, CheckType.INT),
                CheckType.optionalOf(CheckType.INT), CheckType.resultOf(CheckType.INT, CheckType.STRING),
                CheckType.tupleOf(List.of(CheckType.INT, CheckType.STRING)),
                CheckType.functionOf(List.of(CheckType.INT), CheckType.STRING),
                CheckType.variable(new InferenceVar(0)), CheckType.ERROR);
        for (int left = 0; left < types.size(); left++) {
            for (int right = 0; right < types.size(); right++) {
                assertThat(types.get(left).equals(types.get(right))).isEqualTo(left == right);
            }
        }
    }

    @Test
    @DisplayName("hashes distinguish variables wrappers and two-child forms")
    void hashesDistinguishAllCheapShapes() {
        final Set<Integer> variableHashes = new HashSet<>();
        for (int index = 0; index < 64; index++) {
            variableHashes.add(CheckType.variable(new InferenceVar(index)).hashCode());
        }
        assertThat(variableHashes).hasSize(64);

        final Set<Integer> shapeHashes = new HashSet<>();
        for (final CheckType type : List.of(CheckType.listOf(CheckType.INT),
                CheckType.optionalOf(CheckType.INT), CheckType.mapOf(CheckType.STRING, CheckType.INT),
                CheckType.mapOf(CheckType.INT, CheckType.STRING), CheckType.resultOf(CheckType.INT, CheckType.STRING),
                CheckType.resultOf(CheckType.STRING, CheckType.INT), CheckType.tupleOf(List.of(CheckType.INT,
                        CheckType.STRING)), CheckType.tupleOf(List.of(CheckType.STRING, CheckType.INT)),
                CheckType.functionOf(List.of(CheckType.INT), CheckType.STRING),
                CheckType.functionOf(List.of(CheckType.STRING), CheckType.INT))) {
            shapeHashes.add(type.hashCode());
        }
        assertThat(shapeHashes).hasSize(10);
    }

    @Test
    @DisplayName("the deepest model key type round trips without recursion")
    void roundTripsDeepestModelType() {
        XiniType type = XiniType.INT.optional();
        for (int index = 0; index < XiniType.MAX_DEPTH; index++) {
            type = XiniType.listOf(type).optional();
        }
        assertThat(CheckType.of(type).depth()).isEqualTo(CheckType.MAX_DEPTH);
        assertThat(CheckType.of(type).toKeyType()).isEqualTo(type);
    }

    @Test
    @DisplayName("every sized integer spelling maps to its model atom")
    void mapsSizedIntegers() {
        for (final String name : List.of("i8", "u8", "i16", "u16", "i32", "u32", "i64", "u64")) {
            assertThat(CheckType.builtIn(name)).isEqualTo(CheckType.of(XiniType.builtIn(name)));
        }
    }

    @Test
    @DisplayName("declared types retain file-specific nominal identity")
    void retainsNominalDeclarationIdentity() {
        final XiniSymbol.Item first = new XiniSymbol.Item(Name.of("Endpoint"), ItemKind.STRUCT,
                ResourceId.parse("mem:/first.xini"));
        final XiniSymbol.Item second = new XiniSymbol.Item(Name.of("Endpoint"), ItemKind.STRUCT,
                ResourceId.parse("mem:/second.xini"));
        final CheckType firstType = CheckType.declared(first);
        final CheckType secondType = CheckType.declared(second);

        assertThat(firstType.declaration()).isEqualTo(first);
        assertThat(firstType).isNotEqualTo(secondType);
        assertThat(firstType.hashCode()).isNotEqualTo(secondType.hashCode());
        assertThat(XiniTypeStructure.INSTANCE.sameShape(firstType, secondType)).isFalse();
        assertThat(firstType.toKeyType()).isEqualTo(XiniType.named("Endpoint"));
        assertThatIllegalArgumentException().isThrownBy(() ->
                CheckType.declared(new XiniSymbol.Item(Name.of("C"), ItemKind.CONST,
                        ResourceId.parse("mem:/first.xini"))));
    }

    @Test
    @DisplayName("factories reject null and tuple arity misuse")
    void rejectsMisuse() {
        assertThatNullPointerException().isThrownBy(() -> CheckType.of(null));
        assertThatNullPointerException().isThrownBy(() -> CheckType.listOf(null));
        assertThatNullPointerException().isThrownBy(() -> CheckType.tupleOf(Arrays.asList(CheckType.INT, null)))
                .withMessage("elements[1]");
        assertThatIllegalArgumentException().isThrownBy(() -> CheckType.tupleOf(List.of(CheckType.INT)));
    }
}
