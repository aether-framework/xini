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
 * Verifies the identity of a method and that a checked method keeps its parameters at the front of its locals.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HirMethodTest {
    private static final Span SPAN = Span.of(0, 0, 1);
    private static final ResourceId FILE = ResourceId.parse("mem:/app.xini");
    private static final XiniSymbol.Item POINT = new XiniSymbol.Item(Name.of("Point"), ItemKind.STRUCT, FILE);
    private static final FunctionSignature SIGNATURE = FunctionSignature.of("sum",
            List.of(new FunctionSignature.Parameter("self", CheckType.declared(POINT))), CheckType.UNIT);
    private static final HirExpr BODY = new HirExpr.Unit(SPAN);
    private static final MethodRef METHOD = new MethodRef(POINT, "sum");

    @Test
    @DisplayName("locals start with the receiver and the parameters")
    void acceptsParametersFirst() {
        final LocalId self = new LocalId(0, "self");
        final List<LocalId> locals = new ArrayList<>(List.of(self, new LocalId(1, "b")));
        final HirMethod method = new HirMethod(METHOD, SIGNATURE, List.of(self), BODY, locals, SPAN);
        locals.clear();

        assertThat(method.locals()).hasSize(2);
        assertThat(method.parameters()).containsExactly(self);
    }

    @Test
    @DisplayName("locals that do not start with the parameters and null components are rejected")
    void rejectsWrongLocals() {
        final LocalId self = new LocalId(0, "self");

        assertThatThrownBy(() -> new HirMethod(METHOD, SIGNATURE, List.of(self), BODY, List.of(), SPAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirMethod(METHOD, SIGNATURE, List.of(self), BODY,
                List.of(new LocalId(1, "b"), self), SPAN)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirMethod(null, SIGNATURE, List.of(), BODY, List.of(), SPAN))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirMethod(METHOD, SIGNATURE, List.of(), null, List.of(), SPAN))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a method is named by its struct or enum and its name")
    void identifiesMethods() {
        final XiniSymbol.Item sink = new XiniSymbol.Item(Name.of("Sink"), ItemKind.ENUM, FILE);
        final XiniSymbol.Item function = new XiniSymbol.Item(Name.of("f"), ItemKind.FN, FILE);

        assertThat(METHOD).isEqualTo(new MethodRef(POINT, "sum")).isNotEqualTo(new MethodRef(sink, "sum"));
        assertThatThrownBy(() -> new MethodRef(function, "sum")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MethodRef(POINT, "")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MethodRef(POINT, null)).isInstanceOf(NullPointerException.class);
    }
}
