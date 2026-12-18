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

package de.splatgames.aether.xini.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import de.splatgames.aether.xini.syntax.diagnostic.XiniCodeSpace;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertAll;

/**
 * Verifies the reload declarations, their lock file and their explanations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniReloadCodesTest {

    @Test
    @DisplayName("reload declarations match their lock file and explanation requirements")
    void matchesLockFileAndExplanations() {
        CodeSpaceVerifier.assertValid(XiniReloadCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniReloadCodes.codes"),
                new CodeRange(4_060, 4_063, "reload"));
    }

    @Test
    @DisplayName("reload declarations and templates are stable and every code is explained")
    void declarationsAndTemplatesAreStable() {
        assertAll(
                () -> assertThat(XiniReloadCodes.values()).extracting(XiniReloadCodes::id)
                        .containsExactly("XINI4060", "XINI4061", "XINI4062", "XINI4063"),
                () -> assertThat(XiniReloadCodes.values()).extracting(XiniReloadCodes::defaultSeverity)
                        .containsExactly(Severity.INFO, Severity.WARNING, Severity.WARNING, Severity.ERROR),
                () -> assertThat(XiniReloadCodes.PREVIOUS_KEPT.message().toPlainString())
                        .isEqualTo("the previous configuration stays in effect"),
                () -> assertThat(XiniReloadCodes.UNSAVED_DROPPED.message(Arg.number("count", 2)).toPlainString())
                        .isEqualTo("2 unsaved changes were dropped"),
                () -> assertThat(XiniReloadCodes.CHANGE_DROPPED.message(Arg.path("path", "a.b")).toPlainString())
                        .isEqualTo("the change to a.b no longer applies"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniReloadCodes.PREVIOUS_KEPT))
                        .startsWith("# XINI4060"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniReloadCodes.UNSAVED_DROPPED))
                        .startsWith("# XINI4061"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniReloadCodes.CHANGE_DROPPED))
                        .startsWith("# XINI4062"),
                () -> assertThat(XiniReloadCodes.KEEPS_CHANGING.message().toPlainString())
                        .isEqualTo("the configuration was changed again and again while its files were checked"),
                () -> assertThat(XiniCodeSpace.SPACE.explanation(XiniReloadCodes.KEEPS_CHANGING))
                        .startsWith("# XINI4063"));
    }
}
