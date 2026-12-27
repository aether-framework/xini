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

package de.splatgames.aether.xini.syntax;

import de.splatgames.aether.nodes.source.text.SourceText;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies immutable parser options.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniParseOptionsTest {

    @Test
    @DisplayName("defaults use the reference profile and shared syntax limits")
    void defaultsUseReferenceProfile() {
        final XiniParseOptions options = XiniParseOptions.defaults();

        assertThat(options.profile()).isEqualTo(XiniProfile.INI_1);
        assertThat(options.limits()).isSameAs(SyntaxLimits.defaults());
        assertThat(options.scriptStructure()).isEqualTo(ScriptStructure.OPAQUE);
        assertThat(XiniParseOptions.defaults()).isSameAs(options);
    }

    @Test
    @DisplayName("copy methods preserve value equality and reject null")
    void copiesAreValues() {
        final XiniParseOptions windows = XiniParseOptions.defaults().withProfile(XiniProfile.WINDOWS);
        final XiniParseOptions same = XiniParseOptions.defaults().withProfile(XiniProfile.WINDOWS);
        final XiniParseOptions strict = windows.withLimits(SyntaxLimits.strict());
        final XiniParseOptions structured = windows.withScriptStructure(ScriptStructure.STRUCTURED);

        assertThat(windows).isEqualTo(same).hasSameHashCodeAs(same).isNotSameAs(same);
        assertThat(strict).isNotEqualTo(windows);
        assertThat(structured).isNotEqualTo(windows);
        assertThat(structured.profile()).isSameAs(windows.profile());
        assertThat(structured.limits()).isSameAs(windows.limits());
        assertThat(structured.withProfile(XiniProfile.CONFIGPARSER).scriptStructure())
                .isEqualTo(ScriptStructure.STRUCTURED);
        assertThat(structured.withLimits(SyntaxLimits.strict()).scriptStructure())
                .isEqualTo(ScriptStructure.STRUCTURED);
        assertThat(windows.hashCode()).isNotEqualTo(XiniParseOptions.defaults().hashCode());
        assertThat(strict.hashCode()).isNotEqualTo(windows.hashCode());
        assertThat(structured.hashCode()).isNotEqualTo(windows.hashCode());
        assertThatNullPointerException().isThrownBy(() -> windows.withProfile(null)).withMessage("profile");
        assertThatNullPointerException().isThrownBy(() -> windows.withLimits(null)).withMessage("limits");
        assertThatNullPointerException().isThrownBy(() -> windows.withScriptStructure(null))
                .withMessage("structure");
    }

    @Test
    @DisplayName("toString names the profile and every limit")
    void describesAllOptions() {
        assertThat(XiniParseOptions.defaults()).hasToString(
                "XiniParseOptions[profile=ini-1, limits=SyntaxLimits[maxTokens=1000000, maxModeDepth=256, "
                        + "maxNesting=128, maxParserFuel=1000000, maxRepeatedErrors=50, "
                        + "maxConditionalNesting=64, maxConditionNesting=64, maxPathDepth=32], "
                        + "scripts=OPAQUE, docs=false, minor=0]");
        assertThat(XiniParseOptions.defaults().withScriptStructure(ScriptStructure.STRUCTURED).toString())
                .endsWith(", scripts=STRUCTURED, docs=false, minor=0]");
        assertThat(XiniParseOptions.defaults().withDocComments(true).toString()).endsWith(", docs=true, minor=0]");
    }

    @Test
    @DisplayName("documentation comments are off by default and survive every other copy")
    void documentationIsOneMoreValue() {
        final XiniParseOptions defaults = XiniParseOptions.defaults();
        final XiniParseOptions docs = defaults.withDocComments(true);

        assertThat(defaults.docComments()).isFalse();
        assertThat(defaults.withDocComments(false)).isSameAs(defaults);
        assertThat(docs.docComments()).isTrue();
        assertThat(docs).isNotEqualTo(defaults).isEqualTo(defaults.withDocComments(true))
                .hasSameHashCodeAs(defaults.withDocComments(true));
        assertThat(docs.hashCode()).isNotEqualTo(defaults.hashCode());
        assertThat(docs.withProfile(XiniProfile.WINDOWS).docComments()).isTrue();
        assertThat(docs.withLimits(SyntaxLimits.strict()).docComments()).isTrue();
        assertThat(docs.withScriptStructure(ScriptStructure.STRUCTURED).docComments()).isTrue();
        assertThat(docs.withDocComments(false)).isEqualTo(defaults);
    }

    @Test
    @DisplayName("the minor version is 0 by default, survives every other copy and rejects unknown versions")
    void minorVersionIsOneMoreValue() {
        final XiniParseOptions defaults = XiniParseOptions.defaults();
        final XiniParseOptions newer = defaults.withVersionMinor(1);

        assertThat(defaults.versionMinor()).isZero();
        assertThat(defaults.withVersionMinor(0)).isSameAs(defaults);
        assertThat(newer.versionMinor()).isEqualTo(1);
        assertThat(newer).isNotEqualTo(defaults).isEqualTo(defaults.withVersionMinor(1))
                .hasSameHashCodeAs(defaults.withVersionMinor(1));
        assertThat(newer.hashCode()).isNotEqualTo(defaults.hashCode());
        assertThat(newer.docComments()).isFalse();
        assertThat(newer.withProfile(XiniProfile.WINDOWS).versionMinor()).isEqualTo(1);
        assertThat(newer.withLimits(SyntaxLimits.strict()).versionMinor()).isEqualTo(1);
        assertThat(newer.withScriptStructure(ScriptStructure.STRUCTURED).versionMinor()).isEqualTo(1);
        assertThat(newer.withDocComments(true).versionMinor()).isEqualTo(1);
        assertThat(newer).hasToString(defaults.toString().replace("minor=0]", "minor=1]"));
        assertThatIllegalArgumentException().isThrownBy(() -> defaults.withVersionMinor(-1))
                .withMessage("minor version must be in [0, 1]: -1");
        assertThatIllegalArgumentException().isThrownBy(() -> defaults.withVersionMinor(2))
                .withMessage("minor version must be in [0, 1]: 2");
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @CsvSource(delimiter = '|', textBlock = """
            #xini 1           | 0
            #xini 1.0         | 0
            #xini 1.1         | 1
            #xini 1.2         | 0
            #xini 2           | 0
            #xini one         | 0
            a = 1             | 0
            """)
    @DisplayName("the version of the marker decides about the minor version")
    void versionDecidesMinor(@NotNull final String firstLine, final int minor) {
        final LevelDetection detection = XiniLanguage.detectLevel(
                SourceText.of("app.xini", firstLine + "\n"), null, "app.xini");

        assertThat(XiniParseOptions.defaults().forVersion(detection).versionMinor()).isEqualTo(minor);
        assertThat(XiniParseOptions.defaults().withVersionMinor(1).forVersion(detection).versionMinor())
                .isEqualTo(minor);
    }

    @ParameterizedTest(name = "[{index}] {0}")
    @CsvSource(delimiter = '|', textBlock = """
            #xini 1           | false
            #xini 1.0         | false
            #xini 1.1         | true
            #xini 1.2         | false
            #xini 2           | false
            #xini one         | false
            a = 1             | false
            """)
    @DisplayName("the version of the marker decides about documentation comments")
    void versionDecides(@NotNull final String firstLine, final boolean docs) {
        final LevelDetection detection = XiniLanguage.detectLevel(
                SourceText.of("app.xini", firstLine + "\n"), null, "app.xini");

        assertThat(XiniParseOptions.defaults().forVersion(detection).docComments()).isEqualTo(docs);
        assertThat(XiniParseOptions.defaults().withDocComments(true).forVersion(detection).docComments())
                .isEqualTo(docs);
    }

    @Test
    @DisplayName("a file at a forced INI level has no documentation comments whatever its marker says")
    void iniLevelHasNone() {
        final LevelDetection detection = XiniLanguage.detectLevel(
                SourceText.of("app.ini", "#xini 1.1\n"), XiniLevel.INI, "app.ini");

        assertThat(XiniParseOptions.defaults().forVersion(detection)).isSameAs(XiniParseOptions.defaults());
        assertThatNullPointerException().isThrownBy(() -> XiniParseOptions.defaults().forVersion(null))
                .withMessage("detection");
    }
}
