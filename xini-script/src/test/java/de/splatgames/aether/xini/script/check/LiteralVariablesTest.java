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

import de.splatgames.aether.nodes.analysis.unify.UnificationTable;
import de.splatgames.aether.nodes.analysis.unify.Unifier;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.value.LiteralClassifier;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.XiniTypeStructure;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies obligation bookkeeping: unions, merged order, kind joins and the defaults.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LiteralVariablesTest {
    private static final Span SPAN = Span.of(0, 0, 1);

    private final Unifier<CheckType> unifier = Unifier.of(UnificationTable.create(), XiniTypeStructure.INSTANCE);
    private final LiteralVariables literals = new LiteralVariables(this.unifier);

    @NotNull
    private CheckType literal(@NotNull final String text) {
        final XiniValue value = LiteralClassifier.classify(text).value();
        final LiteralVariables.Kind kind = value instanceof XiniValue.Real
                ? LiteralVariables.Kind.DECIMAL : LiteralVariables.Kind.INTEGER;
        return CheckType.variable(this.literals.create(value, text, SPAN, kind).variable());
    }

    @Test
    @DisplayName("an integer variable defaults to int, or to long when a value needs it")
    void defaultsIntegers() {
        final CheckType small = this.literal("42");
        final CheckType large = this.literal("3000000000");

        assertThat(this.literals.defaultType(small)).isEqualTo(CheckType.INT);
        assertThat(this.literals.defaultType(large)).isEqualTo(CheckType.LONG);
    }

    @Test
    @DisplayName("a decimal variable defaults to double")
    void defaultsDecimals() {
        assertThat(this.literals.defaultType(this.literal("1.5"))).isEqualTo(CheckType.DOUBLE);
        assertThat(this.literals.defaultType(this.literal("NaN"))).isEqualTo(CheckType.DOUBLE);
    }

    @Test
    @DisplayName("a value that only u64 holds defaults to long so that it is reported as not fitting")
    void defaultsU64ToLong() {
        assertThat(this.literals.defaultType(this.literal("18446744073709551615"))).isEqualTo(CheckType.LONG);
    }

    @Test
    @DisplayName("a variable without an obligation has no default")
    void hasNoDefaultWithoutObligations() {
        assertThat(this.literals.defaultType(this.literals.fresh())).isNull();
        assertThat(this.literals.obligations(this.literals.fresh())).isEmpty();
    }

    @Test
    @DisplayName("joined variables merge their obligations in creation order and the larger default wins")
    void joinsVariables() {
        final CheckType first = this.literal("1");
        final CheckType second = this.literal("3000000000");
        final CheckType third = this.literal("2");

        final CheckType joinedLater = this.literals.join(third, first);
        final CheckType all = this.literals.join(joinedLater, second);

        assertThat(this.literals.obligations(all)).extracting(LiteralVariables.Obligation::text)
                .containsExactly("1", "3000000000", "2");
        assertThat(this.literals.defaultType(all)).isEqualTo(CheckType.LONG);
        assertThat(this.literals.obligations(first)).hasSize(3);
        assertThat(this.literals.join(first, second)).isEqualTo(all);
    }

    @Test
    @DisplayName("a decimal obligation decides the default of a joined integer variable")
    void joinsKinds() {
        final CheckType integer = this.literal("1");
        final CheckType decimal = this.literal("0.5");

        final CheckType joined = this.literals.join(integer, decimal);

        assertThat(this.literals.defaultType(joined)).isEqualTo(CheckType.DOUBLE);
    }

    @Test
    @DisplayName("joining with a variable that has no obligation keeps the obligations")
    void joinsWithFreshVariables() {
        final CheckType fresh = this.literals.fresh();
        final CheckType number = this.literal("7");

        final CheckType joined = this.literals.join(fresh, number);

        assertThat(this.literals.obligations(joined)).hasSize(1);
        assertThat(this.literals.defaultType(joined)).isEqualTo(CheckType.INT);
    }

    @Test
    @DisplayName("every obligation and variable is listed in creation order")
    void listsInCreationOrder() {
        this.literal("1");
        this.literals.fresh();
        this.literal("2");

        assertThat(this.literals.all()).extracting(LiteralVariables.Obligation::text).containsExactly("1", "2");
        assertThat(this.literals.variables()).hasSize(3);
    }

    @Test
    @DisplayName("an obligation is marked failed and keeps its conformed value")
    void tracksObligationState() {
        final CheckType number = this.literal("5");
        final LiteralVariables.Obligation obligation = this.literals.obligations(number).getFirst();

        assertThat(obligation.failed()).isFalse();
        assertThat(obligation.conformed()).isNull();
        assertThat(obligation.kind()).isEqualTo(LiteralVariables.Kind.INTEGER);
        assertThat(obligation.span()).isEqualTo(SPAN);

        obligation.conform(XiniValue.of(5));
        obligation.fail();

        assertThat(obligation.failed()).isTrue();
        assertThat(obligation.conformed()).isEqualTo(XiniValue.of(5));
    }
}
