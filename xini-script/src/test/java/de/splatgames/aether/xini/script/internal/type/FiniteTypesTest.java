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

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.control.CancelledException;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies finite-value equations for recursive nominal declarations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class FiniteTypesTest {
    private static final ResourceId FILE = ResourceId.parse("mem:/finite.xini");

    @Test
    @DisplayName("a result is finite when either payload branch is finite")
    void treatsResultPayloadsAsAlternatives() {
        final XiniSymbol.Item finite = item("Finite");
        final XiniSymbol.Item cyclic = item("Cyclic");
        final FiniteTypes.Definition finiteDefinition = definition(finite,
                CheckType.resultOf(CheckType.declared(finite), CheckType.INT));
        final FiniteTypes.Definition cyclicDefinition = definition(cyclic,
                CheckType.resultOf(CheckType.declared(cyclic), CheckType.declared(cyclic)));

        assertThat(FiniteTypes.cyclicNonFinite(List.of(finiteDefinition, cyclicDefinition), Cancellation.NONE))
                .containsExactly(cyclic);
    }

    @Test
    @DisplayName("result alternatives do not make an entirely cyclic group finite")
    void retainsCyclesAcrossResultAlternatives() {
        final XiniSymbol.Item root = item("Root");
        final XiniSymbol.Item left = item("Left");
        final XiniSymbol.Item right = item("Right");
        final List<FiniteTypes.Definition> definitions = List.of(
                definition(root, CheckType.resultOf(CheckType.declared(left), CheckType.declared(right))),
                definition(left, CheckType.declared(root)),
                definition(right, CheckType.declared(root)));

        assertThat(FiniteTypes.cyclicNonFinite(definitions, Cancellation.NONE))
                .containsExactly(root, left, right);
    }

    @Test
    @DisplayName("empty variants optional fields and collections provide finite values")
    void recognizesFiniteBreaks() {
        final XiniSymbol.Item enumeration = item("Tree");
        final XiniSymbol.Item optional = item("OptionalNode");
        final XiniSymbol.Item collection = item("ListNode");
        final List<FiniteTypes.Definition> definitions = List.of(
                new FiniteTypes.Definition(enumeration,
                        List.of(List.of(), List.of(CheckType.declared(enumeration)))),
                definition(optional, CheckType.optionalOf(CheckType.declared(optional))),
                definition(collection, CheckType.listOf(CheckType.declared(collection))));

        assertThat(FiniteTypes.cyclicNonFinite(definitions, Cancellation.NONE)).isEmpty();
    }

    @Test
    @DisplayName("tuple payloads require every element to become finite")
    void requiresEveryTupleElement() {
        final XiniSymbol.Item tuple = item("TupleNode");
        final FiniteTypes.Definition definition = definition(tuple,
                CheckType.tupleOf(List.of(CheckType.declared(tuple), CheckType.INT)));

        assertThat(FiniteTypes.cyclicNonFinite(List.of(definition), Cancellation.NONE)).containsExactly(tuple);
    }

    @Test
    @DisplayName("large equation builds poll cancellation while traversing input")
    void pollsCancellationDuringLargeBuild() {
        final List<FiniteTypes.Definition> definitions = new ArrayList<>();
        for (int index = 0; index < 1_024; index++) {
            definitions.add(definition(item("N" + index), CheckType.INT));
        }
        final AtomicInteger polls = new AtomicInteger();
        final Cancellation cancellation = () -> polls.incrementAndGet() >= 2;

        assertThatThrownBy(() -> FiniteTypes.cyclicNonFinite(definitions, cancellation))
                .isInstanceOf(CancelledException.class);
        assertThat(polls).hasValue(2);
    }

    /**
     * Creates one structure-like definition with a single field.
     *
     * @param owner declaration identity
     * @param field field type
     * @return finite-value definition
     */
    @NotNull
    private static FiniteTypes.Definition definition(@NotNull final XiniSymbol.Item owner,
                                                     @NotNull final CheckType field) {
        return new FiniteTypes.Definition(owner, List.of(List.of(field)));
    }

    /**
     * Creates one structure declaration identity.
     *
     * @param name declaration name
     * @return declaration identity
     */
    @NotNull
    private static XiniSymbol.Item item(@NotNull final String name) {
        return new XiniSymbol.Item(Name.of(name), ItemKind.STRUCT, FILE);
    }
}
