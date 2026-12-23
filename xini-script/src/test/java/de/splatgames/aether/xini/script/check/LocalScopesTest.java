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

import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.type.CheckType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies scoping, shadowing, identities and the linear cost of the local scope structure.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class LocalScopesTest {
    private static final Span SPAN = Span.of(0, 0, 1);

    @Test
    @DisplayName("a declared local is found until its block ends")
    void hidesLocalsAfterTheirBlock() {
        final LocalScopes scopes = new LocalScopes();
        scopes.open();
        scopes.declare("a", CheckType.INT, false, SPAN, false);
        scopes.open();
        scopes.declare("b", CheckType.LONG, true, SPAN, false);

        assertThat(scopes.find("a")).isNotNull();
        assertThat(scopes.find("b").mutable()).isTrue();
        assertThat(scopes.depth()).isEqualTo(2);

        scopes.close();

        assertThat(scopes.find("b")).isNull();
        assertThat(scopes.find("a").type()).isEqualTo(CheckType.INT);
        assertThat(scopes.find("zzz")).isNull();
    }

    @Test
    @DisplayName("an inner declaration shadows an outer one and the outer one returns with the block end")
    void restoresShadowedLocals() {
        final LocalScopes scopes = new LocalScopes();
        scopes.open();
        final LocalScopes.Binding outer = scopes.declare("x", CheckType.INT, false, SPAN, false);
        scopes.open();
        final LocalScopes.Binding inner = scopes.declare("x", CheckType.STRING, false, SPAN, false);

        assertThat(scopes.find("x")).isSameAs(inner);
        assertThat(scopes.shadows()).isEmpty();

        scopes.close();

        assertThat(scopes.find("x")).isSameAs(outer);
    }

    @Test
    @DisplayName("a second declaration in one block is recorded as a shadow and gets a new identity")
    void recordsSameBlockShadows() {
        final LocalScopes scopes = new LocalScopes();
        scopes.open();
        final LocalScopes.Binding first = scopes.declare("x", CheckType.INT, false, SPAN, false);
        final LocalScopes.Binding second = scopes.declare("x", CheckType.STRING, false, SPAN, false);

        assertThat(scopes.shadows()).containsExactly(new LocalScopes.Shadow(first, second));
        assertThat(first.id()).isEqualTo(new LocalId(0, "x"));
        assertThat(second.id()).isEqualTo(new LocalId(1, "x"));
        assertThat(scopes.find("x")).isSameAs(second);
    }

    @Test
    @DisplayName("identities are never reused after a block ends")
    void neverReusesIdentities() {
        final LocalScopes scopes = new LocalScopes();
        scopes.open();
        scopes.open();
        scopes.declare("a", CheckType.INT, false, SPAN, false);
        scopes.close();
        final LocalScopes.Binding later = scopes.declare("b", CheckType.INT, false, SPAN, true);

        assertThat(later.id().index()).isEqualTo(1);
        assertThat(later.parameter()).isTrue();
        assertThat(scopes.bindings()).extracting(binding -> binding.id().name()).containsExactly("a", "b");
    }

    @Test
    @DisplayName("reads are counted per binding")
    void countsReads() {
        final LocalScopes scopes = new LocalScopes();
        scopes.open();
        final LocalScopes.Binding binding = scopes.declare("a", CheckType.INT, false, SPAN, false);

        assertThat(binding.reads()).isZero();

        binding.read();
        binding.read();

        assertThat(binding.reads()).isEqualTo(2);
        assertThat(binding.span()).isEqualTo(SPAN);
    }

    @Test
    @DisplayName("closing or declaring without an open block is an illegal state")
    void rejectsMisuse() {
        final LocalScopes scopes = new LocalScopes();

        assertThatThrownBy(scopes::close).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> scopes.declare("a", CheckType.INT, false, SPAN, false))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    @DisplayName("twenty thousand bindings cost three counted steps each and not more as the scope grows")
    void costsLinearTime() {
        final LocalScopes small = fill(10_000);
        final LocalScopes large = fill(20_000);

        assertThat(small.steps()).isEqualTo(30_000L);
        assertThat(large.steps()).isEqualTo(60_000L);
    }

    @NotNull
    private static LocalScopes fill(final int count) {
        final LocalScopes scopes = new LocalScopes();
        scopes.open();
        for (int index = 0; index < count; index++) {
            scopes.declare("v" + index, CheckType.INT, false, SPAN, false);
        }
        for (int index = 0; index < count; index++) {
            assertThat(scopes.find("v" + index)).isNotNull();
        }
        scopes.close();
        return scopes;
    }

    @Test
    @DisplayName("a closure lists its parameters, what it reads from outside and its own locals")
    void recordsClosures() {
        final LocalScopes scopes = new LocalScopes();
        scopes.open();
        final LocalScopes.Binding outer = scopes.declare("a", CheckType.INT, false, SPAN, false);
        final LocalScopes.Frame frame = scopes.openClosure();
        final LocalScopes.Binding parameter = scopes.declare("p", CheckType.INT, false, SPAN, true);
        final LocalScopes.Frame nested = scopes.openClosure();

        assertThat(scopes.isCaptured(outer)).isTrue();
        assertThat(scopes.isCaptured(parameter)).isTrue();
        assertThat(scopes.findInBlock("p")).isNull();

        scopes.read(outer);
        scopes.read(outer);
        scopes.closeClosure();

        assertThat(scopes.isCaptured(parameter)).isFalse();
        assertThat(scopes.findInBlock("p")).isSameAs(parameter);

        scopes.closeClosure();

        assertThat(scopes.isCaptured(outer)).isFalse();
        assertThat(outer.reads()).isEqualTo(2);
        assertThat(frame.parameters()).containsExactly(new LocalId(1, "p"));
        assertThat(frame.captures()).containsExactly(new LocalId(0, "a"));
        assertThat(frame.locals()).containsExactly(new LocalId(1, "p"));
        assertThat(nested.captures()).containsExactly(new LocalId(0, "a"));
        assertThat(nested.locals()).isEmpty();
    }

    @Test
    @DisplayName("the visible locals are listed once, the innermost and latest first, up to a limit")
    void listsVisibleLocals() {
        final LocalScopes scopes = new LocalScopes();
        scopes.open();
        scopes.declare("a", CheckType.INT, false, SPAN, false);
        final LocalScopes.Binding hidden = scopes.declare("x", CheckType.INT, false, SPAN, false);
        scopes.open();
        scopes.declare("gone", CheckType.INT, false, SPAN, false);
        scopes.close();
        scopes.open();
        scopes.declare("b", CheckType.INT, false, SPAN, false);
        final LocalScopes.Binding shown = scopes.declare("x", CheckType.STRING, false, SPAN, false);

        assertThat(scopes.visible(10)).extracting(binding -> binding.id().name()).containsExactly("x", "b", "a");
        assertThat(scopes.visible(10)).contains(shown).doesNotContain(hidden);
        assertThat(scopes.visible(2)).extracting(binding -> binding.id().name()).containsExactly("x", "b");
        assertThat(scopes.visible(0)).isEmpty();
    }
}
