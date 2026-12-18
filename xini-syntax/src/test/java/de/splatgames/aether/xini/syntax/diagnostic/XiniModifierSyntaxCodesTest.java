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

package de.splatgames.aether.xini.syntax.diagnostic;

import de.splatgames.aether.nodes.diagnostic.Severity;
import de.splatgames.aether.nodes.diagnostic.code.CodeRange;
import de.splatgames.aether.nodes.diagnostic.message.Arg;
import de.splatgames.aether.nodes.testkit.diagnostic.CodeSpaceVerifier;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Verifies modifier-syntax diagnostic declarations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class XiniModifierSyntaxCodesTest {

    @Test
    @DisplayName("modifier syntax codes match their lock file and allocation")
    void matchesLockFile() {
        CodeSpaceVerifier.assertValid(XiniModifierSyntaxCodes.class,
                Path.of("src/test/resources/aether-codes/XINI/XiniModifierSyntaxCodes.codes"),
                new CodeRange(1300, 1399, "modifiers"));
    }

    @Test
    @DisplayName("modifier diagnostics have stable declarations and messages")
    void declaresModifierDiagnostics() {
        assertThat(XiniModifierSyntaxCodes.values()).extracting(code -> code.id())
                .containsExactly("XINI1300", "XINI1301", "XINI1305");
        assertThat(XiniModifierSyntaxCodes.values()).allMatch(
                code -> code.defaultSeverity() == Severity.ERROR && code.lint() == null);
        assertThat(XiniModifierSyntaxCodes.UNKNOWN_MODIFIER.message(Arg.code("word", "raed-only")).toPlainString())
                .isEqualTo("unknown modifier `raed-only`");
        assertThat(XiniModifierSyntaxCodes.REPEATED_MODIFIER.message(Arg.code("name", "secret")).toPlainString())
                .isEqualTo("modifier `secret` is repeated");
        assertThat(XiniModifierSyntaxCodes.MALFORMED_MODIFIER_ARGUMENT.message(
                Arg.code("name", "deprecated"), Arg.text("expected", "one quoted message")).toPlainString())
                .isEqualTo("malformed argument of `deprecated`; expected one quoted message");
    }
}
