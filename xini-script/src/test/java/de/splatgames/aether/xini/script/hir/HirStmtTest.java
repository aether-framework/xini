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

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.value.XiniValue;
import de.splatgames.aether.xini.script.name.ConfigurationTarget;
import de.splatgames.aether.xini.script.type.CheckType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies the constructor contracts and the equality of the statement records.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class HirStmtTest {
    private static final Span SPAN = Span.of(0, 0, 1);
    private static final HirExpr VALUE = new HirExpr.Unit(SPAN);

    @Test
    @DisplayName("a wildcard let binds nothing and cannot be mutable")
    void validatesLet() {
        assertThat(new HirStmt.Let(null, false, VALUE, SPAN).local()).isNull();
        assertThat(new HirStmt.Let(new LocalId(0, "x"), true, VALUE, SPAN).mutable()).isTrue();
        assertThatThrownBy(() -> new HirStmt.Let(null, true, VALUE, SPAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirStmt.Let(null, false, null, SPAN)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("an assignment and an expression statement reject null components")
    void rejectsNulls() {
        assertThatThrownBy(() -> new HirStmt.Assign(null, VALUE, SPAN)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirStmt.Assign(new LocalId(0, "x"), null, SPAN))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirStmt.Expr(null, SPAN)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirStmt.Expr(VALUE, null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("statements compare structurally and report their span")
    void comparesStructurally() {
        final HirStmt first = new HirStmt.Assign(new LocalId(2, "n"), VALUE, SPAN);

        assertThat(first).isEqualTo(new HirStmt.Assign(new LocalId(2, "n"), VALUE, SPAN))
                .isNotEqualTo(new HirStmt.Assign(new LocalId(3, "n"), VALUE, SPAN));
        assertThat(first.span()).isEqualTo(SPAN);
    }

    @Test
    @DisplayName("an update needs at least one step, copies its steps and rejects a negative field")
    void validatesUpdates() {
        final LocalId local = new LocalId(0, "x");
        final List<HirStmt.Update.Step> path = new ArrayList<>(List.of(
                new HirStmt.Update.Step.Field(1, CheckType.INT), new HirStmt.Update.Step.Index(VALUE, CheckType.INT)));
        final HirStmt.Update update = new HirStmt.Update(local, path, BinaryOperator.ADD, VALUE, SPAN);
        path.clear();

        assertThat(update.path()).hasSize(2);
        assertThat(new HirStmt.Update(local, update.path(), null, VALUE, SPAN)).isNotEqualTo(update);
        assertThatThrownBy(() -> new HirStmt.Update(local, List.of(), null, VALUE, SPAN))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirStmt.Update.Step.Field(-1, CheckType.INT))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new HirStmt.Update.Step.Index(null, CheckType.INT))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a destructuring binding needs a pattern, a value and a span")
    void validatesDestructure() {
        final HirExpr one = new HirExpr.Literal(XiniValue.of(1), CheckType.INT, SPAN);
        final HirPattern any = new HirPattern.Wildcard(CheckType.INT, SPAN);

        assertThat(new HirStmt.Destructure(any, one, SPAN).pattern()).isEqualTo(any);
        assertThatThrownBy(() -> new HirStmt.Destructure(null, one, SPAN)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirStmt.Destructure(any, null, SPAN)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirStmt.Destructure(any, one, null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a write to a key needs a target, a type, a value and a span, and an operator only if it is compound")
    void validatesWrites() {
        final ConfigurationTarget.Key key = new ConfigurationTarget.Key(XiniPath.parse("a.b"),
                ResourceId.parse("mem:/app.xini"));

        assertThat(new HirStmt.WriteKey(key, CheckType.INT, null, VALUE, SPAN).operator()).isNull();
        assertThat(new HirStmt.WriteKey(key, CheckType.INT, BinaryOperator.ADD, VALUE, SPAN))
                .isNotEqualTo(new HirStmt.WriteKey(key, CheckType.INT, null, VALUE, SPAN));
        assertThatThrownBy(() -> new HirStmt.WriteKey(null, CheckType.INT, null, VALUE, SPAN))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirStmt.WriteKey(key, null, null, VALUE, SPAN))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirStmt.WriteKey(key, CheckType.INT, null, null, SPAN))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new HirStmt.WriteKey(key, CheckType.INT, null, VALUE, null))
                .isInstanceOf(NullPointerException.class);
    }
}
