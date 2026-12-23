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

import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.TypeMembers;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies the solver on its own: unification of composites, poison, inference sites and the size limit.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class InferenceTest {
    private static final Span SPAN = Span.of(0, 0, 1);
    private final Diagnostics diagnostics = Diagnostics.create();
    private final Inference inference = new Inference(new CheckReports(this.diagnostics),
            new Conversions(TypeMembers.NONE, 0), _ -> false);

    @NotNull
    private List<String> codes() {
        return this.diagnostics.snapshot().all().stream()
                .map(item -> item.code() == null ? "BUG" : item.code().id()).toList();
    }

    @Test
    @DisplayName("an open part of a composite takes the type of the part it meets")
    void unifiesComposites() {
        final CheckType open = this.inference.site("[]", SPAN);
        final CheckType solved = this.inference.unifyOperands(CheckType.listOf(open),
                CheckType.listOf(CheckType.LONG));

        assertThat(solved).isEqualTo(CheckType.listOf(CheckType.LONG));
        assertThat(this.inference.resolve(open)).isEqualTo(CheckType.LONG);
        assertThat(this.codes()).isEmpty();
    }

    @Test
    @DisplayName("a type that would contain itself is a mismatch, not a bug")
    void rejectsInfiniteTypes() {
        final CheckType open = this.inference.site("[]", SPAN);
        final Draft draft = Draft.of(Draft.Kind.LIST, SPAN, CheckType.listOf(open));

        assertThat(this.inference.coerce(draft, open, Inference.Style.MISMATCH)).isFalse();
        assertThat(this.codes()).containsExactly("XINI2301");
        assertThat(this.inference.isPoisoned(open)).isTrue();
    }

    @Test
    @DisplayName("a variable that met an error type is poisoned, also after it joined another one")
    void poisonsVariables() {
        final CheckType first = this.inference.site("None", SPAN);
        final CheckType second = this.inference.site("None", SPAN);
        this.inference.coerce(Draft.error(SPAN), first, Inference.Style.MISMATCH);
        this.inference.unifyOperands(first, second);

        assertThat(this.inference.isPoisoned(second)).isTrue();
        assertThat(this.inference.claimUnsolved(second)).isFalse();
        assertThat(this.inference.known(Draft.of(Draft.Kind.LIST, SPAN, second))).isEqualTo(CheckType.ERROR);
        assertThat(this.codes()).isEmpty();
    }

    @Test
    @DisplayName("an unsolved root is claimed once, whatever the number of types it occurs in")
    void claimsUnsolvedOnce() {
        final CheckType open = this.inference.site("Ok", SPAN);

        assertThat(this.inference.claimUnsolved(CheckType.resultOf(CheckType.INT, open))).isTrue();
        assertThat(this.inference.claimUnsolved(open)).isFalse();
        assertThat(this.inference.sites()).hasSize(1);
    }

    @Test
    @DisplayName("an operand whose type is needed now and that nothing determines is XINI2304 once")
    void reportsUnknownOperands() {
        final Draft draft = Draft.of(Draft.Kind.INDEX, SPAN, this.inference.site("[]", SPAN));

        assertThat(this.inference.known(draft)).isEqualTo(CheckType.ERROR);
        assertThat(this.inference.known(draft)).isEqualTo(CheckType.ERROR);
        assertThat(this.codes()).containsExactly("XINI2304");
    }

    @Test
    @DisplayName("a type over the size limit is XINI2300 once and an error type")
    void limitsTypes() {
        CheckType type = CheckType.INT;
        for (int index = 0; index < 40; index++) {
            type = CheckType.tupleOf(List.of(type, type));
        }

        assertThat(this.inference.limited(type, SPAN)).isEqualTo(CheckType.ERROR);
        assertThat(this.inference.limited(type, SPAN)).isEqualTo(CheckType.ERROR);
        assertThat(this.inference.limited(CheckType.INT, SPAN)).isEqualTo(CheckType.INT);
        assertThat(this.codes()).containsExactly("XINI2300");
    }
}
