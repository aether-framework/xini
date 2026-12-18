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

import de.splatgames.aether.nodes.analysis.unify.InferenceVar;
import de.splatgames.aether.nodes.analysis.unify.UnificationTable;
import de.splatgames.aether.nodes.analysis.unify.Unifier;
import de.splatgames.aether.nodes.analysis.unify.UnifyResult;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the checker type adapter against the real framework unifier.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniTypeStructureTest {

    @Test
    @DisplayName("callbacks expose variables children shapes and poison")
    void exposesStructure() {
        final InferenceVar variable = new InferenceVar(3);
        final CheckType term = XiniTypeStructure.INSTANCE.fromVariable(variable);
        assertThat(XiniTypeStructure.INSTANCE.asVariable(term)).isEqualTo(variable);
        assertThat(XiniTypeStructure.INSTANCE.sameShape(CheckType.INT, CheckType.builtIn("i32"))).isTrue();
        assertThat(XiniTypeStructure.INSTANCE.sameShape(CheckType.INT, CheckType.LONG)).isFalse();
        assertThat(XiniTypeStructure.INSTANCE.sameShape(CheckType.tupleOf(List.of(CheckType.INT, CheckType.INT)),
                CheckType.tupleOf(List.of(CheckType.INT, CheckType.INT, CheckType.INT)))).isFalse();
        assertThat(XiniTypeStructure.INSTANCE.isError(CheckType.ERROR)).isTrue();
        assertThat(XiniTypeStructure.INSTANCE.arity(CheckType.listOf(CheckType.INT))).isEqualTo(1);
        assertThatThrownBy(() -> XiniTypeStructure.INSTANCE.child(CheckType.INT, 0))
                .isInstanceOf(IndexOutOfBoundsException.class);
    }

    @Test
    @DisplayName("shape comparison distinguishes variables results and function arities")
    void distinguishesStructuralShapes() {
        assertThat(XiniTypeStructure.INSTANCE.sameShape(CheckType.optionalOf(CheckType.variable(new InferenceVar(0))),
                CheckType.optionalOf(CheckType.LONG))).isTrue();
        assertThat(XiniTypeStructure.INSTANCE.sameShape(CheckType.resultOf(CheckType.variable(new InferenceVar(0)),
                CheckType.STRING), CheckType.resultOf(CheckType.INT, CheckType.variable(new InferenceVar(1)))))
                .isTrue();
        assertThat(XiniTypeStructure.INSTANCE.sameShape(CheckType.functionOf(List.of(CheckType.INT), CheckType.STRING),
                CheckType.functionOf(List.of(CheckType.INT, CheckType.STRING), CheckType.STRING))).isFalse();
    }

    @Test
    @DisplayName("callbacks reject null and incorrect replacement child counts")
    void rejectsCallbackMisuse() {
        assertThatNullPointerException().isThrownBy(() -> XiniTypeStructure.INSTANCE.asVariable(null));
        assertThatNullPointerException().isThrownBy(() -> XiniTypeStructure.INSTANCE.fromVariable(null));
        assertThatNullPointerException().isThrownBy(() -> XiniTypeStructure.INSTANCE.sameShape(null, CheckType.INT));
        assertThatNullPointerException().isThrownBy(() -> XiniTypeStructure.INSTANCE.sameShape(CheckType.INT, null));
        assertThatNullPointerException().isThrownBy(() -> XiniTypeStructure.INSTANCE.arity(null));
        assertThatNullPointerException().isThrownBy(() -> XiniTypeStructure.INSTANCE.child(null, 0));
        assertThatNullPointerException().isThrownBy(() -> XiniTypeStructure.INSTANCE.withChildren(null, List.of()));
        assertThatNullPointerException().isThrownBy(() -> XiniTypeStructure.INSTANCE.withChildren(CheckType.INT, null));
        assertThatNullPointerException().isThrownBy(() -> XiniTypeStructure.INSTANCE.withChildren(
                CheckType.listOf(CheckType.INT), Arrays.asList((CheckType) null)));
        assertThatNullPointerException().isThrownBy(() -> XiniTypeStructure.INSTANCE.isError(null));
        assertThatThrownBy(() -> XiniTypeStructure.INSTANCE.withChildren(CheckType.listOf(CheckType.INT), List.of()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("generic composites unify and resolve to literal names")
    void unifiesComposites() {
        final UnificationTable<CheckType> table = UnificationTable.create();
        final CheckType key = CheckType.variable(table.newVar(0));
        final CheckType value = CheckType.variable(table.newVar(0));
        final CheckType inferred = CheckType.mapOf(key, CheckType.listOf(value));
        final CheckType actual = CheckType.mapOf(CheckType.STRING, CheckType.listOf(CheckType.INT));
        final Unifier<CheckType> unifier = Unifier.of(table, XiniTypeStructure.INSTANCE);
        assertThat(unifier.unify(inferred, actual).isUnified()).isTrue();
        assertThat(unifier.resolve(inferred).name()).isEqualTo("Map<string, List<int>>");
        assertThat(unifier.unify(CheckType.INT, CheckType.LONG))
                .isEqualTo(new UnifyResult.Mismatch<>(CheckType.INT, CheckType.LONG, CheckType.INT, CheckType.LONG));
    }

    @Test
    @DisplayName("poison unifies without binding a variable and occurs checks remain active")
    void handlesPoisonAndOccursCheck() {
        final UnificationTable<CheckType> table = UnificationTable.create();
        final CheckType variable = CheckType.variable(table.newVar(0));
        final Unifier<CheckType> unifier = Unifier.of(table, XiniTypeStructure.INSTANCE);
        assertThat(unifier.unify(variable, CheckType.ERROR).isUnified()).isTrue();
        assertThat(unifier.resolve(variable)).isEqualTo(variable);
        assertThat(unifier.unify(variable, CheckType.optionalOf(variable)))
                .isInstanceOf(UnifyResult.InfiniteType.class);
    }

    @Test
    @DisplayName("deep chains unify iteratively and failed unification leaves variables unbound")
    void handlesDeepAndFailedUnification() {
        CheckType left = CheckType.INT;
        CheckType right = CheckType.INT;
        for (int index = 0; index < 10_000; index++) {
            left = CheckType.listOf(left);
            right = CheckType.listOf(right);
        }
        final Unifier<CheckType> deepUnifier = Unifier.of(UnificationTable.create(), XiniTypeStructure.INSTANCE);
        assertThat(deepUnifier.unify(left, right).isUnified()).isTrue();

        final UnificationTable<CheckType> table = UnificationTable.create();
        final CheckType variable = CheckType.variable(table.newVar(0));
        final Unifier<CheckType> unifier = Unifier.of(table, XiniTypeStructure.INSTANCE);
        assertThat(unifier.unify(CheckType.tupleOf(List.of(variable, CheckType.INT)),
                CheckType.tupleOf(List.of(CheckType.STRING, CheckType.LONG)))).isInstanceOf(UnifyResult.Mismatch.class);
        assertThat(unifier.resolve(variable)).isEqualTo(variable);
    }
}
