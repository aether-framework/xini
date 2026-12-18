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
package de.splatgames.aether.xini.model.load;

import de.splatgames.aether.nodes.source.resource.ResourceResolvers;
import de.splatgames.aether.xini.model.condition.XiniSymbols;
import de.splatgames.aether.xini.model.header.ScriptCeiling;
import de.splatgames.aether.xini.model.header.ScriptMode;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies immutable load options.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniLoadOptionsTest {
    @Test
    @DisplayName("load options use finite defaults and immutable copies")
    void defaultsAndCopies() {
        final var resources = XiniResolvers.snapshot(ResourceResolvers.denyAll());
        final XiniLoadOptions defaults = XiniLoadOptions.of(resources);
        final XiniLoadOptions changed = defaults.withForcedLevel(XiniLevel.XINI)
                .withProfile(XiniProfile.WINDOWS).withLimits(LoadLimits.strict());
        assertAll(
                () -> assertThat(defaults.forcedLevel()).isNull(),
                () -> assertThat(defaults.profile()).isEqualTo(XiniProfile.INI_1),
                () -> assertThat(defaults.limits()).isSameAs(LoadLimits.defaults()),
                () -> assertThat(changed.forcedLevel()).isEqualTo(XiniLevel.XINI),
                () -> assertThat(defaults).hasToString("XiniLoadOptions[profile=ini-1, level=auto, symbols=7, "
                        + LoadLimits.defaults() + "]"),
                () -> assertThatThrownBy(() -> defaults.withProfile(null))
                        .isInstanceOf(NullPointerException.class).hasMessage("profile"));
    }

    @Test
    @DisplayName("INI section separators round trip through immutable copies")
    void iniSectionSeparatorRoundTrip() {
        final var resources = XiniResolvers.snapshot(ResourceResolvers.denyAll());
        final XiniLoadOptions defaults = XiniLoadOptions.of(resources);
        final XiniLoadOptions separated = defaults.withIniSectionSeparator('.');

        assertAll(
                () -> assertThat(defaults.iniSectionSeparator())
                        .isEqualTo(XiniLoadOptions.NO_INI_SECTION_SEPARATOR),
                () -> assertThat(separated.iniSectionSeparator()).isEqualTo('.'),
                () -> assertThat(separated.withoutIniSectionSeparator()).isEqualTo(defaults),
                () -> assertThat(separated).isNotEqualTo(defaults),
                () -> assertThat(separated.hashCode()).isNotEqualTo(defaults.hashCode()),
                () -> assertThat(separated.withProfile(XiniProfile.WINDOWS).iniSectionSeparator()).isEqualTo('.'),
                () -> assertThat(separated.withLimits(LoadLimits.strict()).iniSectionSeparator()).isEqualTo('.'),
                () -> assertThat(separated.withSyntaxLimits(separated.syntaxLimits().withMaxPathDepth(8))
                        .iniSectionSeparator()).isEqualTo('.'),
                () -> assertThat(separated.withForcedLevel(XiniLevel.XINI).iniSectionSeparator()).isEqualTo('.'),
                () -> assertThat(separated).hasToString("XiniLoadOptions[profile=ini-1, level=auto, "
                        + "iniSectionSeparator=U+002E, symbols=7, " + LoadLimits.defaults() + "]"));
    }

    @Test
    @DisplayName("script ceilings and marker requirements survive every immutable copy")
    void scriptAndMarkerSettings() {
        final var resources = XiniResolvers.snapshot(ResourceResolvers.denyAll());
        final XiniLoadOptions defaults = XiniLoadOptions.of(resources);
        final ScriptCeiling ceiling = ScriptCeiling.of(ScriptMode.TEXT);
        final XiniLoadOptions changed = defaults.withScriptCeiling(ceiling).withMarkerRequired(true);

        assertAll(
                () -> assertThat(defaults.scriptCeiling()).isEqualTo(ScriptCeiling.silent()),
                () -> assertThat(defaults.isMarkerRequired()).isFalse(),
                () -> assertThat(changed.scriptCeiling()).isSameAs(ceiling),
                () -> assertThat(changed.isMarkerRequired()).isTrue(),
                () -> assertThat(changed).isNotEqualTo(defaults),
                () -> assertThat(changed.hashCode()).isNotEqualTo(defaults.hashCode()),
                () -> assertThat(changed.withProfile(XiniProfile.WINDOWS).scriptCeiling()).isSameAs(ceiling),
                () -> assertThat(changed.withLimits(LoadLimits.strict()).isMarkerRequired()).isTrue(),
                () -> assertThat(changed.withSyntaxLimits(changed.syntaxLimits().withMaxPathDepth(8))
                        .scriptCeiling()).isSameAs(ceiling),
                () -> assertThat(changed.withForcedLevel(XiniLevel.XINI).isMarkerRequired()).isTrue(),
                () -> assertThat(changed.withIniSectionSeparator('.').scriptCeiling()).isSameAs(ceiling),
                () -> assertThat(changed.withIniSectionSeparator('.').withoutIniSectionSeparator()
                        .isMarkerRequired()).isTrue(),
                () -> assertThat(changed).hasToString("XiniLoadOptions[profile=ini-1, level=auto, symbols=7, "
                        + "scripts=ScriptCeiling[text, 0 grants], markerRequired, " + LoadLimits.defaults() + "]"),
                () -> assertThatNullPointerException().isThrownBy(() -> defaults.withScriptCeiling(null))
                        .withMessage("ceiling"));
    }

    @Test
    @DisplayName("host symbols participate in copies, equality, hashing, and summaries")
    void hostSymbolsParticipateInValueSemantics() {
        final var resources = XiniResolvers.snapshot(ResourceResolvers.denyAll());
        final XiniLoadOptions defaults = XiniLoadOptions.of(resources);
        final XiniSymbols symbols = XiniSymbols.of("Linux", "amd64", 25).toBuilder().define("PROFILE", "prod").build();
        final XiniLoadOptions changed = defaults.withSymbols(symbols);

        assertAll(
                () -> assertThat(defaults.symbols()).isNotNull(),
                () -> assertThat(changed.symbols()).isSameAs(symbols),
                () -> assertThat(changed).isNotEqualTo(defaults),
                () -> assertThat(changed.hashCode()).isNotEqualTo(defaults.hashCode()),
                () -> assertThat(changed.withProfile(XiniProfile.WINDOWS).symbols()).isSameAs(symbols),
                () -> assertThat(changed.withLimits(LoadLimits.strict()).symbols()).isSameAs(symbols),
                () -> assertThat(changed.withForcedLevel(XiniLevel.XINI).symbols()).isSameAs(symbols),
                () -> assertThat(changed.toString()).contains("symbols=8").doesNotContain("PROFILE", "prod"),
                () -> assertThatNullPointerException().isThrownBy(() -> defaults.withSymbols(null))
                        .withMessage("symbols"));
    }

    @Test
    @DisplayName("INI section separators reject blanks, controls and non-scalars")
    void rejectsInvisibleSeparators() {
        final var resources = XiniResolvers.snapshot(ResourceResolvers.denyAll());
        final XiniLoadOptions options = XiniLoadOptions.of(resources);

        assertAll(
                () -> assertThatThrownBy(() -> options.withIniSectionSeparator(' '))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("iniSectionSeparator must be a visible character: U+0020"),
                () -> assertThatThrownBy(() -> options.withIniSectionSeparator('\t'))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("iniSectionSeparator must be a visible character: U+0009"),
                () -> assertThatThrownBy(() -> options.withIniSectionSeparator(0x0A))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("iniSectionSeparator must be a visible character: U+000A"),
                () -> assertThatThrownBy(() -> options.withIniSectionSeparator(0xD800))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("iniSectionSeparator must be a visible character: U+D800"),
                () -> assertThatThrownBy(() -> options.withIniSectionSeparator(-2))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("iniSectionSeparator must be a visible character: U+FFFFFFFE"),
                () -> assertThatThrownBy(() -> options.withIniSectionSeparator(0x110000))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("iniSectionSeparator must be a visible character: U+110000"));
    }
}
