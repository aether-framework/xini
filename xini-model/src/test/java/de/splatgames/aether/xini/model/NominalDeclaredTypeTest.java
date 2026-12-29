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

package de.splatgames.aether.xini.model;

import de.splatgames.aether.nodes.diagnostic.Diagnostic;
import de.splatgames.aether.xini.model.entry.DeclaredType;
import de.splatgames.aether.xini.model.modifier.Declaration;
import de.splatgames.aether.xini.model.path.XiniPath;
import de.splatgames.aether.xini.model.query.KeyRef;
import de.splatgames.aether.xini.model.query.XiniModelQueries;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.XiniType;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies that a quantity type is its declaration: equal shape in two files is two types.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NominalDeclaredTypeTest {

    @Test
    @DisplayName("an equal-looking unit declaration in a second file is another type")
    void equalShapeInAnotherFileIsAnotherType() {
        final ModelLoads.Load load = QuantityFixtures.load(
                "input.xini", "#xini 1\n#include 'base.xini'\nunit Ticks { t = 1, sec = 20t }\n"
                        + "wait: Ticks = 2sec\n",
                "base.xini", "#xini 1\n#module app.base\npub unit Ticks { t = 1, sec = 20t }\n"
                        + "wait: Ticks = 1t\n");
        final Diagnostic diagnostic = QuantityFixtures.only(load, "XINI1108");
        final DeclaredType declared = declared(load, "wait");

        assertAll(
                () -> assertThat(QuantityFixtures.sourceOf(load, diagnostic)).isEqualTo("mem:/input.xini"),
                () -> assertThat(diagnostic.labels().get(0).span().range().start()).isEqualTo(67),
                () -> assertThat(diagnostic.labels().get(0).span().range().end()).isEqualTo(72),
                () -> assertThat(diagnostic.labels().get(1).message().toPlainString()).isEqualTo("declared here"),
                () -> assertThat(diagnostic.labels().get(1).span().range().start()).isEqualTo(67),
                () -> assertThat(diagnostic.notes()).extracting(note -> note.message().toPlainString())
                        .containsExactly("`Ticks` of mem:/base.xini and `Ticks` of mem:/input.xini are two unit "
                                + "declarations; a type is its declaration"),
                () -> assertThat(declared.status()).isEqualTo(DeclaredType.Status.DECLARED),
                () -> assertThat(declared.dissenting()).hasSize(1),
                () -> assertThat(Objects.requireNonNull(declared.quantity()).resource().canonical())
                        .isEqualTo("mem:/base.xini"));
    }

    @Test
    @DisplayName("naming the declaring file's type through its module is the same type")
    void qualifiedNameOfTheSameDeclarationIsNotADifference() {
        final ModelLoads.Load load = QuantityFixtures.load(
                "input.xini", "#xini 1\n#include 'base.xini'\nwait: app.base::Ticks = 2sec\n",
                "base.xini", "#xini 1\n#module app.base\npub unit Ticks { t = 1, sec = 20t }\n"
                        + "wait: Ticks = 1t\n");
        final DeclaredType declared = declared(load, "wait");

        assertAll(
                () -> assertThat(QuantityFixtures.codes(load)).isEmpty(),
                () -> assertThat(declared.dissenting()).isEmpty(),
                () -> assertThat(Objects.requireNonNull(declared.quantity()).resource().canonical())
                        .isEqualTo("mem:/base.xini"));
    }

    @Test
    @DisplayName("the quantity declaration is found at any depth of the annotation")
    void quantityAtAnyDepth() {
        final ModelLoads.Load load = QuantityFixtures.load("input.xini", """
                #xini 1
                unit Q { u = 1 }
                plain: Q
                maybe: Q?
                many: List<Q>
                table: Map<string, Q>
                number: int
                """);

        assertAll(
                () -> assertThat(quantityName(load, "plain")).isEqualTo("Q"),
                () -> assertThat(quantityName(load, "maybe")).isEqualTo("Q"),
                () -> assertThat(quantityName(load, "many")).isEqualTo("Q"),
                () -> assertThat(quantityName(load, "table")).isEqualTo("Q"),
                () -> assertThat(declared(load, "number").quantity()).isNull(),
                () -> assertThat(declared(load, "undeclared").quantity()).isNull(),
                () -> assertThat(declared(load, "undeclared").status()).isEqualTo(DeclaredType.Status.UNDECLARED));
    }

    @Test
    @DisplayName("an invalid annotation carries no quantity declaration")
    void invalidAnnotationHasNoQuantity() {
        final ModelLoads.Load load = QuantityFixtures.load("input.xini", """
                #xini 1
                unit Q { u = 1 }
                bad: Map<int, Q>
                """);
        final DeclaredType declared = declared(load, "bad");

        assertAll(
                () -> assertThat(declared.status()).isEqualTo(DeclaredType.Status.INVALID),
                () -> assertThat(declared.quantity()).isNull());
    }

    @Test
    @DisplayName("results that differ only in their declaration are not equal")
    @SuppressWarnings("removal")
    void equalsDistinguishesDeclarations() {
        final ModelLoads.Load load = QuantityFixtures.load(
                "input.xini", "#xini 1\n#include 'base.xini'\nunit Ticks { t = 1 }\nk: Ticks = 1t\n",
                "base.xini", "#xini 1\n#module app.base\npub unit Ticks { t = 1 }\n");
        final QuantityDeclaration own = load.evaluator().get(XiniModelQueries.QUANTITY_TYPES,
                QuantityFixtures.file(load, "input.xini")).find("Ticks");
        final QuantityDeclaration foreign = load.evaluator().get(XiniModelQueries.QUANTITY_TYPES,
                QuantityFixtures.file(load, "base.xini")).find("Ticks");
        final Declaration site = load.evaluator().get(XiniModelQueries.FILE_ENTRIES,
                QuantityFixtures.file(load, "input.xini")).declarations().getFirst();
        final XiniType type = Objects.requireNonNull(own).type();
        final DeclaredType first = DeclaredType.declared(site.path(), Objects.requireNonNull(type), own, site,
                List.of());
        final DeclaredType same = DeclaredType.declared(site.path(), type, own, site, List.of());
        final DeclaredType other = DeclaredType.declared(site.path(), type, foreign, site, List.of());

        assertAll(
                () -> assertThat(Objects.requireNonNull(foreign).type()).isEqualTo(type),
                () -> assertThat(first).isEqualTo(same),
                () -> assertThat(first.hashCode()).isEqualTo(same.hashCode()),
                () -> assertThat(first).isNotEqualTo(other));
    }

    @NotNull
    private static DeclaredType declared(@NotNull final ModelLoads.Load load, @NotNull final String path) {
        return load.evaluator().get(XiniModelQueries.DECLARED_TYPE, new KeyRef(load.key(), XiniPath.of(path)));
    }

    @NotNull
    private static String quantityName(@NotNull final ModelLoads.Load load, @NotNull final String path) {
        return Objects.requireNonNull(declared(load, path).quantity(), "quantity of " + path).name();
    }
}
