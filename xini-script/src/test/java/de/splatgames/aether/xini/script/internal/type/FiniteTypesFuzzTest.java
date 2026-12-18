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

package de.splatgames.aether.xini.script.internal.type;

import com.code_intelligence.jazzer.api.CannedFuzzedDataProvider;
import com.code_intelligence.jazzer.api.FuzzedDataProvider;
import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Fuzzes bounded finite-value equation graphs against a direct Boolean oracle.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FiniteTypesFuzzTest {
    private static final ResourceId FILE = ResourceId.parse("mem:/finite-fuzz.xini");

    /**
     * Builds a bounded graph and compares the iterative solver with an independent fixed-point and reachability oracle.
     *
     * @param data fuzzed graph shape and edges
     */
    @FuzzTest
    void finiteMatchesFixpoint(@NotNull final FuzzedDataProvider data) {
        final int size = data.consumeInt(1, 64);
        final List<XiniSymbol.Item> symbols = new ArrayList<>(size);
        for (int index = 0; index < size; index++) {
            symbols.add(new XiniSymbol.Item(Name.of("N" + index), ItemKind.STRUCT, FILE));
        }
        final int[] operations = new int[size];
        final int[] first = new int[size];
        final int[] second = new int[size];
        final boolean[][] reachable = new boolean[size][size];
        final List<FiniteTypes.Definition> definitions = new ArrayList<>(size);
        for (int index = 0; index < size; index++) {
            operations[index] = data.consumeInt(0, 8);
            first[index] = data.consumeInt(0, size - 1);
            second[index] = data.consumeInt(0, size - 1);
            final CheckType firstType = CheckType.declared(symbols.get(first[index]));
            final CheckType secondType = CheckType.declared(symbols.get(second[index]));
            final List<List<CheckType>> alternatives;
            switch (operations[index]) {
                case 0 -> alternatives = List.of(List.of(CheckType.INT));
                case 1 -> {
                    alternatives = List.of(List.of(firstType));
                    reachable[index][first[index]] = true;
                }
                case 2 -> alternatives = List.of(List.of(CheckType.optionalOf(firstType)));
                case 3 -> alternatives = List.of(List.of(CheckType.listOf(firstType)));
                case 4 -> {
                    alternatives = List.of(List.of(CheckType.resultOf(firstType, CheckType.INT)));
                    reachable[index][first[index]] = true;
                }
                case 5 -> {
                    alternatives = List.of(List.of(CheckType.resultOf(firstType, secondType)));
                    reachable[index][first[index]] = true;
                    reachable[index][second[index]] = true;
                }
                case 6 -> {
                    alternatives = List.of(List.of(CheckType.tupleOf(List.of(firstType, CheckType.INT))));
                    reachable[index][first[index]] = true;
                }
                case 7 -> alternatives = List.of();
                default -> {
                    alternatives = List.of(List.of(), List.of(firstType));
                    reachable[index][first[index]] = true;
                }
            }
            definitions.add(new FiniteTypes.Definition(symbols.get(index), alternatives));
        }
        final boolean[] finite = new boolean[size];
        for (int round = 0; round < size; round++) {
            for (int index = 0; index < size; index++) {
                finite[index] |= switch (operations[index]) {
                    case 0, 2, 3, 4, 8 -> true;
                    case 1, 6 -> finite[first[index]];
                    case 5 -> finite[first[index]] || finite[second[index]];
                    default -> false;
                };
            }
        }
        for (int via = 0; via < size; via++) {
            for (int source = 0; source < size; source++) {
                for (int target = 0; target < size; target++) {
                    reachable[source][target] |= reachable[source][via] && reachable[via][target];
                }
            }
        }
        final List<XiniSymbol.Item> expected = new ArrayList<>();
        for (int index = 0; index < size; index++) {
            if (!finite[index] && reachable[index][index]) {
                expected.add(symbols.get(index));
            }
        }

        final Set<XiniSymbol.Item> actual = FiniteTypes.cyclicNonFinite(definitions, Cancellation.NONE);
        assertThat(actual).containsExactlyElementsOf(expected);
        assertThat(FiniteTypes.cyclicNonFinite(definitions, Cancellation.NONE)).isEqualTo(actual);
    }

    @Test
    @DisplayName("a canned fuzz path reaches a recursive result cycle")
    void cannedDataReachesResultCycle() {
        this.finiteMatchesFixpoint(CannedFuzzedDataProvider.create(List.of(
                3,
                4, 1, 0,
                1, 2, 0,
                1, 0, 0)));
    }

    @Test
    @DisplayName("a canned fuzz path reaches mixed finite and non-finite declarations")
    void cannedDataReachesMixedDeclarations() {
        this.finiteMatchesFixpoint(CannedFuzzedDataProvider.create(List.of(
                4,
                1, 1, 0,
                1, 0, 0,
                0, 0, 0,
                4, 2, 0)));
    }
}
