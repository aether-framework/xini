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

import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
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
                        + "maxConditionalNesting=64, maxConditionNesting=64, maxPathDepth=32], scripts=OPAQUE]");
        assertThat(XiniParseOptions.defaults().withScriptStructure(ScriptStructure.STRUCTURED).toString())
                .endsWith(", scripts=STRUCTURED]");
    }
}
