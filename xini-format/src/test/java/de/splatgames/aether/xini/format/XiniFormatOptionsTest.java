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

package de.splatgames.aether.xini.format;

import de.splatgames.aether.xini.syntax.ScriptStructure;
import de.splatgames.aether.xini.syntax.XiniLevel;
import de.splatgames.aether.xini.syntax.XiniParseOptions;
import de.splatgames.aether.xini.syntax.profile.XiniProfile;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies immutable formatter option values and builder validation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniFormatOptionsTest {

    @Test
    @DisplayName("defaults expose every documented formatting policy")
    void defaultsExposePolicies() {
        final XiniFormatOptions options = XiniFormatOptions.defaults();

        assertThat(options.maxBlankLines()).isEqualTo(1);
        assertThat(options.lineEnding()).isEqualTo(XiniFormatOptions.LineEnding.PRESERVE);
        assertThat(options.indentWidth()).isEqualTo(4);
        assertThat(options.useTabs()).isFalse();
        assertThat(options.indentBranches()).isFalse();
        assertThat(options.iniLevel()).isEqualTo(XiniFormatOptions.IniLevel.KEEP);
        assertThat(options.addMarker()).isFalse();
        assertThat(options.sortModifiers()).isTrue();
        assertThat(options.quoteIncludePaths()).isTrue();
        assertThat(options.parseOptions()).isEqualTo(XiniParseOptions.defaults()
                .withScriptStructure(ScriptStructure.WHEN_HEADER_ALLOWS));
        assertThat(options.forcedLevel()).isNull();
        assertThat(XiniFormatOptions.defaults()).isSameAs(options);
    }

    @Test
    @DisplayName("builder accepts inclusive bounds and rejects values outside them")
    void builderChecksBounds() {
        assertThat(XiniFormatOptions.builder().maxBlankLines(0).indentWidth(1).build().maxBlankLines())
                .isZero();
        assertThat(XiniFormatOptions.builder().maxBlankLines(100).indentWidth(16).build().indentWidth())
                .isEqualTo(16);
        assertThatIllegalArgumentException().isThrownBy(() -> XiniFormatOptions.builder().maxBlankLines(-1));
        assertThatIllegalArgumentException().isThrownBy(() -> XiniFormatOptions.builder().maxBlankLines(101));
        assertThatIllegalArgumentException().isThrownBy(() -> XiniFormatOptions.builder().indentWidth(0));
        assertThatIllegalArgumentException().isThrownBy(() -> XiniFormatOptions.builder().indentWidth(17));
    }

    @Test
    @DisplayName("builder rejects null required values and accepts a nullable forced level")
    void builderChecksNulls() {
        assertThatNullPointerException().isThrownBy(() -> XiniFormatOptions.builder().lineEnding(null))
                .withMessage("lineEnding");
        assertThatNullPointerException().isThrownBy(() -> XiniFormatOptions.builder().iniLevel(null))
                .withMessage("iniLevel");
        assertThatNullPointerException().isThrownBy(() -> XiniFormatOptions.builder().parseOptions(null))
                .withMessage("parseOptions");
        assertThat(XiniFormatOptions.builder().forcedLevel(XiniLevel.XINI).forcedLevel(null).build().forcedLevel())
                .isNull();
    }

    @Test
    @DisplayName("builder round-trips explicit opaque and structured script policies")
    void builderRoundTripsScriptPolicies() {
        final XiniParseOptions opaque = XiniParseOptions.defaults()
                .withScriptStructure(ScriptStructure.OPAQUE);
        final XiniParseOptions structured = XiniParseOptions.defaults()
                .withScriptStructure(ScriptStructure.STRUCTURED);

        assertThat(XiniFormatOptions.builder().parseOptions(opaque).build().toBuilder().build().parseOptions())
                .isEqualTo(opaque);
        assertThat(XiniFormatOptions.builder().parseOptions(structured).build().toBuilder().build().parseOptions())
                .isEqualTo(structured);
    }

    @Test
    @DisplayName("hash codes use enum ordinals rather than JVM identities")
    void hashCodesUseEnumOrdinals() {
        final XiniFormatOptions options = XiniFormatOptions.defaults();

        assertThat(options.hashCode()).isEqualTo(Objects.hash(
                1,
                0,
                4,
                false,
                false,
                0,
                false,
                true,
                true,
                XiniParseOptions.defaults().withScriptStructure(ScriptStructure.WHEN_HEADER_ALLOWS),
                -1));
    }

    @Test
    @DisplayName("all fields participate in equality hash code copying and description")
    void optionsAreCompleteValues() {
        final XiniFormatOptions first = XiniFormatOptions.builder()
                .maxBlankLines(2)
                .lineEnding(XiniFormatOptions.LineEnding.CRLF)
                .indentWidth(2)
                .useTabs(true)
                .indentBranches(true)
                .iniLevel(XiniFormatOptions.IniLevel.FORMAT)
                .addMarker(true)
                .sortModifiers(false)
                .quoteIncludePaths(false)
                .parseOptions(XiniParseOptions.defaults().withProfile(XiniProfile.WINDOWS))
                .forcedLevel(XiniLevel.INI)
                .build();
        final XiniFormatOptions same = first.toBuilder().build();
        final XiniFormatOptions booleanDifference = first.toBuilder().useTabs(false).build();

        assertThat(first).isEqualTo(same).hasSameHashCodeAs(same).isNotSameAs(same);
        assertThat(first).isNotEqualTo(booleanDifference);
        assertThat(first.hashCode()).isNotEqualTo(booleanDifference.hashCode());
        assertThat(first.toString()).contains("maxBlankLines=2", "lineEnding=CRLF", "forcedLevel=INI");
    }
}
