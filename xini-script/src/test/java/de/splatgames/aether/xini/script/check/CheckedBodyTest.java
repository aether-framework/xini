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
import de.splatgames.aether.xini.script.hir.HirExpr;
import de.splatgames.aether.xini.script.hir.LocalId;
import de.splatgames.aether.xini.script.type.CheckType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the result record of a checked body.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CheckedBodyTest {
    private static final Span SPAN = Span.of(0, 0, 1);

    @Test
    @DisplayName("the type of a body is the type of its block and the locals are copied")
    void exposesTypeAndCopiesLocals() {
        final HirExpr.Block block = new HirExpr.Block(List.of(), new HirExpr.Unit(SPAN), CheckType.UNIT, SPAN);
        final List<LocalId> locals = new ArrayList<>(List.of(new LocalId(0, "a")));
        final CheckedBody body = new CheckedBody(block, locals);
        locals.clear();

        assertThat(body.type()).isEqualTo(CheckType.UNIT);
        assertThat(body.locals()).containsExactly(new LocalId(0, "a"));
    }

    @Test
    @DisplayName("null components are rejected")
    void rejectsNulls() {
        assertThatThrownBy(() -> new CheckedBody(null, List.of())).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new CheckedBody(
                new HirExpr.Block(List.of(), null, CheckType.UNIT, SPAN), null))
                .isInstanceOf(NullPointerException.class);
    }
}
