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

package de.splatgames.aether.xini.script.hir;

import de.splatgames.aether.nodes.analysis.Name;
import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.script.name.ItemKind;
import de.splatgames.aether.xini.script.name.XiniSymbol;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.FunctionSignature;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies that a checked function keeps its parameters at the front of its locals.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HirFunctionTest {
    private static final Span SPAN = Span.of(0, 0, 1);
    private static final XiniSymbol.Item ITEM =
            new XiniSymbol.Item(Name.of("f"), ItemKind.FN, ResourceId.parse("mem:/app.xini"));
    private static final FunctionSignature SIGNATURE = FunctionSignature.of("f",
            List.of(new FunctionSignature.Parameter("a", CheckType.INT)), CheckType.UNIT);
    private static final HirExpr BODY = new HirExpr.Unit(SPAN);

    @Test
    @DisplayName("locals start with the parameters in declaration order")
    void acceptsParametersFirst() {
        final LocalId a = new LocalId(0, "a");
        final List<LocalId> locals = new ArrayList<>(List.of(a, new LocalId(1, "b")));
        final HirFunction function = new HirFunction(ITEM, SIGNATURE, List.of(a), BODY, locals, SPAN);
        locals.clear();

        assertThat(function.locals()).hasSize(2);
        assertThat(function.parameters()).containsExactly(a);
    }

    @Test
    @DisplayName("locals that do not start with the parameters are rejected")
    void rejectsLocalsWithoutParameters() {
        final LocalId a = new LocalId(0, "a");

        assertThatThrownBy(() -> new HirFunction(ITEM, SIGNATURE, List.of(a), BODY, List.of(), SPAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirFunction(ITEM, SIGNATURE, List.of(a), BODY,
                List.of(new LocalId(1, "b"), a), SPAN)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a function without parameters accepts any locals and rejects null components")
    void acceptsNoParameters() {
        assertThat(new HirFunction(ITEM, SIGNATURE, List.of(), BODY, List.of(new LocalId(0, "x")), SPAN).locals())
                .hasSize(1);
        assertThatThrownBy(() -> new HirFunction(ITEM, SIGNATURE, List.of(), null, List.of(), SPAN))
                .isInstanceOf(NullPointerException.class);
    }
}
