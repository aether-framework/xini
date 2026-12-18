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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.nodes.analysis.unify.InferenceVar;
import de.splatgames.aether.nodes.analysis.unify.UnificationTable;
import de.splatgames.aether.nodes.analysis.unify.Unifier;
import de.splatgames.aether.nodes.analysis.unify.UnifyResult;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Replays and fuzzes bounded checker type programs against unification and every structural rule.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CheckTypeFuzzTest {

    @FuzzTest(maxDuration = "10s")
    void unifiesWithoutThrowing(@NotNull final byte[] input) {
        final Program program = program(input);
        final Unifier<CheckType> unifier = Unifier.of(program.table(), XiniTypeStructure.INSTANCE);
        final UnifyResult<CheckType> result = unifier.unify(program.left(), program.right());

        assertThat(result).isNotNull();
        if (result.isUnified()) {
            if (!program.left().hasError() && !program.right().hasError()) {
                assertThat(unifier.resolve(program.left())).isEqualTo(unifier.resolve(program.right()));
            }
        } else {
            assertThat(program.table().size()).isEqualTo(program.variables().size());
            for (final InferenceVar variable : program.variables()) {
                assertThat(program.table().root(variable)).isEqualTo(variable);
                assertThat(program.table().isBound(variable)).isFalse();
            }
        }
        assertThat(TypeRules.data(program.left(), TypeMembers.OPAQUE)).isNotNull();
        assertThat(TypeRules.mapKey(program.left(), TypeMembers.OPAQUE)).isNotNull();
        assertThat(TypeRules.keyStorable(program.left(), TypeMembers.OPAQUE)).isNotNull();
        assertThat(TypeRules.hostParameter(program.left(), TypeMembers.OPAQUE)).isNotNull();
        assertThat(TypeRules.hostResult(program.left(), TypeMembers.OPAQUE)).isNotNull();
    }

    @Test
    @DisplayName("committed seeds decode to their named unification shapes")
    void seedsDecodeToTheirShapes() {
        final Program listVariableInteger = program(new byte[]{0x04, 0x07, 0x00});
        assertThat(listVariableInteger.left().form()).isEqualTo(CheckType.Form.LIST);
        assertThat(listVariableInteger.left().arguments().getFirst().form()).isEqualTo(CheckType.Form.VARIABLE);
        assertThat(listVariableInteger.right()).isEqualTo(CheckType.INT);

        final Program occurs = program(new byte[]{0x20, 0x07, 0x04});
        assertThat(occurs.left().form()).isEqualTo(CheckType.Form.OPTIONAL);
        assertThat(occurs.left().arguments().getFirst()).isEqualTo(occurs.right());

        final Program tupleArity = program(new byte[]{0x60, 0x64, 0x07, 0x08});
        assertThat(tupleArity.left().form()).isEqualTo(CheckType.Form.TUPLE);
        assertThat(tupleArity.right().form()).isEqualTo(CheckType.Form.TUPLE);
        assertThat(tupleArity.left().arguments()).hasSize(2);
        assertThat(tupleArity.right().arguments()).hasSize(3);

        final Program errorLeaf = program(new byte[]{0x03, 0x00});
        assertThat(errorLeaf.left()).isEqualTo(CheckType.ERROR);
        assertThat(errorLeaf.right()).isEqualTo(CheckType.INT);
    }

    /**
     * Decodes a bounded byte program into two terms over one unification table.
     *
     * <p>Every command appends one composite term. Its upper three bits select the constructor and its remaining bits
     * select existing operands. The final two bytes select the two terms to unify. A program with {@code n} bytes has
     * at most {@code n - 2} constructed nodes and never more than 256.
     *
     * @param input byte program
     * @return terms, their table and the variables whose failed bindings are checked
     */
    @NotNull
    private static Program program(@NotNull final byte[] input) {
        final UnificationTable<CheckType> table = UnificationTable.create();
        final List<InferenceVar> variables = List.of(table.newVar(0), table.newVar(0), table.newVar(0));
        final List<CheckType> values = new ArrayList<>(List.of(CheckType.INT, CheckType.LONG, CheckType.STRING,
                CheckType.ERROR, CheckType.variable(variables.get(0)), CheckType.variable(variables.get(1)),
                CheckType.variable(variables.get(2))));
        final int commands = Math.min(Math.max(0, input.length - 2), 256);
        for (int index = 0; index < commands; index++) {
            final int command = Byte.toUnsignedInt(input[index]);
            final CheckType first = values.get(command % values.size());
            final CheckType next = switch (command >>> 5) {
                case 0 -> CheckType.listOf(first);
                case 1 -> CheckType.optionalOf(first);
                case 2 -> CheckType.mapOf(CheckType.STRING, first);
                case 3 -> CheckType.tupleOf(children(values, command, 2 + ((command >>> 2) & 3)));
                case 4 -> CheckType.resultOf(first, values.get((command >>> 1) % values.size()));
                case 5 -> CheckType.functionOf(children(values, command, command & 3),
                        values.get((command >>> 2) % values.size()));
                case 6 -> CheckType.mapOf(first, values.get((command >>> 1) % values.size()));
                default -> CheckType.functionOf(children(values, command, 1 + (command & 3)), first);
            };
            values.add(next);
        }
        final int leftIndex = input.length < 2 ? 0 : Byte.toUnsignedInt(input[input.length - 2]) % values.size();
        final int rightIndex = input.length < 2 ? 1 : Byte.toUnsignedInt(input[input.length - 1]) % values.size();
        return new Program(table, variables, values.get(leftIndex), values.get(rightIndex));
    }

    /**
     * Selects a fixed number of existing terms in cyclic order.
     *
     * @param values terms available before the current command
     * @param command source of the first index
     * @param count required child count
     * @return selected children in source order
     */
    @NotNull
    private static List<CheckType> children(@NotNull final List<CheckType> values, final int command, final int count) {
        final List<CheckType> children = new ArrayList<>(count);
        for (int index = 0; index < count; index++) {
            children.add(values.get((command + index) % values.size()));
        }
        return List.copyOf(children);
    }

    /**
     * Holds one decoded program and its mutable unification state.
     *
     * @param table table shared by all terms
     * @param variables allocated table variables
     * @param left left unification operand
     * @param right right unification operand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Program(@NotNull UnificationTable<CheckType> table, @NotNull List<InferenceVar> variables,
                           @NotNull CheckType left, @NotNull CheckType right) {
    }
}
