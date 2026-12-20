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
import de.splatgames.aether.xini.script.type.CheckType;
import de.splatgames.aether.xini.script.type.XiniTypeStructure;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Verifies how types are rendered for messages, including unsolved literal variables.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TypeDisplayTest {
    private final Unifier<CheckType> unifier = Unifier.of(UnificationTable.create(), XiniTypeStructure.INSTANCE);
    private final LiteralVariables literals = new LiteralVariables(this.unifier);
    private final TypeDisplay display = new TypeDisplay(this.unifier, this.literals, _ -> false);

    @Test
    @DisplayName("a resolved type shows its canonical name")
    void showsResolvedTypes() {
        assertThat(this.display.of(CheckType.INT)).isEqualTo("int");
        assertThat(this.display.of(CheckType.UNIT)).isEqualTo("()");
        assertThat(this.display.of(CheckType.listOf(CheckType.STRING))).isEqualTo("List<string>");
    }

    @Test
    @DisplayName("an unsolved literal variable shows its default type and any other variable an underscore")
    void showsVariables() {
        final CheckType integer = CheckType.variable(this.literals.create(
                LiteralClassifier.classify("5").value(), "5", Span.of(0, 0, 1), LiteralVariables.Kind.INTEGER)
                .variable());
        final CheckType decimal = CheckType.variable(this.literals.create(
                LiteralClassifier.classify("5.5").value(), "5.5", Span.of(0, 0, 1), LiteralVariables.Kind.DECIMAL)
                .variable());

        assertThat(this.display.of(integer)).isEqualTo("int");
        assertThat(this.display.of(decimal)).isEqualTo("double");
        assertThat(this.display.of(this.literals.fresh())).isEqualTo("_");
    }

    @Test
    @DisplayName("a variable that was bound shows its binding")
    void showsBoundVariables() {
        final CheckType variable = this.literals.fresh();
        this.unifier.unify(CheckType.LONG, variable);

        assertThat(this.display.of(variable)).isEqualTo("long");
        assertThatThrownBy(() -> this.display.of(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a built-in type whose name means another type in the file shows its path, at every depth")
    void showsPathOfHiddenTypes() {
        final TypeDisplay own = new TypeDisplay(this.unifier, this.literals,
                Set.of("List", "Value", "Section")::contains);

        assertThat(own.of(CheckType.listOf(CheckType.mapOf(CheckType.STRING, CheckType.listOf(CheckType.INT)))))
                .isEqualTo("xini.prelude::List<Map<string, xini.prelude::List<int>>>");
        assertThat(own.of(CheckType.VALUE)).isEqualTo("xini.prelude::Value");
        assertThat(own.of(CheckType.SECTION)).isEqualTo("xini.prelude::Section");
        assertThat(own.of(CheckType.INT)).isEqualTo("int");
        assertThat(CheckType.listOf(CheckType.INT).name()).isEqualTo("List<int>");
    }
}
