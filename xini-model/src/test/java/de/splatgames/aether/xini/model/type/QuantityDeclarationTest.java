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
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigInteger;
import java.util.Collections;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies quantity declaration source state and validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class QuantityDeclarationTest {

    /**
     * Shared resource identity.
     */
    private static final ResourceId RESOURCE = ResourceId.parse("mem:/app.xini");

    /**
     * Complete declaration span.
     */
    private static final Span DECLARATION = Span.of(0, 0, 32);

    /**
     * Declaration name span.
     */
    private static final Span NAME = Span.of(0, 5, 10);

    @Test
    @DisplayName("complete declarations preserve source state and value semantics")
    void completeDeclaration() {
        final QuantityDeclaration declaration = declaration("Ticks");
        final QuantityDeclaration equal = declaration("Ticks");

        assertAll(
                () -> assertThat(declaration.resource()).isEqualTo(RESOURCE),
                () -> assertThat(declaration.name()).isEqualTo("Ticks"),
                () -> assertThat(declaration.isPublic()).isTrue(),
                () -> assertThat(declaration.span()).isEqualTo(DECLARATION),
                () -> assertThat(declaration.nameSpan()).isEqualTo(NAME),
                () -> assertThat(declaration.baseType()).isEqualTo(XiniType.LONG),
                () -> assertThat(declaration.units()).extracting(QuantityDeclaration.UnitSite::name)
                        .containsExactly("t", "sec"),
                () -> assertThat(declaration.type()).isEqualTo(quantity("Ticks")),
                () -> assertThat(declaration.isPoisoned()).isFalse(),
                () -> assertThat(declaration).isEqualTo(equal).hasSameHashCodeAs(equal),
                () -> assertThat(declaration.toString())
                        .isEqualTo("QuantityDeclaration[name=Ticks, public=true, units=2, poisoned=false]")
                        .doesNotContain("20"));
    }

    @Test
    @DisplayName("poisoned declarations retain available source state")
    void poisonedDeclaration() {
        final QuantityDeclaration declaration = new QuantityDeclaration(RESOURCE, "Ticks", false,
                DECLARATION, NAME, null, List.of(site("t", null)), null);

        assertAll(
                () -> assertThat(declaration.isPoisoned()).isTrue(),
                () -> assertThat(declaration.units().getFirst().factor()).isNull(),
                () -> assertThat(declaration.toString())
                        .isEqualTo("QuantityDeclaration[name=Ticks, public=false, units=1, poisoned=true]"));
    }

    @Test
    @DisplayName("declaration construction rejects null required components")
    void rejectsNullRequiredComponents() {
        final List<QuantityDeclaration.UnitSite> sites = sites();
        final XiniType type = quantity("Ticks");

        assertAll(
                () -> assertThatThrownBy(() -> new QuantityDeclaration(null, "Ticks", false,
                        DECLARATION, NAME, XiniType.LONG, sites, type))
                        .isInstanceOf(NullPointerException.class).hasMessage("resource"),
                () -> assertThatThrownBy(() -> new QuantityDeclaration(RESOURCE, null, false,
                        DECLARATION, NAME, XiniType.LONG, sites, type))
                        .isInstanceOf(NullPointerException.class).hasMessage("name"),
                () -> assertThatThrownBy(() -> new QuantityDeclaration(RESOURCE, "Ticks", false,
                        null, NAME, XiniType.LONG, sites, type))
                        .isInstanceOf(NullPointerException.class).hasMessage("span"),
                () -> assertThatThrownBy(() -> new QuantityDeclaration(RESOURCE, "Ticks", false,
                        DECLARATION, null, XiniType.LONG, sites, type))
                        .isInstanceOf(NullPointerException.class).hasMessage("nameSpan"),
                () -> assertThatThrownBy(() -> new QuantityDeclaration(RESOURCE, "Ticks", false,
                        DECLARATION, NAME, XiniType.LONG, null, type))
                        .isInstanceOf(NullPointerException.class).hasMessage("units"),
                () -> assertThatThrownBy(() -> new QuantityDeclaration(RESOURCE, "Ticks", false,
                        DECLARATION, NAME, null, Collections.singletonList(null), null))
                        .isInstanceOf(NullPointerException.class));
    }

    @Test
    @DisplayName("declaration names must be non-empty NFC text")
    void validatesStoredName() {
        assertAll(
                () -> assertThatThrownBy(() -> new QuantityDeclaration(RESOURCE, "", false,
                        DECLARATION, NAME, null, List.of(), null)).isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new QuantityDeclaration(RESOURCE, "Café", false,
                        DECLARATION, NAME, null, List.of(), null)).isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    @DisplayName("a complete type must represent every declaration field exactly")
    void validatesCompleteTypeRelation() {
        final List<QuantityDeclaration.UnitSite> sites = sites();
        final XiniType ticks = quantity("Ticks");
        final XiniType reordered = XiniType.quantity("Ticks", XiniType.LONG,
                List.of(XiniUnit.of("sec", 20), XiniUnit.of("t", 1)));

        assertAll(
                () -> assertThatThrownBy(() -> new QuantityDeclaration(RESOURCE, "Ticks", false,
                        DECLARATION, NAME, XiniType.LONG, sites, XiniType.INT))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new QuantityDeclaration(RESOURCE, "Ticks", false,
                        DECLARATION, NAME, XiniType.LONG, sites, ticks.optional()))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new QuantityDeclaration(RESOURCE, "Other", false,
                        DECLARATION, NAME, XiniType.LONG, sites, ticks))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new QuantityDeclaration(RESOURCE, "Ticks", false,
                        DECLARATION, NAME, XiniType.INT, sites, ticks))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new QuantityDeclaration(RESOURCE, "Ticks", false,
                        DECLARATION, NAME, XiniType.LONG, List.of(site("t", BigInteger.ONE)), ticks))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new QuantityDeclaration(RESOURCE, "Ticks", false,
                        DECLARATION, NAME, XiniType.LONG,
                        List.of(site("t", BigInteger.ONE), site("sec", BigInteger.valueOf(21))), ticks))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new QuantityDeclaration(RESOURCE, "Ticks", false,
                        DECLARATION, NAME, XiniType.LONG, sites, reordered))
                        .isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    @DisplayName("quantity names reuse the factory name predicate")
    void validNames() {
        assertAll(
                () -> assertThat(QuantityDeclaration.isValidName("Ticks")).isTrue(),
                () -> assertThat(QuantityDeclaration.isValidName("_")).isFalse(),
                () -> assertThat(QuantityDeclaration.isValidName("Café")).isFalse(),
                () -> assertThat(QuantityDeclaration.isValidName("List")).isFalse(),
                () -> assertThat(QuantityDeclaration.isValidName("int")).isFalse(),
                () -> assertThatThrownBy(() -> QuantityDeclaration.isValidName(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("name"));
    }

    @Test
    @DisplayName("unit sites require names, spans and positive resolved factors")
    void validatesUnitSites() {
        assertAll(
                () -> assertThatThrownBy(() -> new QuantityDeclaration.UnitSite(null, NAME, NAME, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("name"),
                () -> assertThatThrownBy(() -> new QuantityDeclaration.UnitSite("t", null, NAME, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("nameSpan"),
                () -> assertThatThrownBy(() -> new QuantityDeclaration.UnitSite("t", NAME, null, null))
                        .isInstanceOf(NullPointerException.class).hasMessage("factorSpan"),
                () -> assertThatThrownBy(() -> new QuantityDeclaration.UnitSite("", NAME, NAME, null))
                        .isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new QuantityDeclaration.UnitSite(
                        "t", NAME, NAME, BigInteger.ZERO)).isInstanceOf(IllegalArgumentException.class),
                () -> assertThatThrownBy(() -> new QuantityDeclaration.UnitSite(
                        "t", NAME, NAME, BigInteger.ONE.negate())).isInstanceOf(IllegalArgumentException.class));
    }

    @Test
    @DisplayName("long names are bounded without splitting surrogate pairs")
    void boundedDescription() {
        final String name = "A".repeat(63) + "😀" + "B";
        final QuantityDeclaration declaration = new QuantityDeclaration(
                RESOURCE, name, false, DECLARATION, NAME, null, List.of(), null);

        assertThat(declaration.toString()).isEqualTo("QuantityDeclaration[name=" + "A".repeat(63)
                + "..., public=false, units=0, poisoned=true]");
    }

    /**
     * Builds one complete declaration.
     *
     * @param name quantity name
     * @return declaration with two units
     */
    @NotNull
    private static QuantityDeclaration declaration(@NotNull final String name) {
        return new QuantityDeclaration(RESOURCE, name, true, DECLARATION, NAME, XiniType.LONG, sites(), quantity(name));
    }

    /**
     * Builds the shared quantity shape.
     *
     * @param name quantity name
     * @return quantity type with factors one and twenty
     */
    @NotNull
    private static XiniType quantity(@NotNull final String name) {
        return XiniType.quantity(name, XiniType.LONG,
                List.of(XiniUnit.of("t", 1), XiniUnit.of("sec", 20)));
    }

    /**
     * Builds matching source sites.
     *
     * @return two source-ordered sites
     */
    @NotNull
    private static List<QuantityDeclaration.UnitSite> sites() {
        return List.of(site("t", BigInteger.ONE), site("sec", BigInteger.valueOf(20)));
    }

    /**
     * Builds one site at fixed test spans.
     *
     * @param name unit name
     * @param factor optional factor
     * @return unit site
     */
    @NotNull
    private static QuantityDeclaration.UnitSite site(@NotNull final String name,
                                                      @Nullable final BigInteger factor) {
        return new QuantityDeclaration.UnitSite(name, Span.of(0, 13, 14), Span.of(0, 17, 18), factor);
    }
}
