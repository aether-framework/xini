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

package de.splatgames.aether.xini.model.diagnostic;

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
 * Verifies the model header diagnostic declaration and lock file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class XiniHeaderCodesTest {

    @Test
    @DisplayName("the header code matches its committed allocation")
    void matchesLockFile() {
        CodeSpaceVerifier.assertValid(
                XiniHeaderCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniHeaderCodes.codes"),
                new CodeRange(241, 241, "script mode below the request"));
    }

    @Test
    @DisplayName("the script reduction code has stable metadata and rendering")
    void metadataAndRendering() {
        final XiniHeaderCodes code = XiniHeaderCodes.SCRIPT_MODE_REDUCED;
        assertAll(
                () -> assertThat(code.name()).isEqualTo("SCRIPT_MODE_REDUCED"),
                () -> assertThat(code.id()).isEqualTo("XINI0241"),
                () -> assertThat(code.defaultSeverity()).isEqualTo(Severity.INFO),
                () -> assertThat(code.summary()).isEqualTo("script mode below the request"),
                () -> assertThat(code.message(Arg.code("file", "app.xini"),
                                Arg.code("request", "allow"), Arg.code("effective", "deny")).toPlainString())
                        .isEqualTo("scripts of `app.xini` requested `allow` and run as `deny`"),
                () -> assertThat(code.lint()).isNull(),
                () -> assertThat(code.space()).isSameAs(XiniCodeSpace.SPACE),
                () -> assertThat(code).hasToString("XINI0241"));
    }
}
