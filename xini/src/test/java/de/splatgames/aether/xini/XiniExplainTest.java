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

package de.splatgames.aether.xini;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.DiagnosticCode;
import de.splatgames.aether.xini.diagnostic.XiniAccessCodes;
import de.splatgames.aether.xini.diagnostic.XiniBindCodes;
import de.splatgames.aether.xini.diagnostic.XiniSchemaCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniDocCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniHeaderCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniIncludeCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniModifierCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniPathCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniTypeCodes;
import de.splatgames.aether.xini.model.diagnostic.XiniValueCodes;
import de.splatgames.aether.xini.script.diagnostic.XiniScriptCodes;
import de.splatgames.aether.xini.store.diagnostic.XiniExportCodes;
import de.splatgames.aether.xini.store.diagnostic.XiniSaveCodes;
import de.splatgames.aether.xini.store.diagnostic.XiniWriteCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniDirectiveCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniDocSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniModifierSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniPathSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniPreprocessSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniScriptSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniTypeSyntaxCodes;
import de.splatgames.aether.xini.syntax.diagnostic.XiniValueSyntaxCodes;
import org.jetbrains.annotations.NotNull;

import java.util.Arrays;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Tests exact explanation lookup across every diagnostic enum visible to the facade.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniExplainTest {

    @Test
    @DisplayName("known and unknown identifiers have exact explanation results")
    void exactKnownAndUnknownIdentifiersHaveSpecifiedResults() {
        assertAll(
                () -> assertThat(Xini.explain("XINI4060")).startsWith("# XINI4060"),
                () -> assertThat(Xini.explain("XINI4062")).startsWith("# XINI4062"),
                () -> assertThat(Xini.explain("XINI5000")).startsWith("# XINI5000"),
                () -> assertThat(Xini.explain("XINI5052")).startsWith("# XINI5052"),
                () -> assertThat(Xini.explain("XINI5060")).startsWith("# XINI5060"),
                () -> assertThat(Xini.explain("XINI5061")).startsWith("# XINI5061"),
                () -> assertThat(Xini.explain("XINI5062")).startsWith("# XINI5062"),
                () -> assertThat(Xini.explain("XINI5063")).startsWith("# XINI5063"),
                () -> assertThat(Xini.explain("XINI9999")).isNull(),
                () -> assertThat(Xini.explain("AN0001")).isNull(),
                () -> assertThat(Xini.explain("xini5000")).isNull(),
                () -> assertThat(Xini.explain("XINI5010")).isNull(),
                () -> assertThatNullPointerException().isThrownBy(() -> Xini.explain(null)));
    }

    @Test
    @DisplayName("every visible required declaration resolves an explanation")
    void everyVisibleDeclarationEnumCanResolveARequiredExplanation() {
        assertAll(
                () -> assertRequiredExplanations(XiniSyntaxCodes.values()),
                () -> assertRequiredExplanations(XiniDirectiveCodes.values()),
                () -> assertRequiredExplanations(XiniDocSyntaxCodes.values()),
                () -> assertRequiredExplanations(XiniDocCodes.values()),
                () -> assertRequiredExplanations(XiniModifierSyntaxCodes.values()),
                () -> assertRequiredExplanations(XiniPathSyntaxCodes.values()),
                () -> assertRequiredExplanations(XiniPreprocessSyntaxCodes.values()),
                () -> assertRequiredExplanations(XiniScriptSyntaxCodes.values()),
                () -> assertRequiredExplanations(XiniTypeSyntaxCodes.values()),
                () -> assertRequiredExplanations(XiniValueSyntaxCodes.values()),
                () -> assertRequiredExplanations(XiniHeaderCodes.values()),
                () -> assertRequiredExplanations(XiniIncludeCodes.values()),
                () -> assertRequiredExplanations(XiniModifierCodes.values()),
                () -> assertRequiredExplanations(XiniPathCodes.values()),
                () -> assertRequiredExplanations(XiniTypeCodes.values()),
                () -> assertRequiredExplanations(XiniValueCodes.values()),
                () -> assertRequiredExplanations(XiniWriteCodes.values()),
                () -> assertRequiredExplanations(XiniSaveCodes.values()),
                () -> assertRequiredExplanations(XiniExportCodes.values()),
                () -> assertRequiredExplanations(XiniAccessCodes.values()),
                () -> assertRequiredExplanations(XiniBindCodes.values()),
                () -> assertRequiredExplanations(XiniSchemaCodes.values()),
                () -> assertRequiredExplanations(XiniScriptCodes.values()));
    }

    /**
     * Resolves every error or warning explanation required in one enum's constants.
     *
     * @param codes declaration constants
     */
    private static void assertRequiredExplanations(@NotNull final DiagnosticCode... codes) {
        Arrays.stream(codes)
                .filter(code -> code.defaultSeverity() == Severity.ERROR
                        || code.defaultSeverity() == Severity.WARNING)
                .forEach(code -> assertThat(Xini.explain(code.id())).startsWith("# " + code.id()));
    }
}
