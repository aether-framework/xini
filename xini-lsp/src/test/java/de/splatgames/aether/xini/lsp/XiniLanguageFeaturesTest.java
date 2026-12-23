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

package de.splatgames.aether.xini.lsp;

import de.splatgames.aether.nodes.ide.LanguageFeatures;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * Verifies the complete XINI syntax-feature registration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniLanguageFeaturesTest {

    /**
     * Verifies identity, extensions and registered providers.
     */
    @Test
    @DisplayName("default features advertise the syntax and navigation capabilities")
    void defaultFeaturesAdvertiseTheSyntaxAndNavigationCapabilities() {
        final LanguageFeatures features = XiniLanguageFeatures.create();

        assertThat(features.languageId()).isEqualTo("xini");
        assertThat(features.fileExtensions()).containsExactly("ini", "xini");
        assertThat(features.relexer()).isNotNull();
        assertThat(features.supports(LanguageFeatures.Feature.HIGHLIGHTING)).isTrue();
        assertThat(features.supports(LanguageFeatures.Feature.FOLDING)).isTrue();
        assertThat(features.supports(LanguageFeatures.Feature.SYMBOLS)).isTrue();
        assertThat(features.supports(LanguageFeatures.Feature.SELECTION_RANGES)).isTrue();
        assertThat(features.supports(LanguageFeatures.Feature.DIAGNOSTICS)).isTrue();
        assertThat(features.supports(LanguageFeatures.Feature.LINKS)).isTrue();
        assertThat(features.supports(LanguageFeatures.Feature.HOVER)).isTrue();
        assertThat(features.supports(LanguageFeatures.Feature.DEFINITION)).isTrue();
        assertThat(features.supports(LanguageFeatures.Feature.REFERENCES)).isTrue();
        assertThat(features.supports(LanguageFeatures.Feature.DOCUMENT_HIGHLIGHTS)).isTrue();
        assertThat(features.supports(LanguageFeatures.Feature.FORMATTING)).isTrue();
        assertThat(features.supports(LanguageFeatures.Feature.COMPLETION)).isTrue();
        assertThat(features.supports(LanguageFeatures.Feature.SIGNATURE_HELP)).isTrue();
    }

    /**
     * Verifies the public null contract names the rejected parameter.
     */
    @Test
    @DisplayName("explicit options reject null by parameter name")
    void explicitOptionsRejectNullByParameterName() {
        assertThatNullPointerException()
                .isThrownBy(() -> XiniLanguageFeatures.create(null))
                .withMessage("options");
    }
}
