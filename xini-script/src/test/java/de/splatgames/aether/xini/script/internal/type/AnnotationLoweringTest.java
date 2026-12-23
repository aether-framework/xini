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

import de.splatgames.aether.nodes.control.Cancellation;
import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.nodes.diagnostic.report.Diagnostics;
import de.splatgames.aether.xini.model.query.FileKey;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.script.ScriptSyntax;
import de.splatgames.aether.xini.script.XiniScriptQueries;
import de.splatgames.aether.xini.script.check.TypeAnnotations;
import de.splatgames.aether.xini.script.name.ScriptItems;
import de.splatgames.aether.xini.script.name.XiniNamespace;
import de.splatgames.aether.xini.script.support.ScriptLoads;
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.syntax.view.script.declaration.FnDeclView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ParamView;
import de.splatgames.aether.xini.syntax.view.script.declaration.ScriptItemView;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies that the annotation seam lowers types like the declaration pass does.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class AnnotationLoweringTest {
    private static final String SOURCE = """
            #xini 1
            #scripts allow
            script {
              type Port = u16;
              struct Point { x: int }
              fn probe(a: int, b: List<int>, c: Port, d: Unknown, e: Map<int>, f: Point, g: Foo<int>) -> int = 1;
            }
            """;

    @NotNull
    private static List<ParamView> parameters(@NotNull final ScriptLoads.Load load) {
        final FileKey file = new FileKey(load.key(), load.key().root());
        final ScriptItems items = load.evaluator().get(XiniScriptQueries.SCRIPT_ITEMS, file);
        final ScriptSyntax syntax = load.evaluator().get(XiniScriptQueries.SCRIPT_SYNTAX, file);
        final ScriptItems.Declaration declaration = items.find("probe", XiniNamespace.VALUE);
        final FnDeclView view = (FnDeclView) ScriptItemView.TYPE.cast(
                syntax.tree().root().coveringNode(declaration.span().range()));
        return view.parameters().parameters();
    }

    @NotNull
    private static TypeAnnotations seam(@NotNull final ScriptLoads.Load load, @NotNull final Diagnostics sink) {
        final FileKey file = new FileKey(load.key(), load.key().root());
        return AnnotationLowering.of(load.key().root(), load.evaluator().get(XiniScriptQueries.SCOPES, load.key()),
                load.evaluator().get(XiniModelQueries.QUANTITY_TYPES, file),
                load.evaluator().get(XiniScriptQueries.TYPE_TABLE, load.key()), sink, Cancellation.NONE,
                Optional::empty);
    }

    @Test
    @DisplayName("built-in, generic, alias and declared types lower to their checker types")
    void lowersTypes() {
        final ScriptLoads.Load load = ScriptLoads.load("t.xini", SOURCE);
        final Diagnostics sink = Diagnostics.create();
        final TypeAnnotations seam = seam(load, sink);
        final List<ParamView> parameters = parameters(load);

        assertThat(seam.lower(parameters.get(0).type())).isEqualTo(CheckType.INT);
        assertThat(seam.lower(parameters.get(1).type())).isEqualTo(CheckType.listOf(CheckType.INT));
        assertThat(seam.lower(parameters.get(2).type()).name()).isEqualTo("u16");
        assertThat(seam.lower(parameters.get(5).type()).name()).isEqualTo("Point");
        assertThat(sink.snapshot().all()).isEmpty();
    }

    @Test
    @DisplayName("an unknown type and a wrong argument count are reported into the sink and give the error type")
    void reportsProblems() {
        final ScriptLoads.Load load = ScriptLoads.load("t.xini", SOURCE);
        final Diagnostics sink = Diagnostics.create();
        final TypeAnnotations seam = seam(load, sink);
        final List<ParamView> parameters = parameters(load);

        assertThat(seam.lower(parameters.get(3).type())).isEqualTo(CheckType.ERROR);
        assertThat(seam.lower(parameters.get(4).type())).isEqualTo(CheckType.ERROR);
        assertThat(seam.lower(parameters.get(6).type())).isEqualTo(CheckType.ERROR);
        final List<Diagnostic> reported = sink.snapshot().all();
        assertThat(reported).extracting(item -> item.code().id()).containsExactly("XINI2202", "XINI2305",
                "XINI2305");
        assertThat(reported.getFirst().message().toPlainString()).isEqualTo("unknown type `Unknown`");
    }

    @Test
    @DisplayName("the seam rejects a null annotation and null construction arguments")
    void rejectsNulls() {
        final ScriptLoads.Load load = ScriptLoads.load("t.xini", SOURCE);
        final TypeAnnotations seam = seam(load, Diagnostics.create());

        assertThatThrownBy(() -> seam.lower(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> AnnotationLowering.of(load.key().root(), null, null, null, Diagnostics.create(),
                Cancellation.NONE, Optional::empty)).isInstanceOf(NullPointerException.class);
    }
}
