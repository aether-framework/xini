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

package de.splatgames.aether.xini.isolation.wire;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import de.splatgames.aether.xini.model.type.QuantityDeclaration;
import de.splatgames.aether.xini.model.type.QuantityTypes;
import de.splatgames.aether.xini.model.type.XiniType;
import de.splatgames.aether.xini.model.type.XiniUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies file-scoped quantity lookup and reverse tagging.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class QuantityCatalogTest {

    /**
     * Returns stable empty-catalog behavior.
     */
    @Test
    void exposesSharedEmptyCatalog() {
        final QuantityCatalog empty = QuantityCatalog.empty();

        assertThat(empty.files()).isEmpty();
        assertThat(empty.find(ResourceId.parse("mem:/none.xini"), "Ticks")).isNull();
        assertThat(empty.toString()).isEqualTo("QuantityCatalog[files=0, types=0]");
        assertThat(QuantityCatalog.empty()).isSameAs(empty);
    }

    /**
     * Selects the first declaring file for structurally equal types.
     */
    @Test
    void tagsEqualTypesWithFirstFile() {
        final ResourceId first = ResourceId.parse("mem:/a.xini");
        final ResourceId second = ResourceId.parse("mem:/b.xini");
        final XiniType ticks = quantity("Ticks", 20);
        final QuantityCatalog catalog = QuantityCatalog.of(List.of(
                quantities(first, declaration(first, ticks)),
                quantities(second, declaration(second, ticks))));

        assertThat(catalog.declaringFile(ticks)).isEqualTo(first);
        assertThat(catalog.find(second, "Ticks")).isEqualTo(ticks);
        assertThat(catalog.files()).containsExactly(first, second);
        assertThat(catalog.toString()).isEqualTo("QuantityCatalog[files=2, types=2]");
    }

    /**
     * Keeps structurally different same-name declarations attached to their own file.
     */
    @Test
    void distinguishesDifferentSameNameDeclarations() {
        final ResourceId first = ResourceId.parse("mem:/a.xini");
        final ResourceId second = ResourceId.parse("mem:/b.xini");
        final XiniType slow = quantity("Ticks", 20);
        final XiniType fast = quantity("Ticks", 10);
        final QuantityCatalog catalog = QuantityCatalog.of(List.of(
                quantities(first, declaration(first, slow)),
                quantities(second, declaration(second, fast))));

        assertThat(catalog.declaringFile(slow)).isEqualTo(first);
        assertThat(catalog.declaringFile(fast)).isEqualTo(second);
        assertThat(catalog.find(first, "Ticks")).isEqualTo(slow);
        assertThat(catalog.find(second, "Ticks")).isEqualTo(fast);
    }

    /**
     * Does not bypass a poisoned first declaration during reverse lookup.
     */
    @Test
    void keepsPoisonedFirstDeclarationPoisoned() {
        final ResourceId file = ResourceId.parse("mem:/poisoned.xini");
        final XiniType ticks = quantity("Ticks", 20);
        final QuantityDeclaration poisoned = new QuantityDeclaration(file, "Ticks", false, Span.of(0, 0, 1),
                Span.of(0, 0, 1), XiniType.LONG, List.of(), null);
        final QuantityCatalog catalog = QuantityCatalog.of(List.of(QuantityTypes.of(file,
                List.of(poisoned, declaration(file, ticks)))));

        assertThat(catalog.find(file, "Ticks")).isNull();
        assertThat(catalog.declaringFile(ticks)).isNull();
    }

    /**
     * Rejects duplicate resources and non-quantity reverse lookups.
     */
    @Test
    void rejectsInvalidCatalogInputs() {
        final ResourceId file = ResourceId.parse("mem:/a.xini");
        final QuantityTypes empty = QuantityTypes.empty(file);

        assertThatIllegalArgumentException().isThrownBy(() -> QuantityCatalog.of(List.of(empty, empty)));
        assertThatIllegalArgumentException().isThrownBy(() -> QuantityCatalog.empty().declaringFile(XiniType.INT));
        assertThatIllegalArgumentException().isThrownBy(
                () -> QuantityCatalog.empty().declaringFile(quantity("Ticks", 20).optional()));
        assertThatNullPointerException().isThrownBy(() -> QuantityCatalog.of(null));
        assertThatNullPointerException().isThrownBy(() -> QuantityCatalog.of(java.util.Arrays.asList(empty, null)));
    }

    /**
     * Gives different resources an observable contribution to equality and hashing.
     */
    @Test
    void hashesDifferentCatalogsApart() {
        final QuantityCatalog first = QuantityCatalog.of(List.of(
                QuantityTypes.empty(ResourceId.parse("mem:/a.xini"))));
        final QuantityCatalog second = QuantityCatalog.of(List.of(
                QuantityTypes.empty(ResourceId.parse("mem:/b.xini"))));

        assertThat(first).isNotEqualTo(second);
        assertThat(first.hashCode()).isNotEqualTo(second.hashCode());
    }

    /**
     * Builds one complete quantity type used by the test catalog.
     *
     * @param name quantity name
     * @param seconds base-unit factor of {@code sec}
     * @return complete type
     */
    @NotNull
    private static XiniType quantity(@NotNull final String name, final long seconds) {
        return XiniType.quantity(name, XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", seconds)));
    }

    /**
     * Builds source metadata matching one complete type.
     *
     * @param resource declaring resource
     * @param type complete quantity type
     * @return complete declaration
     */
    @NotNull
    private static QuantityDeclaration declaration(@NotNull final ResourceId resource,
                                                   @NotNull final XiniType type) {
        final List<QuantityDeclaration.UnitSite> units = List.of(
                new QuantityDeclaration.UnitSite("t", Span.of(0, 0, 1), Span.of(0, 0, 1), BigInteger.ONE),
                new QuantityDeclaration.UnitSite("sec", Span.of(0, 0, 1), Span.of(0, 0, 1),
                        type.units().get(1).factor()));
        return new QuantityDeclaration(resource, type.name(), false, Span.of(0, 0, 1), Span.of(0, 0, 1),
                XiniType.LONG, units, type);
    }

    /**
     * Wraps declarations in one file index.
     *
     * @param resource indexed resource
     * @param declarations source declarations
     * @return file index
     */
    @NotNull
    private static QuantityTypes quantities(@NotNull final ResourceId resource,
                                            @NotNull final QuantityDeclaration... declarations) {
        return QuantityTypes.of(resource, List.of(declarations));
    }
}
