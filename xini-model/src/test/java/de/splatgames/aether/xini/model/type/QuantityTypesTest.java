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

package de.splatgames.aether.xini.model.type;

import de.splatgames.aether.nodes.source.ResourceId;
import de.splatgames.aether.nodes.source.Span;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable per-file quantity declaration indexes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class QuantityTypesTest {

    /**
     * Shared indexed resource.
     */
    private static final ResourceId RESOURCE = ResourceId.parse("mem:/app.xini");

    @Test
    @DisplayName("empty indexes retain their resource and expose immutable state")
    void emptyIndex() {
        final QuantityTypes quantities = QuantityTypes.empty(RESOURCE);

        assertAll(
                () -> assertThat(quantities.resource()).isEqualTo(RESOURCE),
                () -> assertThat(quantities.declarations()).isEmpty(),
                () -> assertThat(quantities.isEmpty()).isTrue(),
                () -> assertThat(quantities.find("Ticks")).isNull(),
                () -> assertThat(quantities.toString())
                        .isEqualTo("QuantityTypes[resource=mem:/app.xini, declarations=0]"));
    }

    @Test
    @DisplayName("indexes copy declarations and preserve file order")
    void copiesDeclarationsInOrder() {
        final QuantityDeclaration ticks = declaration("Ticks", false);
        final QuantityDeclaration frames = declaration("Frames", false);
        final List<QuantityDeclaration> source = new ArrayList<>(List.of(ticks, frames));
        final QuantityTypes quantities = QuantityTypes.of(RESOURCE, source);
        source.clear();

        assertAll(
                () -> assertThat(quantities.declarations()).containsExactly(ticks, frames),
                () -> assertThat(quantities.isEmpty()).isFalse(),
                () -> assertThatThrownBy(() -> quantities.declarations().add(ticks))
                        .isInstanceOf(UnsupportedOperationException.class));
    }

    @Test
    @DisplayName("lookup normalizes to NFC and returns the first poisoned duplicate")
    void findsFirstNormalizedDeclaration() {
        final QuantityDeclaration poisoned = declaration("Café", true);
        final QuantityDeclaration complete = declaration("Café", false);
        final QuantityTypes quantities = QuantityTypes.of(RESOURCE, List.of(poisoned, complete));

        assertAll(
                () -> assertThat(quantities.find("Café")).isSameAs(poisoned),
                () -> assertThat(quantities.find("Café")).isSameAs(poisoned),
                () -> assertThat(quantities.find("Cafe")).isNull(),
                () -> assertThatThrownBy(() -> quantities.find(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("name"));
    }

    @Test
    @DisplayName("index construction validates nulls and declaration resources")
    void validatesConstruction() {
        final QuantityDeclaration declaration = declaration("Ticks", false);
        final QuantityDeclaration other = declaration(ResourceId.parse("mem:/other.xini"), "Ticks", false);

        assertAll(
                () -> assertThatThrownBy(() -> QuantityTypes.empty(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("resource"),
                () -> assertThatThrownBy(() -> QuantityTypes.of(null, List.of()))
                        .isInstanceOf(NullPointerException.class).hasMessage("resource"),
                () -> assertThatThrownBy(() -> QuantityTypes.of(RESOURCE, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("declarations"),
                () -> assertThatThrownBy(() -> QuantityTypes.of(
                        RESOURCE, Collections.singletonList(null))).isInstanceOf(NullPointerException.class),
                () -> assertThatThrownBy(() -> QuantityTypes.of(RESOURCE, List.of(other)))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThat(QuantityTypes.of(RESOURCE, List.of(declaration)).find("Ticks"))
                        .isSameAs(declaration));
    }

    @Test
    @DisplayName("equal indexes compare by resource and declaration order")
    void valueSemantics() {
        final QuantityTypes first = QuantityTypes.of(RESOURCE,
                List.of(declaration("Ticks", false), declaration("Frames", true)));
        final QuantityTypes equal = QuantityTypes.of(RESOURCE,
                List.of(declaration("Ticks", false), declaration("Frames", true)));
        final QuantityTypes reordered = QuantityTypes.of(RESOURCE,
                List.of(declaration("Frames", true), declaration("Ticks", false)));

        assertAll(
                () -> assertThat(first).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(first).isNotEqualTo(reordered),
                () -> assertThat(first).isNotEqualTo(QuantityTypes.empty(RESOURCE)),
                () -> assertThat(first.toString())
                        .isEqualTo("QuantityTypes[resource=mem:/app.xini, declarations=2]"));
    }

    /**
     * Builds a declaration in the shared resource.
     *
     * @param name quantity name
     * @param poisoned whether to omit its represented type
     * @return source declaration
     */
    @NotNull
    private static QuantityDeclaration declaration(@NotNull final String name, final boolean poisoned) {
        return declaration(RESOURCE, name, poisoned);
    }

    /**
     * Builds a declaration in one resource.
     *
     * @param resource declaring resource
     * @param name quantity name
     * @param poisoned whether to omit its represented type
     * @return source declaration
     */
    @NotNull
    private static QuantityDeclaration declaration(@NotNull final ResourceId resource,
                                                   @NotNull final String name, final boolean poisoned) {
        final XiniType type = XiniType.quantity(name, XiniType.LONG, List.of(XiniUnit.of("t", 1)));
        final QuantityDeclaration.UnitSite site = new QuantityDeclaration.UnitSite(
                "t", Span.of(0, 10, 11), Span.of(0, 14, 15), BigInteger.ONE);
        return new QuantityDeclaration(resource, name, false, Span.of(0, 0, 17), Span.of(0, 5, 10),
                XiniType.LONG, List.of(site), poisoned ? null : type);
    }
}
